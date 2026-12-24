# LibreDraw Canva-style UI

This branch adds a Canva-inspired editor shell on top of LibreDraw PDF Studio.

## What’s included

### Home
- Service cards grid (Open PDF, Create a design, Image, Images→PDF, Tools, Magic)
- **Popular sizes** chips (Instagram, Presentation, Poster, A4, Letter, YouTube)
- **Create a design** dialog with presets, orientation, pages, background

### Editor
- **StudioNavRail** — left 72dp icon rail (Elements, Text, Uploads, Layers, BG, Edit, Magic, AI Chat)
- **ElementsPanel** — quick Text/Image + shape grid
- **ContextualToolbar** — floating actions when an object is selected
- **LayersPanel** — visibility / lock / select rows
- **EditorWorkspace** — Row layout glue (rail + panel + canvas)

## Enum

```kotlin
enum class StudioPanelTab {
    NONE,
    ELEMENTS,
    TEXT,
    UPLOADS,
    LAYERS,
    PROPERTIES,
    BACKGROUND,
    MAGIC,
    CHAT
}
```

## Wire-up (edit mode)

```kotlin
EditorWorkspace(
    activeTab = uiState.activePanelTab,
    hasSelection = uiState.selectedElementId != null,
    onSelectTab = { tab ->
        when (tab) {
            StudioPanelTab.TEXT -> { viewModel.insertTextBox(); viewModel.setActivePanelTab(StudioPanelTab.NONE) }
            StudioPanelTab.UPLOADS -> { /* launch image picker */; viewModel.setActivePanelTab(StudioPanelTab.NONE) }
            else -> viewModel.setActivePanelTab(tab)
        }
    },
    onInsertText = { viewModel.insertTextBox() },
    onInsertImage = { /* launch picker */ },
    onInsertShape = { type -> viewModel.insertShape(type) },
    onDeleteSelection = { viewModel.deleteSelection() },
    onAlignSelection = { viewModel.alignSelection() },
    canvasContent = { /* your existing canvas */ },
    sidePanelContent = { tab -> /* StudioInspectorSheet for Layers/BG/etc. */ }
)
```

## Build

```bash
./gradlew :app:assembleDebug
```

## Files

| Path | Role |
|------|------|
| `ui/components/StudioNavRail.kt` | Left rail |
| `ui/components/ElementsPanel.kt` | Elements panel + ShapeType |
| `ui/components/ContextualToolbar.kt` | Floating toolbar |
| `ui/components/EditorWorkspace.kt` | Layout shell |
| `ui/components/LayersPanel.kt` | Layers list |
| `ui/HomeScreen.kt` | Canva-style home + create dialog |
| `viewmodel/PdfEditorViewModel.kt` | StudioPanelTab + state |
| `ui/PdfEditorScreen.kt` | Integrates rail into editor |
