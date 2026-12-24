package com.example.ai

import android.graphics.Bitmap
import android.graphics.Color
import com.example.model.EditingStatus
import com.example.model.ElementOrigin
import com.example.model.LayerCategory
import com.example.model.PdfRect
import com.example.model.PdfTableCell
import com.example.model.PdfTableElement
import com.example.model.TextAlignment
import java.util.UUID
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class TextLineObservation(
    val text: String,
    val boundsPdf: PdfRect,
    val textColorArgb: Long? = null,
    val isBold: Boolean = false,
    val fontSizePt: Float = 10f
)

/**
 * Structured Table Reconstruction Engine.
 * Reconstructs genuine interactive [PdfTableElement] grids with:
 *  - Verified horizontal/vertical grid intersections (luminance + contrast sensitive)
 *  - Merged span inference (rowSpan / colSpan) when interior divider lines are absent
 *  - Cell background fill & border color extraction
 *  - Accurate text binding per cell
 *  - Preserved original table bitmap crop fallback if cell geometry is uncertain
 */
object TableReconstructionEngine {

    fun extractTables(
        sourceBitmap: Bitmap,
        pageIndex: Int,
        pageWidthPt: Float,
        pageHeightPt: Float,
        startZIndex: Int,
        observedTextLines: List<TextLineObservation> = emptyList()
    ): List<ReconstructedObject> {
        val grids = DocumentStructureEngine.detectTableGrids(
            bitmap = sourceBitmap,
            pageWidthPt = pageWidthPt,
            pageHeightPt = pageHeightPt,
            luminanceThreshold = 165
        )
        if (grids.isEmpty()) return emptyList()

        val sx = sourceBitmap.width.toFloat() / pageWidthPt.coerceAtLeast(1f)
        val sy = sourceBitmap.height.toFloat() / pageHeightPt.coerceAtLeast(1f)

        val out = mutableListOf<ReconstructedObject>()
        var z = startZIndex

        grids.forEachIndexed { gIdx, grid ->
            val rows = (grid.rowLinesPdfY.size - 1).coerceAtLeast(1)
            val cols = (grid.colLinesPdfX.size - 1).coerceAtLeast(1)
            val outer = grid.outerBoundsPdf
            if (outer.width < 24f || outer.height < 18f) return@forEachIndexed

            val colWidthsRatio = (0 until cols).map { c ->
                ((grid.colLinesPdfX[c + 1] - grid.colLinesPdfX[c]) / outer.width.coerceAtLeast(1f)).coerceAtLeast(0.04f)
            }
            val rowHeightsPt = (0 until rows).map { r ->
                (grid.rowLinesPdfY[r + 1] - grid.rowLinesPdfY[r]).coerceAtLeast(8f)
            }

            // Estimate border color along outer top grid stroke
            val borderYpx = ((grid.rowLinesPdfY.first() * sy).roundToInt()).coerceIn(0, sourceBitmap.height - 1)
            val borderStartPx = (outer.left * sx).roundToInt().coerceIn(0, sourceBitmap.width - 1)
            val borderEndPx = (outer.right * sx).roundToInt().coerceIn(borderStartPx + 1, sourceBitmap.width)
            val borderSamples = mutableListOf<Int>()
            for (x in borderStartPx until borderEndPx step max(1, (borderEndPx - borderStartPx) / 24)) {
                borderSamples.add(sourceBitmap.getPixel(x, borderYpx))
            }
            val borderColor = if (borderSamples.isNotEmpty()) {
                DesignPreservationEngine.medianRgb(borderSamples)
            } else {
                0xFF334155L
            }

            // Detect which interior vertical/horizontal segments exist so we know merged cells
            val vPresent = Array(rows) { BooleanArray(max(0, cols - 1)) { true } }
            for (r in 0 until rows) {
                val yTopPx = (grid.rowLinesPdfY[r] * sy).roundToInt() + 2
                val yBotPx = (grid.rowLinesPdfY[r + 1] * sy).roundToInt() - 2
                for (c in 0 until cols - 1) {
                    val xMidPx = (grid.colLinesPdfX[c + 1] * sx).roundToInt()
                    vPresent[r][c] = hasLineSegment(sourceBitmap, xMidPx, yTopPx, xMidPx, yBotPx, isHorizontal = false)
                }
            }
            val hPresent = Array(max(0, rows - 1)) { BooleanArray(cols) { true } }
            for (r in 0 until rows - 1) {
                val yMidPx = (grid.rowLinesPdfY[r + 1] * sy).roundToInt()
                for (c in 0 until cols) {
                    val xLeftPx = (grid.colLinesPdfX[c] * sx).roundToInt() + 2
                    val xRightPx = (grid.colLinesPdfX[c + 1] * sx).roundToInt() - 2
                    hPresent[r][c] = hasLineSegment(sourceBitmap, xLeftPx, yMidPx, xRightPx, yMidPx, isHorizontal = true)
                }
            }

            // Build merged-cell coverage matrix
            val covered = Array(rows) { BooleanArray(cols) { false } }
            val cells = mutableListOf<PdfTableCell>()

            for (r in 0 until rows) {
                for (c in 0 until cols) {
                    if (covered[r][c]) continue

                    var colSpan = 1
                    while (c + colSpan < cols && !vPresent[r][c + colSpan - 1] && !covered[r][c + colSpan]) {
                        colSpan++
                    }

                    var rowSpan = 1
                    while (r + rowSpan < rows) {
                        val noHLine = (c until c + colSpan).all { cc -> !hPresent[r + rowSpan - 1][cc] }
                        val freeRow = (c until c + colSpan).all { cc -> !covered[r + rowSpan][cc] }
                        if (noHLine && freeRow) rowSpan++ else break
                    }

                    for (rr in r until r + rowSpan) {
                        for (cc in c until c + colSpan) {
                            covered[rr][cc] = true
                        }
                    }

                    val cellPdf = PdfRect(
                        left = grid.colLinesPdfX[c],
                        top = grid.rowLinesPdfY[r],
                        right = grid.colLinesPdfX[c + colSpan],
                        bottom = grid.rowLinesPdfY[r + rowSpan]
                    )

                    // Sample cell interior fill color & contrasting ink color
                    val fillColor = sampleCellFillColor(sourceBitmap, cellPdf, sx, sy)
                    val matchingLines = observedTextLines.filter { line ->
                        val cx = line.boundsPdf.centerX
                        val cy = line.boundsPdf.centerY
                        cx in (cellPdf.left - 2f)..(cellPdf.right + 2f) &&
                            cy in (cellPdf.top - 2f)..(cellPdf.bottom + 2f)
                    }.sortedWith(compareBy({ it.boundsPdf.top }, { it.boundsPdf.left }))

                    val cellText = matchingLines.joinToString("\n") { it.text.trim() }
                    val dualColor = DesignPreservationEngine.sampleDualModeColors(sourceBitmap, cellPdf, pageWidthPt, pageHeightPt)
                    val resolvedTextColor = matchingLines.firstOrNull()?.textColorArgb ?: dualColor.foregroundColorArgb
                    val resolvedFontPt = matchingLines.firstOrNull()?.fontSizePt ?: (rowHeightsPt[r] * 0.48f).coerceIn(7f, 16f)
                    val resolvedBold = matchingLines.firstOrNull()?.isBold ?: (r == 0)

                    val alignment = resolveCellAlignment(
                        cellText = cellText,
                        matchingLines = matchingLines,
                        cellPdf = cellPdf
                    )

                    cells.add(
                        PdfTableCell(
                            row = r,
                            col = c,
                            rowSpan = rowSpan,
                            colSpan = colSpan,
                            text = cellText,
                            textColorArgb = resolvedTextColor,
                            fillColorArgb = fillColor,
                            alignment = alignment,
                            fontFamily = "Sans-Serif",
                            fontSizePt = resolvedFontPt,
                            isBold = resolvedBold
                        )
                    )
                }
            }

            // Guarantee deterministic row-major reading order across cells
            val orderedCells = cells.sortedWith(compareBy<PdfTableCell> { it.row }.thenBy { it.col })

            val hasBorderContrast = borderSamples.isNotEmpty() &&
                DesignPreservationEngine.rgbDistLong(borderColor, 0xFFFFFFFFL) > 20f
            val confidence = computeTableConfidence(
                rows = rows,
                cols = cols,
                cells = orderedCells,
                hasBorderContrast = hasBorderContrast,
                outerWidthPt = outer.width,
                outerHeightPt = outer.height
            )
            val useCropFallback = confidence < 0.55f

            // Preserve crisp bitmap crop of original table as recovery fallback
            val cropL = (outer.left * sx).roundToInt().coerceIn(0, sourceBitmap.width - 1)
            val cropT = (outer.top * sy).roundToInt().coerceIn(0, sourceBitmap.height - 1)
            val cropW = (outer.width * sx).roundToInt().coerceIn(1, sourceBitmap.width - cropL)
            val cropH = (outer.height * sy).roundToInt().coerceIn(1, sourceBitmap.height - cropT)
            val origCrop = runCatching { Bitmap.createBitmap(sourceBitmap, cropL, cropT, cropW, cropH) }.getOrNull()

            val tableId = UUID.randomUUID().toString()
            val tableElem = PdfTableElement(
                id = tableId,
                pageIndex = pageIndex,
                bounds = outer,
                zIndex = z,
                name = "Table (${rows}×${cols})",
                origin = ElementOrigin.VECTOR_RECONSTRUCTED,
                confidenceScore = confidence,
                categoryOverride = LayerCategory.TABLE,
                editingStatus = EditingStatus.AI_RECONSTRUCTED,
                rows = rows,
                cols = cols,
                colWidthsRatio = colWidthsRatio,
                rowHeightsPt = rowHeightsPt,
                cells = orderedCells,
                borderColorArgb = borderColor,
                borderWidthPt = 1.0f,
                headerRowCount = 1,
                originalTableCropBitmap = origCrop,
                useOriginalCropFallback = useCropFallback
            )

            out.add(
                ReconstructedObject(
                    id = tableId,
                    category = LayerCategory.TABLE,
                    pageIndex = pageIndex,
                    originalCoords = outer,
                    reconstructedCoords = outer,
                    zIndex = z++,
                    confidenceScore = confidence,
                    originalSourceRef = "table_p${pageIndex}_$gIdx",
                    reconstructedAssetRef = "table_${tableId.take(8)}",
                    editingStatus = EditingStatus.AI_RECONSTRUCTED,
                    recoveryInfo = RecoveryInfo(
                        sourcePageIndex = pageIndex,
                        sourceBoundsPt = outer,
                        originalBackgroundSaved = true,
                        engineBackendUsed = "On-Device Structured Table Reconstructor"
                    ),
                    origin = ElementOrigin.VECTOR_RECONSTRUCTED,
                    label = "Table (${rows}×${cols})",
                    extractedBitmap = origCrop,
                    tableElement = tableElem,
                    suggestedGroupKey = "table_p${pageIndex}_$gIdx",
                    needsManualReview = confidence < 0.72f
                )
            )
        }
        return out
    }

