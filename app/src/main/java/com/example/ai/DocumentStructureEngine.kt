package com.example.ai

import android.graphics.Bitmap
import android.graphics.Color
import com.example.model.EditingStatus
import com.example.model.ElementOrigin
import com.example.model.LayerCategory
import com.example.model.PdfElement
import com.example.model.PdfRect
import com.example.model.PdfShapeElement
import com.example.model.PdfTextElement
import com.example.model.ShapeType
import com.example.pdf.BackgroundInpaintingEngine
import org.opencv.android.Utils
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class BackgroundRegionSummary(
    val dominantColorArgb: Long,
    val hasTransparentRegions: Boolean,
    val transparentRatio: Float,
    val topBandKind: String,
    val bottomBandKind: String,
    val foregroundCoverageRatio: Float,
    val summary: String
)

data class PersonHeuristicCue(
    val matchesPersonSilhouette: Boolean,
    val confidence: Float,
    val reasoning: String
)

data class DetectedTableGrid(
    val outerBoundsPdf: PdfRect,
    val rowLinesPdfY: List<Float>,
    val colLinesPdfX: List<Float>,
    val cellBoundsPdf: List<PdfRect>
)

/**
 * On-device structural document & scene analyzer.
 * Provides deterministic, zero-hallucination engines for:
 *  - Table grid & cell detection via horizontal/vertical ink projections
 *  - Form field / checkbox / radio outline detection
 *  - Background region analysis (transparent, sky/gradient top, floor/ground bottom)
 *  - Person / upper-body visual silhouette heuristic (NO face ID / identity claims)
 *  - Watermark text detection
 *  - Background blur (OpenCV GaussianBlur with pure-Kotlin separable box-blur fallback)
 */
object DocumentStructureEngine {

    /**
     * Detects rectangular table grids and individual cells using horizontal & vertical ink lines.
     * Returns an empty list if no real grid (>= 2 horizontal and >= 2 vertical intersecting lines) exists.
     */
    fun detectTableGrids(
        bitmap: Bitmap,
        pageWidthPt: Float,
        pageHeightPt: Float,
        luminanceThreshold: Int = 145
    ): List<DetectedTableGrid> {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 24 || h < 24) return emptyList()

        // Downsample very large bitmaps for fast projection scanning
        val maxDim = 600
        val scale = if (max(w, h) > maxDim) maxDim.toFloat() / max(w, h).toFloat() else 1f
        val sw = (w * scale).roundToInt().coerceAtLeast(16)
        val sh = (h * scale).roundToInt().coerceAtLeast(16)
        val work = if (scale < 1f) Bitmap.createScaledBitmap(bitmap, sw, sh, true) else bitmap

        val pixels = IntArray(sw * sh)
        work.getPixels(pixels, 0, sw, 0, 0, sw, sh)
        if (work !== bitmap) work.recycle()

        fun isDark(px: Int): Boolean {
            val a = Color.alpha(px)
            if (a < 80) return false
            val lum = (Color.red(px) * 299 + Color.green(px) * 587 + Color.blue(px) * 114) / 1000
            return lum < luminanceThreshold
        }

        // Compute longest contiguous dark run ratio per row and per column
        val rowDarkFrac = FloatArray(sh)
        val rowMinX = IntArray(sh) { sw }
        val rowMaxX = IntArray(sh) { -1 }
        for (y in 0 until sh) {
            var count = 0
            var longest = 0
            var cur = 0
            val offset = y * sw
            for (x in 0 until sw) {
                if (isDark(pixels[offset + x])) {
                    count++
                    cur++
                    if (cur > longest) longest = cur
                    if (x < rowMinX[y]) rowMinX[y] = x
                    if (x > rowMaxX[y]) rowMaxX[y] = x
                } else {
                    cur = 0
                }
            }
            // Require both significant dark ratio and a contiguous horizontal stroke
            rowDarkFrac[y] = if (longest >= sw * 0.25f) count.toFloat() / sw else 0f
        }

