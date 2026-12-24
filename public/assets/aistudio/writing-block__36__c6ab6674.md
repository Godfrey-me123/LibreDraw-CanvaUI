# LIBREDRAW PDF — UNIVERSAL IMAGE AND DOCUMENT EDITING ENGINE
## PDF + IMAGE + AI OBJECT RECONSTRUCTION + PROFESSIONAL GRAPHIC EDITING

### PRIMARY OBJECTIVE

Extend the existing LibreDraw PDF application to support professional editing of BOTH PDF documents and standalone images.

The application must accept pictures of any reasonable dimensions, aspect ratios, orientations and resolutions, and provide the same professional editing capabilities available when editing PDF pages.

An uploaded image must become an editable document canvas, not simply an image placed inside a PDF.

The objective is to combine the capabilities of:
- Canva Magic Grab.
- Canva Magic Eraser.
- Canva background removal.
- Photoshop-style object selection and layers.
- Professional vector and text editing.
- PDF editing and document reconstruction.
- OCR and intelligent document recognition.
- AI-powered object separation and background reconstruction.

Do not create a separate application or duplicate editing engines.

Extend the existing LibreDraw architecture and reuse its existing tools, models, libraries and document management systems.

---

# PHASE 1: AUDIT AND REUSE EXISTING SYSTEMS

Inspect the entire existing source code.

Pay particular attention to:

- PdfElement.kt
- FlattenedReconstructionEngine.kt
- BackgroundInpaintingEngine.kt
- PdfParser.kt
- CanvasRenderer.kt
- LayersPanel.kt
- PdfExporter.kt
- PdfPrintDocumentAdapter.kt
- Existing image-processing utilities.
- Existing OCR implementations.
- Existing document state management.
- Existing selection and transformation systems.

Identify which engines already support:
- Image loading.
- Image rendering.
- Object segmentation.
- OCR.
- Background removal.
- Image inpainting.
- Transparency.
- Layers.
- Vector editing.
- Export.

Reuse existing implementations.

Do not introduce duplicate AI engines if an existing implementation already performs the same task.

Create a unified processing architecture for PDF pages and image documents.

---

# PHASE 2: UNIVERSAL IMAGE IMPORT

Allow users to import images from:

- Gallery.
- File manager.
- Downloads.
- Camera.
- Shared applications.
- Other supported Android document providers.

Support:

- JPG/JPEG.
- PNG.
- WEBP.
- BMP.
- TIFF where supported.
- HEIC/HEIF where supported.
- Other compatible image formats.

Support portrait, landscape, square, panoramic and unusually large images.

Do not impose arbitrary fixed image dimensions.

Handle:
- Very high-resolution images.
- Large file sizes.
- Different aspect ratios.
- EXIF orientation.
- Transparency.
- Alpha channels.
- Different color profiles.
- Embedded metadata.
- Different bit depths where supported.

Use tiled rendering or other memory-efficient techniques for very large images.

Do not load enormous images entirely into memory unnecessarily.

Preserve the original uploaded image as an immutable source.

Create a separate editable working representation.

Allow users to choose:
1. Original image dimensions.
2. Custom canvas dimensions.
3. A standard document size.
4. Automatic canvas sizing.

Never stretch an image to fit a canvas.

Preserve its aspect ratio unless the user explicitly requests stretching.

---

# PHASE 3: ONE EDITING ENGINE FOR PDF AND IMAGES

Create a unified document interface.

The editing engine must understand:

- PDF documents.
- Individual PDF pages.
- Standalone images.
- Newly created blank canvases.
- Imported image compositions.

All supported document types must use the same:
- Canvas renderer.
- Object selection system.
- Layer manager.
- Transformation engine.
- Undo/redo system.
- Properties panel.
- Object manipulation tools.
- AI reconstruction pipeline.

Do not implement one editing system for PDFs and another for pictures.

For image documents, the page background is the original uploaded image.

For PDF documents, the original page is the source layer.

Both must support non-destructive editing.

---

# PHASE 4: FULL AI IMAGE UNDERSTANDING

Integrate the existing and available local AI models.

Reuse compatible components from:

- MobileSAM.
- PaddleOCR.
- OpenCV.
- LaMa.
- ONNX Runtime.
- Existing ML Kit integrations.
- Existing document reconstruction engines.

Add specialized recognition capabilities.

## A. PEOPLE DETECTION

Identify:
- Individual people.
- Faces.
- Heads.
- Hair.
- Bodies.
- Clothing.
- Hands.
- Foreground people.
- People in groups.

Allow selecting an individual person or a particular body region.

Support:
- Extract person.
- Remove person.
- Replace background.
- Move person.
- Resize person.
- Crop person.
- Create transparent person cutout.
- Restore original person.

Do not assume face recognition or identity identification is necessary. The purpose is visual object editing.

## B. OBJECT DETECTION

