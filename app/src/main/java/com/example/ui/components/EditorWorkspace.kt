package com.example.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.viewmodel.StudioPanelTab

/**
 * Canva-style editor shell: left rail + optional Elements panel + canvas.
 *
 * The rail tracks its own [CanvaTab] because ELEMENTS / TEXT / UPLOADS are
 * insert shortcuts rather than persistent inspector panels; [sidePanelContent]
 * is invoked with the matching [StudioPanelTab] for the remaining tabs.
 *
 * @param activeTab currently open rail tab, or null when everything is closed
 * @param onSelectTab updates [activeTab]; null means "close the panel"
 */
@Composable
fun EditorWorkspace(
    activeTab: CanvaTab?,
    hasSelection: Boolean,
    onSelectTab: (CanvaTab?) -> Unit,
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

        when (activeTab) {
            CanvaTab.TEXT -> LaunchedEffect(Unit) {
                onInsertText()
                onSelectTab(null)
            }
            CanvaTab.UPLOADS -> LaunchedEffect(Unit) {
                onInsertImage()
                onSelectTab(null)
            }
            CanvaTab.ELEMENTS -> {
                ElementsPanel(
                    onInsertText = {
                        onInsertText()
                        onSelectTab(null)
                    },
                    onInsertImage = {
                        onInsertImage()
                        onSelectTab(null)
                    },
                    onInsertShape = { type ->
                        onInsertShape(type)
                        onSelectTab(null)
                    },
                    onClose = { onSelectTab(null) }
                )
                VerticalDivider()
            }
            CanvaTab.LAYERS, CanvaTab.BACKGROUND, CanvaTab.PROPERTIES, CanvaTab.MAGIC, CanvaTab.CHAT -> {
                if (sidePanelContent != null) {
                    sidePanelContent(activeTab.toStudioPanelTab())
                    VerticalDivider()
                }
            }
            null -> Unit
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        ) {
            canvasContent()

            if (hasSelection) {
                QuickInsertToolbar(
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

/** Inspector panel backing an inspector [CanvaTab]. */
private fun CanvaTab.toStudioPanelTab(): StudioPanelTab = when (this) {
    CanvaTab.LAYERS -> StudioPanelTab.LAYERS
    CanvaTab.BACKGROUND -> StudioPanelTab.BACKGROUND
    CanvaTab.PROPERTIES -> StudioPanelTab.PROPERTIES
    CanvaTab.MAGIC -> StudioPanelTab.MAGIC
    CanvaTab.CHAT -> StudioPanelTab.CHAT
    else -> StudioPanelTab.NONE
}