        val colDarkFrac = FloatArray(sw)
        val colMinY = IntArray(sw) { sh }
        val colMaxY = IntArray(sw) { -1 }
        for (x in 0 until sw) {
            var count = 0
            var longest = 0
            var cur = 0
            for (y in 0 until sh) {
                if (isDark(pixels[y * sw + x])) {
                    count++
                    cur++
                    if (cur > longest) longest = cur
                    if (y < colMinY[x]) colMinY[x] = y
                    if (y > colMaxY[x]) colMaxY[x] = y
                } else {
                    cur = 0
                }
            }
            colDarkFrac[x] = if (longest >= sh * 0.16f) count.toFloat() / sh else 0f
        }

        val rawH = (0 until sh).filter { rowDarkFrac[it] >= 0.25f }
        val rawV = (0 until sw).filter { colDarkFrac[it] >= 0.16f }

        val hLines = clusterIndices(rawH, maxGap = (sh * 0.015f).roundToInt().coerceAtLeast(3))
        val vLines = clusterIndices(rawV, maxGap = (sw * 0.015f).roundToInt().coerceAtLeast(3))

        if (hLines.size < 2 || vLines.size < 2) return emptyList()

        // Filter lines that actually intersect each other's span
        val topLine = hLines.first()
        val bottomLine = hLines.last()
        val leftLine = vLines.first()
        val rightLine = vLines.last()

        val validV = vLines.filter { vx ->
            val spanTop = (max(0, vx - 2)..min(sw - 1, vx + 2)).minOf { colMinY[it] }
            val spanBot = (max(0, vx - 2)..min(sw - 1, vx + 2)).maxOf { colMaxY[it] }
            spanTop <= bottomLine && spanBot >= topLine && (spanBot - spanTop) >= (bottomLine - topLine) * 0.45f
        }
        val validH = hLines.filter { hy ->
            val spanL = (max(0, hy - 2)..min(sh - 1, hy + 2)).minOf { rowMinX[it] }
            val spanR = (max(0, hy - 2)..min(sh - 1, hy + 2)).maxOf { rowMaxX[it] }
            spanL <= rightLine && spanR >= leftLine && (spanR - spanL) >= (rightLine - leftLine) * 0.45f
        }

        if (validH.size < 2 || validV.size < 2) return emptyList()
        val rowCount = validH.size - 1
        val colCount = validV.size - 1
        if (rowCount * colCount < 2) return emptyList()

        val sx = pageWidthPt / sw.toFloat()
        val sy = pageHeightPt / sh.toFloat()
        val hPdf = validH.map { it * sy }
        val vPdf = validV.map { it * sx }

