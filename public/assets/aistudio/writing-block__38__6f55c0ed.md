# LIBREDRAW PDF — ADVANCED VISUAL INTELLIGENCE AND HIGH-FIDELITY RECONSTRUCTION UPGRADE

## CRITICAL MISSION

Upgrade the existing LibreDraw application to accurately reconstruct flattened PDFs, scanned documents, photographs, posters, identity cards, certificates, forms and graphic designs into independently editable objects.

The existing OCR-based reconstruction is insufficient.

It reads text but frequently loses:
- Signatures.
- Official stamps and seals.
- Logos.
- Original page colors.
- Decorative graphics.
- Original typography.
- Table structures.
- Background designs.
- Object positioning.
- Relationships between different document elements.

The objective is to solve these problems through a coordinated visual AI and document reconstruction architecture.

DO NOT simply add more OCR.

DO NOT rebuild documents from recognized text alone.

DO NOT generate approximate replacement graphics when the original image content can be preserved.

The final reconstructed document must remain visually as close as technically possible to the original.

## 1. AUDIT THE EXISTING IMPLEMENTATION FIRST

Inspect the actual source code and identify:

- FlattenedReconstructionEngine.kt
- BackgroundInpaintingEngine.kt
- PdfParser.kt
- PdfElement.kt
- PdfExporter.kt
- CanvasRenderer.kt
- LayersPanel.kt
- PdfEditorViewModel.kt
- Existing image processing engines.
- Existing Firebase AI integration.
- Existing ML Kit implementation.
- Existing OpenCV implementation.

Specific existing issues to address:

1. ML Kit currently produces reconstructed text-line elements.
2. Helvetica is used as a default reconstructed font.
3. Font weight is partly inferred from text size.
4. Text colors are estimated through pixel sampling.
5. OpenCV contour detection is insufficient for complex tables and graphic layouts.
6. Existing inpainting uses a rectangular region mask in its current implementation.
7. The current pipeline lacks comprehensive recognition and extraction of stamps, signatures and logos.
8. There is no complete scene-understanding and design-relationship reconstruction stage.

Inspect the existing Firebase AI dependency. The project declares firebase-ai and Firebase BOM 35.1.0.

Determine the correct compatible SDK APIs and implement multimodal image understanding through this existing integration where appropriate.

Do not assume the dependency means Gemini is already operational.

## 2. IMPLEMENT A VISUAL UNDERSTANDING ENGINE

Create a new modular VisualUnderstandingEngine.

It must analyse the complete source page before reconstruction begins.

Investigate and integrate the following available systems:

- Qwen3-VL for visual reasoning.
- Firebase AI / Gemini Vision for optional multimodal analysis.
- PaddleOCR-VL for document understanding.
- PP-StructureV3 for layout and table analysis.
- MinerU for complex document parsing.
- Docling for structured document representation.
- Grounding DINO for open-vocabulary object detection.
- SAM 2 for accurate object segmentation.
- LaMa for background reconstruction.
- Existing OpenCV and ML Kit systems as supporting engines.

Reuse compatible existing dependencies.

Do not install all these systems indiscriminately.

Select the best compatible engine for each operation.

Separate mobile inference from optional desktop or LAN-based model execution.

A vision-language model must not be treated as a replacement for pixel segmentation or exact coordinate extraction.

## 3. BUILD A COMPLETE VISUAL SCENE DESCRIPTION

For every uploaded page or image, generate a structured scene representation.

Identify:

A. DOCUMENT STRUCTURE
- Page boundaries.
- Headers and footers.
- Main content regions.
- Columns.
- Paragraphs.
- Sections.
- Tables.
- Form areas.
- Background regions.

B. VISUAL OBJECTS
- People.
- Faces.
- Photographs.
- Logos.
- Signatures.
- Stamps.
- Seals.
- Icons.
- Illustrations.
- Watermarks.
- Decorations.
- Shapes.
- Lines.
- Other visual elements.

C. TEXT
- Individual text lines.
- Paragraphs.
- Headings.
- Captions.
- Labels.
- Text inside tables.
- Text inside shapes.
- Rotated text.

D. DESIGN PROPERTIES
- Original coordinates.
- Width and height.
- Rotation.
- Alignment.
- Layer relationships.
- Overlapping regions.
- Dominant colors.
- Background colors.
- Text colors.
- Borders.
- Transparency.
- Shadows.
- Typography estimates.

Each detection must have:
- Object ID.
- Category.
- Bounding polygon.
- Bounding rectangle.
- Segmentation mask where applicable.
- Confidence score.
- Original pixel reference.
- Relationship to other objects.
- Estimated visual properties.

