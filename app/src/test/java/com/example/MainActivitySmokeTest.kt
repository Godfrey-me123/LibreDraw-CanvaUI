package com.example

import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MainActivitySmokeTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun mainActivity_launchesHomeAndOpensEditorPanelsWithoutCrashing() {
        composeRule.waitForIdle()
        composeRule.onNodeWithText("LibreDraw PDF Studio").assertExists()

        // Scroll LazyColumn to Studio Templates section and open Business Invoice sample
        composeRule.onNode(hasScrollToNodeAction())
            .performScrollToNode(hasAnyDescendant(hasTestTag("btn_sample_invoice")))
        composeRule.onNodeWithTag("btn_sample_invoice").performClick()

        // Wait for IO PDF generation + parsing to finish and transition to editor
        composeRule.waitUntil(timeoutMillis = 20_000) {
            composeRule.onAllNodesWithTag("btn_toggle_layers").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitForIdle()

        // Toggle Studio panels to verify all tabs compose cleanly
        composeRule.onNodeWithTag("btn_toggle_layers").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("tab_studio_properties").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("tab_studio_background").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("tab_studio_magic").performClick()
        composeRule.waitForIdle()

        // Open Recent Files dialog (exercises LocalLocale date formatting)
        composeRule.onNodeWithTag("btn_more_options").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn_import_recent_files").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Open PDF Document").assertExists()
    }
}
