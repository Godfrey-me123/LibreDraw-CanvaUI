package com.example.model

data class PdfRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)
    val centerX: Float get() = left + width / 2f
    val centerY: Float get() = top + height / 2f

    fun contains(x: Float, y: Float): Boolean {
        return x in left..right && y in top..bottom
    }

    fun contains(pointX: Float, pointY: Float, tolerance: Float): Boolean {
        return pointX >= left - tolerance && pointX <= right + tolerance &&
               pointY >= top - tolerance && pointY <= bottom + tolerance
    }

    fun offset(dx: Float, dy: Float): PdfRect {
        return PdfRect(left + dx, top + dy, right + dx, bottom + dy)
    }

    fun resized(dLeft: Float, dTop: Float, dRight: Float, dBottom: Float, minSize: Float = 8f): PdfRect {
        val newLeft = (left + dLeft).coerceAtMost(right - minSize)
        val newTop = (top + dTop).coerceAtMost(bottom - minSize)
        val newRight = (right + dRight).coerceAtLeast(newLeft + minSize)
        val newBottom = (bottom + dBottom).coerceAtLeast(newTop + minSize)
        return PdfRect(newLeft, newTop, newRight, newBottom)
    }

    /**
     * Converts UI top-left coordinates to PDF standard bottom-left coordinates.
     */
    fun toPdfCoordinates(pageHeight: Float): PdfRect {
        val pdfBottom = pageHeight - bottom
        val pdfTop = pageHeight - top
        return PdfRect(left, pdfBottom, right, pdfTop)
    }

    companion object {
        fun fromPdfCoordinates(left: Float, pdfBottom: Float, width: Float, height: Float, pageHeight: Float): PdfRect {
            val top = pageHeight - (pdfBottom + height)
            val bottom = top + height
            val right = left + width
            return PdfRect(left, top, right, bottom)
        }

        fun fromLtwh(left: Float, top: Float, width: Float, height: Float): PdfRect {
            return PdfRect(left, top, left + width, top + height)
        }
    }
}

enum class TextAlignment {
    LEFT, CENTER, RIGHT, JUSTIFY
}

enum class ImageFitMode {
    FIT_CENTER, FILL_CROP, STRETCH
}

enum class ShapeType {
    RECTANGLE, ROUNDED_RECT, CIRCLE, LINE, ARROW
}

enum class HandleType {
    NONE,
    TOP_LEFT,
    TOP_CENTER,
    TOP_RIGHT,
    CENTER_RIGHT,
    BOTTOM_RIGHT,
    BOTTOM_CENTER,
    BOTTOM_LEFT,
    CENTER_LEFT,
    ROTATE
}

enum class PageContentClassification {
    NATIVE_EDITABLE,
    FLATTENED_IMAGE,
    MIXED_NATIVE_AND_FLATTENED
}

enum class ElementOrigin {
    NATIVE_PDF,
    RECONSTRUCTED_OCR,
    AI_SEGMENTED,
    AI_INPAINTED,
    VECTOR_RECONSTRUCTED,
    VIRTUAL_OVERLAY,
    IMPORTED
}

enum class LayerCategory(val displayName: String) {
    PAGE("Page"),
    TEXT("Text"),
    IMAGES("Images"),
    PERSON("Person"),
    SIGNATURE("Signature"),
    LOGO("Logo"),
    STAMP("Stamp"),
    VECTOR_GRAPHICS("Vectors"),
    LINE("Line"),
    SHAPES("Shapes"),
    TABLE("Table"),
    TABLE_CELL("Table Cell"),
    FORM_FIELD("Form Field"),
    CHECKBOX("Checkbox"),
    WATERMARK("Watermark"),
    CHART("Chart"),
    BACKGROUND("Background"),
    ANNOTATIONS("Annotations"),
    RECONSTRUCTED("Reconstructed")
}

enum class DocumentSourceType(val displayName: String) {
    PDF("PDF Document"),
    IMAGE("Image Canvas"),
    BLANK_CANVAS("Blank Canvas"),
    IMAGE_COMPOSITION("Image Composition")
}

