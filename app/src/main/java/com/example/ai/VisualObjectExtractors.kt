package com.example.ai

import android.graphics.Bitmap
import android.graphics.Color
import com.example.model.EditingStatus
import com.example.model.ElementOrigin
import com.example.model.LayerCategory
import com.example.model.PdfRect
import java.util.ArrayDeque
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Specialized high-precision visual extractors that preserve original content verbatim:
 *  - Handwritten signatures (cursive ink stroke clustering -> alpha-masked cutout, NEVER plain OCR text)
 *  - Official stamps & seals (circular/oval or colored-ink bordered seals -> transparent cutout)
 *  - Brand logos / emblems (compact graphic marks preserved as lossless cutout assets)
 */
object VisualObjectExtractors {

    /**
     * Detects handwritten cursive signature strokes across a page (including signatures overlapping
     * printed name text or form baseline lines) and isolates each signature with an exact ink-alpha mask.
     */
    fun extractSignatureRegions(
        sourceBitmap: Bitmap,
        pageIndex: Int,
        pageWidthPt: Float,
        pageHeightPt: Float,
        startZIndex: Int,
        existingTextBoxes: List<PdfRect> = emptyList()
    ): List<ReconstructedObject> {
        val w = sourceBitmap.width
        val h = sourceBitmap.height
        if (w < 48 || h < 48 || pageWidthPt <= 0f || pageHeightPt <= 0f) return emptyList()

        // Scan in normalized analysis grid for sparse connected cursive components
        val maxDim = 420
        val gridScale = if (max(w, h) > maxDim) maxDim.toFloat() / max(w, h).toFloat() else 1f
        val gw = (w * gridScale).roundToInt().coerceAtLeast(32)
        val gh = (h * gridScale).roundToInt().coerceAtLeast(32)
        val work = if (gridScale < 1f) Bitmap.createScaledBitmap(sourceBitmap, gw, gh, true) else sourceBitmap

        val bgStyle = DesignPreservationEngine.detectPosterBackgroundStyle(work)
        val bgRgb = bgStyle.primaryColorArgb
        val pixels = IntArray(gw * gh)
        work.getPixels(pixels, 0, gw, 0, 0, gw, gh)
        if (work !== sourceBitmap) work.recycle()

        val inkMap = BooleanArray(gw * gh)
        for (i in pixels.indices) {
            val px = pixels[i]
            if (Color.alpha(px) < 64) continue
            val lum = (Color.red(px) * 299 + Color.green(px) * 587 + Color.blue(px) * 114) / 1000
            val hsv = FloatArray(3)
            Color.colorToHSV(px, hsv)
            val isSignatureColor = (lum < 145 && hsv[1] < 0.45f) || // black/gray/dark pen
                (hsv[0] in 195f..255f && hsv[1] > 0.25f && lum < 190) // blue fountain/ballpoint pen
            if (isSignatureColor && DesignPreservationEngine.rgbDist(px, bgRgb) > 28f) {
                inkMap[i] = true
            }
        }

        val visited = BooleanArray(gw * gh)
        val sxGrid = pageWidthPt / gw.toFloat()
        val syGrid = pageHeightPt / gh.toFloat()
        val results = mutableListOf<ReconstructedObject>()
        var z = startZIndex

        for (y in 2 until gh - 2) {
            for (x in 2 until gw - 2) {
                val startIdx = y * gw + x
                if (!inkMap[startIdx] || visited[startIdx]) continue

                // Flood-fill with slight 2px bridge dilation to link broken pen strokes
                val queue = ArrayDeque<Int>()
                queue.add(startIdx)
                visited[startIdx] = true
                var minX = x; var maxX = x; var minY = y; var maxY = y
                var pixelCount = 0
                val rowTransitions = HashMap<Int, Int>()

                while (queue.isNotEmpty()) {
                    val idx = queue.removeFirst()
                    val cx = idx % gw
                    val cy = idx / gw
                    pixelCount++
                    if (cx < minX) minX = cx
                    if (cx > maxX) maxX = cx
                    if (cy < minY) minY = cy
                    if (cy > maxY) maxY = cy

                    for (dy in -2..2) {
                        for (dx in -2..2) {
                            if (dx == 0 && dy == 0) continue
                            val nx = cx + dx; val ny = cy + dy
                            if (nx in 0 until gw && ny in 0 until gh) {
                                val nIdx = ny * gw + nx
                                if (inkMap[nIdx] && !visited[nIdx]) {
                                    visited[nIdx] = true
                                    queue.add(nIdx)
                                }
                            }
                        }
                    }
                }

                val bw = maxX - minX + 1
                val bh = maxY - minY + 1
                val boxArea = bw * bh
                if (bw < 18 || bh < 8 || pixelCount < 28) continue

                val density = pixelCount.toFloat() / boxArea.toFloat()
                val aspect = bw.toFloat() / bh.toFloat()
                val pdfBox = PdfRect(
                    left = (minX * sxGrid - 3f).coerceAtLeast(0f),
                    top = (minY * syGrid - 3f).coerceAtLeast(0f),
                    right = ((maxX + 1) * sxGrid + 3f).coerceAtMost(pageWidthPt),
                    bottom = ((maxY + 1) * syGrid + 3f).coerceAtMost(pageHeightPt)
                )
                val areaFrac = (pdfBox.width * pdfBox.height) / (pageWidthPt * pageHeightPt).coerceAtLeast(1f)

                // Check stroke complexity (cursive signatures oscillate vertically across columns unlike flat rules)
                var colSpanSum = 0
                var activeCols = 0
                var minMidY = gh
                var maxMidY = -1
                for (cx in minX..maxX) {
                    var cMinY = maxY + 1; var cMaxY = -1
                    for (cy in minY..maxY) {
                        if (inkMap[cy * gw + cx]) {
                            if (cy < cMinY) cMinY = cy
                            if (cy > cMaxY) cMaxY = cy
                        }
                    }
                    if (cMaxY >= cMinY) {
                        activeCols++
                        colSpanSum += (cMaxY - cMinY + 1)
                        val mid = (cMinY + cMaxY) / 2
                        if (mid < minMidY) minMidY = mid
                        if (mid > maxMidY) maxMidY = mid
                    }
                }
                val avgVerticalSpanFrac = (colSpanSum.toFloat() / activeCols.coerceAtLeast(1)) / bh.toFloat()
                val midYRangeFrac = if (maxMidY >= minMidY) (maxMidY - minMidY).toFloat() / bh.toFloat() else 0f

                // Straight horizontal rules have tiny bh/oscillation and high density; cursive waves have clear vertical oscillation or stacked loops
                val isLineLike = bh <= 5 || (aspect > 8.5f && density > 0.52f) || (midYRangeFrac < 0.16f && avgVerticalSpanFrac < 0.12f)
                val isSignatureShape = !isLineLike &&
                    aspect in 1.25f..7.5f &&
                    density in 0.025f..0.48f &&
                    areaFrac in 0.004f..0.15f &&
                    avgVerticalSpanFrac in 0.035f..0.78f &&
                    (midYRangeFrac >= 0.25f || avgVerticalSpanFrac >= 0.12f)

                if (!isSignatureShape) continue

                // Avoid mistaking standalone single-line printed text outside lower half unless overlapping printed block
                val overlapsText = existingTextBoxes.any { LayoutReconstructionEngine.computeIoU(pdfBox, it) > 0.15f }
                val inSignatureZone = pdfBox.centerY >= pageHeightPt * 0.42f || overlapsText

                if (inSignatureZone) {
                    val cropRes = extractInkMatteCrop(sourceBitmap, pdfBox, pageWidthPt, pageHeightPt, bgRgb)
                    if (cropRes != null) {
                        val id = UUID.randomUUID().toString()
                        val rels = if (overlapsText) listOf("overlaps_printed_text") else emptyList()
                        results.add(
                            ReconstructedObject(
                                id = id,
                                category = LayerCategory.SIGNATURE,
                                pageIndex = pageIndex,
                                originalCoords = pdfBox,
                                reconstructedCoords = pdfBox,
                                zIndex = z++,
                                alphaMask = cropRes.first,
                                confidenceScore = if (overlapsText) 0.84f else 0.79f,
                                originalSourceRef = "sig_p${pageIndex}_${id.take(6)}",
                                reconstructedAssetRef = "sig_${id.take(8)}.png",
                                editingStatus = EditingStatus.AI_RECONSTRUCTED,
                                recoveryInfo = RecoveryInfo(
                                    sourcePageIndex = pageIndex,
                                    sourceBoundsPt = pdfBox,
                                    originalBackgroundSaved = true,
                                    engineBackendUsed = "On-Device Signature Stroke Isolator"
                                ),
                                origin = ElementOrigin.AI_SEGMENTED,
                                label = "Signature (Preserved Ink)",
                                extractedBitmap = cropRes.second,
                                relationships = rels,
                                needsManualReview = false
                            )
                        )
                    }
                }
            }
        }
        return deduplicateByIoU(results, 0.45f).take(4)
    }

