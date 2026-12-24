package com.example.ai.workspace

import java.io.File
import java.util.Locale

data class CodeSymbolSummary(
    val relativePath: String,
    val layerRole: String, // "UI", "State/ViewModel", "Database", "Network", "Build/Config", "Manifest", "Test", "Logic"
    val declarations: List<String>,
    val imports: List<String>,
    val lineCount: Int
)

data class ProjectAnalysisReport(
    val workspaceDir: File,
    val projectType: String,
    val totalFiles: Int,
    val entryPoints: List<String>,
    val manifestFiles: List<String>,
    val gradleFiles: List<String>,
    val detectedDependencies: List<String>,
    val testFiles: List<String>,
    val roleCounts: Map<String, Int>,
    val symbols: List<CodeSymbolSummary>,
    val potentialIssues: List<String>
) {
    fun toMarkdownSummary(): String = buildString {
        appendLine("### Coding Project Analysis: `$projectType`")
        appendLine("- **Total files:** $totalFiles")
        if (entryPoints.isNotEmpty()) appendLine("- **Entry points:** ${entryPoints.joinToString(", ") { "`$it`" }}")
        if (manifestFiles.isNotEmpty()) appendLine("- **Manifests:** ${manifestFiles.joinToString(", ") { "`$it`" }}")
        if (gradleFiles.isNotEmpty()) appendLine("- **Build files:** ${gradleFiles.joinToString(", ") { "`$it`" }}")
        if (testFiles.isNotEmpty()) appendLine("- **Tests:** ${testFiles.size} file(s)")
        if (roleCounts.isNotEmpty()) {
            appendLine("- **Layers:** " + roleCounts.entries.joinToString(", ") { "${it.key}=${it.value}" })
        }
        if (detectedDependencies.isNotEmpty()) {
            appendLine("\n**Key Dependencies (sample):**")
            detectedDependencies.take(12).forEach { appendLine("- `$it`") }
        }
        if (potentialIssues.isNotEmpty()) {
            appendLine("\n**Potential Issues Detected:**")
            potentialIssues.forEach { appendLine("- $it") }
        }
        if (symbols.isNotEmpty()) {
            appendLine("\n**Symbol Map (sample):**")
            symbols.take(12).forEach { s ->
                val decls = s.declarations.take(4).joinToString(", ")
                appendLine("- `${s.relativePath}` [${s.layerRole}, ${s.lineCount}L]: $decls")
            }
        }
    }.trim()
}

data class TargetedEditResult(
    val relativePath: String,
    val applied: Boolean,
    val summary: String,
    val diffPreview: String = ""
)

/**
 * Isolated source-code project analyzer, targeted editor, and repackager.
 * - Uses syntax-aware regex/AST-like scanning across Kotlin, Java, JS/TS, Python, XML, and Gradle
 *   with zero native binary crash risk across Android ABIs.
 * - Never executes uploaded build scripts or source code.
 * - Always preserves the original ZIP and outputs a new verified archive.
 */
object CodingProjectAnalyzer {

    private val SOURCE_EXTS = setOf("kt", "kts", "java", "js", "jsx", "ts", "tsx", "py", "xml", "gradle", "json")

    private val KT_JAVA_DECL_REGEX = Regex("""^\s*(?:public|private|internal|protected|open|abstract|data|sealed|enum|suspend|override|\s)*(class|interface|object|fun)\s+([A-Za-z_][A-Za-z0-9_]*)""")
    private val JS_TS_DECL_REGEX = Regex("""^\s*(?:export\s+)?(?:default\s+)?(?:async\s+)?(function|class|const)\s+([A-Za-z_][A-Za-z0-9_]*)""")
    private val PY_DECL_REGEX = Regex("""^\s*(?:async\s+)?(def|class)\s+([A-Za-z_][A-Za-z0-9_]*)""")
    private val IMPORT_REGEX = Regex("""^\s*(?:import|from)\s+([A-Za-z0-9_.*]+)""")
    private val GRADLE_DEP_REGEX = Regex("""(?:implementation|api|testImplementation|ksp)\s*\(([^)]+)\)""")