Use original page coordinates, not coordinates from independently resized model inputs.

Implement coordinate transformations and verify them.

## 4. PRESERVE SIGNATURES, STAMPS AND LOGOS

This is a critical requirement.

Never depend on OCR to preserve these elements.

Create dedicated recognition and extraction workflows.

SIGNATURES:
- Detect handwritten signature regions.
- Extract original signature pixels.
- Generate accurate transparent masks.
- Preserve original ink color.
- Preserve line thickness and shape.
- Preserve rotation and proportions.
- Allow independent movement and resizing.

STAMPS AND SEALS:
- Detect circular, rectangular and irregular stamps.
- Preserve borders, ink, internal text and symbols.
- Preserve stamp colors.
- Preserve transparency and overlapping content.
- Extract complete stamp objects.
- Allow independent editing.

LOGOS:
- Detect graphic logos.
- Preserve original proportions and colors.
- Extract original image content.
- Preserve transparency.
- Reconstruct vector paths only when sufficiently accurate.
- Avoid replacing original logos with AI-generated approximations.

If exact separation is uncertain, retain the original crop as an image object and allow manual mask correction.

Never discard a detected object because OCR cannot recognize it.

## 5. ACCURATE DOCUMENT LAYOUT RECONSTRUCTION

Integrate PaddleOCR-VL and PP-StructureV3.

Investigate MinerU as an additional document reconstruction provider.

Reconstruct:

- Headers.
- Footers.
- Tables.
- Forms.
- Text blocks.
- Paragraphs.
- Columns.
- Captions.
- Borders.
- Charts.
- Diagrams.
- Logos.
- Images.
- Signatures.
- Stamps.

Maintain:
- Original reading order.
- Original alignment.
- Original spacing.
- Original grouping.
- Original object dimensions.
- Original relationships.

Do not reconstruct an entire page as a collection of unrelated OCR text boxes.

## 6. PROFESSIONAL TABLE RECONSTRUCTION

Create a dedicated TableReconstructionEngine.

Detect:

- Table boundaries.
- Rows.
- Columns.
- Individual cells.
- Merged cells.
- Header rows.
- Cell borders.
- Border thickness.
- Cell backgrounds.
- Text inside each cell.
- Alignment.
- Padding.
- Row heights.
- Column widths.

Create a real editable table model.

Do not simply place OCR text over a rectangular table image.

The user must be able to:
- Select individual cells.
- Edit text.
- Change cell sizes.
- Insert and delete rows.
- Insert and delete columns.
- Merge and split cells.
- Change borders.
- Change background colors.
- Reposition the entire table.

Retain the original table image as a recovery reference.

If a table is too complex to reconstruct accurately, preserve its original image and provide controlled cell-level reconstruction rather than silently creating an incorrect table.

## 7. ORIGINAL DESIGN AND COLOR PRESERVATION

Create a dedicated DesignPreservationEngine.

Preserve:
- Background colors.
- Gradients.
- Patterns.
- Colored sections.
- Decorative borders.
- Original logos.
- Image colors.
- Text colors.
- Shadows.
- Transparency.
- Original object positions.
- Original proportions.

Do not assume the background is white.

Do not use average color sampling as the only method of recovering text or background colors.

Use local color analysis, region segmentation, original pixel sampling and PDF-native color extraction.

Preserve original color information wherever possible.

Do not unnecessarily convert source images to a different color space.

For PDF export, preserve supported ICC profiles and output intents.

## 8. NON-DESTRUCTIVE OBJECT EXTRACTION

Create an accurate object extraction workflow.

For every extracted object:

1. Identify its complete region.
2. Generate a segmentation mask.
3. Preserve original pixel content.
4. Create an independent transparent object.
5. Retain its original position.
6. Retain its original dimensions.
7. Record its source coordinates.
8. Record its relationship with surrounding objects.
9. Preserve the original page underneath.
10. Allow undo and recovery.

When an object is removed:

- Use its actual segmentation mask.
- Reconstruct only the missing area.
- Avoid unnecessary changes to neighboring regions.
- Preserve the remaining original pixels.
- Blend reconstructed areas naturally.
- Keep the original source recoverable.

Use LaMa where appropriate, with OpenCV as a fallback.

## 9. POSTER AND GRAPHIC DESIGN RECONSTRUCTION

Create a specialized PosterReconstructionEngine.

It must understand that a poster is a designed composition, not merely a document containing text.

Recognize:
- Main background.
- Secondary background shapes.
- Photographs.
- People.
- Headlines.
- Subheadings.
- Paragraphs.
- Logos.
- Icons.
- Decorative lines.
- Borders.
- Colored panels.
- Text effects.
- Overlapping objects.

