# Image Editing

## Purpose
Modify image appearance (brightness, contrast, saturation, opacity) and geometry (position, size, rotation, page crop).

## When to Activate
- Adjusting image lighting, making a logo smaller/larger, moving/rotating an image, cropping or rotating a page.

## Execution Workflow
1. Identify the target `elementId` from `get_page_content` or the active selection / most recent `OperationRecord`.
2. Use `adjust_image` for brightness, contrast, or saturation changes.
3. Use `move_resize_element` for position, width, height, or rotation changes.
4. Use `change_opacity` for transparency adjustments.
5. Use `crop_page` or `rotate_page` when the request targets the entire page.

## Validation & Safety
- Keep resized elements within visible page bounds unless explicitly requested otherwise.
- Preserve aspect ratio when the user says "slightly smaller" or "bigger" without specifying separate width/height.
