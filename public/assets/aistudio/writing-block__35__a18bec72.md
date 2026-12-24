# MASTER DEVELOPMENT PROMPT: LIBREDRAW PDF — PROFESSIONAL AI RECONSTRUCTION AND EDITING SYSTEM

## PROJECT OBJECTIVE

Upgrade the existing LibreDraw PDF Android application into a professional, AI-powered PDF and graphic reconstruction editor.

The primary objective is to reproduce the capabilities of Canva Magic Grab, Magic Eraser and object separation, while providing more precise PDF editing, professional layers, vector editing, background reconstruction and reliable print production.

This is an upgrade to the existing project, NOT a new application.

IMPORTANT:
- Inspect the complete existing source code before changing anything.
- Preserve all existing working features, screens, navigation, document handling and editing logic.
- Do not rebuild the application from scratch.
- Do not replace working components unnecessarily.
- Reuse existing Kotlin, Jetpack Compose, PDFBox, ML Kit and OpenCV implementations where appropriate.
- Make changes modularly, with clear interfaces between engines.
- Do not introduce paid APIs, mandatory cloud AI or subscription dependencies.
- All essential document operations must work offline.

## PHASE 1: COMPLETE ARCHITECTURE AUDIT

Inspect all source files and identify:

1. Existing PDF parsing and rendering.
2. Existing text, image and vector extraction.
3. Existing flattened PDF reconstruction.
4. Existing OCR and image-processing pipelines.
5. Existing background inpainting.
6. Existing layer and group management.
7. Existing canvas selection and manipulation.
8. Existing undo/redo and document state management.
9. Existing PDF export and printing.
10. Existing dependencies, conflicts and unused implementations.

Identify the actual source of truth for every document object and editing operation.

Produce a dependency map and integration plan.

Do not duplicate existing engines.

## PHASE 2: BUILD A MODULAR AI AGENT ARCHITECTURE

Create a central AI Processing Orchestrator.

All specialized agents must communicate through defined interfaces and return a unified reconstruction result.

Create the following independent capabilities:

A. PDF Extraction Agent
- Extract native PDF text.
- Extract images and embedded resources.
- Extract vector paths and drawing operations.
- Extract fonts and color information.
- Detect native PDF layers and annotations.
- Preserve original object coordinates.

B. OCR Agent
- Integrate PaddleOCR using ONNX Runtime.
- Retain ML Kit as a fallback.
- Support multilingual text recognition.
- Detect text regions, paragraphs, tables and individual lines.
- Return accurate bounding boxes and confidence scores.
- Identify text color and orientation where possible.

C. Object Segmentation Agent
- Integrate MobileSAM using an appropriate ONNX model.
- Support point selection, bounding-box selection and automatic segmentation.
- Detect independent foreground objects.
- Separate logos, signatures, stamps, photographs, symbols and other graphics.
- Produce precise alpha masks.
- Preserve original image resolution.
- Support manual mask correction.

D. Vector Recognition Agent
- Detect horizontal and vertical lines.
- Identify rectangles, circles, borders and polygons.
- Extract native PDF paths.
- Detect table borders and decorative elements.
- Reconstruct vector objects where possible.
- Support path editing and anchor points.

E. Background Reconstruction Agent
- Integrate LaMa ONNX where device resources permit.
- Retain OpenCV Telea as a fallback.
- Support solid, gradient, textured and photographic backgrounds.
- Reconstruct areas after object removal.
- Prevent white rectangles, visible seams and damaged neighboring objects.
- Preserve the original background as a recoverable source.

F. Object Classification Agent
- Classify detected objects as text, signature, logo, stamp, image, symbol, shape, line or other.
- Use visual classification and structural information.
- Never assume that an uncertain object has been correctly identified.
- Allow manual correction of classifications.

G. Layout Reconstruction Agent
- Understand document structure.
- Identify relationships between text, images, signatures, logos and tables.
- Preserve relative positions and alignment.
- Identify grouped objects.
- Detect overlapping objects and occlusion.