enum class ImageCanvasSizingMode(val displayName: String, val description: String) {
    ORIGINAL_DIMENSIONS("Original Dimensions", "Keep exact image aspect ratio & natural pixel proportions."),
    AUTO_FIT_DOCUMENT("Auto Document Fit", "Fit cleanly inside a standard Letter/A4 canvas preserving aspect ratio."),
    STANDARD_LETTER("US Letter (612×792 pt)", "Place image proportionally centered on a US Letter canvas."),
    STANDARD_A4("A4 (595×842 pt)", "Place image proportionally centered on an A4 canvas."),
    CUSTOM_SIZE("Custom Size", "User-specified canvas dimensions preserving image aspect ratio.")
}

enum class BlendModeType(val displayName: String) {
    NORMAL("Normal"),
    MULTIPLY("Multiply"),
    SCREEN("Screen"),
    OVERLAY("Overlay"),
    DARKEN("Darken"),
    LIGHTEN("Lighten")
}

enum class ImageExportFormat(val displayName: String, val extension: String, val mimeType: String) {
    PDF("PDF Document", "pdf", "application/pdf"),
    PNG("PNG (Lossless)", "png", "image/png"),
    TRANSPARENT_PNG("Transparent PNG", "png", "image/png"),
    JPEG("JPEG (Photo)", "jpg", "image/jpeg"),
    WEBP("WEBP (Compact)", "webp", "image/webp")
}

enum class EditingStatus {
    ORIGINAL,
    EXTRACTED,
    AI_RECONSTRUCTED,
    USER_MODIFIED,
    MASK_REFINED,
    LOW_CONFIDENCE_REVIEW,
    RESTORED
}

enum class PdfColorSpaceType {
    DEVICE_RGB,
    DEVICE_CMYK,
    DEVICE_GRAY,
    ICC_BASED,
    SEPARATION,
    INDEXED,
    CAL_RGB,
    CAL_GRAY,
    PATTERN,
    UNKNOWN
}

enum class TextRenderCategory(val displayName: String) {
    NATIVE_EDITABLE("Native Editable Text"),
    DECORATIVE_TYPOGRAPHY("Decorative Typography"),
    OUTLINED_VECTOR("Outlined Vector Text"),
    RASTER_EMBEDDED("Raster Embedded Text"),
    LOGO_LIKE_TEXT("Logo-Like Text")
}

data class PdfRenderDiagnostic(
    val pageIndex: Int,
    val totalElementsParsed: Int,
    val clipPathOperationsHandled: Int,
    val colorSpacesDetected: List<String>,
    val invisibleTextLayersPreserved: Int,
    val hairlineRulesPreserved: Int,
    val tablesReconstructed: Int,
    val imagesLazyDecoded: Int,
    val warnings: List<String> = emptyList()
)

enum class PdfExportMode(val displayName: String, val description: String) {
    ORIGINAL_FIDELITY(
        "Original Fidelity",
        "Preserves untouched PDF page streams, color spaces, ICC profiles, output intents, and embedded fonts."
    ),
    EDITABLE_PDF(
        "Editable PDF",
        "Exports all active editable layers, text, shapes, masks, and images as genuine PDF objects."
    ),
    PDF_X4_PRINT(
        "PDF/X-4 Print (Best-Effort)",
        "Preserves output intent metadata & CMYK colors where available and attaches Print Production box tags. Does not guarantee identical physical printer output."
    ),
    HIGH_QUALITY_PRINT(
        "High-Quality Print",
        "Lossless embedded imagery, crisp vector paths, and full transparency preservation for print shops."
    ),
    CONTROLLED_COMPRESSION(
        "Controlled Compression",
        "Applies configurable JPEG compression to newly rendered/modified raster assets while keeping vector text crisp."
    ),
    FLATTENED_FINAL(
        "Flattened Final",
        "Renders each page into a single high-DPI image PDF for distribution where editing should be discouraged."
    )
}

enum class MagicToolMode {
    NONE,
    MAGIC_SELECT,
    MAGIC_GRAB,
    MAGIC_ERASER,
    MAGIC_MASK_BRUSH,
    RECT_SELECT,
    FREEHAND_LASSO,
    POLYGON_LASSO,
    SELECTION_BRUSH,
    CLONE_BRUSH,
    EYEDROPPER,
    FREEHAND_DRAW,
    SIGNATURE_DRAW,
    MEASURE_RULER
}

data class VectorAnchorPoint(
    val xPt: Float,
    val yPt: Float,
    val isCurveControl: Boolean = false
)

enum class BackgroundComplexity {
    SOLID_UNIFORM,
    GRADIENT_OR_TINTED,
    TEXTURED_OR_PHOTO
}

enum class StudioScreen {
    HOME,
    EDITOR
}
