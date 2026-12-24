# Signature & Stamp Preservation

## Purpose
Prevent accidental deletion or masking of legal signatures, initials, seals, or official stamps during document cleanup or object removal.

## When to Activate
- Any request mentioning signatures, stamps, seals, or preserving specific regions while erasing nearby elements.

## Execution Workflow
1. Call `get_page_content` to locate any `SIGNATURE` or `STAMP` elements and record their bounding boxes.
2. When the user says "preserve the signature" (or "keep the stamp"), verify the protected element's bounds do NOT overlap the planned removal target.
3. If overlap exists or the page is flattened without separated layers, stop before destructive deletion and advise using interactive mask refinement (`set_magic_tool_mode` -> `MASK_BRUSH`) or locking the protected layer (`toggle_lock_selected`).
4. Run `run_visual_diff_qa` afterward if available to check for missing signature/stamp warnings.

## Safety Rules
- Never delete a signature element unless the user explicitly asks to delete that exact signature AND confirms the destructive action.