Identify independent objects, including:

- Products.
- Vehicles.
- Furniture.
- Buildings.
- Plants.
- Animals.
- Electronic devices.
- Accessories.
- Decorations.
- Logos.
- Symbols.
- Signs.
- Other visual elements.

Allow object selection and extraction.

Do not restrict detection to a fixed list of object categories.

Where automatic recognition is uncertain, provide point-based and rectangular selection.

## C. BACKGROUND DETECTION

Detect and separate:
- Main background.
- Foreground.
- Multiple background regions.
- Transparent regions.
- Sky.
- Walls.
- Floors.
- Textured surfaces.
- Other scene regions.

Allow background removal, replacement, recoloring and reconstruction.

## D. DOCUMENT ELEMENT DETECTION

Recognize:
- Text.
- Headings.
- Paragraphs.
- Tables.
- Table cells.
- Borders.
- Lines.
- Form fields.
- Checkboxes.
- Radio buttons.
- Signatures.
- Stamps.
- Logos.
- Watermarks.
- Diagrams.
- Charts.
- Icons.
- Shapes.
- Photographs.

Detect individual components and their relationships.

A photograph of a printed form must be converted into editable document elements where reconstruction is possible.

A photograph of a table must allow extraction of its rows, columns and cell content.

A photograph of a poster must allow separate editing of its text, images, logos, backgrounds and decorative elements.

Do not treat every document as a single flat photograph.

---

# PHASE 5: ADVANCED IMAGE RECONSTRUCTION

Implement the equivalent of Canva Magic Grab.

When a user taps an object:

1. Detect the object.
2. Generate an accurate segmentation mask.
3. Separate the object from its surroundings.
4. Create an independent editable layer.
5. Preserve the original position.
6. Reconstruct the area behind the extracted object.
7. Keep the original image recoverable.
8. Allow movement, resizing, rotation and replacement.

Implement the equivalent of Magic Eraser.

When a user removes an object:

1. Generate a mask.
2. Identify the background region.
3. Reconstruct the missing region.
4. Blend the reconstructed pixels.
5. Prevent visible seams and artificial patches.
6. Preserve nearby objects.
7. Provide undo and original restoration.

Support:
- Multiple objects.
- Overlapping objects.
- Objects partially outside the canvas.
- Fine edges.
- Hair and complex silhouettes.
- Transparent objects where possible.
- Shadows and reflections.
- Low-confidence manual corrections.

Use LaMa or an appropriate compatible inpainting model where available.

Retain OpenCV inpainting as a lightweight fallback.

Do not pretend that a simple rectangular crop is successful AI object separation.

---

# PHASE 6: MAKE ALL IMAGE CONTENT EDITABLE

Every detected element must be convertible into a separate layer.

## Text

- Extract text using OCR.
- Create editable text boxes.
- Preserve original positions.
- Estimate font family, size, weight and color.
- Preserve alignment and rotation.
- Support custom fonts.
- Allow text replacement.
- Reconstruct the background behind removed text.

Clearly distinguish OCR-reconstructed text from actual original text objects.

## Tables

- Detect rows and columns.
- Identify individual cells.
- Extract cell text.
- Reconstruct table borders.
- Allow changing cell dimensions.
- Edit individual cell contents.
- Insert and delete rows and columns.
- Change borders, fills and alignment.

## Forms

- Detect form fields.
- Detect checkboxes and radio buttons.
- Detect labels and instructions.
- Create editable fields.
- Allow moving, resizing and replacing fields.
- Support signatures and stamps.
- Preserve the original layout.

## Logos and signatures

- Extract as transparent objects.
- Preserve edges.
- Preserve proportions.
- Allow recoloring where appropriate.
- Allow replacing and repositioning.
- Preserve the original source object.

## Lines and shapes

- Extract horizontal and vertical lines.
- Detect borders and geometric shapes.
- Reconstruct vector elements where feasible.
- Allow changing stroke, thickness, color and dimensions.

## Photographs and graphics

- Extract independently.
- Support transparent cutouts.
- Crop and replace.
- Adjust image properties.
- Replace image backgrounds.
- Preserve resolution.

---

# PHASE 7: PROFESSIONAL IMAGE EDITING TOOLS

All image documents must have the following capabilities.

### Selection
- Single selection.
- Multi-selection.
- Rectangle selection.
- Freehand lasso.
- Point-based AI selection.
- Select by object category.
- Select all.
- Invert selection.

### Object manipulation
- Move.
- Resize.
- Rotate.
- Flip.
- Crop.
- Duplicate.
- Copy.
- Paste.
- Cut.
- Delete.
- Restore.
- Align.
- Distribute.
- Group.
- Ungroup.

### Layer control
- Show and hide.
- Lock and unlock.
- Rename.
- Reorder.
- Duplicate.
- Delete.
- Merge.
- Extract.
- Group.
- Opacity.
- Transparency.
- Blend modes.

