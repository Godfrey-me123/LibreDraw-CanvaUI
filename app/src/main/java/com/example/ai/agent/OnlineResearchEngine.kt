package com.example.ai.agent

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.InetAddress
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

enum class ResearchArtifactKind(val label: String) {
    SKILL_INSTRUCTIONS("Skill instructions (manifest.json + SKILL.md)"),
    ONNX_MODEL_WEIGHTS("ONNX model weights (.onnx)"),
    MODEL_DICTIONARY("Model dictionary / vocabulary (.txt)"),
    KOTLIN_SOURCE("Kotlin / Android source code (requires APK build)"),
    ANDROID_LIBRARY_APK("Android library / dependency (requires APK update)"),
    PYTHON_MODEL("Python codebase / PyTorch weights (must convert to ONNX for Android)"),
    NATIVE_BINARY("Native binary (platform-specific; requires APK packaging)"),
    DESIGN_REFERENCE("Design reference image (not an editable source file)")
}

data class ResearchItem(
    val sourceName: String,
    val title: String,
    val url: String,
    val description: String,
    val license: String = "Unspecified",
    val updatedAt: String = "",
    val stars: Int? = null,
    val language: String = "",
    val artifactKind: ResearchArtifactKind,
    val androidCompatibility: String,
    val integrationNote: String
)

sealed class ResearchResult {
    data class Success(val query: String, val source: String, val items: List<ResearchItem>, val rawExcerpt: String = "") : ResearchResult()
    data class Unavailable(val query: String, val source: String, val reason: String) : ResearchResult()
}

/**
 * Safe HTTPS-only online research & resource discovery engine reusing OkHttp.
 * - Strictly allowlists trusted hosts and blocks loopback/private/link-local addresses.
 * - Never executes downloaded code or invents search results when offline/rate-limited.
 */
