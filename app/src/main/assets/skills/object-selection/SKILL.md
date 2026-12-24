# Object Selection

## Purpose
Target exact document elements or raster image regions before editing, moving, extracting, or removing them.

## When to Activate
- Selecting a specific text box, image, logo, stamp, signature, or person.
- Preparing a mask using MobileSAM or OpenCV GrabCut via Magic Studio modes.

## Execution Workflow
1. Call `get_page_content` to inspect available element IDs and bounding coordinates.
2. If the target is an existing element, call `select_element` with its `elementId`.
3. For category selections (all images, all text, all shapes), call `select_by_category`.
4. If the target lives inside a flattened raster background, call `run_magic_detect` or switch to the appropriate interactive tool using `set_magic_tool_mode` (point, box, lasso, or mask brush).

## Validation & Safety
- Confirm the selected element ID matches the user's description before deleting or modifying it.
- Never guess coordinates outside the page bounds.
