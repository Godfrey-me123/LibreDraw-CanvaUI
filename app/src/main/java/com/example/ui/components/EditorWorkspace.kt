package com.example.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.viewmodel.StudioPanelTab

/**
 * Canva-style editor shell: left rail + optional Elements panel + canvas + floating toolbar.
 *
 * Drop into PdfEditorScreen when in edit mode. Pass your existing canvas as [canvasContent]
 * and optional inspector (Layers / BG / Properties / Magic / Chat) as [sidePanelContent].
 */
@Composable
fun EditorWorkspace(
    activeTab: StudioPanelTab,
    hasSelection: Boolean,
    onSelectTab: (StudioPanelTab) -> Unit,
    onInsertText: () -> Unit,
    onInsertImage: () -> Unit,
    onInsertShape: (ShapeType) -> Unit,
    onDeleteSelection: () -> Unit,
    onAlignSelection: () -> Unit,
    canvasContent: @Composable () -> Unit,
    sidePanelContent: @Composable ((StudioPanelTab) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Row(modifier = modifier.fillMaxSize()) {
        StudioNavRail(
            activeTab = activeTab,
            onSelectTab = onSelectTab
        )

        VerticalDivider()

        if (activeTab == StudioPanelTab.ELEMENTS) {
            ElementsPanel(
                onInsertText = {
                    onInsertText()
                    onSelectTab(StudioPanelTab.NONE)
                },
                onInsertImage = {
                    onInsertImage()
                    onSelectTab(StudioPanelTab.NONE)
                },
                onInsertShape = { type ->
                    onInsertShape(type)
                    onSelectTab(StudioPanelTab.NONE)
                },
                onClose = { onSelectTab(StudioPanelTab.NONE) }
            )
            VerticalDivider()
        }

        if (activeTab != StudioPanelTab.NONE &&
            activeTab != StudioPanelTab.ELEMENTS &&
            activeTab != StudioPanelTab.TEXT &&
            activeTab != StudioPanelTab.UPLOADS &&
            sidePanelContent != null
        ) {
            sidePanelContent(activeTab)
            VerticalDivider()
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        ) {
            canvasContent()

            if (hasSelection) {
                ContextualToolbar(
                    onInsertText = onInsertText,
                    onInsertShape = { onInsertShape(ShapeType.RECTANGLE) },
                    onInsertImage = onInsertImage,
                    onAlign = onAlignSelection,
                    onDelete = onDeleteSelection,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 12.dp)
                )
            }
        }
    }
}