    /**
     * Detects official colored or ringed circular/rectangular stamps & seals.
     * Preserves exact ink color, border ring, inner emblem/text, and transparent background.
     */
    fun extractStampAndSealRegions(
        sourceBitmap: Bitmap,
        pageIndex: Int,
        pageWidthPt: Float,
        pageHeightPt: Float,
        startZIndex: Int
    ): List<ReconstructedObject> {
        val w = sourceBitmap.width
        val h = sourceBitmap.height
        if (w < 48 || h < 48 || pageWidthPt <= 0f || pageHeightPt <= 0f) return emptyList()

        val maxDim = 380
        val gridScale = if (max(w, h) > maxDim) maxDim.toFloat() / max(w, h).toFloat() else 1f
        val gw = (w * gridScale).roundToInt().coerceAtLeast(32)
        val gh = (h * gridScale).roundToInt().coerceAtLeast(32)
        val work = if (gridScale < 1f) Bitmap.createScaledBitmap(sourceBitmap, gw, gh, true) else sourceBitmap

        val bgRgb = DesignPreservationEngine.detectPosterBackgroundStyle(work).primaryColorArgb
        val pixels = IntArray(gw * gh)
        work.getPixels(pixels, 0, gw, 0, 0, gw, gh)
        if (work !== sourceBitmap) work.recycle()

        // Binary map of saturated stamp-colored pixels (crimson red, cobalt/royal blue, emerald green, violet)
        val stampColorMap = BooleanArray(gw * gh)
        val hsv = FloatArray(3)
        for (i in pixels.indices) {
            val px = pixels[i]
            if (Color.alpha(px) < 64) continue
            Color.colorToHSV(px, hsv)
            val isSaturatedInk = hsv[1] >= 0.34f && hsv[2] in 0.22f..0.95f &&
                DesignPreservationEngine.rgbDist(px, bgRgb) > 36f
            val isOfficialStampHue = (hsv[0] <= 24f || hsv[0] >= 332f || hsv[0] in 195f..280f || hsv[0] in 110f..165f)
            if (isSaturatedInk && isOfficialStampHue) {
                stampColorMap[i] = true
            }
        }

        val visited = BooleanArray(gw * gh)
        val sxGrid = pageWidthPt / gw.toFloat()
        val syGrid = pageHeightPt / gh.toFloat()
        val found = mutableListOf<ReconstructedObject>()
        var z = startZIndex

        for (y in 2 until gh - 2) {
            for (x in 2 until gw - 2) {
                val startIdx = y * gw + x
                if (!stampColorMap[startIdx] || visited[startIdx]) continue

                val queue = ArrayDeque<Int>()
                queue.add(startIdx)
                visited[startIdx] = true
                var minX = x; var maxX = x; var minY = y; var maxY = y
                var count = 0

                while (queue.isNotEmpty()) {
                    val idx = queue.removeFirst()
                    val cx = idx % gw
                    val cy = idx / gw
                    count++
                    if (cx < minX) minX = cx
                    if (cx > maxX) maxX = cx
                    if (cy < minY) minY = cy
                    if (cy > maxY) maxY = cy

                    // 4px neighborhood to capture dashed/ringed stamp borders & interior stamp text together
                    for (dy in -4..4) {
                        for (dx in -4..4) {
                            if (dx == 0 && dy == 0) continue
                            val nx = cx + dx; val ny = cy + dy
                            if (nx in 0 until gw && ny in 0 until gh) {
                                val nIdx = ny * gw + nx
                                if (stampColorMap[nIdx] && !visited[nIdx]) {
                                    visited[nIdx] = true
                                    queue.add(nIdx)
                                }
                            }
                        }
                    }
                }

                val bw = maxX - minX + 1
                val bh = maxY - minY + 1
                val area = bw * bh
                if (bw < 16 || bh < 14 || count < 45) continue

                val aspect = bw.toFloat() / bh.toFloat()
                val density = count.toFloat() / area.toFloat()
                val pdfBox = PdfRect(
                    left = (minX * sxGrid - 2f).coerceAtLeast(0f),
                    top = (minY * syGrid - 2f).coerceAtLeast(0f),
                    right = ((maxX + 1) * sxGrid + 2f).coerceAtMost(pageWidthPt),
                    bottom = ((maxY + 1) * syGrid + 2f).coerceAtMost(pageHeightPt)
                )
                val areaFrac = (pdfBox.width * pdfBox.height) / (pageWidthPt * pageHeightPt).coerceAtLeast(1f)

                // Stamps are compact (not full-page background fills), density 0.08..0.68, aspect ~0.55..2.8
                if (aspect in 0.55f..2.8f && density in 0.08f..0.72f && areaFrac in 0.004f..0.16f) {
                    val cropRes = extractInkMatteCrop(sourceBitmap, pdfBox, pageWidthPt, pageHeightPt, bgRgb)
                    if (cropRes != null) {
                        val id = UUID.randomUUID().toString()
                        found.add(
                            ReconstructedObject(
                                id = id,
                                category = LayerCategory.STAMP,
                                pageIndex = pageIndex,
                                originalCoords = pdfBox,
                                reconstructedCoords = pdfBox,
                                zIndex = z++,
                                alphaMask = cropRes.first,
                                confidenceScore = 0.85f,
                                originalSourceRef = "stamp_p${pageIndex}_${id.take(6)}",
                                reconstructedAssetRef = "stamp_${id.take(8)}.png",
                                editingStatus = EditingStatus.AI_RECONSTRUCTED,
                                recoveryInfo = RecoveryInfo(
                                    sourcePageIndex = pageIndex,
                                    sourceBoundsPt = pdfBox,
                                    originalBackgroundSaved = true,
                                    engineBackendUsed = "On-Device Stamp & Seal Isolator"
                                ),
                                origin = ElementOrigin.AI_SEGMENTED,
                                label = "Stamp / Official Seal",
                                extractedBitmap = cropRes.second,
                                needsManualReview = false
                            )
                        )
                    }
                }
            }
        }
        return deduplicateByIoU(found, 0.45f).take(4)
    }

