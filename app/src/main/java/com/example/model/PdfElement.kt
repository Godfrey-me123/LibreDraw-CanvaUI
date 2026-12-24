package com.example.model

import android.graphics.Bitmap
import android.net.Uri
import java.util.UUID

sealed interface PdfElement {
    val id: String
    val pageIndex: Int
    val bounds: PdfRect
    val rotation: Float
    val zIndex: Int
    val isLocked: Boolean
    val isModified: Boolean
    val isDeleted: Boolean
    val name: String
    val isVisible: Boolean
    val opacity: Float
    val groupId: String?
    val origin: ElementOrigin
    val nativeOcgName: String?
    val isAnnotation: Boolean
    val confidenceScore: Float?
    val sourceRef: String?
    val originalRecoveryRef: String?
    val categoryOverride: LayerCategory?
    val editingStatus: EditingStatus
    val colorSpaceType: PdfColorSpaceType
    val cmykComponents: FloatArray?
    val isFlippedH: Boolean
    val isFlippedV: Boolean
    val blendMode: BlendModeType

    val displayName: String
        get() = name.ifBlank {
            when (this) {
                is PdfTextElement -> text.lineSequence().firstOrNull()?.take(28)?.ifBlank { "Text Object" } ?: "Text Object"
                is PdfImageElement -> originalResourceName.ifBlank { "Image Object" }
                is PdfShapeElement -> "${shapeType.name.lowercase().replaceFirstChar { it.uppercase() }} Shape"
                is PdfTableElement -> "Table (${rows}x${cols})"
            }
        }

    val layerCategory: LayerCategory
        get() = categoryOverride ?: when {
            origin == ElementOrigin.RECONSTRUCTED_OCR -> LayerCategory.RECONSTRUCTED
            isAnnotation -> LayerCategory.ANNOTATIONS
            this is PdfImageElement && isBackgroundImage -> LayerCategory.BACKGROUND
            this is PdfTextElement -> LayerCategory.TEXT
            this is PdfImageElement -> LayerCategory.IMAGES
            this is PdfTableElement -> LayerCategory.TABLE
            this is PdfShapeElement && shapeType == ShapeType.LINE -> LayerCategory.LINE
            this is PdfShapeElement && isVectorPath -> LayerCategory.VECTOR_GRAPHICS
            this is PdfShapeElement -> LayerCategory.SHAPES
            else -> LayerCategory.PAGE
        }

    fun copyWith(
        bounds: PdfRect = this.bounds,
        rotation: Float = this.rotation,
        zIndex: Int = this.zIndex,
        isLocked: Boolean = this.isLocked,
        isModified: Boolean = this.isModified,
        isDeleted: Boolean = this.isDeleted,
        name: String = this.name,
        isVisible: Boolean = this.isVisible,
        opacity: Float = this.opacity,
        groupId: String? = this.groupId,
        origin: ElementOrigin = this.origin,
        nativeOcgName: String? = this.nativeOcgName,
        isAnnotation: Boolean = this.isAnnotation,
        confidenceScore: Float? = this.confidenceScore,
        sourceRef: String? = this.sourceRef,
        originalRecoveryRef: String? = this.originalRecoveryRef,
        categoryOverride: LayerCategory? = this.categoryOverride,
        editingStatus: EditingStatus = this.editingStatus,
        colorSpaceType: PdfColorSpaceType = this.colorSpaceType,
        cmykComponents: FloatArray? = this.cmykComponents,
        isFlippedH: Boolean = this.isFlippedH,
        isFlippedV: Boolean = this.isFlippedV,
        blendMode: BlendModeType = this.blendMode
    ): PdfElement
}

data class PdfTextFragment(
    val id: String = UUID.randomUUID().toString(),
    val text: String,
    val bounds: PdfRect,
    val fontFamily: String = "Helvetica",
    val fontSizePt: Float = 12f,
    val isBold: Boolean = false,
    val isItalic: Boolean = false,
    val colorArgb: Long = 0xFF000000
)

