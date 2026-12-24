# Object Removal & Cleanup

## Purpose
Remove unwanted objects, logos, marks, or stamps while preserving nearby content and reconstructing the background cleanly.

## When to Activate
- Removing a stamp, logo, watermark, text block, or unwanted image object.
- Cleaning raster background behind extracted or moved text.

## Execution Workflow
1. Inspect the page with `get_page_content` to see whether the target is an isolated layer or baked into the raster background.
2. If it is a separate element:
   - Confirm no protected elements (like signatures) share the same target ID.
   - Select it (`select_element`) and call `delete_element` (or request confirmation when destructive).
3. If it is baked into a flattened raster image:
   - Activate `set_magic_tool_mode` (`SMART_ERASE` or `MASK_BRUSH`) or call `run_magic_background` / `clean_text_background` when a target element bounds exist.
   - Note whether LaMa ONNX or OpenCV Telea fallback is active.
4. Keep the change undoable and guide the user to review the preview (`accept_preview` / `reject_preview` / `undo_last_action`).

## Safety Restrictions
- Always pair with `signature-and-stamp-preservation` when stamps and signatures are mentioned together.
- Never claim a raster pixel region was erased if no mask or background cleanup tool actually ran.