    /**
     * Isolates compact graphic emblems/logos as faithful cropped bitmaps (never regenerated or distorted).
     */
    fun extractLogoMarks(
        sourceBitmap: Bitmap,
        pageIndex: Int,
        pageWidthPt: Float,
        pageHeightPt: Float,
        startZIndex: Int,
        excludeBoxes: List<PdfRect> = emptyList()
    ): List<ReconstructedObject> {
        val candidates = ObjectSegmentationEngine.autoDetectForegroundObjects(
            sourceBitmap = sourceBitmap,
            pageIndex = pageIndex,
            pageWidthPt = pageWidthPt,
            pageHeightPt = pageHeightPt,
            startZIndex = startZIndex,
            maxObjects = 12
        )
        val pageArea = (pageWidthPt * pageHeightPt).coerceAtLeast(1f)
        val out = mutableListOf<ReconstructedObject>()

        for (obj in candidates) {
            val areaFrac = (obj.originalCoords.width * obj.originalCoords.height) / pageArea
            if (areaFrac !in 0.004f..0.14f) continue
            if (excludeBoxes.any { LayoutReconstructionEngine.computeIoU(obj.originalCoords, it) > 0.30f }) continue

            val cls = ObjectClassificationEngine.classify(
                bitmap = obj.extractedBitmap,
                boundsPdf = obj.originalCoords,
                pageWidthPt = pageWidthPt,
                pageHeightPt = pageHeightPt
            )
            if (cls.category == LayerCategory.LOGO || (obj.originalCoords.top < pageHeightPt * 0.28f && areaFrac < 0.09f)) {
                out.add(
                    obj.copy(
                        category = LayerCategory.LOGO,
                        label = "Brand Logo",
                        confidenceScore = max(obj.confidenceScore, 0.78f),
                        needsManualReview = false
                    )
                )
            }
        }
        return deduplicateByIoU(out, 0.4f).take(4)
    }