data class PdfTextElement(
    override val id: String = UUID.randomUUID().toString(),
    override val pageIndex: Int,
    override val bounds: PdfRect,
    override val rotation: Float = 0f,
    override val zIndex: Int = 0,
    override val isLocked: Boolean = false,
    override val isModified: Boolean = false,
    override val isDeleted: Boolean = false,
    override val name: String = "",
    override val isVisible: Boolean = true,
    override val opacity: Float = 1.0f,
    override val groupId: String? = null,
    override val origin: ElementOrigin = ElementOrigin.NATIVE_PDF,
    override val nativeOcgName: String? = null,
    override val isAnnotation: Boolean = false,
    override val confidenceScore: Float? = null,
    override val sourceRef: String? = null,
    override val originalRecoveryRef: String? = null,
    override val categoryOverride: LayerCategory? = null,
    override val editingStatus: EditingStatus = EditingStatus.ORIGINAL,
    override val colorSpaceType: PdfColorSpaceType = PdfColorSpaceType.DEVICE_RGB,
    override val cmykComponents: FloatArray? = null,
    override val isFlippedH: Boolean = false,
    override val isFlippedV: Boolean = false,
    override val blendMode: BlendModeType = BlendModeType.NORMAL,
    val text: String,
    val originalText: String = text,
    val fontFamily: String = "Helvetica",
    val fontSizePt: Float = 12f,
    val isBold: Boolean = false,
    val isItalic: Boolean = false,
    val isUnderline: Boolean = false,
    val colorArgb: Long = 0xFF000000,
    val alignment: TextAlignment = TextAlignment.LEFT,
    val letterSpacing: Float = 0f,
    val lineSpacingMultiplier: Float = 1.2f,
    val fragments: List<PdfTextFragment> = emptyList(),
    val isConsolidated: Boolean = false,
    val ocrConfidence: Float? = null,
    val renderCategory: TextRenderCategory = TextRenderCategory.NATIVE_EDITABLE,
    val isInvisibleOcrLayer: Boolean = false,
    val isStrokeOnly: Boolean = false,
    val strokeColorArgb: Long? = null,
    val strokeWidthPt: Float = 0f
) : PdfElement {
    override fun copyWith(
        bounds: PdfRect,
        rotation: Float,
        zIndex: Int,
        isLocked: Boolean,
        isModified: Boolean,
        isDeleted: Boolean,
        name: String,
        isVisible: Boolean,
        opacity: Float,
        groupId: String?,
        origin: ElementOrigin,
        nativeOcgName: String?,
        isAnnotation: Boolean,
        confidenceScore: Float?,
        sourceRef: String?,
        originalRecoveryRef: String?,
        categoryOverride: LayerCategory?,
        editingStatus: EditingStatus,
        colorSpaceType: PdfColorSpaceType,
        cmykComponents: FloatArray?,
        isFlippedH: Boolean,
        isFlippedV: Boolean,
        blendMode: BlendModeType
    ): PdfTextElement = copy(
        bounds = bounds,
        rotation = rotation,
        zIndex = zIndex,
        isLocked = isLocked,
        isModified = isModified,
        isDeleted = isDeleted,
        name = name,
        isVisible = isVisible,
        opacity = opacity,
        groupId = groupId,
        origin = origin,
        nativeOcgName = nativeOcgName,
        isAnnotation = isAnnotation,
        confidenceScore = confidenceScore,
        sourceRef = sourceRef,
        originalRecoveryRef = originalRecoveryRef,
        categoryOverride = categoryOverride,
        editingStatus = editingStatus,
        colorSpaceType = colorSpaceType,
        cmykComponents = cmykComponents,
        isFlippedH = isFlippedH,
        isFlippedV = isFlippedV,
        blendMode = blendMode
    )
}

