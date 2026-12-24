package com.example.ai.skills

import android.content.Context
import android.content.SharedPreferences
import com.example.ai.tools.LibreDrawToolRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.zip.ZipInputStream

/**
 * Central AI Skill Registry & Lazy Skill Loader for LibreDraw.
 * - Discovers built-in skills from `assets/skills/` and optional locally installed skills from `filesDir/ai_skills/`.
 * - Enforces schema validation, duplicate-ID detection, path-traversal blocking, and instruction safety checks.
 * - Loads `SKILL.md` lazily only when a skill is selected for a user request.
 * - Persists enabled/disabled state, version, last loaded timestamp, and validation status.
 */
class AiSkillRegistry(
    private val context: Context? = null,
    private val toolRegistry: LibreDrawToolRegistry? = null,
    private val localSkillsDirOverride: File? = null
) {
    private val skillsById: LinkedHashMap<String, RegisteredSkill> = linkedMapOf()
    private val rejectedReports: MutableList<String> = mutableListOf()
    private val instructionsCache: MutableMap<String, LoadedSkill> = mutableMapOf()
    private val prefs: SharedPreferences? =
        context?.applicationContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Volatile
    private var discovered = false

    fun getAllSkills(): List<RegisteredSkill> = synchronized(skillsById) {
        skillsById.values.toList()
    }

    fun getRejectedReports(): List<String> = synchronized(rejectedReports) {
        rejectedReports.toList()
    }

    fun clearRejectedReports() = synchronized(rejectedReports) {
        rejectedReports.clear()
    }

    fun getSkill(skillId: String): RegisteredSkill? = synchronized(skillsById) {
        skillsById[skillId]
    }

    /**
     * Discovers all built-in and local skills off the main thread.
     */
    suspend fun discoverAllSkills(): List<RegisteredSkill> = withContext(Dispatchers.IO) {
        synchronized(skillsById) {
            skillsById.clear()
            rejectedReports.clear()
            instructionsCache.clear()
        }
        discoverBuiltinAssets()
        discoverLocalSkills()
        discovered = true
        getAllSkills()
    }

    private fun discoverBuiltinAssets() {
        val assets = context?.assets ?: return
        val entries = runCatching { assets.list(ASSETS_SKILLS_ROOT)?.toList().orEmpty() }.getOrDefault(emptyList())
        val folders = entries
            .map { it.trim('/').substringBefore('/') }
            .filter { it.isNotBlank() }
            .distinct()
            .sorted()
        for (folder in folders) {
            if (!SkillManifestParser.isSafeRelativePath(folder)) {
                recordRejection("Blocked unsafe asset skill folder name '$folder'.")
                continue
            }
            val manifestPath = "$ASSETS_SKILLS_ROOT/$folder/manifest.json"
            val manifestText = runCatching {
                assets.open(manifestPath).bufferedReader(Charsets.UTF_8).use { it.readText() }
            }.getOrElse {
                recordRejection("Skill folder '$folder' missing manifest.json.")
                continue
            }
            registerFromManifestText(
                jsonText = manifestText,
                source = SkillSource.BUILTIN_ASSET,
                assetOrDirPath = "$ASSETS_SKILLS_ROOT/$folder"
            )
        }
    }

    private fun discoverLocalSkills() {
        val dir = localSkillsDir() ?: return
        if (!dir.exists() || !dir.isDirectory) return
        val children = dir.listFiles()?.filter { it.isDirectory }?.sortedBy { it.name }.orEmpty()
        for (sub in children) {
            val manifestFile = File(sub, "manifest.json")
            if (!manifestFile.exists() || !manifestFile.canRead()) {
                recordRejection("Local skill folder '${sub.name}' missing manifest.json.")
                continue
            }
            val jsonText = runCatching { manifestFile.readText(Charsets.UTF_8) }.getOrElse {
                recordRejection("Failed to read local manifest in '${sub.name}': ${it.message}")
                continue
            }
            registerFromManifestText(
                jsonText = jsonText,
                source = SkillSource.LOCAL_INSTALLED,
                assetOrDirPath = sub.absolutePath
            )
        }
    }

    /**
     * Registers a validated skill manifest into the registry. Rejects malformed manifests,
     * duplicate IDs, incompatible app versions, and unsafe entry paths.
     */
    fun registerFromManifestText(
        jsonText: String,
        source: SkillSource,
        assetOrDirPath: String
    ): ManifestParseResult {
        val parsed = SkillManifestParser.parseManifest(jsonText, source = source)
        when (parsed) {
            is ManifestParseResult.Failure -> {
                recordRejection("${parsed.status.label}: ${parsed.error}")
                return parsed
            }
            is ManifestParseResult.Success -> {
                val manifest = parsed.manifest
                synchronized(skillsById) {
                    val existing = skillsById[manifest.id]
                    if (existing != null) {
                        val msg = "Duplicate skill ID '${manifest.id}' ignored (existing v${existing.manifest.version}, new v${manifest.version})."
                        recordRejection(msg)
                        return ManifestParseResult.Failure(SkillValidationStatus.DUPLICATE_ID, msg, manifest.id)
                    }
                    val persistedEnabled = prefs?.let {
                        if (it.contains(keyEnabled(manifest.id))) it.getBoolean(keyEnabled(manifest.id), manifest.enabled)
                        else manifest.enabled
                    } ?: manifest.enabled
                    val persistedLoadedAt = prefs?.getLong(keyLastLoaded(manifest.id), 0L)?.takeIf { it > 0L }

                    skillsById[manifest.id] = RegisteredSkill(
                        manifest = manifest.copy(enabled = persistedEnabled),
                        validationStatus = SkillValidationStatus.VALID,
                        lastLoadedAtMs = persistedLoadedAt,
                        instructionsLoaded = false,
                        assetOrDirPath = assetOrDirPath
                    )
                    persistMeta(manifest.id, persistedEnabled, manifest.version, SkillValidationStatus.VALID, persistedLoadedAt)
                }
                return parsed
            }
        }
    }

    /**
     * Updates an already-registered skill when the incoming manifest has a newer semver version.
     */
    fun updateSkillManifest(jsonText: String, source: SkillSource, assetOrDirPath: String): Result<RegisteredSkill> {
        val parsed = SkillManifestParser.parseManifest(jsonText, source = source)
        if (parsed is ManifestParseResult.Failure) {
            return Result.failure(IllegalArgumentException(parsed.error))
        }
        val manifest = (parsed as ManifestParseResult.Success).manifest
        synchronized(skillsById) {
            val existing = skillsById[manifest.id]
                ?: return Result.failure(IllegalArgumentException("Skill '${manifest.id}' is not registered."))
            if (SkillManifestParser.compareVersions(manifest.version, existing.manifest.version) <= 0) {
                return Result.failure(
                    IllegalArgumentException("Version ${manifest.version} is not newer than installed ${existing.manifest.version}.")
                )
            }
            val updated = existing.copy(
                manifest = manifest.copy(enabled = existing.manifest.enabled),
                validationStatus = SkillValidationStatus.VALID,
                validationError = null,
                instructionsLoaded = false,
                assetOrDirPath = assetOrDirPath
            )
            skillsById[manifest.id] = updated
            instructionsCache.remove(manifest.id)
            persistMeta(manifest.id, updated.manifest.enabled, manifest.version, SkillValidationStatus.VALID, updated.lastLoadedAtMs)
            return Result.success(updated)
        }
    }

    fun unregisterSkill(skillId: String): Boolean = synchronized(skillsById) {
        instructionsCache.remove(skillId)
        skillsById.remove(skillId) != null
    }

    /**
     * Permanently removes a locally installed skill from disk and registry.
     * Refuses to remove built-in skills packaged in app assets.
     */
    suspend fun deleteLocalSkill(skillId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val entry = getSkill(skillId)
            ?: return@withContext Result.failure(IllegalArgumentException("Skill '$skillId' is not registered."))
        if (entry.manifest.source != SkillSource.LOCAL_INSTALLED) {
            return@withContext Result.failure(IllegalStateException("Built-in skill '$skillId' cannot be deleted; disable it instead."))
        }
        val baseDir = localSkillsDir()?.canonicalFile
        val targetDir = File(entry.assetOrDirPath).canonicalFile
        if (baseDir != null && targetDir.path.startsWith(baseDir.path + File.separator) && targetDir.exists()) {
            targetDir.deleteRecursively()
        }
        synchronized(skillsById) {
            instructionsCache.remove(skillId)
            skillsById.remove(skillId)
        }
        prefs?.edit()
            ?.remove(keyEnabled(skillId))
            ?.remove("ver_$skillId")
            ?.remove("status_$skillId")
            ?.remove(keyLastLoaded(skillId))
            ?.apply()
        Result.success(Unit)
    }

    /**
     * Safely imports a skill package (.zip) containing `manifest.json` and its `entryFile` (`SKILL.md`),
     * either at ZIP root or inside a single top-level folder.
     *
     * Security guarantees:
     * - Rejects path traversal / zip-slip entries (`..`, leading `/`, backslashes, drive prefixes).
     * - Enforces entry count and uncompressed byte caps to prevent zip bombs.
     * - Validates `manifest.json` schema, app version compatibility, and `SKILL.md` contents BEFORE install.
     * - Installs atomically into `filesDir/ai_skills/<id>/` and preserves any existing working version on failure.
     * - Updates existing local skill only when incoming semver is newer.
     */
    suspend fun importSkillPackageZip(inputStream: InputStream): Result<RegisteredSkill> = withContext(Dispatchers.IO) {
        val baseDir = localSkillsDir()
            ?: return@withContext Result.failure(IllegalStateException("Local skill storage directory is unavailable."))
        if (!baseDir.exists() && !baseDir.mkdirs()) {
            return@withContext Result.failure(IllegalStateException("Could not create local skills directory."))
        }

        val extractedFiles = linkedMapOf<String, ByteArray>()
        var totalBytes = 0L
        var entryCount = 0

        try {
            ZipInputStream(inputStream).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    entryCount++
                    if (entryCount > MAX_ZIP_ENTRIES) {
                        return@withContext Result.failure(SecurityException("Skill ZIP exceeds max entry limit ($MAX_ZIP_ENTRIES)."))
                    }
                    val rawName = entry.name.replace('\\', '/').trimStart('/')
                    if (rawName.contains("..") || rawName.contains(':') || rawName.contains('\u0000') || !SkillManifestParser.isSafeRelativePath(rawName.trimEnd('/'))) {
                        if (rawName.isNotBlank() && !entry.isDirectory) {
                            return@withContext Result.failure(SecurityException("Blocked unsafe path in skill ZIP: '${entry.name}'."))
                        }
                        if (rawName.contains("..") || rawName.contains(':')) {
                            return@withContext Result.failure(SecurityException("Blocked unsafe directory in skill ZIP: '${entry.name}'."))
                        }
                    }
                    if (entry.isDirectory) {
                        zis.closeEntry()
                        continue
                    }
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(4096)
                    var entryBytes = 0L
                    while (true) {
                        val read = zis.read(buf)
                        if (read <= 0) break
                        entryBytes += read
                        totalBytes += read
                        if (entryBytes > SkillManifestParser.MAX_INSTRUCTIONS_BYTES.toLong()) {
                            return@withContext Result.failure(IllegalArgumentException("File '$rawName' exceeds ${SkillManifestParser.MAX_INSTRUCTIONS_BYTES / 1024} KB safety cap."))
                        }
                        if (totalBytes > MAX_ZIP_TOTAL_BYTES) {
                            return@withContext Result.failure(IllegalArgumentException("Skill ZIP exceeds ${MAX_ZIP_TOTAL_BYTES / 1024} KB total uncompressed cap."))
                        }
                        out.write(buf, 0, read)
                    }
                    extractedFiles[rawName] = out.toByteArray()
                    zis.closeEntry()
                }
            }
        } catch (se: SecurityException) {
            recordRejection(se.message ?: "Unsafe skill ZIP rejected.")
            return@withContext Result.failure(se)
        } catch (e: Exception) {
            val msg = "Failed to read skill ZIP: ${e.message ?: e.javaClass.simpleName}"
            recordRejection(msg)
            return@withContext Result.failure(IllegalArgumentException(msg, e))
        }

        if (extractedFiles.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Skill ZIP archive is empty."))
        }

        // Locate manifest.json either at root or inside a single top-level folder
        val manifestEntry = extractedFiles.entries.firstOrNull { (name, _) ->
            name == "manifest.json" || (name.count { it == '/' } == 1 && name.endsWith("/manifest.json"))
        } ?: return@withContext Result.failure(IllegalArgumentException("Skill ZIP is missing manifest.json."))

        val prefix = if (manifestEntry.key.contains('/')) manifestEntry.key.substringBefore('/') + "/" else ""
        val manifestJson = manifestEntry.value.toString(Charsets.UTF_8)

        val parsed = SkillManifestParser.parseManifest(manifestJson, source = SkillSource.LOCAL_INSTALLED)
        if (parsed is ManifestParseResult.Failure) {
            recordRejection("ZIP import rejected (${parsed.status.label}): ${parsed.error}")
            return@withContext Result.failure(IllegalArgumentException(parsed.error))
        }
        val manifest = (parsed as ManifestParseResult.Success).manifest

        val entryKey = prefix + manifest.entryFile
        val entryBytes = extractedFiles[entryKey]
            ?: return@withContext Result.failure(IllegalArgumentException("Skill ZIP missing entry file '${manifest.entryFile}'."))
        val instructionsRaw = entryBytes.toString(Charsets.UTF_8)
        val validatedInstructions = SkillManifestParser.validateInstructions(manifest.id, instructionsRaw)
        if (validatedInstructions.isFailure) {
            val err = validatedInstructions.exceptionOrNull()?.message ?: "Invalid SKILL.md."
            recordRejection("ZIP import rejected for '${manifest.id}': $err")
            return@withContext Result.failure(IllegalArgumentException(err))
        }

        // Check existing skill with same ID (never overwrite built-in or downgrade/duplicate)
        val existing = getSkill(manifest.id)
        if (existing != null) {
            if (existing.manifest.source == SkillSource.BUILTIN_ASSET) {
                val msg = "Cannot replace built-in skill '${manifest.id}' with a local ZIP package."
                recordRejection(msg)
                return@withContext Result.failure(IllegalArgumentException(msg))
            }
            if (SkillManifestParser.compareVersions(manifest.version, existing.manifest.version) <= 0) {
                val msg = "Skill '${manifest.id}' v${manifest.version} is not newer than installed v${existing.manifest.version}."
                recordRejection(msg)
                return@withContext Result.failure(IllegalArgumentException(msg))
            }
        }

        // Stage into temporary directory first, then swap atomically
        val stagingDir = File(baseDir, ".tmp_${manifest.id}_${System.currentTimeMillis()}").apply { mkdirs() }
        val finalDir = File(baseDir, manifest.id)
        val backupDir = File(baseDir, ".bak_${manifest.id}_${System.currentTimeMillis()}")
        try {
            File(stagingDir, "manifest.json").writeText(manifestJson, Charsets.UTF_8)
            val targetEntryFile = File(stagingDir, manifest.entryFile).canonicalFile
            if (!targetEntryFile.path.startsWith(stagingDir.canonicalPath + File.separator)) {
                throw SecurityException("Blocked unsafe entry path '${manifest.entryFile}'.")
            }
            targetEntryFile.parentFile?.mkdirs()
            targetEntryFile.writeText(validatedInstructions.getOrThrow(), Charsets.UTF_8)

            // Copy any optional safe .md/.json supporting docs inside the same folder
            for ((rel, bytes) in extractedFiles) {
                if (!rel.startsWith(prefix)) continue
                val inner = rel.removePrefix(prefix)
                if (inner == "manifest.json" || inner == manifest.entryFile) continue
                if (!SkillManifestParser.isSafeRelativePath(inner)) continue
                val allowedExt = inner.endsWith(".md", true) || inner.endsWith(".txt", true) || inner.endsWith(".json", true)
                if (!allowedExt) continue
                val dest = File(stagingDir, inner).canonicalFile
                if (dest.path.startsWith(stagingDir.canonicalPath + File.separator)) {
                    dest.parentFile?.mkdirs()
                    dest.writeBytes(bytes)
                }
            }

            if (finalDir.exists() && !finalDir.renameTo(backupDir)) {
                throw IllegalStateException("Could not back up existing skill '${manifest.id}'.")
            }
            if (!stagingDir.renameTo(finalDir)) {
                if (backupDir.exists()) backupDir.renameTo(finalDir)
                throw IllegalStateException("Could not finalize installation of skill '${manifest.id}'.")
            }
            if (backupDir.exists()) backupDir.deleteRecursively()

            val regResult = if (existing == null) {
                val r = registerFromManifestText(manifestJson, SkillSource.LOCAL_INSTALLED, finalDir.absolutePath)
                if (r is ManifestParseResult.Failure) {
                    return@withContext Result.failure(IllegalArgumentException(r.error))
                }
                getSkill(manifest.id)!!
            } else {
                updateSkillManifest(manifestJson, SkillSource.LOCAL_INSTALLED, finalDir.absolutePath).getOrThrow()
            }
            Result.success(regResult)
        } catch (t: Throwable) {
            stagingDir.deleteRecursively()
            if (backupDir.exists() && !finalDir.exists()) backupDir.renameTo(finalDir)
            Result.failure(t)
        }
    }

    fun setSkillEnabled(skillId: String, enabled: Boolean): Boolean = synchronized(skillsById) {
        val existing = skillsById[skillId] ?: return false
        val updated = existing.copy(manifest = existing.manifest.copy(enabled = enabled))
        skillsById[skillId] = updated
        persistMeta(skillId, enabled, updated.manifest.version, updated.validationStatus, updated.lastLoadedAtMs)
        true
    }

    /**
     * Lazily reads and validates `SKILL.md` for [skillId]. Never blocks UI when called on IO dispatcher.
     */
    suspend fun loadSkillInstructions(skillId: String): Result<LoadedSkill> = withContext(Dispatchers.IO) {
        synchronized(instructionsCache) {
            instructionsCache[skillId]?.let { return@withContext Result.success(it) }
        }
        val entry = getSkill(skillId)
            ?: return@withContext Result.failure(IllegalArgumentException("Skill '$skillId' is not registered."))

        if (!SkillManifestParser.isSafeRelativePath(entry.manifest.entryFile)) {
            markValidationError(skillId, SkillValidationStatus.PATH_TRAVERSAL_BLOCKED, "Blocked unsafe entry path.")
            return@withContext Result.failure(SecurityException("Unsafe entry path '${entry.manifest.entryFile}'."))
        }

        val rawText = try {
            when (entry.manifest.source) {
                SkillSource.BUILTIN_ASSET -> {
                    val assets = context?.assets
                        ?: return@withContext Result.failure(IllegalStateException("Android AssetManager unavailable."))
                    val fullAssetPath = "${entry.assetOrDirPath}/${entry.manifest.entryFile}"
                    assets.open(fullAssetPath).bufferedReader(Charsets.UTF_8).use { it.readText() }
                }
                SkillSource.LOCAL_INSTALLED -> {
                    val baseDir = File(entry.assetOrDirPath).canonicalFile
                    val targetFile = File(baseDir, entry.manifest.entryFile).canonicalFile
                    if (!targetFile.path.startsWith(baseDir.path + File.separator)) {
                        markValidationError(skillId, SkillValidationStatus.PATH_TRAVERSAL_BLOCKED, "Entry path escapes skill directory.")
                        return@withContext Result.failure(SecurityException("Directory traversal blocked for '$skillId'."))
                    }
                    if (!targetFile.exists() || !targetFile.canRead()) {
                        markValidationError(skillId, SkillValidationStatus.MISSING_ENTRY_FILE, "Missing ${entry.manifest.entryFile}.")
                        return@withContext Result.failure(IllegalStateException("Missing ${entry.manifest.entryFile} for '$skillId'."))
                    }
                    if (targetFile.length() > SkillManifestParser.MAX_INSTRUCTIONS_BYTES.toLong()) {
                        markValidationError(skillId, SkillValidationStatus.INVALID_INSTRUCTIONS, "SKILL.md exceeds size limit.")
                        return@withContext Result.failure(IllegalArgumentException("SKILL.md exceeds size limit."))
                    }
                    targetFile.readText(Charsets.UTF_8)
                }
            }
        } catch (t: Throwable) {
            markValidationError(skillId, SkillValidationStatus.MISSING_ENTRY_FILE, t.message ?: "Failed to read SKILL.md.")
            return@withContext Result.failure(t)
        }

        val validated = SkillManifestParser.validateInstructions(skillId, rawText)
        if (validated.isFailure) {
            val err = validated.exceptionOrNull()?.message ?: "Invalid instructions."
            markValidationError(skillId, SkillValidationStatus.INVALID_INSTRUCTIONS, err)
            return@withContext Result.failure(IllegalArgumentException(err))
        }

        val now = System.currentTimeMillis()
        val loaded = LoadedSkill(
            manifest = entry.manifest,
            instructions = validated.getOrThrow(),
            source = entry.manifest.source,
            loadedAtMs = now
        )
        synchronized(skillsById) {
            skillsById[skillId]?.let { cur ->
                val updated = cur.copy(
                    validationStatus = SkillValidationStatus.VALID,
                    validationError = null,
                    lastLoadedAtMs = now,
                    instructionsLoaded = true
                )
                skillsById[skillId] = updated
                persistMeta(skillId, updated.manifest.enabled, updated.manifest.version, SkillValidationStatus.VALID, now)
            }
        }
        synchronized(instructionsCache) {
            instructionsCache[skillId] = loaded
        }
        Result.success(loaded)
    }

    /**
     * Searches registered skills by name, category, description, or activation keywords.
     */
    fun searchSkills(query: String = "", category: String? = null): List<RegisteredSkill> {
        val q = query.trim().lowercase()
        val cat = category?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        return getAllSkills().filter { skill ->
            val m = skill.manifest
            val catMatch = cat == null || m.category.lowercase() == cat
            val qMatch = q.isEmpty() ||
                m.name.lowercase().contains(q) ||
                m.id.lowercase().contains(q) ||
                m.description.lowercase().contains(q) ||
                m.category.lowercase().contains(q) ||
                m.activationKeywords.any { it.lowercase().contains(q) }
            catMatch && qMatch
        }
    }

    /**
     * Dynamically selects the most relevant enabled skills for a user instruction,
     * plus transitive skill dependencies (capped to keep Gemini prompts focused and compact).
     */
    fun selectSkillsForIntent(
        userMessage: String,
        maxSkills: Int = 5,
        skipDefaultFallback: Boolean = false
    ): List<RegisteredSkill> {
        val text = userMessage.trim().lowercase()
        if (text.isEmpty()) return emptyList()

        val enabled = getAllSkills().filter { it.manifest.enabled && it.validationStatus == SkillValidationStatus.VALID }
        val scored = enabled.mapNotNull { skill ->
            val m = skill.manifest
            var score = 0
            for (kw in m.activationKeywords) {
                if (text.contains(kw.lowercase())) {
                    score += if (' ' in kw) 4 else 2
                }
            }
            if (text.contains(m.name.lowercase())) score += 5
            if (text.contains(m.category.lowercase())) score += 1
            if (score > 0) skill to score else null
        }.sortedByDescending { it.second }

        val selected = linkedMapOf<String, RegisteredSkill>()
        for ((skill, _) in scored) {
            if (selected.size >= maxSkills) break
            selected[skill.manifest.id] = skill
            for (depId in skill.manifest.dependencies) {
                if (selected.size >= maxSkills) break
                val dep = enabled.firstOrNull { it.manifest.id == depId }
                if (dep != null) selected.putIfAbsent(depId, dep)
            }
        }
        // Only fall back to pdf-understanding when the active chat mode is document-oriented
        if (selected.isEmpty() && !skipDefaultFallback) {
            enabled.firstOrNull { it.manifest.id == "pdf-understanding" }?.let { selected[it.manifest.id] = it }
        }
        return selected.values.toList()
    }

    /**
     * Evaluates live operational readiness and missing tool/skill dependencies against [registry].
     */
    fun evaluateDependencies(
        skillId: String,
        registry: LibreDrawToolRegistry? = toolRegistry
    ): SkillDependencyReport {
        val entry = getSkill(skillId)
            ?: return SkillDependencyReport(
                skillId = skillId,
                readiness = SkillReadinessState.INVALID,
                toolStatuses = emptyList(),
                missingRequiredTools = emptyList(),
                missingOptionalTools = emptyList(),
                missingSkillDependencies = emptyList(),
                summary = "Skill not registered."
            )
        if (entry.validationStatus != SkillValidationStatus.VALID) {
            return SkillDependencyReport(
                skillId = skillId,
                readiness = SkillReadinessState.INVALID,
                toolStatuses = emptyList(),
                missingRequiredTools = emptyList(),
                missingOptionalTools = emptyList(),
                missingSkillDependencies = emptyList(),
                summary = entry.validationError ?: entry.validationStatus.label
            )
        }
        if (!entry.manifest.enabled) {
            return SkillDependencyReport(
                skillId = skillId,
                readiness = SkillReadinessState.DISABLED,
                toolStatuses = emptyList(),
                missingRequiredTools = emptyList(),
                missingOptionalTools = emptyList(),
                missingSkillDependencies = emptyList(),
                summary = "Disabled by user."
            )
        }

        val toolStatuses = mutableListOf<SkillToolDependencyStatus>()
        val missingReq = mutableListOf<String>()
        val missingOpt = mutableListOf<String>()
        var usedFallback = false

        if (registry != null) {
            for (tid in entry.manifest.requiredTools) {
                val avail = registry.checkAvailability(tid)
                val ok = avail.isUsable
                if (!ok) missingReq.add(tid)
                if (avail.status == com.example.ai.tools.ToolOperationalStatus.READY_WITH_FALLBACK) usedFallback = true
                toolStatuses.add(
                    SkillToolDependencyStatus(tid, required = true, available = ok, statusLabel = avail.status.label, detail = avail.detail)
                )
            }
            for (tid in entry.manifest.optionalTools) {
                val avail = registry.checkAvailability(tid)
                val ok = avail.isUsable
                if (!ok) missingOpt.add(tid)
                if (avail.status == com.example.ai.tools.ToolOperationalStatus.READY_WITH_FALLBACK) usedFallback = true
                toolStatuses.add(
                    SkillToolDependencyStatus(tid, required = false, available = ok, statusLabel = avail.status.label, detail = avail.detail)
                )
            }
        }

        val missingSkillDeps = entry.manifest.dependencies.filter { depId ->
            val dep = getSkill(depId)
            dep == null || !dep.manifest.enabled || dep.validationStatus != SkillValidationStatus.VALID
        }

        val readiness = when {
            missingReq.isNotEmpty() || missingSkillDeps.isNotEmpty() -> SkillReadinessState.BLOCKED
            missingOpt.isNotEmpty() -> SkillReadinessState.DEGRADED
            usedFallback -> SkillReadinessState.READY_WITH_FALLBACK
            else -> SkillReadinessState.READY
        }

        val summary = when (readiness) {
            SkillReadinessState.READY -> "All required tools operational."
            SkillReadinessState.READY_WITH_FALLBACK -> "Ready (using built-in offline fallback engine)."
            SkillReadinessState.DEGRADED -> "Ready — optional unavailable: ${missingOpt.joinToString(", ")}."
            SkillReadinessState.BLOCKED -> {
                val parts = mutableListOf<String>()
                if (missingReq.isNotEmpty()) parts.add("tools: ${missingReq.joinToString(", ")}")
                if (missingSkillDeps.isNotEmpty()) parts.add("skills: ${missingSkillDeps.joinToString(", ")}")
                "Missing ${parts.joinToString("; ")}."
            }
            else -> readiness.label
        }

        return SkillDependencyReport(
            skillId = skillId,
            readiness = readiness,
            toolStatuses = toolStatuses,
            missingRequiredTools = missingReq,
            missingOptionalTools = missingOpt,
            missingSkillDependencies = missingSkillDeps,
            summary = summary
        )
    }

    /**
     * Compact skill index for Gemini so it sees all enabled skills without injecting full SKILL.md bodies.
     */
    fun buildCompactSkillIndex(): String = getAllSkills()
        .filter { it.manifest.enabled && it.validationStatus == SkillValidationStatus.VALID }
        .joinToString("\n") { s ->
            "- ${s.manifest.id} (${s.manifest.category}): ${s.manifest.description}"
        }

    fun isDiscovered(): Boolean = discovered

    private fun localSkillsDir(): File? {
        localSkillsDirOverride?.let { return it }
        val ctx = context ?: return null
        return File(ctx.applicationContext.filesDir, "ai_skills")
    }

    private fun recordRejection(message: String) {
        synchronized(rejectedReports) {
            rejectedReports.add(message)
        }
    }

    private fun markValidationError(skillId: String, status: SkillValidationStatus, error: String) {
        synchronized(skillsById) {
            val cur = skillsById[skillId] ?: return
            val updated = cur.copy(validationStatus = status, validationError = error)
            skillsById[skillId] = updated
            persistMeta(skillId, updated.manifest.enabled, updated.manifest.version, status, updated.lastLoadedAtMs)
        }
    }

    private fun persistMeta(
        skillId: String,
        enabled: Boolean,
        version: String,
        status: SkillValidationStatus,
        lastLoadedAtMs: Long?
    ) {
        prefs?.edit()
            ?.putBoolean(keyEnabled(skillId), enabled)
            ?.putString("ver_$skillId", version)
            ?.putString("status_$skillId", status.name)
            ?.apply {
                if (lastLoadedAtMs != null) putLong(keyLastLoaded(skillId), lastLoadedAtMs)
            }
            ?.apply()
    }

    private fun keyEnabled(skillId: String) = "enabled_$skillId"
    private fun keyLastLoaded(skillId: String) = "loaded_at_$skillId"

    companion object {
        const val ASSETS_SKILLS_ROOT = "skills"
        private const val PREFS_NAME = "libredraw_ai_skills_prefs"
        private const val MAX_ZIP_ENTRIES = 32
        private const val MAX_ZIP_TOTAL_BYTES = 512L * 1024L
    }
}
