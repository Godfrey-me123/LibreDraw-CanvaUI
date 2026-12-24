# Document Repair & Reconstruction

## Purpose
Convert flattened PDFs, scanned documents, and rasterized posters into editable multi-layer LibreDraw documents.

## When to Activate
- The user wants to repair a scan, make a flattened PDF editable, or rebuild a poster/flyer into separate layers.

## Execution Workflow
1. Call `inspect_document` to check whether the page is rasterized or already native vector/text.
2. Call `run_smart_reconstruct` for balanced document repair (OCR + layout + object separation + background cleanup).
3. For poster/graphic layouts with explicit cloud consent, `run_gemini_poster_rebuild` decomposes the scene into typed JSON layers; otherwise use `run_offline_visual_rebuild`.
4. Run `run_visual_diff_qa` after reconstruction to summarize fidelity and missing regions.

## Safety & Validation
- Do not flatten or overwrite the original document.
- Present the resulting layer counts and QA score clearly to the user.
