package com.example.ui.components

/**
 * Panels available in the Canva-style studio rail.
 *
 * [com.example.viewmodel.StudioPanelTab] only covers the inspector panels that
 * already existed, so the rail keeps its own tab enum for the insert
 * shortcuts (ELEMENTS, TEXT, UPLOADS). [EditorWorkspace] maps the remaining
 * entries onto a [com.example.viewmodel.StudioPanelTab] when it opens an
 * inspector panel.
 */
enum class CanvaTab {
    ELEMENTS,
    TEXT,
    UPLOADS,
    LAYERS,
    BACKGROUND,
    PROPERTIES,
    MAGIC,
    CHAT
}