class OnlineResearchEngine(
    private val client: OkHttpClient = defaultClient()
) {
    suspend fun searchGitHubRepositories(query: String, maxResults: Int = 5): ResearchResult =
        withContext(Dispatchers.IO) {
            val clean = query.trim()
            if (clean.isEmpty()) return@withContext ResearchResult.Unavailable(query, "GitHub", "Search query is empty.")
            val encoded = URLEncoder.encode(clean, "UTF-8")
            val limit = maxResults.coerceIn(1, 10)
            val url = "https://api.github.com/search/repositories?q=$encoded&sort=stars&order=desc&per_page=$limit"

            val body = safeGet(url, mapOf("Accept" to "application/vnd.github+json"))
                .getOrElse { err ->
                    return@withContext ResearchResult.Unavailable(
                        query = clean,
                        source = "GitHub",
                        reason = "GitHub API unavailable: ${err.message ?: err.javaClass.simpleName}"
                    )
                }

            runCatching {
                val root = JSONObject(body)
                val itemsArr = root.optJSONArray("items") ?: JSONArray()
                val items = (0 until itemsArr.length()).mapNotNull { i ->
                    val r = itemsArr.optJSONObject(i) ?: return@mapNotNull null
                    val fullName = r.optString("full_name")
                    val htmlUrl = r.optString("html_url")
                    if (fullName.isBlank() || !isAllowedHttpsUrl(htmlUrl, allowAnyPublicHttps = true)) return@mapNotNull null
                    val desc = r.optString("description").ifBlank { "No description provided." }
                    val lang = r.optString("language").ifBlank { "Unknown" }
                    val stars = r.optInt("stargazers_count", 0)
                    val license = r.optJSONObject("license")?.optString("spdx_id").orEmpty().ifBlank { "Unspecified" }
                    val pushed = r.optString("pushed_at").take(10)
                    val combined = "$fullName $desc $lang".lowercase()
                    val (kind, compat, note) = classifyGitHubProject(combined, lang)
                    ResearchItem(
                        sourceName = "GitHub",
                        title = fullName,
                        url = htmlUrl,
                        description = desc.take(260),
                        license = license,
                        updatedAt = pushed,
                        stars = stars,
                        language = lang,
                        artifactKind = kind,
                        androidCompatibility = compat,
                        integrationNote = note
                    )
                }
                ResearchResult.Success(clean, "GitHub", items)
            }.getOrElse { err ->
                ResearchResult.Unavailable(clean, "GitHub", "Failed to parse GitHub response: ${err.message}")
            }
        }

    suspend fun inspectGitHubReadme(owner: String, repo: String): ResearchResult =
        withContext(Dispatchers.IO) {
            val safeOwner = owner.trim().replace(Regex("[^A-Za-z0-9._-]"), "")
            val safeRepo = repo.trim().replace(Regex("[^A-Za-z0-9._-]"), "")
            if (safeOwner.isEmpty() || safeRepo.isEmpty()) {
                return@withContext ResearchResult.Unavailable("$owner/$repo", "GitHub README", "Invalid owner/repo name.")
            }
            val metaUrl = "https://api.github.com/repos/$safeOwner/$safeRepo/readme"
            val metaBody = safeGet(metaUrl, mapOf("Accept" to "application/vnd.github.raw+json"))
                .getOrElse { err ->
                    return@withContext ResearchResult.Unavailable(
                        query = "$safeOwner/$safeRepo",
                        source = "GitHub README",
                        reason = "Could not fetch README: ${err.message}"
                    )
                }
            val excerpt = metaBody.take(MAX_README_CHARS).trim()
            val lower = excerpt.lowercase()
            val kind = when {
                "onnx" in lower -> ResearchArtifactKind.ONNX_MODEL_WEIGHTS
                "kotlin" in lower || "gradle" in lower -> ResearchArtifactKind.KOTLIN_SOURCE
                "pytorch" in lower || "pip install" in lower -> ResearchArtifactKind.PYTHON_MODEL
                else -> ResearchArtifactKind.KOTLIN_SOURCE
            }
            ResearchResult.Success(
                query = "$safeOwner/$safeRepo",
                source = "GitHub README",
                items = listOf(
                    ResearchItem(
                        sourceName = "GitHub README",
                        title = "$safeOwner/$safeRepo",
                        url = "https://github.com/$safeOwner/$safeRepo",
                        description = "Fetched live README (${metaBody.length} chars, excerpt capped at ${excerpt.length}).",
                        artifactKind = kind,
                        androidCompatibility = if ("android" in lower || "onnx" in lower) "Likely compatible (verify tensors/ABIs)" else "Review required — may need porting/conversion",
                        integrationNote = "Do not download and execute arbitrary repository code. Use verified release assets or ONNX weights only."
                    )
                ),
                rawExcerpt = excerpt
            )
        }

    suspend fun searchHuggingFaceModels(query: String, maxResults: Int = 5): ResearchResult =
        withContext(Dispatchers.IO) {
            val clean = query.trim()
            if (clean.isEmpty()) return@withContext ResearchResult.Unavailable(query, "Hugging Face", "Search query is empty.")
            val encoded = URLEncoder.encode(clean, "UTF-8")
            val limit = maxResults.coerceIn(1, 10)
            val url = "https://huggingface.co/api/models?search=$encoded&sort=downloads&direction=-1&limit=$limit"

            val body = safeGet(url, mapOf("Accept" to "application/json"))
                .getOrElse { err ->
                    return@withContext ResearchResult.Unavailable(
                        query = clean,
                        source = "Hugging Face",
                        reason = "Hugging Face API unavailable: ${err.message}"
                    )
                }
            runCatching {
                val arr = JSONArray(body)
                val items = (0 until arr.length()).mapNotNull { i ->
                    val m = arr.optJSONObject(i) ?: return@mapNotNull null
                    val id = m.optString("id")
                    if (id.isBlank()) return@mapNotNull null
                    val pipeline = m.optString("pipeline_tag").ifBlank { "general" }
                    val tagsArr = m.optJSONArray("tags") ?: JSONArray()
                    val tags = (0 until tagsArr.length()).map { tagsArr.optString(it).lowercase() }
                    val hasOnnx = tags.any { "onnx" in it } || "onnx" in id.lowercase()
                    val licenseTag = tags.firstOrNull { it.startsWith("license:") }?.removePrefix("license:") ?: "Check model card"
                    ResearchItem(
                        sourceName = "Hugging Face",
                        title = id,
                        url = "https://huggingface.co/$id",
                        description = "Pipeline: $pipeline • ${if (hasOnnx) "ONNX tag detected" else "Check for ONNX export"}",
                        license = licenseTag,
                        updatedAt = m.optString("lastModified").take(10),
                        stars = m.optInt("downloads", 0),
                        artifactKind = if (hasOnnx) ResearchArtifactKind.ONNX_MODEL_WEIGHTS else ResearchArtifactKind.PYTHON_MODEL,
                        androidCompatibility = if (hasOnnx) "Candidate for ONNX Runtime (verify input/output tensors & size)" else "Needs ONNX conversion before Android use",
                        integrationNote = "Install only via AI Engines & Local Models after SHA-256 & inference validation."
                    )
                }
                ResearchResult.Success(clean, "Hugging Face", items)
            }.getOrElse { err ->
                ResearchResult.Unavailable(clean, "Hugging Face", "Failed to parse Hugging Face response: ${err.message}")
            }
        }

    suspend fun searchWebInfo(query: String): ResearchResult = withContext(Dispatchers.IO) {
        val clean = query.trim()
        if (clean.isEmpty()) return@withContext ResearchResult.Unavailable(query, "Web Search", "Search query is empty.")
        val encoded = URLEncoder.encode(clean, "UTF-8")
        val url = "https://api.duckduckgo.com/?q=$encoded&format=json&no_redirect=1&no_html=1&skip_disambig=1"
        val body = safeGet(url, mapOf("Accept" to "application/json"))
            .getOrElse { err ->
                return@withContext ResearchResult.Unavailable(clean, "Web Search", "Web lookup unavailable: ${err.message}")
            }
        runCatching {
            val root = JSONObject(body)
            val items = mutableListOf<ResearchItem>()
            val abstractText = root.optString("AbstractText")
            val abstractUrl = root.optString("AbstractURL")
            if (abstractText.isNotBlank() && abstractUrl.isNotBlank()) {
                items.add(
                    ResearchItem(
                        sourceName = root.optString("AbstractSource").ifBlank { "Web" },
                        title = root.optString("Heading").ifBlank { clean },
                        url = abstractUrl,
                        description = abstractText.take(320),
                        artifactKind = ResearchArtifactKind.DESIGN_REFERENCE,
                        androidCompatibility = "Informational reference",
                        integrationNote = "Verify details against official documentation."
                    )
                )
            }
            val topics = root.optJSONArray("RelatedTopics") ?: JSONArray()
            for (i in 0 until minOf(topics.length(), 4)) {
                val t = topics.optJSONObject(i) ?: continue
                val txt = t.optString("Text")
                val link = t.optString("FirstURL")
                if (txt.isNotBlank() && link.isNotBlank()) {
                    items.add(
                        ResearchItem(
                            sourceName = "DuckDuckGo",
                            title = txt.take(60),
                            url = link,
                            description = txt.take(220),
                            artifactKind = ResearchArtifactKind.DESIGN_REFERENCE,
                            androidCompatibility = "Informational reference",
                            integrationNote = "External summary link."
                        )
                    )
                }
            }
            if (items.isEmpty()) {
                ResearchResult.Unavailable(
                    clean,
                    "Web Search",
                    "No instant-answer results returned for '$clean'. Try GitHub search, Hugging Face search, or a more specific term."
                )
            } else {
                ResearchResult.Success(clean, "Web Search", items)
            }
        }.getOrElse { err ->
            ResearchResult.Unavailable(clean, "Web Search", "Failed to parse web response: ${err.message}")
        }
    }

    /**
     * Pinterest blocks unauthenticated scraping and marks images under creator copyright.
     * Honestly provides direct curated search URLs without fabricating scraped images or editable sources.
     */
    fun buildPinterestInspirationLinks(query: String): ResearchResult {
        val clean = query.trim()
        if (clean.isEmpty()) {
            return ResearchResult.Unavailable(query, "Pinterest", "Design query is empty.")
        }
        val encoded = URLEncoder.encode(clean, "UTF-8")
        val searchUrl = "https://www.pinterest.com/search/pins/?q=$encoded"
        val items = listOf(
            ResearchItem(
                sourceName = "Pinterest (Direct Search Link)",
                title = "Pinterest ideas: $clean",
                url = searchUrl,
                description = "Visual layout, typography, and composition inspiration on Pinterest. Pinterest restricts automated unauthenticated scraping, so open this link directly to browse references.",
                license = "Creator copyright — reference only",
                artifactKind = ResearchArtifactKind.DESIGN_REFERENCE,
                androidCompatibility = "External visual reference (not an editable source file)",
                integrationNote = "If you save a reference image you have rights to use, attach it in Chat so LibreDraw can analyze its layout and palette."
            )
        )
        return ResearchResult.Success(clean, "Pinterest", items)
    }

    fun formatForAgent(result: ResearchResult): String = when (result) {
        is ResearchResult.Unavailable ->
            "[${result.source}] Unavailable for '${result.query}': ${result.reason}"
        is ResearchResult.Success -> buildString {
            appendLine("[${result.source}] Results for '${result.query}' (${result.items.size}):")
            result.items.forEachIndexed { idx, item ->
                val starStr = item.stars?.let { " | ★/DL=$it" }.orEmpty()
                val dateStr = if (item.updatedAt.isNotBlank()) " | updated=${item.updatedAt}" else ""
                appendLine("${idx + 1}. **${item.title}** (${item.sourceName}$starStr$dateStr)")
                appendLine("   URL: ${item.url}")
                appendLine("   Summary: ${item.description}")
                appendLine("   Type: ${item.artifactKind.label} | License: ${item.license}")
                appendLine("   Android: ${item.androidCompatibility}")
                appendLine("   Integration: ${item.integrationNote}")
            }
            if (result.rawExcerpt.isNotBlank()) {
                appendLine("README Excerpt:\n${result.rawExcerpt.take(2500)}")
            }
        }.trim()
    }

    private fun classifyGitHubProject(combinedLower: String, lang: String): Triple<ResearchArtifactKind, String, String> {
        val isOnnx = "onnx" in combinedLower
        val isAndroid = "android" in combinedLower || lang.equals("Kotlin", true) || lang.equals("Java", true)
        val isPython = lang.equals("Python", true) || "pytorch" in combinedLower || "tensorflow" in combinedLower
        return when {
            isOnnx && isAndroid -> Triple(
                ResearchArtifactKind.ONNX_MODEL_WEIGHTS,
                "High — ONNX + Android compatible (verify ABIs & tensor contract)",
                "Prefer official release assets; validate checksums & run smoke test in AI Engines."
            )
            isOnnx -> Triple(
                ResearchArtifactKind.ONNX_MODEL_WEIGHTS,
                "Moderate — ONNX weights usable via ONNX Runtime Android if shapes/ops fit mobile RAM",
                "Verify input/output tensor names and quantization before installing."
            )
            isAndroid -> Triple(
                ResearchArtifactKind.ANDROID_LIBRARY_APK,
                "Android library/source — requires Gradle dependency & APK rebuild",
                "Cannot hot-install executable Kotlin/native code into a running APK."
            )
            isPython -> Triple(
                ResearchArtifactKind.PYTHON_MODEL,
                "Not directly runnable on Android — requires ONNX/TFLite export first",
                "Use as research reference or find a pre-exported ONNX release."
            )
            else -> Triple(
                ResearchArtifactKind.KOTLIN_SOURCE,
                "Unverified — check license, architecture & mobile resource footprint",
                "Inspect README before deciding whether to port or adapt."
            )
        }
    }

    private fun safeGet(urlStr: String, headers: Map<String, String>): Result<String> = runCatching {
        val url = URL(urlStr)
        if (!url.protocol.equals("https", ignoreCase = true)) {
            throw SecurityException("Only HTTPS URLs are permitted.")
        }
        val host = url.host.lowercase()
        if (host !in ALLOWED_API_HOSTS) {
            throw SecurityException("Host '$host' is not in the research allowlist.")
        }
        val addrs = InetAddress.getAllByName(host)
        for (addr in addrs) {
            if (addr.isLoopbackAddress || addr.isSiteLocalAddress || addr.isLinkLocalAddress || addr.isAnyLocalAddress) {
                throw SecurityException("Blocked private/loopback address for host '$host'.")
            }
        }
        val reqBuilder = Request.Builder()
            .url(url)
            .header("User-Agent", "LibreDraw-Android/1.0")
        headers.forEach { (k, v) -> reqBuilder.header(k, v) }
        client.newCall(reqBuilder.build()).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("HTTP ${resp.code} ${resp.message}")
            }
            val bytes = resp.body?.bytes() ?: ByteArray(0)
            if (bytes.size > MAX_RESPONSE_BYTES) {
                String(bytes, 0, MAX_RESPONSE_BYTES, Charsets.UTF_8)
            } else {
                String(bytes, Charsets.UTF_8)
            }
        }
    }

    private fun isAllowedHttpsUrl(raw: String, allowAnyPublicHttps: Boolean): Boolean = runCatching {
        val u = URL(raw)
        u.protocol.equals("https", true) && (allowAnyPublicHttps || u.host.lowercase() in ALLOWED_API_HOSTS)
    }.getOrDefault(false)

    companion object {
        private val ALLOWED_API_HOSTS = setOf(
            "api.github.com",
            "raw.githubusercontent.com",
            "huggingface.co",
            "api.duckduckgo.com"
        )
        private const val MAX_RESPONSE_BYTES = 128 * 1024
        private const val MAX_README_CHARS = 32 * 1024

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .followRedirects(false)
            .build()
    }
}