    fun analyzeWorkspace(workspaceDir: File): ProjectAnalysisReport {
        val rootPath = workspaceDir.canonicalPath + File.separator
        val allFiles = workspaceDir.walkTopDown()
            .onEnter { it.name !in setOf(".git", ".gradle", "build", "node_modules") }
            .filter { it.isFile }
            .toList()

        val relPaths = allFiles.map { it.canonicalPath.removePrefix(rootPath).replace(File.separatorChar, '/') }
        val manifestFiles = relPaths.filter { it.endsWith("AndroidManifest.xml", ignoreCase = true) }
        val gradleFiles = relPaths.filter { it.endsWith(".gradle") || it.endsWith(".gradle.kts") }
        val testFiles = relPaths.filter { "/test/" in it || "/androidTest/" in it || it.endsWith("Test.kt") || it.endsWith(".test.ts") }
        val hasPackageJson = relPaths.any { it.endsWith("package.json") }
        val hasPyProject = relPaths.any { it.endsWith("pyproject.toml") || it.endsWith("requirements.txt") }

        val projectType = when {
            manifestFiles.isNotEmpty() && gradleFiles.isNotEmpty() -> "Android (Gradle / Kotlin-Java)"
            gradleFiles.isNotEmpty() -> "JVM / Gradle"
            hasPackageJson -> "JavaScript / TypeScript (Node/Web)"
            hasPyProject -> "Python"
            else -> "Mixed / General Source"
        }

        val entryPoints = mutableListOf<String>()
        val deps = linkedSetOf<String>()
        val symbols = mutableListOf<CodeSymbolSummary>()
        val roleCounts = linkedMapOf<String, Int>()
        val issues = mutableListOf<String>()

        for (file in allFiles) {
            val rel = file.canonicalPath.removePrefix(rootPath).replace(File.separatorChar, '/')
            val ext = file.extension.lowercase(Locale.ROOT)
            if (ext !in SOURCE_EXTS || file.length() > 512 * 1024) continue

            val content = runCatching { file.readText(Charsets.UTF_8) }.getOrDefault("")
            val lines = content.lines()
            val role = classifyLayerRole(rel, content)
            roleCounts[role] = (roleCounts[role] ?: 0) + 1

            if (rel.endsWith("MainActivity.kt") || rel.endsWith("MainActivity.java") ||
                "android.intent.action.MAIN" in content || rel.endsWith("index.ts") ||
                rel.endsWith("App.tsx") || rel.endsWith("main.py")
            ) {
                entryPoints.add(rel)
            }

            if (rel.endsWith(".gradle") || rel.endsWith(".gradle.kts")) {
                GRADLE_DEP_REGEX.findAll(content).forEach { m ->
                    deps.add(m.groupValues[1].trim().trim('"', '\''))
                }
            }

            val decls = mutableListOf<String>()
            val imports = mutableListOf<String>()
            lines.forEach { line ->
                IMPORT_REGEX.find(line)?.let { imports.add(it.groupValues[1]) }
                when (ext) {
                    "kt", "kts", "java" -> KT_JAVA_DECL_REGEX.find(line)?.let { decls.add("${it.groupValues[1]} ${it.groupValues[2]}") }
                    "js", "jsx", "ts", "tsx" -> JS_TS_DECL_REGEX.find(line)?.let { decls.add("${it.groupValues[1]} ${it.groupValues[2]}") }
                    "py" -> PY_DECL_REGEX.find(line)?.let { decls.add("${it.groupValues[1]} ${it.groupValues[2]}") }
                }
            }

            // Lightweight static issue checks
            if (ext in setOf("kt", "java") && content.contains("TODO(")) {
                issues.add("Unimplemented `TODO()` found in `$rel`")
            }
            if (ext in setOf("kt", "java", "ts", "js") && Regex("""(apiKey|API_KEY|secret)\s*=\s*"[A-Za-z0-9_\-]{16,}"""").containsMatchIn(content)) {
                issues.add("Possible hardcoded secret literal detected in `$rel` (never commit keys)")
            }
            if (rel.endsWith("AndroidManifest.xml") && "android:usesCleartextTraffic=\"true\"" in content) {
                issues.add("Cleartext HTTP traffic enabled in `$rel`")
            }
            if (decls.isNotEmpty()) {
                symbols.add(
                    CodeSymbolSummary(
                        relativePath = rel,
                        layerRole = role,
                        declarations = decls.take(16),
                        imports = imports.take(16),
                        lineCount = lines.size
                    )
                )
            }
        }

        return ProjectAnalysisReport(
            workspaceDir = workspaceDir,
            projectType = projectType,
            totalFiles = allFiles.size,
            entryPoints = entryPoints.distinct().take(10),
            manifestFiles = manifestFiles,
            gradleFiles = gradleFiles,
            detectedDependencies = deps.toList(),
            testFiles = testFiles,
            roleCounts = roleCounts,
            symbols = symbols,
            potentialIssues = issues.take(15)
        )
    }

    /**
     * Applies a targeted string replacement inside an isolated workspace file.
     * Refuses path traversal and refuses ambiguous multi-match edits unless [replaceAll] is true.
     */
    fun applyTargetedEdit(
        workspaceDir: File,
        relativePath: String,
        targetSnippet: String,
        replacementSnippet: String,
        replaceAll: Boolean = false
    ): TargetedEditResult {
        val safeRel = SafeZipManager.normalizeEntryPath(relativePath)
            ?: return TargetedEditResult(relativePath, false, "Rejected unsafe path '$relativePath'.")
        val targetFile = File(workspaceDir, safeRel)
        val root = workspaceDir.canonicalPath + File.separator
        if (!targetFile.canonicalPath.startsWith(root) || !targetFile.exists() || !targetFile.isFile) {
            return TargetedEditResult(safeRel, false, "File '$safeRel' does not exist in isolated workspace.")
        }
        val original = targetFile.readText(Charsets.UTF_8)
        val idx = original.indexOf(targetSnippet)
        if (idx < 0) {
            return TargetedEditResult(safeRel, false, "Target snippet not found in '$safeRel'.")
        }
        if (!replaceAll && original.indexOf(targetSnippet, idx + targetSnippet.length) >= 0) {
            return TargetedEditResult(safeRel, false, "Target snippet matched multiple locations in '$safeRel'. Provide more surrounding context.")
        }
        val updated = if (replaceAll) original.replace(targetSnippet, replacementSnippet) else {
            original.replaceFirst(targetSnippet, replacementSnippet)
        }
        targetFile.writeText(updated, Charsets.UTF_8)
        val diff = buildString {
            appendLine("--- a/$safeRel")
            appendLine("+++ b/$safeRel")
            targetSnippet.lines().forEach { appendLine("- $it") }
            replacementSnippet.lines().forEach { appendLine("+ $it") }
        }.trim()
        return TargetedEditResult(safeRel, true, "Applied targeted edit to '$safeRel'.", diffPreview = diff)
    }

    /**
     * Packages an isolated workspace into a brand-new verified ZIP excluding build caches.
     */
    fun packageModifiedProject(workspaceDir: File, outputZip: File): Result<File> =
        SafeZipManager.createZipFromDirectory(workspaceDir, outputZip, excludeBuildCaches = true)

    private fun classifyLayerRole(relPath: String, content: String): String {
        val lower = relPath.lowercase(Locale.ROOT)
        return when {
            lower.endsWith("androidmanifest.xml") -> "Manifest"
            lower.endsWith(".gradle") || lower.endsWith(".gradle.kts") -> "Build/Config"
            "/test/" in lower || "/androidtest/" in lower || lower.endsWith("test.kt") -> "Test"
            "viewmodel" in lower || "stateflow" in content.lowercase() -> "State/ViewModel"
            "okhttp" in content.lowercase() || "retrofit" in content.lowercase() || "http" in lower -> "Network"
            "@entity" in content.lowercase() || "@dao" in content.lowercase() || "sqlite" in content.lowercase() || "room" in lower -> "Database"
            "@composable" in content.lowercase() || "/ui/" in lower || lower.endsWith(".tsx") -> "UI"
            else -> "Logic"
        }
    }
}
