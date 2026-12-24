# OCR & Text Recovery

## Purpose
Recover editable text layers from scanned PDFs, screenshots, posters, and flattened documents using PaddleOCR ONNX when ready or Google ML Kit Text Recognition as an automatic offline fallback.

## When to Activate
- The user wants to read, extract, or make editable text inside a scanned or rasterized page.
- A text replacement targets text that is baked into background pixels rather than a native `PdfTextElement`.

## When Not to Activate
- The target text is already an editable native `PdfTextElement`.

## Execution Workflow
1. Check page content via `get_page_content` to confirm whether text is already editable.
2. Call `run_ocr` (or `run_magic_text` when isolating text directly off a raster poster).
3. Inspect the resulting status message to report which engine executed (PaddleOCR or ML Kit).
4. If the user plans to edit the extracted text over a raster background, consider `clean_text_background` after selecting the text element.

## Validation & Failure Handling
- Clearly report when ML Kit fallback was used instead of PaddleOCR.
- If OCR finds no readable text, ask the user to verify page orientation or zoom into the target region rather than guessing text.