H. Quality Assurance Agent
- Compare original and reconstructed pages.
- Detect missing objects.
- Detect duplicate objects.
- Check bounding boxes and transparency masks.
- Measure reconstruction confidence.
- Identify color and resolution differences.
- Prevent low-confidence results from being silently accepted.

All agents must use one common processing contract.

Each result must include:
- Unique object ID.
- Object category.
- Page index.
- Original coordinates.
- Reconstructed coordinates.
- Z-index.
- Transparency mask where applicable.
- Confidence score.
- Original source reference.
- Reconstructed asset reference.
- Editing status.
- Recovery information.

Do not allow agents to independently modify the document without going through the central document state manager.

## PHASE 3: CANVA-STYLE MAGIC RECONSTRUCTION

Implement the following operations:

1. Magic Grab — select and extract an object.
2. Magic Eraser — remove an object and reconstruct the background.
3. Magic Text — detect and extract flattened text.
4. Magic Separation — separate independent elements.
5. Magic Background — separate foreground from background.
6. Magic Replace — replace an object while retaining its position and dimensions.
7. Magic Restore — recover the original object.
8. Magic Select — identify an object by clicking anywhere inside it.
9. Magic Detect — automatically detect all suitable objects on a page.

Support:
- Individual object extraction.
- Multiple object extraction.
- Signature extraction.
- Logo extraction.
- Stamp extraction.
- Line and border extraction.
- Transparent PNG object extraction.
- Vector reconstruction where feasible.

Do not claim that original editable content can always be recovered from flattened images. Clearly distinguish extracted native objects from AI-reconstructed objects.

## PHASE 4: UNIFIED OBJECT AND LAYER SYSTEM

Extend the existing PdfElement architecture without breaking compatibility.

Support dedicated object categories:
- Text.
- Image.
- Signature.
- Logo.
- Stamp.
- Vector path.
- Line.
- Shape.
- Table.
- Annotation.
- Background.
- Reconstructed object.

Every object must be independently editable.

Implement:
- Selection.
- Multi-selection.
- Copy and paste.
- Cut and duplicate.
- Delete and restore.
- Lock and unlock.
- Hide and show.
- Rename.
- Reorder.
- Group and ungroup.
- Alignment and distribution.
- Opacity.
- Transparency.
- Rotation.
- Resizing.
- Layer thumbnails.
- Undo and redo.

Maintain the original object relationships and page coordinates.

## PHASE 5: PROFESSIONAL CANVAS AND EDITING TOOLS

Improve the existing canvas.

Requirements:
- Smooth pinch-to-zoom.
- Two-finger pan and zoom.
- Accurate object selection.
- Tap empty space to deselect all.
- Selection handles.
- Rotation handles.
- Resize handles.
- Snap-to-grid.
- Alignment guides.
- Rulers and measurement tools.
- Contextual object toolbar.
- Professional properties panel.
- Independent layer panel.
- Background replacement controls.
- Image crop and mask editing.
- Text and font properties.
- Vector path editing.

Avoid destructive edits.

Maintain a non-destructive editing history and preserve the original source document.

## PHASE 6: PROFESSIONAL PDF COLOR AND PRINT ENGINE

This is a critical requirement.

Audit PdfExporter.kt and PdfPrintDocumentAdapter.kt before modifying them.

The export system must:

1. Preserve untouched original PDF content wherever possible.
2. Avoid rebuilding or rasterizing entire pages unnecessarily.
3. Preserve original color spaces.
4. Preserve embedded ICC profiles.
5. Preserve supported PDF output intents.
6. Preserve CMYK and RGB information.
7. Preserve image resolution.
8. Preserve embedded fonts and supported typography.
9. Preserve vector paths.
10. Preserve transparency and blending.
11. Preserve page geometry and rotation.
12. Preserve supported annotations and metadata.