    private val NUMERIC_VALUE_REGEX = Regex("^[\\s(+-]*[$€£¥₹]?\\s*\\d[\\d,.]*\\s*%?[\\s)]*$")

    fun isNumericCellValue(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return false
        return NUMERIC_VALUE_REGEX.matches(trimmed)
    }

    fun resolveCellAlignment(
        cellText: String,
        matchingLines: List<TextLineObservation>,
        cellPdf: PdfRect
    ): TextAlignment {
        val first = matchingLines.firstOrNull() ?: return TextAlignment.LEFT
        val cellW = cellPdf.width.coerceAtLeast(1f)
        val relCenter = (first.boundsPdf.centerX - cellPdf.left) / cellW
        val relRight = (cellPdf.right - first.boundsPdf.right) / cellW
        val relLeft = (first.boundsPdf.left - cellPdf.left) / cellW
        val isNarrow = first.boundsPdf.width < cellW * 0.72f

        if (isNumericCellValue(cellText) && relRight < relLeft && relRight <= 0.25f) {
            return TextAlignment.RIGHT
        }
        if (isNarrow && relCenter in 0.35f..0.65f && relLeft > 0.12f && relRight > 0.12f) {
            return TextAlignment.CENTER
        }
        if (isNarrow && relRight <= 0.16f && relLeft > relRight * 1.8f) {
            return TextAlignment.RIGHT
        }
        return TextAlignment.LEFT
    }