### Background tools
- Remove background.
- Replace background.
- Change background color.
- Restore background.
- Generate transparent background.
- Blur background.
- Crop background.

### Drawing and vector tools
- Pen.
- Bézier paths.
- Freehand drawing.
- Lines.
- Rectangles.
- Circles.
- Polygons.
- Arrows.
- Shapes.
- Signature drawing.

### Text tools
- Add text.
- Edit extracted text.
- Font selection.
- Font size.
- Font color.
- Bold and italic.
- Alignment.
- Spacing.
- Rotation.
- Text boxes.

---

# PHASE 8: PROFESSIONAL CANVAS

Make the editor behave like a professional graphic design studio.

Requirements:

- Smooth pinch-to-zoom.
- Two-finger panning.
- Fit canvas to screen.
- Actual size.
- Zoom percentage.
- Accurate object selection.
- Visible selection boundaries.
- Resize handles.
- Rotation handles.
- Contextual toolbars.
- Layer panel.
- Properties panel.
- Background panel.
- Object thumbnails.
- Rulers.
- Guides.
- Snap-to-grid.
- Alignment guides.
- Professional undo and redo.

A tap on an object must select that object, not the entire page.

A tap on empty space must deselect all.

Support copying and pasting between different image documents and PDF pages.

Allow users to move an extracted object from one document into another.

---

# PHASE 9: IMAGE AND PDF INTEROPERABILITY

Support:

1. Import image into PDF.
2. Export PDF page as image.
3. Copy image objects into PDF.
4. Copy PDF objects into image canvas.
5. Extract PDF images.
6. Export selected layers as PNG.
7. Export transparent objects.
8. Export reconstructed image.
9. Convert image to PDF.
10. Convert multiple images into a multi-page PDF.
11. Combine images and PDFs.
12. Preserve supported image color profiles.

Allow users to create editable compositions from multiple imported images.

---

# PHASE 10: EXPORT QUALITY

Support:

- PNG.
- JPEG.
- WEBP.
- PDF.
- Transparent PNG.
- Original resolution export.
- Custom dimensions.
- High-quality print output.
- Controlled compression.

Preserve:
- Image dimensions.
- Aspect ratio.
- Transparency.
- Supported ICC profiles.
- Color information.
- Image quality.

For PDF export, retain the existing color-preserving PDF architecture.

Do not rasterize original PDF content unnecessarily.

---

# PHASE 11: AGENT COORDINATION

All agents must communicate through the same central orchestration system.

Create a task pipeline:

IMAGE/PDF INPUT
-> DOCUMENT ANALYSIS
-> OCR
-> OBJECT DETECTION
-> SEGMENTATION
-> BACKGROUND ANALYSIS
-> VECTOR AND TABLE RECOGNITION
-> OBJECT RECONSTRUCTION
-> QUALITY CHECK
-> UNIFIED EDITABLE LAYERS
-> EXPORT

Agents must be independently replaceable.

If one AI model is unavailable, use an appropriate fallback.

Do not make one failed model disable the entire editor.

Use confidence scoring and human correction.

Keep model execution local by default.

---

# PHASE 12: PERFORMANCE AND RESOURCE MANAGEMENT

Support large images without application crashes.

Implement:
- Tiled image rendering.
- Thumbnail generation.
- Lazy loading.
- Memory-aware model execution.
- Sequential AI processing.
- Background processing.
- Progress indicators.
- Cancellation.
- Cache management.
- Recovery from interrupted operations.

Do not load every AI model into memory simultaneously.

Provide quality and performance settings.

---

# PHASE 13: TESTING

Test with:

1. Small photographs.
2. High-resolution photographs.
3. Very large panoramic images.
4. Transparent PNGs.
5. Posters.
6. Identity cards.
7. Photographed documents.
8. Tables.
9. Forms.
10. Signatures.
11. Logos.
12. People and group photographs.
13. Complex backgrounds.
14. Multiple overlapping objects.
15. Mixed text and graphics.

Verify that each image can be opened, edited, reconstructed, saved and reopened.

Test all selection, layer, undo and export operations.

---

# FINAL IMPLEMENTATION REQUIREMENTS

This is a real implementation task.

Do not produce only a design proposal.

Do not create fake AI tools.

Do not create empty agent classes that claim to perform processing.

Do not create separate editing engines for images and PDFs.

Reuse existing libraries and systems.

Add new dependencies only where existing tools are insufficient.

Provide exact modified files, dependencies, integration interfaces and testing results.

Keep all unrelated features intact.

The final application must provide a unified professional editing environment where a user can upload either a PDF or a picture, separate its content into independent objects, edit everything that can technically be reconstructed, and export the finished work without unnecessary loss of quality.

Implement in small, testable stages. Do not attempt a destructive whole-project rewrite.
