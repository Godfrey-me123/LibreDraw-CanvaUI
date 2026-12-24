# Text Replacement & Editing

## Purpose
Edit text content, typography, color, alignment, and position on native PDFs and recovered OCR layers without disturbing unrelated elements.

## When to Activate
- Changing a name, number, date, heading, or typo.
- Adding new text labels or changing font size, color, weight, or alignment.

## Execution Workflow
1. Call `get_page_content` (and `search_document` if searching across pages) to locate the exact `elementId`.
2. If the target text is editable:
   - Call `replace_text` with the exact `elementId` and `newText`.
   - Call `format_text` for font size, color hex, bold/italic, or alignment changes.
   - Call `move_resize_element` if repositioning or resizing is requested.
3. If the PDF is flattened/scanned and no matching text element exists:
   - Call `run_ocr` first to recover editable text layers, then inform the user or proceed with replacement after confirming the matched element.
   - Call `clean_text_background` when replacing text sitting on a raster background.

## Validation & Safety
- Never modify unrelated text elements.
- Preserve existing font family, size, and alignment unless the user explicitly asks to change them.
- Verify coordinates remain within the page dimensions.
