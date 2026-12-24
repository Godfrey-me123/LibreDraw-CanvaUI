# Document Export & Saving

## Purpose
Save working copies and export polished PDF documents safely without silently overwriting the user's original source file.

## When to Activate
- Saving progress, exporting a PDF, or verifying page order before export.

## Execution Workflow
1. Optionally call `inspect_document` to verify page count and unsaved changes.
2. Call `save_document` to persist the editable working draft.
3. Call `export_pdf` to generate an exported PDF copy.
4. Report the saved/exported outcome honestly based on tool return messages.

## Safety Rules
- Never delete pages before export without explicit user confirmation.
