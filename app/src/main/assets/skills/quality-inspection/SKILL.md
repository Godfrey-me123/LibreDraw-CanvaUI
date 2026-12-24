# Quality Inspection

## Purpose
Verify the fidelity and integrity of document edits, reconstructions, and object removals.

## When to Activate
- After reconstruction, object removal, stamp cleanup, or when the user asks to review/check/verify quality.

## Execution Workflow
1. Call `get_page_content` to verify expected layers and element counts.
2. Call `run_visual_diff_qa` when a raster background/original comparison exists.
3. Call `check_tool_status` if verifying which local AI models are ready vs falling back.
4. Surface warnings honestly (low confidence, missing regions, signature/stamp warnings, or failed steps).
