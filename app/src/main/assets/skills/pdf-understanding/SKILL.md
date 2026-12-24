# PDF Understanding

## Purpose
Inspect the active LibreDraw document and page before planning edits so every operation uses exact element IDs, coordinates, and layer types.

## When to Activate
- The user asks what is on the page, how many pages/elements exist, or requests a structural audit.
- Any edit request that needs to know whether content is native editable vector/text or flattened raster pixels.

## When Not to Activate
- Simple undo/redo or standalone export requests where page layout is unchanged.

## Execution Workflow
1. Call `inspect_document` to check page count, document title, current page dimensions, and scanned/raster status.
2. Call `get_page_content` to list editable text elements, images, shapes, tables, coordinates, and z-order.
3. If the user asks about specific text, call `search_document`.
4. If the page is rasterized with no editable text elements, note that OCR (`run_ocr`) is required before native text replacement.

## Validation & Safety
- Never invent element IDs or coordinates; cite only values returned by the tool registry.
- Report whether a page is editable native PDF or flattened raster before changing text.