data class PdfImageElement(
    override val id: String = UUID.randomUUID().toString(),
    override val pageIndex: Int,
    override val bounds: PdfRect,
    override val rotation: Float = 0f,
    override val zIndex: Int = 0,
    override val isLocked: Boolean = false,
    override val isModified: Boolean = false,
    override val isDeleted: Boolean = false,
    override val name: String = "",
    override val isVisible: Boolean = true,
    override val opacity: Float = 1.0f,
    override val groupId: String? = null,
    override val origin: ElementOrigin = ElementOrigin.NATIVE_PDF,
    override val nativeOcgName: String? = null,
    override val isAnnotation: Boolean = false,
    override val confidenceScore: Float? = null,
    override val sourceRef: String? = null,
    override val originalRecoveryRef: String? = null,
    override val categoryOverride: LayerCategory? = null,
    override val editingStatus: EditingStatus = EditingStatus.ORIGINAL,
    override val colorSpaceType: PdfColorSpaceType = PdfColorSpaceType.DEVICE_RGB,
    override val cmykComponents: FloatArray? = null,
    override val isFlippedH: Boolean = false,
    override val isFlippedV: Boolean = false,
    override val blendMode: BlendModeType = BlendModeType.NORMAL,
    val originalResourceName: String = "",
    val bitmap: Bitmap? = null,
    val alphaMaskBitmap: Bitmap? = null,
    val localImageUri: Uri? = null,
    val fitMode: ImageFitMode = ImageFitMode.FIT_CENTER,
    val isReplaced: Boolean = false,
    val mimeType: String = "image/png",
    val cropNormalizedRect: PdfRect = PdfRect(0f, 0f, 1f, 1f),
    val preserveAspectRatio: Boolean = true,
    val isBackgroundImage: Boolean = false,
    val originalDpi: Int? = null,
    val compressionType: String = "Lossless",
    val originalXObjectName: String? = null
) : PdfElement {
    override fun copyWith(
        bounds: PdfRect,
        rotation: Float,
        zIndex: Int,
        isLocked: Boolean,
        isModified: Boolean,
        isDeleted: Boolean,
        name: String,
        isVisible: Boolean,
        opacity: Float,
        groupId: String?,
        origin: ElementOrigin,
        nativeOcgName: String?,
        isAnnotation: Boolean,
        confidenceScore: Float?,
        sourceRef: String?,
        originalRecoveryRef: String?,
        categoryOverride: LayerCategory?,
        editingStatus: EditingStatus,
        colorSpaceType: PdfColorSpaceType,
        cmykComponents: FloatArray?,
        isFlippedH: Boolean,
        isFlippedV: Boolean,
        blendMode: BlendModeType
    ): PdfImageElement = copy(
        bounds = bounds,
        rotation = rotation,
        zIndex = zIndex,
        isLocked = isLocked,
        isModified = isModified,
        isDeleted = isDeleted,
        name = name,
        isVisible = isVisible,
        opacity = opacity,
        groupId = groupId,
        origin = origin,
        nativeOcgName = nativeOcgName,
        isAnnotation = isAnnotation,
        confidenceScore = confidenceScore,
        sourceRef = sourceRef,
        originalRecoveryRef = originalRecoveryRef,
        categoryOverride = categoryOverride,
        editingStatus = editingStatus,
        colorSpaceType = colorSpaceType,
        cmykComponents = cmykComponents,
        isFlippedH = isFlippedH,
        isFlippedV = isFlippedV,
        blendMode = blendMode
    )
}

