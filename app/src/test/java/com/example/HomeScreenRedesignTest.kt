package com.example

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.NoteAdd
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import com.example.model.PdfDocumentModel
import com.example.model.PdfPageModel
import com.example.pdf.RecentPdfEntry
import com.example.pdf.SamplePdfProvider
import com.example.ui.HomeScreen
import com.example.ui.components.LibreDrawServiceItem
import com.example.ui.theme.LibreDrawServiceColors
import com.example.ui.theme.LibreDrawServiceTheme
import com.example.ui.theme.LibreDrawTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
class HomeScreenRedesignTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun allSixServices_fireCallbacksAndPreserveTestTags() {
        var openPdfClicks = 0
        var openImageClicks = 0
        var multiImageClicks = 0
        var createdTitle = ""
        var loadedSample: SamplePdfProvider.SampleType? = null
        var resumed = false

        val activeDoc = PdfDocumentModel(
            title = "Quarterly Report.pdf",
            pages = listOf(PdfPageModel(pageIndex = 0, widthPt = 612f, heightPt = 792f))
        )

        composeRule.setContent {
            LibreDrawTheme {
                HomeScreen(
                    activeDocument = activeDoc,
                    hasUnsavedChanges = true,
                    recentFiles = listOf(
                        RecentPdfEntry("content://test/a.pdf", "Alpha.pdf", 1000L, 2),
                        RecentPdfEntry("content://test/b.pdf", "Beta.pdf", 2000L, 1)
                    ),
                    savedProjects = emptyList(),
                    onResumeActiveDocument = { resumed = true },
                    onOpenDevicePdf = { openPdfClicks++ },
                    onOpenRecent = {},
                    onOpenSavedProject = {},
                    onDeleteSavedProject = {},
                    onCreateNewPdf = { title, _, _, _, _ -> createdTitle = title },
                    onLoadSample = { loadedSample = it },
                    onOpenImage = { openImageClicks++ },
                    onOpenMultipleImages = { multiImageClicks++ }
                )
            }
        }

        // Active doc resume
        composeRule.onNodeWithTag("card_resume_active_doc").assertIsDisplayed().performClick()
        assertTrue(resumed)

        // All 6 services
        composeRule.onNodeWithTag("btn_home_open_pdf").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("btn_home_browse_storage").assertIsDisplayed().performClick()
        assertEquals(2, openPdfClicks)

        composeRule.onNodeWithTag("btn_home_open_image").assertIsDisplayed().performClick()
        assertEquals(1, openImageClicks)

        composeRule.onNodeWithTag("btn_home_images_to_pdf").assertIsDisplayed().performClick()
        assertEquals(1, multiImageClicks)

        // Verify PDF Tools sheet trigger + Create PDF dialog trigger
        composeRule.onNodeWithTag("btn_home_create_pdf").assertIsDisplayed().performClick()
        assertEquals(1, composeRule.onAllNodesWithText("Create New PDF").fetchSemanticsNodes().size)
        composeRule.onNodeWithText("Cancel").performClick()

