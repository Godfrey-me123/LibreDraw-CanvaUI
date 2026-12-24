# MAJOR TASK: Transform Existing Android PDF Editor into a Professional PDF Editing Studio

## CORE OBJECTIVE

The current PDF editing engine can already detect and edit PDF objects, but the application lacks professional document controls and proper object management.

Upgrade the existing application into a full PDF editing studio inspired by LibreOffice Draw, WPS Office and professional desktop PDF editors.

This is an extension of the existing application, NOT a rebuild.

Preserve all working PDF editing, font detection, object replacement, zoom, pan and export functionality.

# 1. CREATE A REAL HOME PAGE

The application must have a proper home dashboard.

Include:

- Recent documents with PDF thumbnails.
- Open PDF.
- Browse device storage.
- Create new PDF.
- Saved projects.
- PDF tools.
- Search documents.
- Recently edited documents.
- Document information.

Opening the application must display the home page, not launch directly into an editing workspace.

When a document is opened, navigate to the editing workspace.

Provide proper navigation back to Home without losing unsaved work.

# 2. PROFESSIONAL OBJECT SELECTION

Implement reliable object selection similar to LibreOffice Draw.

Interaction rules:

- Tap an object: select that object.
- Tap another object: select the new object.
- Tap an empty area: deselect all objects.
- Long press an object: open its contextual menu.
- Support multi-selection using an explicit selection mode.
- Support selection through the Layers panel.
- Highlight selected objects on both the page and the Layers panel.

Do not automatically select the whole page when an individual object is tapped.

Selection must work for text, images, shapes, paths and supported graphics.

# 3. OBJECT OPERATIONS

Add complete object-management controls:

- Copy.
- Cut.
- Paste.
- Duplicate.
- Delete.
- Replace.
- Move.
- Resize.
- Rotate.
- Lock.
- Unlock.
- Group.
- Ungroup.
- Bring to front.
- Send to back.
- Bring forward.
- Send backward.

Implement an internal clipboard that retains object content, formatting, coordinates and supported properties.

Copying an object must not flatten it into an image unnecessarily.

Allow copying objects between pages and, where technically supported, between documents.

Implement undo and redo for all editing operations.

# 4. LAYERS AND OBJECT TREE

Create a professional Layers panel.

Display all objects in a navigable hierarchy.

Group objects by:

- Page.
- Text.
- Images.
- Vector graphics.
- Shapes.
- Background.
- Annotations.
- Imported or reconstructed elements.

Each layer/object should support:

- Show/hide.
- Lock/unlock.
- Rename.
- Select.
- Duplicate.
- Delete.
- Reorder.

Support groups and nested objects.

Selecting an object in the Layers panel must highlight the corresponding object on the PDF page.

Selecting an object on the PDF page must highlight its corresponding entry in the Layers panel.

Allow users to reorder objects through drag and drop.

Important: Where the original PDF does not contain true editable layers, implement a virtual editing hierarchy. Do not claim that virtual layers are original PDF layers.

Where possible, support native PDF Optional Content Groups separately.

# 5. BACKGROUND MANAGEMENT

Add a dedicated Background panel.

Allow users to:

- Change page background colour.
- Replace page background with an image.
- Import a background image.
- Remove a background.
- Restore the original background.
- Adjust background opacity.
- Crop and reposition background images.
- Lock the background against accidental selection.

Support per-page backgrounds and applying a background to all pages.

Distinguish between the original PDF page background and a newly added editing background.

Do not automatically delete original content when changing a background.

# 6. FLATTENED PDF RECONSTRUCTION ENGINE

Implement a separate processing pipeline for image-based and flattened PDFs.

First inspect each page and classify its contents:

A. Native editable PDF objects.
B. Flattened page images.
C. Mixed native and flattened content.

Do not treat every page as a scanned image.

For flattened pages, implement:

## OCR

Integrate Google ML Kit Text Recognition and/or Tesseract.

Extract:

- Text content.
- Bounding boxes.
- Text orientation.
- Line and paragraph grouping.
- Recognition confidence.

## Image analysis

Integrate OpenCV for:

- Image segmentation.
- Background analysis.
- Text-region detection.
- Border detection.
- Shape detection.
- Image cleanup.
- Deskewing where necessary.

Evaluate ONNX Runtime Mobile for suitable document segmentation and recognition models.

## Editable reconstruction

Create selectable virtual text objects from OCR results.

Allow users to:

- Correct recognized text.
- Change font.
- Change font size.
- Change colour.
- Move text.
- Resize text regions.
- Delete text.
- Copy and paste reconstructed text.

Preserve the original scanned image as the background until the user chooses to modify it.

