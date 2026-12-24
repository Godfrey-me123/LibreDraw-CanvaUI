# Table & Form Reconstruction

## Purpose
Preserve and recover structured tables, invoices, receipts, and forms during PDF editing and reconstruction.

## When to Activate
- Requests involving tables, rows, columns, cells, borders, forms, invoices, or receipts.

## Execution Workflow
1. Call `get_page_content` to check whether structured `PdfTableElement` objects already exist.
2. If the table is flattened inside a scanned image, run `run_smart_reconstruct` or `run_ocr` to detect cells and recover text.
3. Run `run_visual_diff_qa` after reconstruction to surface any `tableStructureIssues`.

## Validation & Safety
- Report missing grid borders or merged cell ambiguities clearly rather than silently dropping rows.