data class PdfShapeElement(
    override val id: String = UUID.randomUUID().toString(),
    override val pageIndex: Int,
    override val bounds: PdfRect,
    override val rotation: Float = 0f,
    override val zIndex: Int = 0,
    override val isLocked: Boolean = false,
    override val isModified: Boolean = false,
    override val isDeleted: Boolean = false,
    override val name: String = "",
    override val isVisible: Boolean = true,
    override val opacity: Float = 1.0f,
    override val groupId: String? = null,
    override val origin: ElementOrigin = ElementOrigin.NATIVE_PDF,
    override val nativeOcgName: String? = null,
    override val isAnnotation: Boolean = false,
    override val confidenceScore: Float? = null,
    override val sourceRef: String? = null,
    override val originalRecoveryRef: String? = null,
    override val categoryOverride: LayerCategory? = null,
    override val editingStatus: EditingStatus = EditingStatus.ORIGINAL,
    override val colorSpaceType: PdfColorSpaceType = PdfColorSpaceType.DEVICE_RGB,
    override val cmykComponents: FloatArray? = null,
    override val isFlippedH: Boolean = false,
    override val isFlippedV: Boolean = false,
    override val blendMode: BlendModeType = BlendModeType.NORMAL,
    val shapeType: ShapeType = ShapeType.RECTANGLE,
    val fillColorArgb: Long? = null,
    val strokeColorArgb: Long = 0xFF000000,
    val strokeWidthPt: Float = 1.5f,
    val isVectorPath: Boolean = false,
    val anchorPoints: List<VectorAnchorPoint> = emptyList(),
    val isClosedPath: Boolean = false,
    val isHairline: Boolean = false,
    val isClippingPath: Boolean = false
) : PdfElement {
    override fun copyWith(
        bounds: PdfRect,
        rotation: Float,
        zIndex: Int,
        isLocked: Boolean,
        isModified: Boolean,
        isDeleted: Boolean,
        name: String,
        isVisible: Boolean,
        opacity: Float,
        groupId: String?,
        origin: ElementOrigin,
        nativeOcgName: String?,
        isAnnotation: Boolean,
        confidenceScore: Float?,
        sourceRef: String?,
        originalRecoveryRef: String?,
        categoryOverride: LayerCategory?,
        editingStatus: EditingStatus,
        colorSpaceType: PdfColorSpaceType,
        cmykComponents: FloatArray?,
        isFlippedH: Boolean,
        isFlippedV: Boolean,
        blendMode: BlendModeType
    ): PdfShapeElement = copy(
        bounds = bounds,
        rotation = rotation,
        zIndex = zIndex,
        isLocked = isLocked,
        isModified = isModified,
        isDeleted = isDeleted,
        name = name,
        isVisible = isVisible,
        opacity = opacity,
        groupId = groupId,
        origin = origin,
        nativeOcgName = nativeOcgName,
        isAnnotation = isAnnotation,
        confidenceScore = confidenceScore,
        sourceRef = sourceRef,
        originalRecoveryRef = originalRecoveryRef,
        categoryOverride = categoryOverride,
        editingStatus = editingStatus,
        colorSpaceType = colorSpaceType,
        cmykComponents = cmykComponents,
        isFlippedH = isFlippedH,
        isFlippedV = isFlippedV,
        blendMode = blendMode
    )
}

data class PdfTableCell(
    val id: String = UUID.randomUUID().toString(),
    val row: Int,
    val col: Int,
    val rowSpan: Int = 1,
    val colSpan: Int = 1,
    val text: String = "",
    val textColorArgb: Long = 0xFF0F172AL,
    val fillColorArgb: Long? = null,
    val alignment: TextAlignment = TextAlignment.LEFT,
    val fontFamily: String = "Sans-Serif",
    val fontSizePt: Float = 10f,
    val isBold: Boolean = false,
    val isItalic: Boolean = false,
    val paddingPt: Float = 4f
)