    fun computeTableConfidence(
        rows: Int,
        cols: Int,
        cells: List<PdfTableCell>,
        hasBorderContrast: Boolean,
        outerWidthPt: Float,
        outerHeightPt: Float
    ): Float {
        if (rows <= 0 || cols <= 0 || cells.isEmpty()) return 0.35f
        val expectedArea = rows * cols
        val coveredArea = cells.sumOf { (it.rowSpan.coerceAtLeast(1) * it.colSpan.coerceAtLeast(1)) }
        val coverageRatio = coveredArea.toFloat() / expectedArea.toFloat()
        val hasOverlapOrGap = coveredArea != expectedArea
        val mergedCells = cells.count { it.rowSpan > 1 || it.colSpan > 1 }
        val mergedRatio = mergedCells.toFloat() / cells.size.toFloat()

        var score = 0.88f
        if (!hasBorderContrast) score -= 0.18f
        if (hasOverlapOrGap) score -= 0.28f
        if (mergedRatio > 0.6f) score -= 0.22f
        else if (mergedRatio > 0.35f) score -= 0.08f
        if (outerWidthPt < 48f || outerHeightPt < 36f) score -= 0.12f
        if (coverageRatio < 0.9f || coverageRatio > 1.1f) score -= 0.15f
        return score.coerceIn(0.25f, 0.96f)
    }

