# Background Removal & Replacement

## Purpose
Remove, recolor, blur, make transparent, or restore the background behind a selected image or the active page.

## When to Activate
- "Remove the background", "make the background transparent", "change background to white/blue", "blur the background", or "restore original background".

## Execution Workflow
1. For subject cutout/removal, call `remove_background` (optionally with `targetColorHex`).
2. To recolor an already-removed background, call `change_removed_bg_color`.
3. To set a solid page backdrop color, call `set_page_bg_color`.
4. To toggle transparency or blur, call `set_transparent_background` or `set_background_blur`.
5. Use `restore_original_background` only with explicit user confirmation because it resets background edits.

## Validation & Safety
- Report clearly whether the action affected the selected element or the entire page background.
