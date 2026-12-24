package com.example

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.ai.OnnxModelManager
import com.example.ai.agent.AdminAuditEntry
import com.example.ai.agent.AdminPermissionLevel
import com.example.ai.agent.AiChatMessage
import com.example.ai.agent.AiConversationMemory
import com.example.ai.agent.AiUserPreferences
import com.example.ai.agent.AppCapabilityAndAdminManager
import com.example.ai.agent.ChatFileRouter
import com.example.ai.agent.ChatRole
import com.example.ai.agent.ConversationSession
import com.example.ai.agent.DetectedFileKind
import com.example.ai.agent.DocumentMemorySnapshot
import com.example.ai.agent.FileRouteDecision
import com.example.ai.agent.LibreDrawAiAgent
import com.example.ai.agent.OnlineResearchEngine
import com.example.ai.agent.ResearchResult
import com.example.ai.agent.ResponseDetailPreference
import com.example.ai.skills.AiSkillRegistry
import com.example.ai.tools.LibreDrawToolRegistry
import com.example.ai.tools.OperationRecord
import com.example.model.PdfImageElement
import com.example.model.PdfTextElement
import com.example.pdf.PdfParser
import com.example.pdf.ViewportFitMode
import com.example.ui.components.AiChatEditorPanel
import com.example.ui.components.PageNavigationBar
import com.example.ui.theme.LibreDrawTheme
import com.example.ai.tools.LibreDrawToolHost
import com.example.ai.tools.ToolExecutionResult
import com.example.model.LayerCategory
import com.example.model.MagicToolMode
import com.example.model.PdfDocumentModel
import com.example.model.PdfPageModel
import com.example.model.ShapeType
import com.example.model.TextAlignment
import com.example.viewmodel.AlignMode
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import com.tom_roush.pdfbox.pdmodel.graphics.state.RenderingMode
import com.tom_roush.pdfbox.util.Matrix
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LibreDrawUniversalAgentAndPdfTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun context(): Context = ApplicationProvider.getApplicationContext()

    @Test
    fun pdfParser_preservesTextColorsAlphaRenderingModesMixedLineAndRotation() {
        val ctx = context()
        PDFBoxResourceLoader.init(ctx)

        val bytes = ByteArrayOutputStream().use { out ->
            PDDocument().use { doc ->
                val page = PDPage(PDRectangle.LETTER)
                doc.addPage(page)

                val bmp = Bitmap.createBitmap(40, 20, Bitmap.Config.ARGB_8888).apply {
                    eraseColor(android.graphics.Color.GREEN)
                }
                val pdImg = LosslessFactory.createFromImage(doc, bmp)

                PDPageContentStream(doc, page).use { cs ->
                    // Dark banner background
                    cs.setNonStrokingColor(0.1f, 0.1f, 0.2f)
                    cs.addRect(40f, 680f, 400f, 50f)
                    cs.fill()

                    // White text on dark banner
                    cs.beginText()
                    cs.setFont(PDType1Font.HELVETICA_BOLD, 16f)
                    cs.setNonStrokingColor(1f, 1f, 1f)
                    cs.newLineAtOffset(50f, 700f)
                    cs.showText("WHITE HEADER")
                    cs.endText()

                    // Mixed-color single line: RED + BLUE
                    cs.beginText()
                    cs.setFont(PDType1Font.HELVETICA, 14f)
                    cs.setNonStrokingColor(1f, 0f, 0f)
                    cs.newLineAtOffset(50f, 640f)
                    cs.showText("RED ")
                    cs.setNonStrokingColor(0f, 0f, 1f)
                    cs.showText("BLUE")
                    cs.endText()

                    // Semi-transparent text (50% alpha)
                    val gs = PDExtendedGraphicsState().apply { nonStrokingAlphaConstant = 0.5f }
                    cs.saveGraphicsState()
                    cs.setGraphicsStateParameters(gs)
                    cs.beginText()
                    cs.setFont(PDType1Font.HELVETICA, 14f)
                    cs.setNonStrokingColor(0f, 0.5f, 0f)
                    cs.newLineAtOffset(50f, 600f)
                    cs.showText("SEMI")
                    cs.endText()
                    cs.restoreGraphicsState()

                    // Invisible OCR text layer (Rendering mode 3 = NEITHER)
                    cs.beginText()
                    cs.setFont(PDType1Font.HELVETICA, 12f)
                    cs.setRenderingMode(RenderingMode.NEITHER)
                    cs.newLineAtOffset(50f, 560f)
                    cs.showText("HIDDEN_OCR")
                    cs.endText()

                    // Reset rendering mode & draw rotated image (90 degrees)
                    cs.setRenderingMode(RenderingMode.FILL)
                    cs.saveGraphicsState()
                    val rot = Matrix.getRotateInstance(Math.toRadians(90.0), 300f, 400f)
                    rot.scale(80f, 40f)
                    cs.transform(rot)
                    cs.drawImage(pdImg, 0f, 0f)
                    cs.restoreGraphicsState()
                }
                doc.save(out)
            }
            out.toByteArray()
        }

        val parsed = PdfParser.parse(ctx, ByteArrayInputStream(bytes), title = "ColorsAndRotation.pdf")
        assertEquals(1, parsed.pageCount)
        val page = parsed.pages.first()

        // Original-first invariants
        assertTrue(page.hasUntouchedNativeContent)

        val texts = page.elements.filterIsInstance<PdfTextElement>()
        val whiteRun = texts.firstOrNull { it.text.contains("WHITE HEADER") }
        assertNotNull("Expected WHITE HEADER text element", whiteRun)
        assertEquals(0xFFFFFFFFL, whiteRun!!.colorArgb)

        val redRun = texts.firstOrNull { it.text.trim() == "RED" || it.text.startsWith("RED") }
        val blueRun = texts.firstOrNull { it.text.trim() == "BLUE" || it.text.endsWith("BLUE") }
        assertNotNull("Expected split RED run", redRun)
        assertNotNull("Expected split BLUE run", blueRun)
        assertEquals(0xFFFF0000L, redRun!!.colorArgb)
        assertEquals(0xFF0000FFL, blueRun!!.colorArgb)

        val semiRun = texts.firstOrNull { it.text.contains("SEMI") }
        assertNotNull("Expected SEMI translucent text", semiRun)
        assertTrue("Expected ~0.5 opacity, got ${semiRun!!.opacity}", abs(semiRun.opacity - 0.5f) < 0.08f)

        val hiddenRun = texts.firstOrNull { it.text.contains("HIDDEN_OCR") }
        assertNotNull("Expected HIDDEN_OCR run", hiddenRun)
        assertTrue("Expected isInvisibleOcrLayer=true", hiddenRun!!.isInvisibleOcrLayer)

        val images = page.elements.filterIsInstance<PdfImageElement>()
        assertTrue("Expected parsed rotated image", images.isNotEmpty())
        val img = images.first()
        assertTrue("Image width/height must be positive", img.bounds.width > 10f && img.bounds.height > 10f)
        assertTrue("Expected rotated image angle ~90deg, got ${img.rotation}", abs(abs(img.rotation) - 90f) < 5f)
    }

    @Test
    fun conversationMemory_persistsAcrossRestartAndPreventsCrossDocumentLeakage() {
        val dir = File(context().cacheDir, "test_ai_mem_${System.nanoTime()}").apply { mkdirs() }
        try {
            val mem1 = AiConversationMemory(dir)
            mem1.savePreferences(
                AiUserPreferences(
                    preferredLanguage = "Kiswahili",
                    responseDetail = ResponseDetailPreference.DETAILED,
                    preferredExportFormat = "PNG",
                    designNotes = "Prefer clean sans-serif titles"
                )
            )
            mem1.saveDocumentMemory(
                DocumentMemorySnapshot(
                    documentKey = "docA|p2",
                    title = "InvoiceA.pdf",
                    pageCount = 2,
                    extractedTextSummary = "SECRET_INVOICE_A_TOTAL_999"
                )
            )
            mem1.saveDocumentMemory(
                DocumentMemorySnapshot(
                    documentKey = "docB|p1",
                    title = "PosterB.png",
                    sourceType = "PNG",
                    pageCount = 1,
                    extractedTextSummary = "POSTER_B_EVENT"
                )
            )
            mem1.upsertSession(
                ConversationSession(
                    id = "sA",
                    title = "Invoice chat",
                    linkedDocumentKey = "docA|p2",
                    linkedDocumentTitle = "InvoiceA.pdf",
                    messages = listOf(
                        AiChatMessage(role = ChatRole.USER, text = "Check total", hasAttachment = true, attachmentLabel = "receipt.png")
                    )
                )
            )
            mem1.upsertSession(
                ConversationSession(
                    id = "sB",
                    title = "Poster chat",
                    linkedDocumentKey = "docB|p1",
                    linkedDocumentTitle = "PosterB.png",
                    messages = listOf(
                        AiChatMessage(role = ChatRole.USER, text = "Describe poster")
                    )
                )
            )
            mem1.saveOperationsForSession(
                "sA",
                listOf(OperationRecord(toolId = "replace_text", pageIndex = 0, summary = "Updated invoice A total", success = true))
            )

            // Simulate full restart
            val mem2 = AiConversationMemory(dir)
            assertEquals("Kiswahili", mem2.getPreferences().preferredLanguage)
            assertEquals(ResponseDetailPreference.DETAILED, mem2.getPreferences().responseDetail)
            assertEquals(2, mem2.listSessions().size)
            assertEquals("receipt.png", mem2.getSession("sA")?.messages?.first()?.attachmentLabel)

            // Verify zero cross-document leakage
            val promptB = mem2.buildPromptMemorySummary("sB", "docB|p1")
            assertTrue(promptB.contains("PosterB.png"))
            assertFalse("Doc A text leaked into Doc B memory!", promptB.contains("SECRET_INVOICE_A_TOTAL_999"))
            assertTrue(mem2.getOperationsForSession("sB").isEmpty())
            assertEquals(1, mem2.getOperationsForSession("sA").size)

            // Delete single session removes only that session + ops
            mem2.deleteSession("sA")
            assertNull(mem2.getSession("sA"))
            assertTrue(mem2.getOperationsForSession("sA").isEmpty())
            assertNotNull(mem2.getSession("sB"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun chatFileRouter_routesByMagicBytesAndHonestyForUnsupportedFormats() {
        val dummyUri = Uri.parse("content://example/file")
        val pdfRes = ChatFileRouter.routeFromMetadata(dummyUri, "unknown.bin", "application/octet-stream", "%PDF-1.7\n".toByteArray())
        assertTrue(pdfRes is FileRouteDecision.OpenInPdfEditor)

        val pngHeader = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val pngRes = ChatFileRouter.routeFromMetadata(dummyUri, "photo.dat", "application/octet-stream", pngHeader)
        assertTrue(pngRes is FileRouteDecision.OpenInImageEditor)

        val jpegHeader = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
        val jpgRes = ChatFileRouter.routeFromMetadata(dummyUri, "pic.jpg", "image/jpeg", jpegHeader)
        assertTrue(jpgRes is FileRouteDecision.OpenInImageEditor)

        val svgRes = ChatFileRouter.routeFromMetadata(dummyUri, "logo.svg", "image/svg+xml", "<svg xmlns='http://www.w3.org/2000/svg'>".toByteArray())
        assertTrue(svgRes is FileRouteDecision.UnsupportedWorkspace)
        assertEquals(DetectedFileKind.SVG, (svgRes as FileRouteDecision.UnsupportedWorkspace).kind)

        val docxRes = ChatFileRouter.routeFromMetadata(dummyUri, "report.docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", ByteArray(0))
        assertTrue(docxRes is FileRouteDecision.UnsupportedWorkspace)
        assertEquals(DetectedFileKind.DOCX, (docxRes as FileRouteDecision.UnsupportedWorkspace).kind)

        val xlsxRes = ChatFileRouter.routeFromMetadata(dummyUri, "sheet.xlsx", "", ByteArray(0))
        assertTrue(xlsxRes is FileRouteDecision.UnsupportedWorkspace)
        assertEquals(DetectedFileKind.XLSX, (xlsxRes as FileRouteDecision.UnsupportedWorkspace).kind)

        val pptxRes = ChatFileRouter.routeFromMetadata(dummyUri, "deck.pptx", "", ByteArray(0))
        assertTrue(pptxRes is FileRouteDecision.UnsupportedWorkspace)
        assertEquals(DetectedFileKind.PPTX, (pptxRes as FileRouteDecision.UnsupportedWorkspace).kind)
    }

    @Test
    fun capabilityAndAdminManager_inventoryAuditSafeCacheAndFailureFormat() {
        val ctx = context()
        val testDir = File(ctx.cacheDir, "test_admin_${System.nanoTime()}").apply { mkdirs() }
        val auditFile = File(testDir, "audit.json")
        try {
            val registry = LibreDrawToolRegistry(StubToolHost())
            val skillRegistry = AiSkillRegistry(ctx, registry)
            val manager = AppCapabilityAndAdminManager(auditFile)

            val inventory = manager.buildLiveCapabilityInventory(registry, skillRegistry, OnnxModelManager)
            assertTrue(inventory.contains("Native PDF Editor"))
            assertTrue(inventory.contains("SVG"))
            assertTrue(inventory.contains("DOCX"))
            assertTrue(inventory.contains("PaddleOCR"))

            manager.recordAuditEntry(
                AdminAuditEntry(
                    operation = "refresh_services",
                    reason = "Test refresh",
                    permissionLevel = AdminPermissionLevel.LEVEL_2_SAFE_OPERATION,
                    resourcesAffected = "skills",
                    approvalStatus = "AUTO_ALLOWED",
                    executionResult = "OK",
                    rollbackAvailable = true
                )
            )
            val reloaded = AppCapabilityAndAdminManager(auditFile)
            assertEquals(1, reloaded.getAuditLog().size)

            // Safe cache cleanup deletes only temp entries
            val tempFile = File(testDir, "tmp_scratch.dat").apply { writeText("temp") }
            val userDoc = File(testDir, "original_user_file.pdf").apply { writeText("keep me") }
            val freed = reloaded.clearSafeTempCache(testDir)
            assertTrue(freed > 0L)
            assertFalse(tempFile.exists())
            assertTrue(userDoc.exists())

            val failure = reloaded.buildFailureExplanation(
                userRequest = "Open SVG",
                understoodIntent = "Edit vector SVG",
                attemptedAction = "Check workspaces",
                succeededParts = listOf("Identified SVG"),
                failedPart = "No SVG viewer",
                rootCause = "Not implemented",
                missingDependency = "SVG renderer",
                requiredSteps = listOf("Convert to PDF/PNG"),
                alternativeWorkflow = "Open PDF export",
                nextStepForUser = "Upload PNG version"
            )
            for (n in 1..10) {
                assertTrue("Missing section $n.", failure.contains("**$n."))
            }
        } finally {
            testDir.deleteRecursively()
        }
    }

    @Test
    fun onlineResearchEngine_handlesPinterestAndEmptyQueriesHonestly() = runTest {
        val engine = OnlineResearchEngine()
        val emptyGh = engine.searchGitHubRepositories("   ")
        assertTrue(emptyGh is ResearchResult.Unavailable)
        val formattedErr = engine.formatForAgent(emptyGh)
        assertTrue(formattedErr.contains("Unavailable"))

        val pin = engine.buildPinterestInspirationLinks("minimal coffee poster")
        assertTrue(pin is ResearchResult.Success)
        val formattedPin = engine.formatForAgent(pin)
        assertTrue(formattedPin.contains("https://www.pinterest.com/search/pins/?q=minimal+coffee+poster"))
        assertTrue(formattedPin.contains("restricts automated unauthenticated scraping"))
    }

    @Test
    fun toolRegistryAndAgentPrompt_coverUniversalControlAndMultimodalGuardrails() {
        val ctx = context()
        val registry = LibreDrawToolRegistry(StubToolHost())
        val expectedTools = listOf(
            "inspect_app_capabilities",
            "diagnose_ai_models",
            "inspect_pdf_rendering",
            "get_admin_audit_log",
            "refresh_services",
            "clear_temp_cache",
            "validate_model_slot",
            "open_recent_document",
            "open_ai_models_manager",
            "open_skills_manager",
            "open_page_tools",
            "open_export_dialog",
            "update_user_preferences",
            "search_github",
            "inspect_github_repo",
            "search_huggingface",
            "search_web",
            "search_pinterest"
        )
        expectedTools.forEach { assertTrue("Missing tool $it", registry.hasTool(it)) }
        assertTrue(registry.getTool("validate_model_slot")!!.requiresConfirmation)

        val skillRegistry = AiSkillRegistry(ctx, registry)
        val agent = LibreDrawAiAgent(skillRegistry, registry)
        val prompt = agent.buildAgentPrompt(
            userMessage = "Habari, eleza picha hii",
            documentContextSummary = "No document open.",
            loadedSkills = emptyList(),
            recentHistory = emptyList(),
            recentOperations = emptyList(),
            memorySummary = "USER PREFERENCES: language=Kiswahili",
            capabilityInventory = "LIVE INVENTORY: PDF & Image supported",
            researchContext = "GitHub result: example/repo"
        )
        assertTrue(prompt.contains("Kiswahili"))
        assertTrue(prompt.contains("MEMORY CONTEXT"))
        assertTrue(prompt.contains("LIVE APP CAPABILITY INVENTORY"))
        assertTrue(prompt.contains("ONLINE RESEARCH RESULTS"))
        assertTrue(prompt.contains("Never claim identity"))
    }

    @Test
    fun chatUi_rendersIntegratedExtractBannerMarkdownAndActions_andBottomBarRemovesStandaloneBanner() {
        var extractClicked = false
        var historyClicked = false
        var newChatClicked = false
        composeRule.setContent {
            LibreDrawTheme {
                AiChatEditorPanel(
                    messages = listOf(
                        AiChatMessage(
                            id = "a1",
                            role = ChatRole.ASSISTANT,
                            text = "# Summary\n- **Bold** item with `code`"
                        )
                    ),
                    isBusy = false,
                    progressText = "",
                    contextSummaryLabel = "Scanned PDF • p1",
                    activeSkillCount = 4,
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
                    isScannedPage = true,
                    onExtractTextInChat = { extractClicked = true },
                    onPickUniversalFile = {},
                    onRegenerateLastMessage = {},
                    onNewChat = { newChatClicked = true },
                    onOpenHistory = { historyClicked = true }
                )
            }
        }

        composeRule.onNodeWithTag("card_chat_extract_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_chat_extract_text").performClick()
        assertTrue(extractClicked)

        composeRule.onNodeWithText("Summary").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_copy_ai_response").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_regenerate_ai_chat").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_open_chat_file").assertIsDisplayed()

        composeRule.onNodeWithTag("btn_new_chat").performClick()
        assertTrue(newChatClicked)
        composeRule.onNodeWithTag("btn_chat_history").performClick()
        assertTrue(historyClicked)
    }

    @Test
    fun pageNavigationBar_noLongerRendersStandaloneScannedBanner() {
        composeRule.setContent {
            LibreDrawTheme {
                PageNavigationBar(
                    currentPage = 0,
                    totalPages = 3,
                    canvasScale = 1f,
                    fitMode = ViewportFitMode.FIT_PAGE,
                    isScannedPage = true,
                    ocrInProgress = false,
                    onPreviousPage = {},
                    onNextPage = {},
                    onTogglePageDrawer = {},
                    onFitPage = {},
                    onFitWidth = {},
                    onRunOcr = {}
                )
            }
        }
        composeRule.onNodeWithTag("page_navigation_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("banner_scanned_page").assertDoesNotExist()
    }

    private class StubToolHost : LibreDrawToolHost {
        override fun currentDocument(): PdfDocumentModel? = null
        override fun currentPageIndex(): Int = 0
        override fun currentPage(): PdfPageModel? = null
        override fun selectedElementIds(): Set<String> = emptySet()
        override fun isScannedPage(): Boolean = false
        override fun hasPendingPreview(): Boolean = false
        override fun lastStatusMessage(): String? = null
        override fun lastVisualDiffSummary(): String? = null
        override fun canUndo(): Boolean = false
        override fun canRedo(): Boolean = false
        override fun navigatePage(pageIndex: Int): Boolean = false
        override fun searchDocument(query: String, caseSensitive: Boolean): List<String> = emptyList()
        override fun extractText(allPages: Boolean): String = ""
        override fun compareWithOriginal(): String = ""
        override fun selectElement(elementId: String?): Boolean = false
        override fun selectAllElements() {}
        override fun invertSelection() {}
        override fun selectByCategory(category: LayerCategory) {}
        override fun insertText(text: String, xPt: Float?, yPt: Float?, fontSizePt: Float?, colorHex: String?, fontFamily: String?, bold: Boolean?, italic: Boolean?, alignment: TextAlignment?): String? = null
        override fun replaceText(elementId: String, newText: String): Boolean = false
        override fun formatText(elementId: String, fontSizePt: Float?, colorHex: String?, bold: Boolean?, italic: Boolean?, alignment: TextAlignment?, fontFamily: String?, underline: Boolean?, lineSpacingMultiplier: Float?): Boolean = false
        override fun cleanTextBackground(elementId: String?): Boolean = false
        override fun moveResizeElement(elementId: String, xPt: Float?, yPt: Float?, widthPt: Float?, heightPt: Float?, rotationDeg: Float?): Boolean = false
        override fun flipElement(elementId: String, horizontal: Boolean): Boolean = false
        override fun updateShape(elementId: String, shapeType: ShapeType?, fillColorHex: String?, strokeColorHex: String?, strokeWidthPt: Float?, clearFill: Boolean): Boolean = false
        override fun duplicateElement(elementId: String): String? = null
        override fun deleteElement(elementId: String): Boolean = false
        override fun restoreDeletedElement(elementId: String?): String? = null
        override fun changeOpacity(elementId: String, opacity: Float): Boolean = false
        override fun reorderLayer(elementId: String, direction: String): Boolean = false
        override fun adjustImage(elementId: String, brightness: Float?, contrast: Float?, saturation: Float?): Boolean = false
        override fun sharpenImage(elementId: String, strength: Float): Boolean = false
        override fun enhanceImage(elementId: String): Boolean = false
        override fun exportTransparentPng(elementId: String?): String? = null
        override fun editTableCell(elementId: String, row: Int, col: Int, text: String): Boolean = false
        override fun modifyTableStructure(elementId: String, operation: String, row: Int?, col: Int?): Boolean = false
        override fun alignSelected(mode: AlignMode) {}
        override fun groupSelected() {}
        override fun ungroupSelected() {}
        override fun toggleLockSelected() {}
        override fun setPageBackgroundColor(colorHex: String?, applyToAllPages: Boolean) {}
        override fun setBackgroundBlur(radiusPx: Float) {}
        override fun setTransparentBackground(transparent: Boolean) {}
        override fun restoreOriginalBackground(applyToAllPages: Boolean) {}
        override fun removeBackground(targetColorHex: String?): Boolean = false
        override fun changeRemovedBgColor(colorHex: String?) {}
        override fun rotatePage(deltaDegrees: Int) {}
        override fun cropPage(insetFraction: Float) {}
        override fun duplicatePage() {}
        override fun deletePage(): Boolean = false
        override fun saveDocument() {}
        override fun exportPdf() {}
        override suspend fun runOcr() = ToolExecutionResult("run_ocr", true, "ok")
        override suspend fun runMagicDetect() = ToolExecutionResult("run_magic_detect", true, "ok")
        override suspend fun runMagicText() = ToolExecutionResult("run_magic_text", true, "ok")
        override suspend fun runMagicSeparation() = ToolExecutionResult("run_magic_separation", true, "ok")
        override suspend fun runMagicBackground() = ToolExecutionResult("run_magic_background", true, "ok")
        override suspend fun runSmartReconstruct() = ToolExecutionResult("run_smart_reconstruct", true, "ok")
        override suspend fun runGeminiPosterRebuild() = ToolExecutionResult("run_gemini_poster_rebuild", true, "ok")
        override suspend fun runOfflineVisualRebuild() = ToolExecutionResult("run_offline_visual_rebuild", true, "ok")
        override fun runVisualDiffQa(): String = "ok"
        override fun setMagicToolMode(mode: MagicToolMode) {}
        override fun undo(): Boolean = false
        override fun redo(): Boolean = false
        override fun acceptPreview(): Boolean = false
        override fun rejectPreview(): Boolean = false
    }
}
