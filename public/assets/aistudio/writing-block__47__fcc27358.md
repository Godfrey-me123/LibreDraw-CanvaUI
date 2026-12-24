# LIBREDRAW — RESTORE WORKING AI MODELS AND IMPLEMENT AUTOMATIC IN-APP DOWNLOADS

## CRITICAL OBJECTIVE

The latest AI model management upgrade introduced errors.

Restore the previously working implementations of:

1. PaddleOCR
2. MobileSAM
3. LaMa Inpainting

Then implement a reliable in-app model download and installation system.

This is a repair and targeted upgrade, NOT a rebuild.

## PHASE 1 — RESTORE THE PREVIOUS WORKING IMPLEMENTATIONS

Before changing anything:

1. Inspect the current source code and Git history.
2. Identify the exact changes introduced by the recent AI model upgrade.
3. Identify the last known working implementations of PaddleOCR, MobileSAM and LaMa.
4. Compare the previous and current versions.
5. Restore the previous working implementation of these three systems.

Use Git history or the original source versions where available.

Do not restore unrelated application files or remove improvements unrelated to these errors.

Preserve:
- Gemini integration.
- Existing PDF editor.
- Magic Studio.
- Existing model storage architecture where functional.
- Existing AI interfaces.
- Existing working import functionality.
- Existing navigation and UI.

Compile and test the restored implementation before proceeding.

## PHASE 2 — MAKE MODEL DOWNLOADS AVAILABLE INSIDE THE APP

Users must be able to download models directly from LibreDraw.

Add a Download button to each model card.

PaddleOCR:
- Download detection model.
- Download recognition model.
- Download its matching dictionary and configuration.

MobileSAM:
- Download encoder.
- Download matching decoder.
- Download required configuration.

LaMa:
- Download compatible ONNX model.
- Download configuration if required.

The user should not have to manually visit GitHub, Hugging Face or other websites.

When the user clicks Download:

1. Display the actual model name.
2. Display download size where known.
3. Ask for confirmation before downloading large files.
4. Download directly inside the app.
5. Show download progress and percentage.
6. Support cancellation.
7. Support retry after failure.
8. Support resume where the server permits it.
9. Verify file integrity using SHA-256.
10. Validate the model's ONNX metadata.
11. Install into the correct internal model directory.
12. Run a real inference smoke test.
13. Display Ready only after successful inference.

Do not report success before the complete process finishes.

## PHASE 3 — ADD DOWNLOAD ALL

Add a prominent button:

"Download All Recommended AI Models"

When clicked:

1. Show a list of all required model components.
2. Show total estimated download size.
3. Allow the user to confirm.
4. Download components sequentially to manage memory and network usage.
5. Show individual and overall progress.
6. Automatically install each validated component.
7. Continue after recoverable errors.
8. Report which models succeeded and which failed.

Do not repeatedly download files already installed and validated.

Do not replace a working model with a failed or incompatible download.

## PHASE 4 — CENTRAL DOWNLOAD CONFIGURATION

Create a central, versioned remote manifest.

The manifest must define:

- Model ID.
- Version.
- Component name.
- Download URL.
- Expected file size.
- SHA-256 checksum.
- File type.
- Required or optional status.
- Compatible model components.
- ONNX input/output metadata.
- Preprocessing configuration.
- Postprocessing configuration.
- Dictionary and configuration dependencies.
- License and source attribution.

Use verified HTTPS download URLs.

Do not hardcode speculative URLs throughout the application.

The app should be able to receive updated model versions by updating the remote manifest without requiring an APK update, provided the new models remain compatible with the installed inference implementation.

Do not trust remote manifests blindly. Validate their structure and verify downloaded file hashes.

## PHASE 5 — BUNDLE RUNTIMES AND TOOLS DIRECTLY WHERE POSSIBLE

Investigate which dependencies can safely be included in the Android APK or Android App Bundle.

Prioritize:

- ONNX Runtime Android.
- Required OpenCV functionality.
- Existing OCR support.
- Model preprocessing and postprocessing utilities.
- Required dictionaries and lightweight configuration assets.

For large neural network weights:

- Evaluate whether they should be bundled or downloaded.
- Calculate APK/AAB size impact.
- Check Android packaging restrictions.
- Check model licensing.
- Avoid duplicating model files.
- Preserve compatibility with the existing application.

Do not introduce unnecessary AI frameworks or duplicate inference engines.

Gemini must remain the existing semantic AI service.

## PHASE 6 — MODEL-SPECIFIC VALIDATION

### PaddleOCR

Restore the previous working detection and recognition implementation.

Ensure:
- Correct detection model.
- Correct recognition model.
- Matching recognition dictionary.
- Matching preprocessing and decoding.
- Actual text recognition inference.

Do not treat a missing dictionary as a successful installation.

### MobileSAM

Restore the previous working encoder and decoder implementation.

Ensure:
- Compatible encoder and decoder.
- Correct image preprocessing.
- Correct embedding transfer.
- Correct point and box prompts.
- Correct mask decoding.
- Actual segmentation inference.

### LaMa

Restore the previous working inpainting implementation.

Ensure:
- Correct image input.
- Correct mask input.
- Correct dimensions and normalization.
- Correct output reconstruction.
- Original image preservation.
- Actual inpainting inference.

Do not impose new tensor assumptions without checking the restored model implementation.

## PHASE 7 — STABILITY AND MEMORY MANAGEMENT

The application has also been crashing after running for a few minutes.

Investigate and fix:
- Repeated ONNX session creation.
- Unreleased native memory.
- Large bitmap allocations.
- Duplicate model downloads.
- Concurrent inference jobs.
- Unbounded caches.
- PDF image decoding.
- Background coroutine lifecycle.
- Failed model initialization.

Load models on demand and release resources safely.

Do not disable functionality to hide crashes.

## PHASE 8 — TESTING

Test:

1. Restored PaddleOCR.
2. Restored MobileSAM.
3. Restored LaMa.
4. Individual model downloads.
5. Download All.
6. Interrupted download and retry.
7. Existing model detection.
8. Invalid checksum.
9. Incompatible model rejection.
10. Application restart and persistence.
11. Real inference for each model.
12. Large PDF editing while models are installed.
13. Repeated model usage and memory stability.

Build an installable APK and report actual test results.

## STRICT RULES

- Restore first, upgrade second.
- Do not rebuild the app.
- Do not delete unrelated working features.
- Do not replace working models with untested files.
- Do not use fake download progress.
- Do not use fake smoke tests.
- Do not make manual external downloads necessary for ordinary users.
- Do not make Ollama or ComfyUI mandatory.
- Do not create duplicate model management systems.
- Do not mark a model ready merely because its download completed.
- Complete and test each phase before proceeding.

## FINAL REPORT

Provide:
1. Exact restored files.
2. Exact files changed by the failed upgrade.
3. Actual cause of the errors.
4. Download URLs and manifest structure.
5. Model sizes.
6. Bundled versus downloadable dependencies.
7. Actual inference results.
8. Memory stability results.
9. Build and APK result.
10. Remaining blockers.