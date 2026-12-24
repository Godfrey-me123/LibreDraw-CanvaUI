# LIBREDRAW — RESTORE AND DIRECTLY INTEGRATE PADDLEOCR, MOBILESAM AND LAMA INTO THE ANDROID APP

## MAIN OBJECTIVE

We are changing the AI model architecture.

The previous model-management upgrade introduced errors. PaddleOCR, MobileSAM and LaMa have had problems downloading and initializing.

We no longer want ordinary users to manage external model files.

We want the required AI tools, inference implementations and model assets integrated directly into LibreDraw wherever technically and legally possible.

Use the official GitHub implementations as engineering foundations.

Do not simply add links to GitHub repositories. Inspect their actual source code, identify reusable Android-compatible components, integrate them and test the results.

## PHASE 1 — RESTORE THE PREVIOUS WORKING IMPLEMENTATIONS

Before integrating anything:

1. Inspect the current source code and Git history.
2. Identify the last working PaddleOCR implementation.
3. Identify the last working MobileSAM implementation.
4. Identify the last working LaMa implementation.
5. Identify exactly which recent modifications introduced errors.
6. Restore the previous working implementations.
7. Compile and test the restored versions.

Do not rebuild the application.

Do not replace working implementations before understanding their existing architecture.

## PHASE 2 — REMOVE USER-FACING DICTIONARY MANAGEMENT

Remove:
- keys.txt import controls.
- Recognition dictionary upload buttons.
- Recognition dictionary URL import.
- User-facing dictionary installation instructions.
- Any unnecessary manual dictionary management.

PaddleOCR must manage its recognition character mapping internally.

If the recognition implementation requires a character dictionary:
- Bundle the matching dictionary as an application asset.
- Load it automatically.
- Keep it private to the OCR implementation.
- Ensure it matches the exact recognition model version and output classes.

Do not remove the character mapping from the actual recognition decoding process.

Users should only interact with OCR functionality, not its internal supporting files.

## PHASE 3 — INTEGRATE THE OFFICIAL PADDLEOCR ANDROID IMPLEMENTATION

Repository:

https://github.com/PaddlePaddle/PaddleOCR

Android implementation:

https://github.com/PaddlePaddle/PaddleOCR/tree/main/deploy/ppocr-android

Inspect the SDK and identify reusable source files.

Integrate the necessary components into the existing LibreDraw architecture.

Requirements:
- Text detection.
- Text recognition.
- Image preprocessing.
- Text-region cropping.
- Rotation handling.
- Recognition decoding.
- Reading order.
- Text coordinates.
- Confidence information.
- Integration with the existing PDF reconstruction engine.

Bundle compatible detection and recognition model assets where licensing and APK packaging permit.

Do not import the demo application's entire UI or replace LibreDraw navigation.

Reuse the existing ONNX Runtime where compatible.

Keep ML Kit available as an independent fallback if it is already working.

## PHASE 4 — INTEGRATE MOBILESAM DIRECTLY

Official repository:

https://github.com/ChaoningZhang/MobileSAM

Inspect:
- Model architecture.
- Image encoder.
- Prompt encoder.
- Mask decoder.
- ONNX export implementation.
- Preprocessing and postprocessing.
- Point and box prompt support.

Integrate the Android-compatible inference implementation into LibreDraw.

Requirements:
- No manual encoder import.
- No manual decoder import.
- No external model URL configuration for users.
- No repeated model downloads.
- No model-file management screen for users.

Bundle the compatible trained model assets internally where possible.

If the official source only supplies a PyTorch checkpoint, use a reproducible, documented export process to generate compatible ONNX assets during development.

Do not attempt to run the original Python implementation directly inside Android.

Preserve existing Magic Studio functionality.

Support:
- Point selection.
- Box selection.
- Multiple positive and negative points.
- Mask generation.
- Mask refinement.
- Selection editing.
- Transparent object extraction.

Run actual segmentation tests on Android.

## PHASE 5 — INTEGRATE LAMA DIRECTLY

Official repository:

https://github.com/advimman/lama

