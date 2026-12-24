package com.example

import android.app.Application
import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.ai.agent.AiChatMessage
import com.example.ai.agent.AiChatMode
import com.example.ai.agent.AiConversationMemory
import com.example.ai.agent.ChatRole
import com.example.ai.agent.ConversationSession
import com.example.ai.providers.AiProviderClient
import com.example.ai.providers.AiProviderConfig
import com.example.ai.providers.AiProviderConfigManager
import com.example.ai.providers.AiProviderErrorKind
import com.example.ai.providers.AiProviderException
import com.example.ai.providers.AiProviderId
import com.example.ai.providers.AiProviderRequest
import com.example.ai.providers.AiProviderResponse
import com.example.ai.providers.AiProviderRouter
import com.example.ai.providers.AiProviderSupportTier
import com.example.ai.providers.BgNinjaBackgroundRemovalService
import com.example.ai.providers.EncryptedKeyStore
import com.example.ai.providers.OpenAiCompatibleProviderClient
import com.example.ai.providers.ProviderConnectionState
import com.example.ai.skills.AiSkillRegistry
import com.example.ai.skills.SkillSource
import com.example.ai.workspace.CodingProjectAnalyzer
import com.example.ai.workspace.DocumentOutputFormat
import com.example.ai.workspace.DocumentTableData
import com.example.ai.workspace.SafeZipManager
import com.example.ai.workspace.StructuredDocumentSpec
import com.example.ai.workspace.UniversalDocumentBuilder
import com.example.ai.workspace.UniversalFileInspector
import com.example.ui.components.AiChatEditorPanel
import com.example.ui.components.AiProvidersSettingsDialog
import com.example.ui.components.FullScreenAiChatDialog
import com.example.ui.theme.LibreDrawTheme
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class, qualifiers = "w411dp-h915dp-xxhdpi")
class LibreDrawUniversalProvidersAndWorkspaceTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        PDFBoxResourceLoader.init(context)
        tempDir = File(context.cacheDir, "univ_test_${System.nanoTime()}").apply { mkdirs() }
    }

    @Test
    fun encryptedKeyStore_masksAndRemovesWithoutPlaintextFile() {
        val storeFile = File(tempDir, "creds.enc.json")
        val ks = EncryptedKeyStore(context, storeFile)
        val fakeKey = "gsk_test_value_1234567890"
        assertTrue(ks.saveKey(AiProviderId.GROQ, fakeKey))
        assertTrue(ks.hasKey(AiProviderId.GROQ))
        assertEquals("••••••7890", ks.getMaskedKey(AiProviderId.GROQ))
        assertFalse("No plaintext secret file written under Robolectric", storeFile.exists())

        ks.removeKey(AiProviderId.GROQ)
        assertFalse(ks.hasKey(AiProviderId.GROQ))
        assertNull(ks.getMaskedKey(AiProviderId.GROQ))
    }

    @Test
    fun providerCatalog_allProvidersAreActiveSecondaryWithFailover() {
        assertEquals(AiProviderSupportTier.ACTIVE_PRIMARY, AiProviderId.GEMINI.supportTier)
        assertEquals(AiProviderSupportTier.ACTIVE_SECONDARY, AiProviderId.GROQ.supportTier)
        assertEquals(AiProviderSupportTier.ACTIVE_BG_REMOVAL, AiProviderId.BGNINJA.supportTier)
        assertEquals(AiProviderSupportTier.ACTIVE_SECONDARY, AiProviderId.XAI_GROK.supportTier)
        assertEquals("https://api.groq.com/openai/v1", AiProviderId.GROQ.defaultEndpoint)
        assertEquals("https://api.x.ai/v1", AiProviderId.XAI_GROK.defaultEndpoint)
        assertTrue(AiProviderId.XAI_GROK.isActiveChatProvider)
        assertEquals(AiProviderSupportTier.ACTIVE_SECONDARY, AiProviderId.OPENROUTER.supportTier)
        assertEquals(AiProviderSupportTier.ACTIVE_SECONDARY, AiProviderId.OPENAI.supportTier)
        assertEquals(AiProviderSupportTier.ACTIVE_SECONDARY, AiProviderId.ANTHROPIC.supportTier)
        assertEquals(AiProviderSupportTier.ACTIVE_SECONDARY, AiProviderId.HUGGINGFACE.supportTier)
        assertTrue(AiProviderId.OPENROUTER.isActiveChatProvider)
        assertTrue(AiProviderId.OPENAI.isActiveChatProvider)
        assertTrue(AiProviderId.ANTHROPIC.isActiveChatProvider)
        assertTrue(AiProviderId.HUGGINGFACE.isActiveChatProvider)
    }

    @Test
    fun providerRouter_failoverCooldownRecoveryAndNoFallbackOnInvalidRequest() = runBlocking {
        var nowMs = 1_000_000L
        val ks = EncryptedKeyStore(context, File(tempDir, "router_keys.enc"))
        ks.saveKey(AiProviderId.GROQ, "gsk_dummy_test_key_9999")
        val cfgMgr = AiProviderConfigManager(File(tempDir, "providers.json"), ks)
        cfgMgr.updateConfig(cfgMgr.getConfig(AiProviderId.GROQ).copy(enabled = true, selectedModel = "llama-3.3-70b-versatile"))

        var geminiBehavior: () -> AiProviderResponse = {
            throw AiProviderException(AiProviderId.GEMINI, AiProviderErrorKind.RATE_LIMIT_429, "Quota exceeded", retryAfterSeconds = 30)
        }
        val fakeGemini = object : AiProviderClient {
            override val providerId = AiProviderId.GEMINI
            override val supportsVision = true
            override val supportsStreaming = true
            override suspend fun send(request: AiProviderRequest, config: AiProviderConfig) = geminiBehavior()
            override suspend fun testConnection(config: AiProviderConfig) = Result.success("ok")
        }
        val fakeGroq = object : AiProviderClient {
            override val providerId = AiProviderId.GROQ
            override val supportsVision = false
            override val supportsStreaming = true
            override suspend fun send(request: AiProviderRequest, config: AiProviderConfig) =
                AiProviderResponse(AiProviderId.GROQ, "llama-3.3-70b-versatile", "{\"assistantMessage\":\"Hi from Groq\"}")
            override suspend fun testConnection(config: AiProviderConfig) = Result.success("ok")
        }

        val router = AiProviderRouter(cfgMgr, listOf(fakeGemini, fakeGroq), clockMs = { nowMs })

        // 1. Gemini 429 fails over cleanly to Groq
        val r1 = router.routeRequest(AiProviderRequest(prompt = "hello")).getOrThrow()
        assertEquals(AiProviderId.GROQ, r1.providerId)
        assertTrue(r1.usedFallback)
        assertEquals(
            ProviderConnectionState.DEGRADED_COOLDOWN,
            router.getHealthSnapshot().first { it.id == AiProviderId.GEMINI }.state
        )

        // 2. After cooldown expires, Gemini recovers and is used again
        nowMs += 35_000L
        geminiBehavior = {
            AiProviderResponse(AiProviderId.GEMINI, "gemini-4-hydrogen", "{\"assistantMessage\":\"Recovered\"}")
        }
        val r2 = router.routeRequest(AiProviderRequest(prompt = "hello again")).getOrThrow()
        assertEquals(AiProviderId.GEMINI, r2.providerId)
        assertFalse(r2.usedFallback)

        // 3. INVALID_REQUEST does NOT trigger fallback
        geminiBehavior = {
            throw AiProviderException(AiProviderId.GEMINI, AiProviderErrorKind.INVALID_REQUEST, "Bad schema")
        }
        val r3 = router.routeRequest(AiProviderRequest(prompt = "bad"))
        assertTrue(r3.isFailure)
        assertEquals(AiProviderErrorKind.INVALID_REQUEST, (r3.exceptionOrNull() as AiProviderException).kind)
    }

    @Test
    fun openAiCompatibleClient_extractsSseDeltaSafely() {
        val ks = EncryptedKeyStore(context, File(tempDir, "sse.enc"))
        val client = OpenAiCompatibleProviderClient(AiProviderId.GROQ, ks)
        val delta = client.extractSseDelta("""{"choices":[{"delta":{"content":"Hello "}}]}""")
        assertEquals("Hello ", delta)
        assertEquals("", client.extractSseDelta("{malformed"))
    }

    @Test
    fun bgNinjaService_validatesPayloadsAndAttribution() {
        val svc = BgNinjaBackgroundRemovalService()
        assertNotNull(svc.validateImagePayload(ByteArray(0), "image/png"))
        assertNotNull(svc.validateImagePayload(byteArrayOf(1, 2, 3), "application/pdf"))
        assertNull(svc.validateImagePayload(byteArrayOf(1, 2, 3), "image/png"))
        assertTrue(BgNinjaBackgroundRemovalService.ATTRIBUTION_TEXT.contains("BGNinja"))
        assertEquals("https://bgninja.com", BgNinjaBackgroundRemovalService.ATTRIBUTION_URL)
    }

    @Test
    fun safeZipManager_blocksZipSlipFlagsScriptsAndPreservesOriginals() {
        val maliciousZip = File(tempDir, "mixed.zip")
        ZipOutputStream(FileOutputStream(maliciousZip)).use { zos ->
            zos.putNextEntry(ZipEntry("../evil.txt"))
            zos.write("escape".toByteArray())
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("safe/hello.txt"))
            zos.write("hello world".toByteArray())
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("scripts/run.sh"))
            zos.write("echo hi".toByteArray())
            zos.closeEntry()
        }

        val extractDir = File(tempDir, "extracted")
        val report = maliciousZip.inputStream().use {
            SafeZipManager.extractSafely(it, extractDir).getOrThrow()
        }
        assertEquals(2, report.extractedCount)
        assertTrue(report.skippedUnsafeEntries.contains("../evil.txt"))
        assertTrue(report.flaggedExecutableEntries.contains("scripts/run.sh"))
        assertFalse("Escaped file must never exist", File(tempDir, "evil.txt").exists())
        assertTrue(File(extractDir, "safe/hello.txt").exists())

        // Repackage into a new verified archive leaving original intact
        val outZip = File(tempDir, "repackaged.zip")
        SafeZipManager.createZipFromDirectory(extractDir, outZip).getOrThrow()
        assertTrue(outZip.exists())
        assertTrue(maliciousZip.exists())
        assertEquals(2, SafeZipManager.listContents(outZip).getOrThrow().size)
    }

    @Test
    fun codingProjectAnalyzer_detectsAndroidProjectAppliesDiffAndRepackages() {
        val projDir = File(tempDir, "sample_android")
        File(projDir, "app/src/main/java/com/demo").mkdirs()
        File(projDir, "app/src/main/AndroidManifest.xml").writeText(
            """<manifest><application android:usesCleartextTraffic="true"/></manifest>"""
        )
        File(projDir, "app/build.gradle.kts").writeText(
            """dependencies { implementation("androidx.core:core-ktx:1.15.0") }"""
        )
        val mainActivity = File(projDir, "app/src/main/java/com/demo/MainActivity.kt")
        mainActivity.writeText(
            """
            package com.demo
            import android.os.Bundle
            class MainActivity {
                val apiKey = "supersecretliteral123456"
                fun greet() = "Hello"
                fun duplicate() = "Hello"
            }
            """.trimIndent()
        )

        val report = CodingProjectAnalyzer.analyzeWorkspace(projDir)
        assertEquals("Android (Gradle / Kotlin-Java)", report.projectType)
        assertTrue(report.manifestFiles.any { it.endsWith("AndroidManifest.xml") })
        assertTrue(report.gradleFiles.any { it.endsWith("build.gradle.kts") })
        assertTrue(report.entryPoints.any { it.endsWith("MainActivity.kt") })
        assertTrue(report.detectedDependencies.any { it.contains("core-ktx") })
        assertTrue(report.potentialIssues.any { it.contains("Cleartext") })
        assertTrue(report.potentialIssues.any { it.contains("hardcoded secret") })

        // Reject ambiguous multi-match edit
        val ambiguous = CodingProjectAnalyzer.applyTargetedEdit(projDir, "app/src/main/java/com/demo/MainActivity.kt", "\"Hello\"", "\"Hi\"")
        assertFalse(ambiguous.applied)

        // Apply unambiguous edit & verify diff
        val edit = CodingProjectAnalyzer.applyTargetedEdit(
            projDir,
            "app/src/main/java/com/demo/MainActivity.kt",
            "fun greet() = \"Hello\"",
            "fun greet() = \"Welcome\""
        )
        assertTrue(edit.applied)
        assertTrue(edit.diffPreview.contains("+ fun greet() = \"Welcome\""))

        val outZip = File(tempDir, "patched_android.zip")
        CodingProjectAnalyzer.packageModifiedProject(projDir, outZip).getOrThrow()
        assertTrue(outZip.exists() && outZip.length() > 0L)
    }

    @Test
    fun universalDocumentBuilder_generatesEditableAllFormatsIncludingXlsxSumFormula() {
        val outDir = File(tempDir, "docs")
        val specBase = StructuredDocumentSpec(
            title = "Q4 Budget Report",
            subtitle = "Editable multi-format verification",
            sections = listOf("Overview" to "All numbers are real typed spreadsheet values."),
            table = DocumentTableData(
                headers = listOf("Item", "Amount"),
                rows = listOf(listOf("Design", "250"), listOf("Hosting", "150")),
                includeNumericTotalRow = true
            )
        )

        for (fmt in DocumentOutputFormat.entries) {
            val res = UniversalDocumentBuilder.generate(outDir, specBase.copy(format = fmt)).getOrThrow()
            assertTrue("Generated file should exist for $fmt", res.file.exists() && res.file.length() > 0L)
            assertEquals(fmt, res.format)
            when (fmt) {
                DocumentOutputFormat.PDF -> {
                    PDDocument.load(res.file).use { doc -> assertEquals(1, doc.numberOfPages) }
                }
                DocumentOutputFormat.DOCX -> {
                    ZipFile(res.file).use { zf ->
                        assertNotNull(zf.getEntry("word/document.xml"))
                        val xml = zf.getInputStream(zf.getEntry("word/document.xml")).bufferedReader().readText()
                        assertTrue(xml.contains("Q4 Budget Report"))
                    }
                }
                DocumentOutputFormat.XLSX -> {
                    ZipFile(res.file).use { zf ->
                        assertNotNull(zf.getEntry("xl/worksheets/sheet1.xml"))
                        val xml = zf.getInputStream(zf.getEntry("xl/worksheets/sheet1.xml")).bufferedReader().readText()
                        assertTrue("XLSX must contain real SUM formula", xml.contains("<f>SUM(B5:B6)</f>"))
                    }
                }
                DocumentOutputFormat.PPTX -> {
                    ZipFile(res.file).use { zf ->
                        assertNotNull(zf.getEntry("ppt/presentation.xml"))
                        assertNotNull(zf.getEntry("ppt/slides/slide1.xml"))
                    }
                }
                else -> {
                    val content = res.file.readText(Charsets.UTF_8)
                    assertTrue(content.contains("Q4 Budget Report") || content.contains("Design"))
                }
            }
        }

        val inspected = UniversalFileInspector.inspect(File(outDir, "Q4_Budget_Report.xlsx"))
        assertTrue(inspected.category.contains("XLSX"))
    }

    @Test
    fun skillRegistry_skipsDefaultPdfSkillInGeneralChatMode() {
        val reg = AiSkillRegistry(context = null, localSkillsDirOverride = File(tempDir, "skills"))
        reg.registerFromManifestText(
            """
            {
              "id": "pdf-understanding",
              "name": "PDF Understanding",
              "version": "1.0.0",
              "description": "Reads PDFs",
              "category": "Document",
              "entryFile": "SKILL.md",
              "activationKeywords": ["pdf", "document"]
            }
            """.trimIndent(),
            SkillSource.BUILTIN_ASSET,
            "skills/pdf-understanding"
        )
        assertTrue(reg.selectSkillsForIntent("Explain photosynthesis", skipDefaultFallback = true).isEmpty())
        assertEquals(1, reg.selectSkillsForIntent("Explain photosynthesis", skipDefaultFallback = false).size)
    }

    @Test
    fun conversationMemory_persistsActiveModeAndProviderUsed() {
        val mem = AiConversationMemory(File(tempDir, "mem"))
        val session = ConversationSession(
            id = "sess-1",
            title = "Coding Session",
            activeMode = AiChatMode.CODING_AGENT.name,
            lastProviderUsed = "Groq",
            messages = listOf(
                AiChatMessage(
                    role = ChatRole.ASSISTANT,
                    text = "Created report",
                    providerUsed = "Groq",
                    usedFallback = true,
                    generatedFiles = listOf("/tmp/Q4.xlsx")
                )
            )
        )
        mem.upsertSession(session)
        val loaded = mem.getSession("sess-1")
        assertNotNull(loaded)
        assertEquals(AiChatMode.CODING_AGENT.name, loaded!!.activeMode)
        assertEquals("Groq", loaded.lastProviderUsed)
        assertTrue(loaded.messages.first().usedFallback)
        assertEquals(listOf("/tmp/Q4.xlsx"), loaded.messages.first().generatedFiles)
    }

    @Test
    fun aiProvidersSettingsDialog_showsActiveAndConfigOnlyProvidersWithAttribution() {
        val ks = EncryptedKeyStore(context, File(tempDir, "ui_keys.enc"))
        val cfgMgr = AiProviderConfigManager(File(tempDir, "ui_providers.json"), ks)
        val router = AiProviderRouter(cfgMgr, emptyList())
        composeRule.setContent {
            LibreDrawTheme {
                AiProvidersSettingsDialog(
                    configs = cfgMgr.getAllConfigs(),
                    healths = router.getHealthSnapshot(),
                    preferredProvider = null,
                    maskedKeys = emptyMap(),
                    statusMessage = null,
                    isBusy = false,
                    onSetPreferredProvider = {},
                    onToggleEnabled = { _, _ -> },
                    onSaveApiKey = { _, _ -> },
                    onRemoveApiKey = {},
                    onSelectModel = { _, _ -> },
                    onRefreshModels = {},
                    onTestProvider = {},
                    onResetCooldown = {},
                    onSetBgNinjaConsent = {},
                    onDismiss = {}
                )
            }
        }
        composeRule.onNodeWithTag("dialog_ai_providers_settings").assertIsDisplayed()
        composeRule.onNodeWithText("Gemini (Primary)").assertIsDisplayed()
        composeRule.onNodeWithTag("list_ai_providers").performScrollToNode(hasTestTag("card_provider_groq"))
        composeRule.onNodeWithText("Groq").assertIsDisplayed()
        composeRule.onNodeWithTag("list_ai_providers").performScrollToNode(hasTestTag("card_provider_bgninja"))
        composeRule.onNodeWithText("BGNinja").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_bgninja_attribution_link").assertIsDisplayed()
        composeRule.onNodeWithTag("list_ai_providers").performScrollToNode(hasTestTag("card_provider_xai_grok"))
        composeRule.onNodeWithText("xAI Grok").assertIsDisplayed()
    }

    @Test
    fun fullScreenChatAndPanelModeSwitch_preserveHistory() {
        var selectedMode = AiChatMode.GENERAL_CHAT
        val history = listOf(
            AiChatMessage(role = ChatRole.USER, text = "Hello LibreDraw"),
            AiChatMessage(role = ChatRole.ASSISTANT, text = "Hi there!", providerUsed = "Gemini (Primary)")
        )
        composeRule.setContent {
            LibreDrawTheme {
                FullScreenAiChatDialog(
                    messages = history,
                    activeMode = selectedMode,
                    activeProviderLabel = "Gemini (Primary)",
                    contextSummaryLabel = "General AI Workspace",
                    isBusy = false,
                    progressText = "",
                    pendingConfirmation = null,
                    attachedImageUri = null,
                    activeWorkspaceLabel = null,
                    onSelectMode = { selectedMode = it },
                    onSendMessage = {},
                    onCancelOperation = {},
                    onConfirmPendingAction = {},
                    onDismissPendingAction = {},
                    onRetryLastMessage = {},
                    onRegenerateLastMessage = {},
                    onPickImageAttachment = {},
                    onPickUniversalFile = {},
                    onClearAttachment = {},
                    onOpenGeneratedFile = {},
                    onNewChat = {},
                    onOpenHistory = {},
                    onOpenProvidersSettings = {},
                    onCollapse = {}
                )
            }
        }
        composeRule.onNodeWithTag("dialog_fullscreen_ai_chat").assertIsDisplayed()
        composeRule.onNodeWithTag("fullscreen_mode_coding_agent").performClick()
        assertEquals(AiChatMode.CODING_AGENT, selectedMode)
        composeRule.onNodeWithText("Hello LibreDraw").assertIsDisplayed()
        composeRule.onNodeWithText("Hi there!").assertIsDisplayed()
    }

    @Test
    fun compactChatPanel_showsProviderPillAndExpandButton() {
        var expanded = false
        composeRule.setContent {
            LibreDrawTheme {
                AiChatEditorPanel(
                    messages = emptyList(),
                    isBusy = false,
                    progressText = "",
                    contextSummaryLabel = "Ready",
                    activeSkillCount = 14,
                    pendingConfirmation = null,
                    pendingPreviewTitle = null,
                    attachedImageUri = null,
                    canUndo = false,
                    canRedo = false,
                    onSendMessage = {},
                    onCancelOperation = {},
                    onClearConversation = {},
                    onConfirmPendingAction = {},
                    onDismissPendingAction = {},
                    onRetryLastMessage = {},
                    onAcceptPreview = {},
                    onRejectPreview = {},
                    onPickAttachment = {},
                    onClearAttachment = {},
                    onUndo = {},
                    onRedo = {},
                    onOpenSkillsManager = {},
                    onClose = {},
                    activeMode = AiChatMode.GENERAL_CHAT,
                    onSelectMode = {},
                    activeProviderLabel = "Groq",
                    onOpenProvidersSettings = {},
                    onExpandFullScreen = { expanded = true }
                )
            }
        }
        composeRule.onNodeWithTag("pill_active_provider").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_expand_ai_chat").performClick()
        assertTrue(expanded)
    }
}
