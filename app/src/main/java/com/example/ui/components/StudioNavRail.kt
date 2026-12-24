package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Wallpaper
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.viewmodel.StudioPanelTab

private data class RailItem(
    val tab: StudioPanelTab,
    val label: String,
    val icon: ImageVector
)

/**
 * Canva-style left vertical icon rail.
 * Selected item opens the matching studio panel; tap again to close.
 */
@Composable
fun StudioNavRail(
    activeTab: StudioPanelTab,
    onSelectTab: (StudioPanelTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val items = listOf(
        RailItem(StudioPanelTab.ELEMENTS, "Elements", Icons.Default.Category),
        RailItem(StudioPanelTab.TEXT, "Text", Icons.Default.TextFields),
        RailItem(StudioPanelTab.UPLOADS, "Uploads", Icons.Default.Image),
        RailItem(StudioPanelTab.LAYERS, "Layers", Icons.Default.Layers),
        RailItem(StudioPanelTab.BACKGROUND, "BG", Icons.Default.Wallpaper),
        RailItem(StudioPanelTab.PROPERTIES, "Edit", Icons.Default.Tune),
        RailItem(StudioPanelTab.MAGIC, "Magic", Icons.Default.AutoAwesome),
        RailItem(StudioPanelTab.CHAT, "AI Chat", Icons.Default.Chat),
    )

    NavigationRail(
        modifier = modifier
            .width(72.dp)
            .fillMaxHeight()
            .background(MaterialTheme.colorScheme.surface),
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .verticalScroll(rememberScrollState())
                .padding(vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            items.forEach { item ->
                val selected = activeTab == item.tab
                NavigationRailItem(
                    selected = selected,
                    onClick = {
                        onSelectTab(if (selected) StudioPanelTab.NONE else item.tab)
                    },
                    icon = {
                        Icon(
                            imageVector = item.icon,
                            contentDescription = item.label,
                            modifier = Modifier.size(22.dp)
                        )
                    },
                    label = {
                        Text(
                            text = item.label,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            textAlign = TextAlign.Center,
                            maxLines = 1
                        )
                    },
                    colors = NavigationRailItemDefaults.colors(
                        selectedIconColor = MaterialTheme.colorScheme.primary,
                        selectedTextColor = MaterialTheme.colorScheme.primary,
                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                )
            }
            Spacer(Modifier.weight(1f))
        }
    }
}