## Background removal and replacement

Provide tools to:

- Remove unwanted text regions visually.
- Clean the area behind replaced text.
- Reconstruct background colour or texture.
- Replace selected image regions.
- Apply image inpainting where suitable.

Do not simply cover every region with a white rectangle.

For complex photographs or patterned backgrounds, warn that exact reconstruction may not be possible.

Never destroy the original background permanently during editing.

# 7. OBJECT PROPERTIES PANEL

When an object is selected, display relevant editable properties.

For text:

- Font family.
- Font size.
- Font colour.
- Bold and italic.
- Alignment.
- Position.
- Width and height.
- Rotation.
- Character and line spacing where supported.

For images:

- Replace.
- Crop.
- Resize.
- Rotate.
- Opacity.
- Position.
- Aspect ratio.

For shapes:

- Fill colour.
- Border colour.
- Border width.
- Opacity.
- Position.
- Dimensions.
- Rotation.

For backgrounds:

- Colour.
- Image.
- Opacity.
- Crop.
- Position.
- Lock.

# 8. CONTEXTUAL TOOLBAR

Provide a professional contextual toolbar.

When nothing is selected, show document-level controls.

When text is selected, show text-editing controls.

When an image is selected, show image-editing controls.

When multiple objects are selected, show group, align, distribute and arrangement controls.

Provide a clearly accessible Save, Save As, Export, Share and Print menu.

# 9. PROFESSIONAL DOCUMENT WORKSPACE

Keep the full-page PDF preview.

Support:

- Pinch-to-zoom.
- Free panning.
- Fit Page.
- Fit Width.
- Smooth scrolling.
- Multi-page navigation.
- Page thumbnails.
- Object selection at every zoom level.

The Layers and Properties panels should be collapsible and adjustable.

On portrait screens, use bottom sheets or compact panels.

On landscape and larger screens, allow docked side panels.

Never allow toolbars to permanently obstruct document content.

# 10. ADDITIONAL ANDROID TECHNOLOGIES

Inspect and evaluate these projects before implementation:

PDF Inspector:
https://github.com/shardulvs/pdfinspector-android

KotlinPdfium:
https://github.com/HyntixDev/KotlinPdfium

PDFBox-Android:
https://github.com/TomRoush/PdfBox-Android

PDF ViewEdit:
https://github.com/PortableDiag/PDF-ViewEdit

PdfCraft:
https://github.com/bearcraft-studios/pdfcraft-android

AndroidX PDF:
https://developer.android.com/jetpack/androidx/releases/pdf

Evaluate:

- ML Kit Text Recognition.
- Tesseract OCR.
- OpenCV Android.
- ONNX Runtime Mobile.
- AndroidX Ink.
- Suitable font metadata and font matching libraries.

IMPORTANT:

Inspect each repository's source code, licence, release activity, compatibility, dependencies and actual implementation.

Do not blindly import entire applications or combine conflicting PDF engines.

Do not introduce AGPL dependencies into a proprietary application without an explicit licensing decision.

Prefer integrating proven components into the existing architecture.

# 11. ORIGINAL DOCUMENT PROTECTION

- Keep an untouched original document.
- Perform edits on a working copy.
- Maintain an object-level undo/redo history.
- Preserve untouched objects.
- Never flatten the entire PDF during ordinary editing.
- Save changes to a new copy by default.
- Preserve selectable text wherever possible.
- Clearly distinguish native objects, reconstructed OCR objects and visual overlays.

# 12. TESTING

Test with:

1. A normal editable PDF.
2. A scanned PDF.
3. A fully flattened PDF.
4. A mixed PDF.
5. A PDF containing tables and borders.
6. A PDF containing multiple images and logos.
7. A complex multi-page PDF.

Verify object selection, deselection, copying, pasting, grouping, layering, background replacement, OCR editing, undo/redo and export.

# 13. STRICT PROJECT PROTECTION

Do not rebuild the application.

Do not remove existing working functionality.

Do not replace the current editing engine without demonstrating why it is necessary.

Do not modify unrelated features, authentication, database or storage systems.

Inspect the existing code first and report conflicts before making architectural changes.

Implement in controlled stages, compile and test each stage.

## FINAL EXPECTED RESULT

A professional native Android PDF editing studio with:

- A proper home dashboard.
- Full-page PDF viewing.
- Direct object selection.
- Copy, cut, paste and replacement.
- Layers and object hierarchy.
- Background replacement and management.
- Native PDF editing.
- Flattened PDF reconstruction.
- OCR and image processing.
- Complete document controls.
- Reliable saving and exporting.

The user must have control over individual document objects, not just the ability to view a PDF and add text over it.