data class PdfTableElement(
    override val id: String = UUID.randomUUID().toString(),
    override val pageIndex: Int,
    override val bounds: PdfRect,
    override val rotation: Float = 0f,
    override val zIndex: Int = 0,
    override val isLocked: Boolean = false,
    override val isModified: Boolean = false,
    override val isDeleted: Boolean = false,
    override val name: String = "",
    override val isVisible: Boolean = true,
    override val opacity: Float = 1.0f,
    override val groupId: String? = null,
    override val origin: ElementOrigin = ElementOrigin.VECTOR_RECONSTRUCTED,
    override val nativeOcgName: String? = null,
    override val isAnnotation: Boolean = false,
    override val confidenceScore: Float? = null,
    override val sourceRef: String? = null,
    override val originalRecoveryRef: String? = null,
    override val categoryOverride: LayerCategory? = LayerCategory.TABLE,
    override val editingStatus: EditingStatus = EditingStatus.AI_RECONSTRUCTED,
    override val colorSpaceType: PdfColorSpaceType = PdfColorSpaceType.DEVICE_RGB,
    override val cmykComponents: FloatArray? = null,
    override val isFlippedH: Boolean = false,
    override val isFlippedV: Boolean = false,
    override val blendMode: BlendModeType = BlendModeType.NORMAL,
    val rows: Int,
    val cols: Int,
    val colWidthsRatio: List<Float> = List(cols.coerceAtLeast(1)) { 1f / cols.coerceAtLeast(1) },
    val rowHeightsPt: List<Float> = List(rows.coerceAtLeast(1)) { bounds.height / rows.coerceAtLeast(1) },
    val cells: List<PdfTableCell> = emptyList(),
    val borderColorArgb: Long = 0xFF334155L,
    val borderWidthPt: Float = 1.0f,
    val headerRowCount: Int = 1,
    val originalTableCropBitmap: Bitmap? = null,
    val useOriginalCropFallback: Boolean = false
) : PdfElement {

    override fun copyWith(
        bounds: PdfRect,
        rotation: Float,
        zIndex: Int,
        isLocked: Boolean,
        isModified: Boolean,
        isDeleted: Boolean,
        name: String,
        isVisible: Boolean,
        opacity: Float,
        groupId: String?,
        origin: ElementOrigin,
        nativeOcgName: String?,
        isAnnotation: Boolean,
        confidenceScore: Float?,
        sourceRef: String?,
        originalRecoveryRef: String?,
        categoryOverride: LayerCategory?,
        editingStatus: EditingStatus,
        colorSpaceType: PdfColorSpaceType,
        cmykComponents: FloatArray?,
        isFlippedH: Boolean,
        isFlippedV: Boolean,
        blendMode: BlendModeType
    ): PdfTableElement = copy(
        bounds = bounds,
        rotation = rotation,
        zIndex = zIndex,
        isLocked = isLocked,
        isModified = isModified,
        isDeleted = isDeleted,
        name = name,
        isVisible = isVisible,
        opacity = opacity,
        groupId = groupId,
        origin = origin,
        nativeOcgName = nativeOcgName,
        isAnnotation = isAnnotation,
        confidenceScore = confidenceScore,
        sourceRef = sourceRef,
        originalRecoveryRef = originalRecoveryRef,
        categoryOverride = categoryOverride,
        editingStatus = editingStatus,
        colorSpaceType = colorSpaceType,
        cmykComponents = cmykComponents,
        isFlippedH = isFlippedH,
        isFlippedV = isFlippedV,
        blendMode = blendMode
    )

    fun normalizedColWidthsRatio(): List<Float> {
        val safeCols = cols.coerceAtLeast(1)
        val raw = if (colWidthsRatio.size == safeCols) colWidthsRatio else List(safeCols) { 1f / safeCols }
        val sanitized = raw.map { it.coerceAtLeast(0.04f) }
        val sum = sanitized.sum().coerceAtLeast(0.001f)
        return sanitized.map { it / sum }
    }

    fun normalizedRowHeightsPt(): List<Float> {
        val safeRows = rows.coerceAtLeast(1)
        val totalH = bounds.height.coerceAtLeast(safeRows * 12f)
        val raw = if (rowHeightsPt.size == safeRows) rowHeightsPt else List(safeRows) { totalH / safeRows }
        val sanitized = raw.map { it.coerceAtLeast(8f) }
        val sum = sanitized.sum().coerceAtLeast(1f)
        return sanitized.map { (it / sum) * totalH }
    }

    fun coveringCellAt(row: Int, col: Int): PdfTableCell? {
        return cells.firstOrNull { cell ->
            row in cell.row until (cell.row + cell.rowSpan.coerceAtLeast(1)) &&
                col in cell.col until (cell.col + cell.colSpan.coerceAtLeast(1))
        }
    }

    fun isCoveredByMerge(row: Int, col: Int): Boolean {
        return cells.any { cell ->
            (cell.row != row || cell.col != col) &&
                row in cell.row until (cell.row + cell.rowSpan.coerceAtLeast(1)) &&
                col in cell.col until (cell.col + cell.colSpan.coerceAtLeast(1))
        }
    }

    fun cellRectPt(cell: PdfTableCell): PdfRect {
        val colRatios = normalizedColWidthsRatio()
        val rowHeights = normalizedRowHeightsPt()
        val totalW = bounds.width.coerceAtLeast(1f)

        var xLeft = bounds.left
        for (c in 0 until cell.col.coerceIn(0, cols.coerceAtLeast(1))) {
            xLeft += colRatios[c] * totalW
        }
        var xRight = xLeft
        val endCol = (cell.col + cell.colSpan.coerceAtLeast(1)).coerceIn(cell.col + 1, cols.coerceAtLeast(1))
        for (c in cell.col until endCol) {
            xRight += colRatios[c] * totalW
        }

        var yTop = bounds.top
        for (r in 0 until cell.row.coerceIn(0, rows.coerceAtLeast(1))) {
            yTop += rowHeights[r]
        }
        var yBottom = yTop
        val endRow = (cell.row + cell.rowSpan.coerceAtLeast(1)).coerceIn(cell.row + 1, rows.coerceAtLeast(1))
        for (r in cell.row until endRow) {
            yBottom += rowHeights[r]
        }

        return PdfRect(xLeft, yTop, xRight, yBottom)
    }

    fun cellAtPdfPoint(xPt: Float, yPt: Float): PdfTableCell? {
        if (!bounds.contains(xPt, yPt)) return null
        return cells.firstOrNull { cell -> cellRectPt(cell).contains(xPt, yPt) }
    }

    fun updateCellText(row: Int, col: Int, newText: String): PdfTableElement {
        val target = coveringCellAt(row, col) ?: return this
        return copy(
            cells = cells.map { if (it.id == target.id) it.copy(text = newText) else it },
            isModified = true,
            editingStatus = EditingStatus.USER_MODIFIED
        )
    }

    fun updateCellFill(row: Int, col: Int, fillColorArgb: Long?): PdfTableElement {
        val target = coveringCellAt(row, col) ?: return this
        return copy(
            cells = cells.map { if (it.id == target.id) it.copy(fillColorArgb = fillColorArgb) else it },
            isModified = true,
            editingStatus = EditingStatus.USER_MODIFIED
        )
    }

    fun updateCellTextColor(row: Int, col: Int, textColorArgb: Long): PdfTableElement {
        val target = coveringCellAt(row, col) ?: return this
        return copy(
            cells = cells.map { if (it.id == target.id) it.copy(textColorArgb = textColorArgb) else it },
            isModified = true,
            editingStatus = EditingStatus.USER_MODIFIED
        )
    }

    fun updateCellBold(row: Int, col: Int, isBold: Boolean): PdfTableElement {
        val target = coveringCellAt(row, col) ?: return this
        return copy(
            cells = cells.map { if (it.id == target.id) it.copy(isBold = isBold) else it },
            isModified = true,
            editingStatus = EditingStatus.USER_MODIFIED
        )
    }

    fun updateCellAlignment(row: Int, col: Int, alignment: TextAlignment): PdfTableElement {
        val target = coveringCellAt(row, col) ?: return this
        return copy(
            cells = cells.map { if (it.id == target.id) it.copy(alignment = alignment) else it },
            isModified = true,
            editingStatus = EditingStatus.USER_MODIFIED
        )
    }

    fun insertRow(atRow: Int = rows): PdfTableElement {
        val insertIdx = atRow.coerceIn(0, rows)
        val curHeights = normalizedRowHeightsPt().toMutableList()
        val newRowH = (curHeights.average().toFloat()).coerceIn(18f, 48f)
        curHeights.add(insertIdx, newRowH)

        val shifted = cells.map { cell ->
            when {
                cell.row >= insertIdx -> cell.copy(row = cell.row + 1)
                cell.row + cell.rowSpan > insertIdx -> cell.copy(rowSpan = cell.rowSpan + 1)
                else -> cell
            }
        }.toMutableList()

        for (c in 0 until cols) {
            val covered = shifted.any { cell ->
                insertIdx in cell.row until (cell.row + cell.rowSpan) &&
                    c in cell.col until (cell.col + cell.colSpan)
            }
            if (!covered) {
                shifted.add(PdfTableCell(row = insertIdx, col = c))
            }
        }
        val updatedBounds = PdfRect(bounds.left, bounds.top, bounds.right, bounds.bottom + newRowH)
        return copy(
            bounds = updatedBounds,
            rows = rows + 1,
            rowHeightsPt = curHeights,
            cells = shifted.sortedWith(compareBy({ it.row }, { it.col })),
            isModified = true,
            editingStatus = EditingStatus.USER_MODIFIED
        )
    }

    fun deleteRow(targetRow: Int): PdfTableElement {
        if (rows <= 1 || targetRow !in 0 until rows) return this
        val curHeights = normalizedRowHeightsPt().toMutableList()
        val removedH = curHeights.removeAt(targetRow)

        val updatedCells = cells.mapNotNull { cell ->
            when {
                cell.row == targetRow && cell.rowSpan <= 1 -> null
                cell.row == targetRow && cell.rowSpan > 1 -> cell.copy(rowSpan = cell.rowSpan - 1)
                cell.row < targetRow && cell.row + cell.rowSpan > targetRow -> cell.copy(rowSpan = cell.rowSpan - 1)
                cell.row > targetRow -> cell.copy(row = cell.row - 1)
                else -> cell
            }
        }
        val newBottom = (bounds.bottom - removedH).coerceAtLeast(bounds.top + 16f)
        return copy(
            bounds = PdfRect(bounds.left, bounds.top, bounds.right, newBottom),
            rows = rows - 1,
            rowHeightsPt = curHeights,
            cells = updatedCells,
            isModified = true,
            editingStatus = EditingStatus.USER_MODIFIED
        )
    }

    fun insertColumn(atCol: Int = cols): PdfTableElement {
        val insertIdx = atCol.coerceIn(0, cols)
        val ratios = normalizedColWidthsRatio().toMutableList()
        val newColRatio = (1f / (cols + 1)).coerceAtLeast(0.06f)
        ratios.add(insertIdx, newColRatio)
        val sum = ratios.sum().coerceAtLeast(0.01f)
        val normRatios = ratios.map { it / sum }

        val shifted = cells.map { cell ->
            when {
                cell.col >= insertIdx -> cell.copy(col = cell.col + 1)
                cell.col + cell.colSpan > insertIdx -> cell.copy(colSpan = cell.colSpan + 1)
                else -> cell
            }
        }.toMutableList()

        for (r in 0 until rows) {
            val covered = shifted.any { cell ->
                r in cell.row until (cell.row + cell.rowSpan) &&
                    insertIdx in cell.col until (cell.col + cell.colSpan)
            }
            if (!covered) {
                shifted.add(PdfTableCell(row = r, col = insertIdx))
            }
        }
        return copy(
            cols = cols + 1,
            colWidthsRatio = normRatios,
            cells = shifted.sortedWith(compareBy({ it.row }, { it.col })),
            isModified = true,
            editingStatus = EditingStatus.USER_MODIFIED
        )
    }

    fun deleteColumn(targetCol: Int): PdfTableElement {
        if (cols <= 1 || targetCol !in 0 until cols) return this
        val ratios = normalizedColWidthsRatio().toMutableList()
        ratios.removeAt(targetCol)
        val sum = ratios.sum().coerceAtLeast(0.01f)
        val normRatios = ratios.map { it / sum }

        val updatedCells = cells.mapNotNull { cell ->
            when {
                cell.col == targetCol && cell.colSpan <= 1 -> null
                cell.col == targetCol && cell.colSpan > 1 -> cell.copy(colSpan = cell.colSpan - 1)
                cell.col < targetCol && cell.col + cell.colSpan > targetCol -> cell.copy(colSpan = cell.colSpan - 1)
                cell.col > targetCol -> cell.copy(col = cell.col - 1)
                else -> cell
            }
        }
        return copy(
            cols = cols - 1,
            colWidthsRatio = normRatios,
            cells = updatedCells,
            isModified = true,
            editingStatus = EditingStatus.USER_MODIFIED
        )
    }

    fun mergeCellRight(row: Int, col: Int): PdfTableElement {
        val primary = coveringCellAt(row, col) ?: return this
        val neighborCol = primary.col + primary.colSpan
        if (neighborCol >= cols) return this
        val neighbor = coveringCellAt(primary.row, neighborCol) ?: return this
        if (neighbor.id == primary.id || neighbor.row != primary.row || neighbor.rowSpan != primary.rowSpan) return this
        val combinedText = listOf(primary.text.trim(), neighbor.text.trim()).filter { it.isNotEmpty() }.joinToString(" ")
        val updated = primary.copy(colSpan = primary.colSpan + neighbor.colSpan, text = combinedText)
        return copy(
            cells = cells.mapNotNull {
                when (it.id) {
                    primary.id -> updated
                    neighbor.id -> null
                    else -> it
                }
            },
            isModified = true,
            editingStatus = EditingStatus.USER_MODIFIED
        )
    }

    fun mergeCellDown(row: Int, col: Int): PdfTableElement {
        val primary = coveringCellAt(row, col) ?: return this
        val neighborRow = primary.row + primary.rowSpan
        if (neighborRow >= rows) return this
        val neighbor = coveringCellAt(neighborRow, primary.col) ?: return this
        if (neighbor.id == primary.id || neighbor.col != primary.col || neighbor.colSpan != primary.colSpan) return this
        val combinedText = listOf(primary.text.trim(), neighbor.text.trim()).filter { it.isNotEmpty() }.joinToString("\n")
        val updated = primary.copy(rowSpan = primary.rowSpan + neighbor.rowSpan, text = combinedText)
        return copy(
            cells = cells.mapNotNull {
                when (it.id) {
                    primary.id -> updated
                    neighbor.id -> null
                    else -> it
                }
            },
            isModified = true,
            editingStatus = EditingStatus.USER_MODIFIED
        )
    }

    fun splitCell(row: Int, col: Int): PdfTableElement {
        val primary = coveringCellAt(row, col) ?: return this
        if (primary.rowSpan <= 1 && primary.colSpan <= 1) return this
        val mutable = cells.toMutableList()
        val idx = mutable.indexOfFirst { it.id == primary.id }
        if (idx < 0) return this
        mutable[idx] = primary.copy(rowSpan = 1, colSpan = 1)
        for (r in primary.row until primary.row + primary.rowSpan) {
            for (c in primary.col until primary.col + primary.colSpan) {
                if (r == primary.row && c == primary.col) continue
                if (mutable.none { it.row == r && it.col == c }) {
                    mutable.add(
                        PdfTableCell(
                            row = r,
                            col = c,
                            fillColorArgb = primary.fillColorArgb,
                            fontFamily = primary.fontFamily,
                            fontSizePt = primary.fontSizePt,
                            textColorArgb = primary.textColorArgb
                        )
                    )
                }
            }
        }
        return copy(
            cells = mutable.sortedWith(compareBy({ it.row }, { it.col })),
            isModified = true,
            editingStatus = EditingStatus.USER_MODIFIED
        )
    }

    fun resizeColumn(col: Int, deltaRatio: Float): PdfTableElement {
        if (cols <= 1 || col !in 0 until cols - 1) return this
        val ratios = normalizedColWidthsRatio().toMutableList()
        val minR = 0.06f
        val maxShift = (ratios[col + 1] - minR).coerceAtLeast(0f)
        val minShift = -(ratios[col] - minR).coerceAtLeast(0f)
        val clamped = deltaRatio.coerceIn(minShift, maxShift)
        ratios[col] = ratios[col] + clamped
        ratios[col + 1] = ratios[col + 1] - clamped
        return copy(colWidthsRatio = ratios, isModified = true, editingStatus = EditingStatus.USER_MODIFIED)
    }

    fun resizeRow(row: Int, deltaPt: Float): PdfTableElement {
        if (row !in 0 until rows) return this
        val heights = normalizedRowHeightsPt().toMutableList()
        val newH = (heights[row] + deltaPt).coerceIn(12f, 240f)
        val diff = newH - heights[row]
        heights[row] = newH
        return copy(
            bounds = PdfRect(bounds.left, bounds.top, bounds.right, bounds.bottom + diff),
            rowHeightsPt = heights,
            isModified = true,
            editingStatus = EditingStatus.USER_MODIFIED
        )
    }
}