    private fun hasLineSegment(
        bitmap: Bitmap,
        x0: Int,
        y0: Int,
        x1: Int,
        y1: Int,
        isHorizontal: Boolean
    ): Boolean {
        val w = bitmap.width
        val h = bitmap.height
        val samples = 14
        var edgeHits = 0
        if (isHorizontal) {
            val len = (x1 - x0).coerceAtLeast(1)
            val y = y0.coerceIn(2, h - 3)
            for (i in 0 until samples) {
                val x = (x0 + (len * i) / samples).coerceIn(0, w - 1)
                val center = bitmap.getPixel(x, y)
                val above = bitmap.getPixel(x, (y - 3).coerceAtLeast(0))
                val below = bitmap.getPixel(x, (y + 3).coerceAtMost(h - 1))
                // Either a thin dark/colored stroke contrasting with both above & below, or strong color divider
                if (DesignPreservationEngine.rgbDist(center, (0xFFL shl 24) or (above.toLong() and 0xFFFFFFL)) > 22f &&
                    DesignPreservationEngine.rgbDist(center, (0xFFL shl 24) or (below.toLong() and 0xFFFFFFL)) > 22f
                ) {
                    edgeHits++
                }
            }
        } else {
            val len = (y1 - y0).coerceAtLeast(1)
            val x = x0.coerceIn(2, w - 3)
            for (i in 0 until samples) {
                val y = (y0 + (len * i) / samples).coerceIn(0, h - 1)
                val center = bitmap.getPixel(x, y)
                val left = bitmap.getPixel((x - 3).coerceAtLeast(0), y)
                val right = bitmap.getPixel((x + 3).coerceAtMost(w - 1), y)
                if (DesignPreservationEngine.rgbDist(center, (0xFFL shl 24) or (left.toLong() and 0xFFFFFFL)) > 22f &&
                    DesignPreservationEngine.rgbDist(center, (0xFFL shl 24) or (right.toLong() and 0xFFFFFFL)) > 22f
                ) {
                    edgeHits++
                }
            }
        }
        return edgeHits >= (samples * 0.45f).roundToInt()
    }

    private fun sampleCellFillColor(bitmap: Bitmap, cellPdf: PdfRect, sx: Float, sy: Float): Long? {
        val l = (cellPdf.left * sx).roundToInt().coerceIn(0, bitmap.width - 1)
        val t = (cellPdf.top * sy).roundToInt().coerceIn(0, bitmap.height - 1)
        val r = (cellPdf.right * sx).roundToInt().coerceIn(l + 1, bitmap.width)
        val b = (cellPdf.bottom * sy).roundToInt().coerceIn(t + 1, bitmap.height)
        val insetX = max(2, ((r - l) * 0.12f).roundToInt())
        val insetY = max(2, ((b - t) * 0.15f).roundToInt())
        val il = (l + insetX).coerceAtMost(r - 1)
        val it = (t + insetY).coerceAtMost(b - 1)
        val ir = (r - insetX).coerceAtLeast(il + 1)
        val ib = (b - insetY).coerceAtLeast(it + 1)

        // Sample upper/lower strips of the interior to avoid cell text glyphs
        val bgSamples = mutableListOf<Int>()
        val stepX = max(1, (ir - il) / 10)
        for (x in il until ir step stepX) {
            bgSamples.add(bitmap.getPixel(x, it))
            bgSamples.add(bitmap.getPixel(x, (ib - 1).coerceAtLeast(it)))
        }
        if (bgSamples.isEmpty()) return null
        val med = DesignPreservationEngine.medianRgb(bgSamples)
        // Only emit explicit fill if it is meaningfully tinted/colored (not plain white paper)
        return if (DesignPreservationEngine.rgbDistLong(med, 0xFFFFFFFFL) > 14f) med else null
    }
}