    /**
     * Extracts a clean transparent PNG crop + full-resolution alpha mask preserving original foreground ink pixels.
     */
    private fun extractInkMatteCrop(
        sourceBitmap: Bitmap,
        boxPdf: PdfRect,
        pageWidthPt: Float,
        pageHeightPt: Float,
        globalBgRgb: Long
    ): Pair<Bitmap, Bitmap>? {
        val w = sourceBitmap.width
        val h = sourceBitmap.height
        val sx = w.toFloat() / pageWidthPt
        val sy = h.toFloat() / pageHeightPt

        val l = (boxPdf.left * sx).roundToInt().coerceIn(0, w - 1)
        val t = (boxPdf.top * sy).roundToInt().coerceIn(0, h - 1)
        val r = (boxPdf.right * sx).roundToInt().coerceIn(l + 1, w)
        val b = (boxPdf.bottom * sy).roundToInt().coerceIn(t + 1, h)
        val cw = (r - l).coerceAtLeast(1)
        val ch = (b - t).coerceAtLeast(1)

        val localBg = DesignPreservationEngine.sampleDualModeColors(sourceBitmap, boxPdf, pageWidthPt, pageHeightPt).backgroundColorArgb
        val effectiveBg = if (DesignPreservationEngine.rgbDistLong(localBg, globalBgRgb) < 60f) localBg else globalBgRgb

        val fullMask = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        fullMask.eraseColor(Color.TRANSPARENT)
        val crop = Bitmap.createBitmap(cw, ch, Bitmap.Config.ARGB_8888)
        crop.eraseColor(Color.TRANSPARENT)

        var fgCount = 0
        for (py in t until b) {
            for (px in l until r) {
                val pixel = sourceBitmap.getPixel(px, py)
                val dist = DesignPreservationEngine.rgbDist(pixel, effectiveBg)
                if (dist > 24f) {
                    val alpha = ((dist - 24f) / 28f * 255f).roundToInt().coerceIn(90, 255)
                    fullMask.setPixel(px, py, Color.argb(alpha, 255, 255, 255))
                    val outPx = Color.argb(alpha, Color.red(pixel), Color.green(pixel), Color.blue(pixel))
                    crop.setPixel(px - l, py - t, outPx)
                    fgCount++
                }
            }
        }
        return if (fgCount >= 12) (fullMask to crop) else {
            fullMask.recycle(); crop.recycle(); null
        }
    }

    private fun deduplicateByIoU(items: List<ReconstructedObject>, iouThreshold: Float): List<ReconstructedObject> {
        val kept = mutableListOf<ReconstructedObject>()
        for (item in items.sortedByDescending { it.confidenceScore }) {
            if (kept.none { LayoutReconstructionEngine.computeIoU(it.originalCoords, item.originalCoords) > iouThreshold }) {
                kept.add(item)
            }
        }
        return kept
    }
}
