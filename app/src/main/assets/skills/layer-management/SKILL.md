# Layer Management

## Purpose
Control stacking order (bring to front / send to back / forward / backward), alignment, grouping, locking, duplication, and multi-selection.

## When to Activate
- Moving an object behind/in front of text, aligning elements, centering objects, grouping/ungrouping, locking, or duplicating elements.

## Execution Workflow
1. Call `get_page_content` to confirm current element IDs and z-order.
2. Select the target element(s) via `select_element` or `select_all_elements`.
3. Call `reorder_layer` (`FRONT`, `BACK`, `FORWARD`, `BACKWARD`), `align_selected`, `group_selected`, `ungroup_selected`, `duplicate_element`, or `toggle_lock_selected`.
4. Confirm the updated state to the user.