        val outer = PdfRect(vPdf.first(), hPdf.first(), vPdf.last(), hPdf.last())
        val cells = mutableListOf<PdfRect>()
        for (r in 0 until rowCount) {
            for (c in 0 until colCount) {
                val cell = PdfRect(vPdf[c], hPdf[r], vPdf[c + 1], hPdf[r + 1])
                if (cell.width >= 6f && cell.height >= 6f) {
                    cells.add(cell)
                }
            }
        }
        return if (cells.isNotEmpty()) listOf(DetectedTableGrid(outer, hPdf, vPdf, cells)) else emptyList()
    }

    /**
     * Converts detected table grids into unified ReconstructedObjects (outer TABLE + inner TABLE_CELLs).
     */
    fun detectTableObjects(
        bitmap: Bitmap,
        pageIndex: Int,
        pageWidthPt: Float,
        pageHeightPt: Float,
        startZIndex: Int
    ): List<ReconstructedObject> {
        val grids = detectTableGrids(bitmap, pageWidthPt, pageHeightPt)
        if (grids.isEmpty()) return emptyList()
        val out = mutableListOf<ReconstructedObject>()
        var z = startZIndex
        grids.forEachIndexed { gIdx, grid ->
            val rows = (grid.rowLinesPdfY.size - 1).coerceAtLeast(1)
            val cols = (grid.colLinesPdfX.size - 1).coerceAtLeast(1)
            val groupKey = "table_${pageIndex}_$gIdx"
            val tableId = UUID.randomUUID().toString()
            out.add(
                ReconstructedObject(
                    id = tableId,
                    category = LayerCategory.TABLE,
                    pageIndex = pageIndex,
                    originalCoords = grid.outerBoundsPdf,
                    reconstructedCoords = grid.outerBoundsPdf,
                    zIndex = z++,
                    confidenceScore = 0.84f,
                    originalSourceRef = "struct_table_p${pageIndex}_$gIdx",
                    reconstructedAssetRef = "table_${tableId.take(8)}",
                    editingStatus = EditingStatus.AI_RECONSTRUCTED,
                    recoveryInfo = RecoveryInfo(
                        sourcePageIndex = pageIndex,
                        sourceBoundsPt = grid.outerBoundsPdf,
                        originalBackgroundSaved = true,
                        engineBackendUsed = "On-Device Projection Table Detector"
                    ),
                    origin = ElementOrigin.VECTOR_RECONSTRUCTED,
                    label = "Table (${rows}×${cols})",
                    shapeElement = PdfShapeElement(
                        id = tableId,
                        pageIndex = pageIndex,
                        bounds = grid.outerBoundsPdf,
                        zIndex = z - 1,
                        name = "Table (${rows}×${cols})",
                        origin = ElementOrigin.VECTOR_RECONSTRUCTED,
                        categoryOverride = LayerCategory.TABLE,
                        editingStatus = EditingStatus.AI_RECONSTRUCTED,
                        shapeType = ShapeType.RECTANGLE,
                        fillColorArgb = null,
                        strokeColorArgb = 0xFF1E293B,
                        strokeWidthPt = 1.2f,
                        isVectorPath = true
                    ),
                    suggestedGroupKey = groupKey,
                    needsManualReview = false
                )
            )
            // Limit cell objects emitted per table to avoid flooding layer tree on massive spreadsheets
            grid.cellBoundsPdf.take(48).forEachIndexed { cIdx, cellRect ->
                val cid = UUID.randomUUID().toString()
                out.add(
                    ReconstructedObject(
                        id = cid,
                        category = LayerCategory.TABLE_CELL,
                        pageIndex = pageIndex,
                        originalCoords = cellRect,
                        reconstructedCoords = cellRect,
                        zIndex = z++,
                        confidenceScore = 0.78f,
                        originalSourceRef = "struct_cell_p${pageIndex}_${gIdx}_$cIdx",
                        reconstructedAssetRef = "cell_${cid.take(8)}",
                        editingStatus = EditingStatus.AI_RECONSTRUCTED,
                        recoveryInfo = RecoveryInfo(
                            sourcePageIndex = pageIndex,
                            sourceBoundsPt = cellRect,
                            originalBackgroundSaved = true,
                            engineBackendUsed = "On-Device Projection Table Detector"
                        ),
                        origin = ElementOrigin.VECTOR_RECONSTRUCTED,
                        label = "Cell ${cIdx + 1}",
                        shapeElement = PdfShapeElement(
                            id = cid,
                            pageIndex = pageIndex,
                            bounds = cellRect,
                            zIndex = z - 1,
                            name = "Cell ${cIdx + 1}",
                            origin = ElementOrigin.VECTOR_RECONSTRUCTED,
                            categoryOverride = LayerCategory.TABLE_CELL,
                            editingStatus = EditingStatus.AI_RECONSTRUCTED,
                            shapeType = ShapeType.RECTANGLE,
                            fillColorArgb = null,
                            strokeColorArgb = 0xFF64748B,
                            strokeWidthPt = 0.7f,
                            isVectorPath = true
                        ),
                        suggestedGroupKey = groupKey,
                        needsManualReview = false
                    )
                )
            }
        }
        return out
    }

    /**
     * Detects hollow square checkboxes, compact radio circles, and horizontal underscore form fields.
     */
    fun detectFormFields(
        bitmap: Bitmap,
        pageIndex: Int,
        pageWidthPt: Float,
        pageHeightPt: Float,
        startZIndex: Int,
        luminanceThreshold: Int = 155
    ): List<ReconstructedObject> {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 24 || h < 24) return emptyList()

        val maxDim = 420
        val scale = if (max(w, h) > maxDim) maxDim.toFloat() / max(w, h).toFloat() else 1f
        val sw = (w * scale).roundToInt().coerceAtLeast(16)
        val sh = (h * scale).roundToInt().coerceAtLeast(16)
        val work = if (scale < 1f) Bitmap.createScaledBitmap(bitmap, sw, sh, true) else bitmap

        val pixels = IntArray(sw * sh)
        work.getPixels(pixels, 0, sw, 0, 0, sw, sh)
        if (work !== bitmap) work.recycle()

        val dark = BooleanArray(sw * sh)
        for (i in pixels.indices) {
            val px = pixels[i]
            val a = Color.alpha(px)
            if (a >= 80) {
                val lum = (Color.red(px) * 299 + Color.green(px) * 587 + Color.blue(px) * 114) / 1000
                dark[i] = lum < luminanceThreshold
            }
        }

        val visited = BooleanArray(sw * sh)
        val results = mutableListOf<ReconstructedObject>()
        var z = startZIndex
        val sx = pageWidthPt / sw.toFloat()
        val sy = pageHeightPt / sh.toFloat()

        val queueX = IntArray(sw * sh)
        val queueY = IntArray(sw * sh)

        for (y in 1 until sh - 1) {
            for (x in 1 until sw - 1) {
                val idx = y * sw + x
                if (!dark[idx] || visited[idx]) continue

                var head = 0
                var tail = 0
                queueX[tail] = x
                queueY[tail] = y
                tail++
                visited[idx] = true

                var minX = x; var maxX = x
                var minY = y; var maxY = y
                var pixelCount = 0

                while (head < tail) {
                    val cx = queueX[head]
                    val cy = queueY[head]
                    head++
                    pixelCount++
                    if (cx < minX) minX = cx
                    if (cx > maxX) maxX = cx
                    if (cy < minY) minY = cy
                    if (cy > maxY) maxY = cy

                    for (dy in -1..1) {
                        val ny = cy + dy
                        if (ny < 0 || ny >= sh) continue
                        for (dx in -1..1) {
                            if (dx == 0 && dy == 0) continue
                            val nx = cx + dx
                            if (nx < 0 || nx >= sw) continue
                            val nIdx = ny * sw + nx
                            if (dark[nIdx] && !visited[nIdx]) {
                                visited[nIdx] = true
                                queueX[tail] = nx
                                queueY[tail] = ny
                                tail++
                            }
                        }
                    }
                }

                val bw = maxX - minX + 1
                val bh = maxY - minY + 1
                val boxArea = (bw * bh).coerceAtLeast(1)
                val fillRatio = pixelCount.toFloat() / boxArea.toFloat()
                val aspect = bw.toFloat() / bh.toFloat()

                // Compute interior emptiness to distinguish hollow checkboxes / radio buttons from solid dots
                val innerL = minX + (bw * 0.28f).roundToInt()
                val innerR = maxX - (bw * 0.28f).roundToInt()
                val innerT = minY + (bh * 0.28f).roundToInt()
                val innerB = maxY - (bh * 0.28f).roundToInt()
                var innerTotal = 0
                var innerDark = 0
                if (innerR >= innerL && innerB >= innerT) {
                    for (iy in innerT..innerB) {
                        for (ix in innerL..innerR) {
                            innerTotal++
                            if (dark[iy * sw + ix]) innerDark++
                        }
                    }
                }
                val interiorDarkFrac = if (innerTotal > 0) innerDark.toFloat() / innerTotal else 1f

                val pdfBounds = PdfRect(minX * sx, minY * sy, (maxX + 1) * sx, (maxY + 1) * sy)

                // A. Hollow square checkbox or circular radio button
                if (bw in 8..38 && bh in 8..38 && aspect in 0.72f..1.35f && fillRatio in 0.14f..0.62f && interiorDarkFrac < 0.30f) {
                    // Check corner occupancy to separate squares from circles
                    val cornerHits = listOf(
                        dark[minY * sw + minX],
                        dark[minY * sw + maxX],
                        dark[maxY * sw + minX],
                        dark[maxY * sw + maxX]
                    ).count { it }
                    val isCircle = cornerHits <= 1
                    val category = if (isCircle) LayerCategory.FORM_FIELD else LayerCategory.CHECKBOX
                    val label = if (isCircle) "Radio Button" else "Checkbox"
                    val id = UUID.randomUUID().toString()
                    results.add(
                        ReconstructedObject(
                            id = id,
                            category = category,
                            pageIndex = pageIndex,
                            originalCoords = pdfBounds,
                            reconstructedCoords = pdfBounds,
                            zIndex = z++,
                            confidenceScore = 0.74f,
                            originalSourceRef = "struct_form_p${pageIndex}_${results.size}",
                            reconstructedAssetRef = "form_${id.take(8)}",
                            editingStatus = EditingStatus.AI_RECONSTRUCTED,
                            recoveryInfo = RecoveryInfo(
                                sourcePageIndex = pageIndex,
                                sourceBoundsPt = pdfBounds,
                                originalBackgroundSaved = true,
                                engineBackendUsed = "On-Device Form Geometry Detector"
                            ),
                            origin = ElementOrigin.VECTOR_RECONSTRUCTED,
                            label = label,
                            shapeElement = PdfShapeElement(
                                id = id,
                                pageIndex = pageIndex,
                                bounds = pdfBounds,
                                zIndex = z - 1,
                                name = label,
                                origin = ElementOrigin.VECTOR_RECONSTRUCTED,
                                categoryOverride = category,
                                editingStatus = EditingStatus.AI_RECONSTRUCTED,
                                shapeType = if (isCircle) ShapeType.CIRCLE else ShapeType.RECTANGLE,
                                fillColorArgb = null,
                                strokeColorArgb = 0xFF334155,
                                strokeWidthPt = 1.0f,
                                isVectorPath = true
                            ),
                            needsManualReview = false
                        )
                    )
                }
                // B. Underscore / blank form input line
                else if (bw >= sw * 0.14f && bh in 1..6 && aspect >= 10f && fillRatio >= 0.70f) {
                    val lineBounds = PdfRect(minX * sx, (minY - 8).coerceAtLeast(0) * sy, (maxX + 1) * sx, (maxY + 2).coerceAtMost(sh) * sy)
                    val id = UUID.randomUUID().toString()
                    results.add(
                        ReconstructedObject(
                            id = id,
                            category = LayerCategory.FORM_FIELD,
                            pageIndex = pageIndex,
                            originalCoords = lineBounds,
                            reconstructedCoords = lineBounds,
                            zIndex = z++,
                            confidenceScore = 0.68f,
                            originalSourceRef = "struct_field_p${pageIndex}_${results.size}",
                            reconstructedAssetRef = "field_${id.take(8)}",
                            editingStatus = EditingStatus.LOW_CONFIDENCE_REVIEW,
                            recoveryInfo = RecoveryInfo(
                                sourcePageIndex = pageIndex,
                                sourceBoundsPt = lineBounds,
                                originalBackgroundSaved = true,
                                engineBackendUsed = "On-Device Form Geometry Detector"
                            ),
                            origin = ElementOrigin.VECTOR_RECONSTRUCTED,
                            label = "Form Line",
                            shapeElement = PdfShapeElement(
                                id = id,
                                pageIndex = pageIndex,
                                bounds = lineBounds,
                                zIndex = z - 1,
                                name = "Form Line",
                                origin = ElementOrigin.VECTOR_RECONSTRUCTED,
                                categoryOverride = LayerCategory.FORM_FIELD,
                                editingStatus = EditingStatus.LOW_CONFIDENCE_REVIEW,
                                shapeType = ShapeType.LINE,
                                fillColorArgb = null,
                                strokeColorArgb = 0xFF475569,
                                strokeWidthPt = 1.0f,
                                isVectorPath = true
                            ),
                            needsManualReview = true
                        )
                    )
                }

                if (results.size >= 40) return results
            }
        }
        return results
    }

    /**
     * Analyzes background composition (sky/gradient top band, floor/ground bottom band,
     * alpha transparency, dominant background color, and foreground coverage ratio).
     */
    fun analyzeBackgroundRegions(bitmap: Bitmap): BackgroundRegionSummary {
        val w = bitmap.width
        val h = bitmap.height
        val stepX = (w / 32).coerceAtLeast(1)
        val stepY = (h / 32).coerceAtLeast(1)

        var total = 0
        var transparent = 0
        var topR = 0L; var topG = 0L; var topB = 0L; var topCount = 0
        var botR = 0L; var botG = 0L; var botB = 0L; var botCount = 0
        var edgeR = 0L; var edgeG = 0L; var edgeB = 0L; var edgeCount = 0
        val hsv = FloatArray(3)

        for (y in 0 until h step stepY) {
            for (x in 0 until w step stepX) {
                val px = bitmap.getPixel(x, y)
                total++
                val a = Color.alpha(px)
                if (a < 32) {
                    transparent++
                    continue
                }
                val r = Color.red(px)
                val g = Color.green(px)
                val b = Color.blue(px)
                val isBorder = y < h * 0.10f || y > h * 0.90f || x < w * 0.08f || x > w * 0.92f
                if (isBorder) {
                    edgeR += r; edgeG += g; edgeB += b; edgeCount++
                }
                if (y < h * 0.30f) {
                    topR += r; topG += g; topB += b; topCount++
                } else if (y > h * 0.72f) {
                    botR += r; botG += g; botB += b; botCount++
                }
            }
        }

        val domR = if (edgeCount > 0) (edgeR / edgeCount).toInt() else 255
        val domG = if (edgeCount > 0) (edgeG / edgeCount).toInt() else 255
        val domB = if (edgeCount > 0) (edgeB / edgeCount).toInt() else 255
        val domArgb = Color.argb(255, domR, domG, domB).toLong() and 0xFFFFFFFFL

        val transRatio = transparent.toFloat() / total.coerceAtLeast(1)

        val topKind = if (topCount > 0) {
            val tr = (topR / topCount).toInt()
            val tg = (topG / topCount).toInt()
            val tb = (topB / topCount).toInt()
            Color.RGBToHSV(tr, tg, tb, hsv)
            when {
                hsv[0] in 185f..250f && hsv[2] > 0.45f -> "Sky / Cool Gradient"
                hsv[1] < 0.14f && hsv[2] > 0.85f -> "Light / Paper Top"
                hsv[2] < 0.25f -> "Dark Backdrop"
                else -> "Tinted Wall / Backdrop"
            }
        } else "Transparent"

        val botKind = if (botCount > 0) {
            val br = (botR / botCount).toInt()
            val bg = (botG / botCount).toInt()
            val bb = (botB / botCount).toInt()
            Color.RGBToHSV(br, bg, bb, hsv)
            when {
                hsv[0] in 75f..165f && hsv[1] > 0.18f -> "Grass / Ground"
                hsv[0] in 18f..45f && hsv[1] > 0.15f && hsv[2] < 0.78f -> "Warm Floor / Surface"
                hsv[1] < 0.14f && hsv[2] > 0.85f -> "Light / Paper Bottom"
                else -> "Surface / Floor"
            }
        } else "Transparent"

        // Estimate foreground pixels that strongly differ from the dominant border background
        var fgCount = 0
        var opaqueCount = 0
        for (y in 0 until h step stepY) {
            for (x in 0 until w step stepX) {
                val px = bitmap.getPixel(x, y)
                if (Color.alpha(px) < 32) continue
                opaqueCount++
                val diff = abs(Color.red(px) - domR) + abs(Color.green(px) - domG) + abs(Color.blue(px) - domB)
                if (diff > 75) fgCount++
            }
        }
        val fgRatio = fgCount.toFloat() / opaqueCount.coerceAtLeast(1)

        val summary = buildString {
            if (transRatio > 0.05f) append("Alpha ${(transRatio * 100).roundToInt()}% transparent • ")
            append("Top: $topKind • Bottom: $botKind • FG: ${(fgRatio * 100).roundToInt()}%")
        }

        return BackgroundRegionSummary(
            dominantColorArgb = domArgb,
            hasTransparentRegions = transRatio > 0.02f,
            transparentRatio = transRatio,
            topBandKind = topKind,
            bottomBandKind = botKind,
            foregroundCoverageRatio = fgRatio,
            summary = summary
        )
    }

    /**
     * Heuristic visual cue for an upright person / portrait silhouette.
     * Deliberately performs NO facial recognition or identity inference and caps confidence below
     * auto-accept threshold so the user always sees a review indicator.
     */
    fun estimatePersonRegionHeuristic(
        bitmap: Bitmap?,
        boundsPdf: PdfRect,
        pageWidthPt: Float,
        pageHeightPt: Float
    ): PersonHeuristicCue {
        if (bitmap == null || bitmap.width < 12 || bitmap.height < 12) {
            return PersonHeuristicCue(false, 0f, "Insufficient pixel data.")
        }
        val aspect = boundsPdf.width / boundsPdf.height.coerceAtLeast(1f)
        val areaFrac = (boundsPdf.width * boundsPdf.height) / (pageWidthPt * pageHeightPt).coerceAtLeast(1f)
        if (aspect !in 0.28f..0.95f || areaFrac !in 0.04f..0.85f) {
            return PersonHeuristicCue(false, 0f, "Aspect ratio does not match an upright human silhouette.")
        }

        val w = bitmap.width
        val h = bitmap.height
        val stepX = (w / 24).coerceAtLeast(1)
        val stepY = (h / 24).coerceAtLeast(1)
        var upperWidthSum = 0
        var midWidthSum = 0
        var upperRows = 0
        var midRows = 0
        var skinLikeTop = 0
        var opaqueTop = 0

        for (y in 0 until h step stepY) {
            var rowOpaque = 0
            for (x in 0 until w step stepX) {
                val px = bitmap.getPixel(x, y)
                if (Color.alpha(px) > 64) {
                    rowOpaque++
                    if (y < h * 0.36f) {
                        opaqueTop++
                        val r = Color.red(px)
                        val g = Color.green(px)
                        val b = Color.blue(px)
                        // Broad YCbCr-inspired skin/warm-tone range across diverse tones
                        val isWarmTone = r > 60 && g > 38 && b > 22 && r > g && r > b && (r - b) >= 12
                        if (isWarmTone) skinLikeTop++
                    }
                }
            }
            if (y < h * 0.28f) {
                upperWidthSum += rowOpaque; upperRows++
            } else if (y in (h * 0.32f).toInt()..(h * 0.65f).toInt()) {
                midWidthSum += rowOpaque; midRows++
            }
        }
        val avgUpper = upperWidthSum.toFloat() / upperRows.coerceAtLeast(1)
        val avgMid = midWidthSum.toFloat() / midRows.coerceAtLeast(1)
        val skinRatio = skinLikeTop.toFloat() / opaqueTop.coerceAtLeast(1)

        val headNarrowerThanShoulders = avgUpper > 0f && avgMid >= avgUpper * 1.12f
        val matches = headNarrowerThanShoulders || (skinRatio >= 0.14f && aspect in 0.35f..0.85f)
        val conf = if (headNarrowerThanShoulders && skinRatio >= 0.12f) 0.66f else if (matches) 0.54f else 0f

        return PersonHeuristicCue(
            matchesPersonSilhouette = matches,
            confidence = conf,
            reasoning = if (matches) {
                "Visual silhouette heuristic (no face ID) suggests an upright subject; please verify."
            } else {
                "Silhouette does not strongly match an upright subject."
            }
        )
    }

    /**
     * Detects probable watermark text objects (large font, rotated, or low-opacity/light gray).
     */
    fun detectWatermarkElementIds(elements: List<PdfElement>): Set<String> {
        val ids = mutableSetOf<String>()
        for (el in elements) {
            if (el.isDeleted) continue
            if (el is PdfTextElement) {
                val r = ((el.colorArgb shr 16) and 0xFF).toInt()
                val g = ((el.colorArgb shr 8) and 0xFF).toInt()
                val b = (el.colorArgb and 0xFF).toInt()
                val lum = (r * 299 + g * 587 + b * 114) / 1000
                val isRotated = abs(el.rotation) in 12f..78f
                val isVeryLarge = el.fontSizePt >= 26f
                val isLowContrast = el.opacity < 0.62f || lum >= 175
                val keywordMatch = WATERMARK_KEYWORDS.any { el.text.contains(it, ignoreCase = true) }
                if ((isRotated && isLowContrast) || (isVeryLarge && isLowContrast) || (keywordMatch && (isLowContrast || isRotated))) {
                    ids.add(el.id)
                }
            }
        }
        return ids
    }

    /**
     * Blurs a bitmap smoothly using OpenCV GaussianBlur when loaded, or a fast pure-Kotlin
     * two-pass separable box blur fallback.
     */
    fun blurBitmap(source: Bitmap, radiusPx: Float): Bitmap {
        val r = radiusPx.roundToInt().coerceIn(0, 32)
        if (r == 0) return source.copy(Bitmap.Config.ARGB_8888, false)

        if (BackgroundInpaintingEngine.ensureOpenCvLoaded()) {
            try {
                val srcMat = Mat()
                val dstMat = Mat()
                Utils.bitmapToMat(source, srcMat)
                val k = (r * 2 + 1).toDouble()
                Imgproc.GaussianBlur(srcMat, dstMat, Size(k, k), 0.0)
                val out = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
                Utils.matToBitmap(dstMat, out)
                srcMat.release()
                dstMat.release()
                return out
            } catch (_: Throwable) {
                // Fall back to pure-Kotlin separable box blur
            }
        }

        val w = source.width
        val h = source.height
        val src = IntArray(w * h)
        source.getPixels(src, 0, w, 0, 0, w, h)
        val tmp = IntArray(w * h)
        val dst = IntArray(w * h)

        val effR = r.coerceAtMost(max(1, min(w, h) / 4))
        // Two separable passes approximate a smooth Gaussian blur
        boxBlurHorizontal(src, tmp, w, h, effR)
        boxBlurVertical(tmp, dst, w, h, effR)
        boxBlurHorizontal(dst, tmp, w, h, effR)
        boxBlurVertical(tmp, dst, w, h, effR)

        return Bitmap.createBitmap(dst, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun boxBlurHorizontal(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int) {
        val div = (r * 2 + 1)
        for (y in 0 until h) {
            val row = y * w
            var sa = 0; var sr = 0; var sg = 0; var sb = 0
            for (dx in -r..r) {
                val px = src[row + dx.coerceIn(0, w - 1)]
                sa += (px ushr 24) and 0xFF
                sr += (px ushr 16) and 0xFF
                sg += (px ushr 8) and 0xFF
                sb += px and 0xFF
            }
            for (x in 0 until w) {
                dst[row + x] = ((sa / div) shl 24) or ((sr / div) shl 16) or ((sg / div) shl 8) or (sb / div)
                val outX = (x - r).coerceIn(0, w - 1)
                val inX = (x + r + 1).coerceIn(0, w - 1)
                val pOut = src[row + outX]
                val pIn = src[row + inX]
                sa += ((pIn ushr 24) and 0xFF) - ((pOut ushr 24) and 0xFF)
                sr += ((pIn ushr 16) and 0xFF) - ((pOut ushr 16) and 0xFF)
                sg += ((pIn ushr 8) and 0xFF) - ((pOut ushr 8) and 0xFF)
                sb += (pIn and 0xFF) - (pOut and 0xFF)
            }
        }
    }

    private fun boxBlurVertical(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int) {
        val div = (r * 2 + 1)
        for (x in 0 until w) {
            var sa = 0; var sr = 0; var sg = 0; var sb = 0
            for (dy in -r..r) {
                val px = src[dy.coerceIn(0, h - 1) * w + x]
                sa += (px ushr 24) and 0xFF
                sr += (px ushr 16) and 0xFF
                sg += (px ushr 8) and 0xFF
                sb += px and 0xFF
            }
            for (y in 0 until h) {
                dst[y * w + x] = ((sa / div) shl 24) or ((sr / div) shl 16) or ((sg / div) shl 8) or (sb / div)
                val outY = (y - r).coerceIn(0, h - 1)
                val inY = (y + r + 1).coerceIn(0, h - 1)
                val pOut = src[outY * w + x]
                val pIn = src[inY * w + x]
                sa += ((pIn ushr 24) and 0xFF) - ((pOut ushr 24) and 0xFF)
                sr += ((pIn ushr 16) and 0xFF) - ((pOut ushr 16) and 0xFF)
                sg += ((pIn ushr 8) and 0xFF) - ((pOut ushr 8) and 0xFF)
                sb += (pIn and 0xFF) - (pOut and 0xFF)
            }
        }
    }

    private fun clusterIndices(indices: List<Int>, maxGap: Int): List<Int> {
        if (indices.isEmpty()) return emptyList()
        val centers = mutableListOf<Int>()
        var start = indices.first()
        var prev = start
        for (i in 1 until indices.size) {
            val cur = indices[i]
            if (cur - prev > maxGap) {
                centers.add((start + prev) / 2)
                start = cur
            }
            prev = cur
        }
        centers.add((start + prev) / 2)
        return centers
    }

    private val WATERMARK_KEYWORDS = listOf("CONFIDENTIAL", "DRAFT", "WATERMARK", "SAMPLE", "DO NOT COPY", "PREVIEW")
}