Inspect:
- Model architecture.
- Pretrained weights.
- Inference pipeline.
- Image preprocessing.
- Mask preprocessing.
- Normalization.
- Output reconstruction.

Also inspect the ONNX conversion reference:

https://huggingface.co/Carve/LaMa-ONNX

Integrate an Android-compatible implementation.

Requirements:
- No manual ONNX import.
- No external model URL configuration for users.
- No user-facing configuration-file management.
- Bundle the required model assets internally where possible.
- Reuse the existing inference runtime.
- Preserve original image coordinates.
- Preserve unselected regions.
- Support large document regions using appropriate tiled or region-based processing.
- Provide preview, accept, reject and undo.

Do not assume all LaMa exports have the same tensor shapes or normalization.

Verify the exact selected model implementation before integrating it.

## PHASE 6 — BUNDLE REQUIRED ASSETS

Create an internal asset architecture for the models.

Example:

app/src/main/assets/ai/
    paddleocr/
    mobilesam/
    lama/

All model files and internal configuration must be versioned and documented.

The application should:
1. Detect bundled model assets.
2. Initialize the required runtime.
3. Validate model compatibility.
4. Run an actual smoke test.
5. Expose the tool only when it is operational.

No ordinary user should have to locate or install individual model files.

If APK size becomes excessive:
- Evaluate Android App Bundle asset packs.
- Evaluate install-time delivery.
- Preserve offline operation after installation.
- Do not silently fall back to manual model imports.

Do not duplicate existing model assets or inference libraries.

## PHASE 7 — PRESERVE GEMINI

Gemini is already integrated.

Keep Gemini for:
- Semantic understanding.
- Scene analysis.
- Object identification.
- Reconstruction reasoning.
- Contextual assistance.

Do not replace Gemini with Ollama, Qwen or another service.

MobileSAM should produce actual segmentation masks.
Gemini should help interpret what the objects represent.

LaMa should perform actual pixel inpainting.

PaddleOCR should extract actual text.

These tools must cooperate through the existing AI processing architecture rather than creating competing orchestrators.

## PHASE 8 — APPLICATION STABILITY

Investigate why the app crashes after running for several minutes.

Check:
- Model initialization.
- ONNX session lifecycle.
- Native memory.
- Large bitmap allocations.
- PDF image decoding.
- Background inference.
- Duplicate model sessions.
- Cache limits.
- Coroutine cancellation.

Load models only when needed and manage their resources safely.

Do not load all large models simultaneously.

Do not disable features to hide crashes.

## PHASE 9 — REAL TESTING

Test the integrated implementations on Android.

PaddleOCR:
- Clear scanned document.
- Low-quality scan.
- Multiple text regions.
- Tables.
- Mixed text and images.

MobileSAM:
- Point selection.
- Box selection.
- Complex object boundaries.
- Objects touching other objects.
- Repeated mask refinement.

LaMa:
- Small object removal.
- Large object removal.
- Text removal.
- Background reconstruction.
- Table and form background preservation.

Also test:
- App restart.
- Offline model operation.
- Large PDFs.
- Repeated inference.
- Memory usage.
- APK installation.

## STRICT EXECUTION RULES

- Restore previous working implementations first.
- Integrate one tool at a time.
- Inspect GitHub source before copying code.
- Preserve original licenses and attribution.
- Do not copy incompatible Python code into Android.
- Do not use fake model assets.
- Do not create placeholder inference.
- Do not remove existing working features.
- Do not replace Gemini.
- Do not introduce unnecessary duplicate runtimes.
- Do not mark a tool ready without real inference.
- Do not claim offline support unless it has been tested offline.

## FINAL DELIVERY

Report:
1. Previous implementation restored.
2. GitHub source components integrated.
3. Exact source files added or modified.
4. Model assets bundled.
5. Total APK/AAB size impact.
6. Licensing and attribution.
7. Real Android inference test results.
8. Memory and crash test results.
9. Final APK build result.

Begin with Phase 1. Do not proceed to integration until restoration has passed its tests.