Reconstruct these as independent editable layers.

Preserve the original visual arrangement.

Estimate:
- Font family.
- Font weight.
- Font size.
- Text color.
- Line spacing.
- Letter spacing.
- Alignment.
- Text rotation.
- Effects.

When the original font cannot be identified, provide a replacement recommendation and preserve the original text appearance as a recoverable reference.

Do not replace the complete poster background simply to make its text editable.

## 10. MULTI-ENGINE COORDINATION

Create one central VisualProcessingOrchestrator.

It must coordinate:

- Visual understanding.
- OCR.
- Layout analysis.
- Object detection.
- Segmentation.
- Signature and stamp recognition.
- Table reconstruction.
- Background reconstruction.
- Design reconstruction.
- Quality validation.

Every agent must use a common document coordinate system and common object model.

Agents must return structured results.

No agent may independently overwrite the original source document.

Provide:
- Model availability checks.
- Provider selection.
- Fallback engines.
- Processing queues.
- Confidence tracking.
- Error recovery.
- Cancellation.
- Progress reporting.

Use local models as the default where practical.

Allow optional Gemini Vision through Firebase AI, subject to explicit user consent and appropriate API configuration.

Do not send private documents to cloud services without user approval.

## 11. QUALITY ASSURANCE AND ACCURACY GATES

Do not mark a document as successfully reconstructed merely because OCR returned text.

Implement a VisualReconstructionValidator.

Compare the reconstructed result with the original.

Evaluate:

- Missing objects.
- Missing signatures.
- Missing stamps.
- Missing logos.
- Text recognition errors.
- Table structure errors.
- Position differences.
- Color differences.
- Background damage.
- Object overlap.
- Incorrect transparency.
- Typography differences.
- Page geometry differences.

Create confidence scores for individual objects and the overall page.

Use a review state for uncertain results.

Do not silently invent missing information.

Allow users to inspect the original and reconstructed versions side by side.

Allow users to select a failed region and request a more detailed second-pass analysis.

Implement a correction loop:
ANALYSE -> RECONSTRUCT -> COMPARE -> IDENTIFY ERRORS -> CORRECT -> VALIDATE.

## 12. BUILD A REAL ACCURACY TEST SUITE

Create a fixed benchmark dataset containing representative documents:

- Colored certificates.
- Official forms.
- Stamped documents.
- Signed documents.
- Identity cards.
- Posters.
- Flyers.
- Multi-column documents.
- Complex tables.
- Photographed documents.
- Documents with overlapping signatures and text.
- Documents with patterned backgrounds.
- Documents containing logos and photographs.

For each document, preserve a reference image and manually verified object annotations.

Measure:

1. Text recognition accuracy.
2. Object detection precision and recall.
3. Segmentation intersection over union.
4. Table cell detection accuracy.
5. Table structure accuracy.
6. Color difference.
7. Object position error.
8. Missing object rate.
9. Visual similarity.
10. Reconstruction time and memory use.

Do not use AI-generated confidence claims as proof of accuracy.

Compare the actual output against the original source.

Maintain regression tests so future changes cannot silently reduce reconstruction quality.

## 13. IMPLEMENTATION ORDER

Work in these stages:

1. Audit the existing reconstruction failures.
2. Implement visual scene understanding.
3. Integrate the appropriate vision-language provider.
4. Implement document layout recognition.
5. Improve stamp, signature and logo extraction.
6. Implement proper table reconstruction.
7. Improve object segmentation.
8. Improve background reconstruction.
9. Implement design preservation.
10. Implement poster reconstruction.
11. Implement visual quality validation.
12. Integrate everything into the existing layers and canvas.
13. Validate PDF and image exports.

For every stage:
- Identify exact source files.
- Reuse compatible existing implementations.
- Add only necessary dependencies.
- Implement actual functionality.
- Run tests.
- Report results.
- Fix regressions before proceeding.

## FINAL NON-NEGOTIABLE REQUIREMENTS

The application must prioritize accuracy over the number of detected objects.

It must preserve original content whenever possible.

It must never replace signatures, stamps or logos with invented graphics.

It must not destroy original colors or backgrounds.

It must not reconstruct tables as unrelated text boxes.

It must not confuse text recognition with full document reconstruction.

It must not silently accept incorrect layouts.

It must allow users to correct uncertain regions.

It must maintain one unified editing engine for PDFs and pictures.

The finished result should approach the accuracy and editing flexibility of a professional document reconstruction and graphic design system.

Do not claim completion without demonstrating the implementation against the fixed accuracy benchmark.