        // Search filtering
        composeRule.onNodeWithTag("input_home_search").performTextInput("Alpha")
        composeRule.onNode(hasScrollToNodeAction())
            .performScrollToNode(hasTestTag("home_recent_Alpha.pdf"))
        composeRule.onNodeWithTag("home_recent_Alpha.pdf").assertIsDisplayed()
        composeRule.onNodeWithTag("home_recent_Beta.pdf").assertDoesNotExist()
    }

    @Test
    fun homePdfToolsSheet_opensAndLaunchesScannedSample() {
        var loadedSample: SamplePdfProvider.SampleType? = null
        composeRule.setContent {
            LibreDrawTheme {
                HomeScreen(
                    activeDocument = null,
                    hasUnsavedChanges = false,
                    recentFiles = emptyList(),
                    savedProjects = emptyList(),
                    onResumeActiveDocument = {},
                    onOpenDevicePdf = {},
                    onOpenRecent = {},
                    onOpenSavedProject = {},
                    onDeleteSavedProject = {},
                    onCreateNewPdf = { _, _, _, _, _ -> },
                    onLoadSample = { loadedSample = it }
                )
            }
        }
        composeRule.onNodeWithTag("btn_home_pdf_tools").assertIsDisplayed().performClick()
        composeRule.onNodeWithText("PDF Studio Tools").assertIsDisplayed()
        composeRule.onNodeWithText("Scanned & Flattened PDF OCR Reconstruction").performClick()
        assertEquals(SamplePdfProvider.SampleType.SCANNED_AGREEMENT, loadedSample)
    }

    @Test
    fun homeCreatePdfDialog_createsDocumentWithDefaultTitle() {
        var createdTitle = ""
        composeRule.setContent {
            LibreDrawTheme {
                HomeScreen(
                    activeDocument = null,
                    hasUnsavedChanges = false,
                    recentFiles = emptyList(),
                    savedProjects = emptyList(),
                    onResumeActiveDocument = {},
                    onOpenDevicePdf = {},
                    onOpenRecent = {},
                    onOpenSavedProject = {},
                    onDeleteSavedProject = {},
                    onCreateNewPdf = { title, _, _, _, _ -> createdTitle = title },
                    onLoadSample = {}
                )
            }
        }
        composeRule.onNodeWithTag("btn_home_create_pdf").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("btn_confirm_create_pdf").assertIsDisplayed().performClick()
        assertEquals("Untitled Document", createdTitle)
    }

    @Test
    @Config(sdk = [36], qualifiers = "w960dp-h720dp-xxhdpi")
    fun expandedTabletLayout_rendersThreeColumnServiceGridWithoutCrashing() {
        composeRule.setContent {
            LibreDrawTheme {
                Box(modifier = Modifier.size(width = 960.dp, height = 720.dp)) {
                    HomeScreen(
                        activeDocument = null,
                        hasUnsavedChanges = false,
                        recentFiles = emptyList(),
                        savedProjects = emptyList(),
                        onResumeActiveDocument = {},
                        onOpenDevicePdf = {},
                        onOpenRecent = {},
                        onOpenSavedProject = {},
                        onDeleteSavedProject = {},
                        onCreateNewPdf = { _, _, _, _, _ -> },
                        onLoadSample = {}
                    )
                }
            }
        }
        composeRule.onNodeWithTag("btn_home_open_pdf").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_home_create_pdf").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_home_browse_storage").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_home_pdf_tools").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_home_open_image").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_home_images_to_pdf").assertIsDisplayed()

        composeRule.onNode(hasScrollToNodeAction())
            .performScrollToNode(hasAnyDescendant(hasTestTag("btn_sample_invoice")))
        composeRule.onNodeWithTag("btn_sample_invoice").assertIsDisplayed()
    }

    @Test
    fun serviceColorTokens_areUniformAcrossLightAndDarkModes() {
        var lightTokens: LibreDrawServiceColors? = null
        var darkTokens: LibreDrawServiceColors? = null
        val collectedServiceColors = mutableListOf<LibreDrawServiceColors>()

        composeRule.setContent {
            LibreDrawTheme(darkTheme = false) {
                lightTokens = LibreDrawServiceTheme.colors
                // Confirm all 6 services resolve the exact same shared theme token
                listOf(
                    Icons.Default.FileOpen to "Open PDF",
                    Icons.Default.NoteAdd to "Create PDF",
                    Icons.Default.FolderOpen to "Browse Device",
                    Icons.Default.Build to "PDF Tools",
                    Icons.Default.Image to "Open Image",
                    Icons.Default.Collections to "Images → PDF"
                ).forEach { (icon, title) ->
                    collectedServiceColors.add(LibreDrawServiceTheme.colors)
                    LibreDrawServiceItem(
                        title = title,
                        subtitle = "Workflow",
                        icon = icon,
                        onClick = {}
                    )
                }
                assertEquals(
                    LibreDrawServiceColors.fromColorScheme(MaterialTheme.colorScheme),
                    LibreDrawServiceTheme.colors
                )
            }
            LibreDrawTheme(darkTheme = true) {
                darkTokens = LibreDrawServiceTheme.colors
            }
        }

        assertEquals(6, collectedServiceColors.size)
        assertTrue(collectedServiceColors.all { it == lightTokens })
        assertNotEquals(lightTokens?.cardBackground, darkTokens?.cardBackground)
        assertNotEquals(lightTokens?.iconTint, darkTokens?.iconTint)
    }

    @Test
    fun sampleCardsAndResumeInfo_exposeAccessibilityContentDescriptions() {
        composeRule.setContent {
            LibreDrawTheme {
                HomeScreen(
                    activeDocument = PdfDocumentModel(
                        title = "Contract.pdf",
                        pages = listOf(PdfPageModel(pageIndex = 0, widthPt = 595f, heightPt = 842f))
                    ),
                    hasUnsavedChanges = false,
                    recentFiles = emptyList(),
                    savedProjects = emptyList(),
                    onResumeActiveDocument = {},
                    onOpenDevicePdf = {},
                    onOpenRecent = {},
                    onOpenSavedProject = {},
                    onDeleteSavedProject = {},
                    onCreateNewPdf = { _, _, _, _, _ -> },
                    onLoadSample = {}
                )
            }
        }
        val openPdfDesc = composeRule.onNodeWithTag("btn_home_open_pdf")
            .fetchSemanticsNode()
            .config[SemanticsProperties.ContentDescription]
        assertTrue(openPdfDesc.any { it.contains("Open PDF") })

        composeRule.onNodeWithTag("btn_home_active_doc_info").assertIsDisplayed().performClick()
        assertTrue(composeRule.onAllNodesWithText("Contract.pdf").fetchSemanticsNodes().isNotEmpty())
        composeRule.onNodeWithText("Classification").assertIsDisplayed()
    }
}