Provide:
- Original fidelity export.
- Editable PDF export.
- PDF/X-4 print export where technically supported.
- High-quality print export.
- Controlled compression.
- Optional final flattening.

Never silently convert the whole document to RGB.
Never silently reduce image quality.
Never replace original colors with approximate sampled colors.

If the current PDF library cannot preserve a particular feature, investigate a compatible implementation before changing the export architecture.

Do not claim that an output-intent profile guarantees identical physical printer output.

Add export validation that compares original and exported page renderings and checks supported PDF metadata and color properties.

## PHASE 7: LOCAL AI AND DESKTOP AGENT INTEGRATION

Create an optional provider architecture.

Supported candidates:

- PaddleOCR ONNX.
- MobileSAM ONNX.
- LaMa ONNX.
- OpenCV.
- Ollama.
- ComfyUI.
- InvokeAI.
- Open WebUI.

On-device AI must be the default.

Optional desktop services must communicate through authenticated local network APIs.

Provide:
- Provider registration.
- Capability discovery.
- Task routing.
- Model availability checks.
- Resource monitoring.
- Processing queues.
- Cancellation.
- Error recovery.
- Model download management.
- Version compatibility checks.

Do not require all models to remain loaded simultaneously.

Use sequential processing and memory management.

Do not make Open WebUI, Ollama or ComfyUI mandatory for normal PDF editing.

Do not upload documents to external servers without explicit user permission.

## PHASE 8: ADDITIONAL PROFESSIONAL FEATURES

Add:
- Advanced PDF search.
- Find and replace.
- Page extraction and reordering.
- Page duplication.
- Page cropping.
- Page rotation.
- Merge and split.
- Image extraction.
- Font management.
- Custom font import.
- Signature library.
- Stamp library.
- Reusable object library.
- Document comparison.
- Page-by-page preview.
- PDF compression.
- High-resolution export.
- Batch processing.
- Autosave and recovery.
- Project version history.
- Original document restoration.

## PHASE 9: TESTING AND VALIDATION

Create test documents covering:

1. Native editable PDF.
2. Fully flattened scanned PDF.
3. Mixed native and flattened PDF.
4. Photograph-based PDF.
5. Text-heavy document.
6. Signature and stamp document.
7. Document containing logos and graphics.
8. Complex tables and borders.
9. Colored and CMYK documents.
10. Multi-page documents.

For each test:
- Check extraction accuracy.
- Check object separation.
- Check selection accuracy.
- Check reconstructed backgrounds.
- Check text editing.
- Check layer ordering.
- Check transparency.
- Check export fidelity.
- Check print output.
- Check undo and recovery.
- Check performance and memory use.

Test on actual Android devices.

Do not mark a feature complete merely because its UI appears.

## DEVELOPMENT RULES

- Preserve the existing application identity and functionality.
- No unnecessary redesign.
- No wholesale replacement of working source files.
- No dummy AI implementations.
- No fake segmentation.
- No placeholder agents.
- No simulated processing results.
- No mandatory paid services.
- No unexplained loss of existing functionality.
- Keep all original documents recoverable.
- Add proper loading, cancellation, errors and progress feedback.
- Document every new dependency and its license.
- Ensure compatibility with the existing Android project and minimum supported SDK.

## IMPLEMENTATION ORDER

Work in independent, testable stages:

1. Architecture audit.
2. Unified agent interfaces.
3. PDF-native extraction improvements.
4. OCR and document layout.
5. AI segmentation.
6. Background inpainting.
7. Object reconstruction and unified layers.
8. Professional editing tools.
9. Color-preserving PDF export.
10. Printing validation.
11. Optional desktop AI integration.
12. Final performance and compatibility testing.

For each stage:
- Identify exact files to modify.
- Explain the implementation.
- Implement the actual functionality.
- Run relevant tests.
- Fix regressions before continuing.
- Report completed features and remaining limitations.

Do not start a complete application rewrite.

The final result must be a functioning professional PDF reconstruction and editing studio, not simply an OCR application with a layers panel.