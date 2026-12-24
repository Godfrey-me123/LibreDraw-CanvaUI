package com.example.ai

import android.graphics.Bitmap
import android.graphics.Color
import com.example.model.EditingStatus
import com.example.model.ElementOrigin
import com.example.model.ImageFitMode
import com.example.model.LayerCategory
import com.example.model.PdfElement
import com.example.model.PdfImageElement
import com.example.model.PdfPageModel
import com.example.model.PdfRect
import com.example.model.PdfShapeElement
import com.example.model.PdfTableElement
import com.example.model.PdfTextElement
import com.example.model.TextAlignment
import com.example.pdf.BackgroundInpaintingEngine
import com.example.pdf.FlattenedReconstructionEngine
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class VisualSceneDescription(
    val pageIndex: Int,
    val backgroundStyle: PosterBackgroundStyle,
    val objects: List<ReconstructedObject>,
    val structuralZones: List<String>,
    val overlappingPairs: List<Pair<String, String>>,
    val rawTextLineCount: Int,
    val groupedTextBlockCount: Int
)

/**
 * Multi-Stage Visual Document & Poster Understanding Engine.
 * Coordinates:
 *  - Stage A: Background style classification (SOLID / GRADIENT / MULTI_PANEL / TEXTURED_PHOTO)
 *  - Stage B: Signature, Stamp/Seal, Logo verbatim visual isolation (no AI text hallucination)
 *  - Stage C: Structured Table reconstruction (cells, merged spans, fills, bound text)
 *  - Stage D: Paragraph/heading grouped text reconstruction preserving true ink color, bold stroke weight & font family
 *  - Stage E: Multi-layer poster & document decomposition using pixel-accurate foreground ink masks
 */
object VisualUnderstandingEngine {

    /**
     * Groups individual OCR lines into coherent logical blocks/paragraphs when they share
     * similar horizontal alignment, font scale, color, and tight vertical spacing (<= 1.65x line height),
     * excluding lines already inside detected tables/stamps/signatures so layers never duplicate or collide.
     */
    fun groupTextElementsIntoParagraphs(
        lines: List<PdfTextElement>,
        excludeRegions: List<PdfRect> = emptyList()
    ): List<PdfTextElement> {
        val filtered = lines.filter { line ->
            excludeRegions.none { region ->
                val cx = line.bounds.centerX
                val cy = line.bounds.centerY
                cx in region.left..region.right && cy in region.top..region.bottom
            }
        }
        if (filtered.size <= 1) return filtered

        val sorted = filtered.sortedWith(compareBy<PdfTextElement> { it.bounds.top }.thenBy { it.bounds.left })
        val merged = mutableListOf<PdfTextElement>()
        var current = sorted.first()

        for (i in 1 until sorted.size) {
            val next = sorted[i]
            val curLineH = (current.bounds.height / current.text.lines().size.coerceAtLeast(1)).coerceAtLeast(8f)
            val verticalGap = next.bounds.top - current.bounds.bottom
            val leftAligned = abs(next.bounds.left - current.bounds.left) <= max(14f, curLineH * 1.1f)
            val centerAligned = current.alignment == TextAlignment.CENTER &&
                next.alignment == TextAlignment.CENTER &&
                abs(next.bounds.centerX - current.bounds.centerX) <= 18f
            val sameColumn = abs(next.bounds.left - current.bounds.left) <= 120f
            val similarSize = abs(next.fontSizePt - current.fontSizePt) <= max(2.5f, current.fontSizePt * 0.22f)
            val similarWeight = next.isBold == current.isBold
            val similarColor = DesignPreservationEngine.rgbDistLong(next.colorArgb, current.colorArgb) <= 38f

            val canGroup = (leftAligned || centerAligned) &&
                sameColumn &&
                similarSize &&
                similarWeight &&
                similarColor &&
                verticalGap in -4f..(curLineH * 1.35f)

            if (canGroup) {
                val combinedText = "${current.text.trimEnd()}\n${next.text.trimStart()}"
                val combinedBounds = PdfRect(
                    left = min(current.bounds.left, next.bounds.left),
                    top = min(current.bounds.top, next.bounds.top),
                    right = max(current.bounds.right, next.bounds.right),
                    bottom = max(current.bounds.bottom, next.bounds.bottom)
                )
                val avgConf = listOfNotNull(current.ocrConfidence, next.ocrConfidence).takeIf { it.isNotEmpty() }?.average()?.toFloat()
                current = current.copy(
                    text = combinedText,
                    originalText = combinedText,
                    bounds = combinedBounds,
                    name = "Block: ${combinedText.lineSequence().firstOrNull()?.take(24) ?: "Text"}",
                    isConsolidated = true,
                    ocrConfidence = avgConf
                )
            } else {
                merged.add(current)
                current = next
            }
        }
        merged.add(current)
        return merged
    }

    /**
     * Builds a comprehensive [VisualSceneDescription] from a page raster bitmap using on-device
     * multi-stage visual intelligence (zero cloud cost, works offline).
     */
    suspend fun analyzeDocumentScene(
        page: PdfPageModel,
        sourceBitmap: Bitmap
    ): VisualSceneDescription {
        val pageW = page.widthPt.coerceAtLeast(1f)
        val pageH = page.heightPt.coerceAtLeast(1f)
        val bgStyle = DesignPreservationEngine.detectPosterBackgroundStyle(sourceBitmap)
        var nextZ = (page.activeElements.maxOfOrNull { it.zIndex } ?: 0) + 1

        // 1. Run OCR / text & border baseline
        val pageWithBmp = page.copy(pageBackgroundBitmap = sourceBitmap)
        val flattened = FlattenedReconstructionEngine.reconstructPage(pageWithBmp)
        val textObservations = flattened.textElements.map { te ->
            TextLineObservation(
                text = te.text,
                boundsPdf = te.bounds,
                textColorArgb = te.colorArgb,
                isBold = te.isBold,
                fontSizePt = te.fontSizePt
            )
        }

        // 2. Extract structured tables first (with bound cell text)
        val tables = TableReconstructionEngine.extractTables(
            sourceBitmap = sourceBitmap,
            pageIndex = page.pageIndex,
            pageWidthPt = pageW,
            pageHeightPt = pageH,
            startZIndex = nextZ,
            observedTextLines = textObservations
        )
        nextZ += tables.size
        val tableBoxes = tables.map { it.originalCoords }

        // 3. Extract verbatim visual marks: stamps/seals, signatures (even overlapping text), logos
        val stamps = VisualObjectExtractors.extractStampAndSealRegions(
            sourceBitmap = sourceBitmap,
            pageIndex = page.pageIndex,
            pageWidthPt = pageW,
            pageHeightPt = pageH,
            startZIndex = nextZ
        )
        nextZ += stamps.size

        val signatures = VisualObjectExtractors.extractSignatureRegions(
            sourceBitmap = sourceBitmap,
            pageIndex = page.pageIndex,
            pageWidthPt = pageW,
            pageHeightPt = pageH,
            startZIndex = nextZ,
            existingTextBoxes = flattened.textElements.map { it.bounds }
        )
        nextZ += signatures.size

        val markBoxes = tableBoxes + stamps.map { it.originalCoords } + signatures.map { it.originalCoords }
        val textLineBoxes = flattened.textElements.map { it.bounds }
        val pageArea = (pageW * pageH).coerceAtLeast(1f)

        val segmentedCandidates = ObjectSegmentationEngine.autoDetectForegroundObjects(
            sourceBitmap = sourceBitmap,
            pageIndex = page.pageIndex,
            pageWidthPt = pageW,
            pageHeightPt = pageH,
            startZIndex = nextZ,
            maxObjects = 14
        )
        val graphicLayers = mutableListOf<ReconstructedObject>()
        val nestedLayers = mutableListOf<ReconstructedObject>()

        for (obj in segmentedCandidates) {
            val areaFrac = (obj.originalCoords.width * obj.originalCoords.height) / pageArea
            if (areaFrac !in 0.004f..0.72f) continue
            if (markBoxes.any { LayoutReconstructionEngine.computeIoU(obj.originalCoords, it) > 0.35f }) continue

            // Avoid duplicating a clean single OCR text line as an image layer
            val duplicatesTextLine = textLineBoxes.any { tb ->
                LayoutReconstructionEngine.computeIoU(obj.originalCoords, tb) > 0.62f
            } && areaFrac < 0.09f
            if (duplicatesTextLine) continue

            val cls = ObjectClassificationEngine.classify(
                bitmap = obj.extractedBitmap,
                boundsPdf = obj.originalCoords,
                pageWidthPt = pageW,
                pageHeightPt = pageH
            )
            val isLogo = cls.category == LayerCategory.LOGO || (obj.originalCoords.top < pageH * 0.28f && areaFrac < 0.09f)
            val mappedCategory = when {
                isLogo -> LayerCategory.LOGO
                cls.category == LayerCategory.PERSON -> LayerCategory.PERSON
                else -> LayerCategory.IMAGES
            }
            val mappedLabel = when {
                isLogo -> "Brand Logo"
                areaFrac >= 0.14f -> "Poster Card / Panel"
                else -> cls.label.ifBlank { "Graphic Object" }
            }
            graphicLayers.add(
                obj.copy(
                    category = mappedCategory,
                    label = mappedLabel,
                    zIndex = nextZ++,
                    confidenceScore = max(obj.confidenceScore, 0.78f),
                    needsManualReview = false
                )
            )

            // Scan inside large poster cards/panels for foreground emblems or photos sitting on top of the card
            if (areaFrac >= 0.14f) {
                val innerChildren = ObjectSegmentationEngine.autoDetectObjectsInsidePanel(
                    sourceBitmap = sourceBitmap,
                    panelBoxPdf = obj.originalCoords,
                    pageIndex = page.pageIndex,
                    pageWidthPt = pageW,
                    pageHeightPt = pageH,
                    startZIndex = nextZ,
                    maxObjects = 4
                )
                for (child in innerChildren) {
                    if (markBoxes.none { LayoutReconstructionEngine.computeIoU(child.originalCoords, it) > 0.35f }) {
                        nestedLayers.add(child.copy(zIndex = nextZ++))
                    }
                }
            }
        }
        val visualGraphics = graphicLayers + nestedLayers

        // 4. Filter out OCR lines inside stamps or tables so neither duplicates nor overwrites visual marks
        val textExcludeZones = tableBoxes + stamps.map { it.originalCoords }
        val groupedTexts = groupTextElementsIntoParagraphs(flattened.textElements, textExcludeZones)

        val textObjects = groupedTexts.map { te ->
            val typo = DesignPreservationEngine.estimateTypography(
                bitmap = sourceBitmap,
                boxPdfRect = te.bounds,
                pageWidthPt = pageW,
                pageHeightPt = pageH,
                text = te.text,
                preferredAlignment = te.alignment
            )
            val dual = DesignPreservationEngine.sampleDualModeColors(sourceBitmap, te.bounds, pageW, pageH)
            val cls = ObjectClassificationEngine.classify(
                bitmap = null,
                boundsPdf = te.bounds,
                pageWidthPt = pageW,
                pageHeightPt = pageH,
                hasTextContent = true,
                textSample = te.text,
                textOpacity = te.opacity,
                textRotationDeg = te.rotation,
                textFontSizePt = typo.fontSizePt
            )
            ReconstructedObject(
                id = te.id,
                category = cls.category,
                pageIndex = page.pageIndex,
                originalCoords = te.bounds,
                reconstructedCoords = te.bounds,
                zIndex = nextZ++,
                confidenceScore = te.ocrConfidence ?: 0.85f,
                originalSourceRef = "vis_text_p${page.pageIndex}",
                reconstructedAssetRef = "text_${te.id.take(8)}",
                editingStatus = EditingStatus.AI_RECONSTRUCTED,
                recoveryInfo = RecoveryInfo(
                    sourcePageIndex = page.pageIndex,
                    sourceBoundsPt = te.bounds,
                    originalBackgroundSaved = true,
                    engineBackendUsed = if (flattened.usedMlKit) "ML Kit + Typography Analyzer" else "On-Device Visual Text Analyzer"
                ),
                origin = ElementOrigin.RECONSTRUCTED_OCR,
                label = te.text.lineSequence().firstOrNull()?.take(28) ?: "Text Block",
                textContent = te.text,
                textColorArgb = dual.foregroundColorArgb,
                estimatedFontFamily = typo.fontFamily,
                estimatedFontSizePt = typo.fontSizePt,
                isBold = typo.isBold,
                isItalic = typo.isItalic,
                textAlignment = typo.alignment,
                needsManualReview = (te.ocrConfidence ?: 0.85f) < 0.72f
            )
        }

        // 5. Keep structural shapes outside tables
        val shapeObjects = flattened.shapeElements
            .filter { sh -> tableBoxes.none { tb -> LayoutReconstructionEngine.computeIoU(sh.bounds, tb) > 0.30f } }
            .map { sh ->
                val colors = DesignPreservationEngine.sampleDualModeColors(sourceBitmap, sh.bounds, pageW, pageH)
                val updatedShape = sh.copy(strokeColorArgb = colors.foregroundColorArgb)
                ReconstructedObject(
                    id = updatedShape.id,
                    category = ObjectClassificationEngine.classify(
                        bitmap = null,
                        boundsPdf = updatedShape.bounds,
                        pageWidthPt = pageW,
                        pageHeightPt = pageH,
                        isVectorShape = true
                    ).category,
                    pageIndex = page.pageIndex,
                    originalCoords = updatedShape.bounds,
                    reconstructedCoords = updatedShape.bounds,
                    zIndex = nextZ++,
                    confidenceScore = 0.82f,
                    originalSourceRef = "vis_shape_p${page.pageIndex}",
                    reconstructedAssetRef = "shape_${updatedShape.id.take(8)}",
                    editingStatus = EditingStatus.AI_RECONSTRUCTED,
                    recoveryInfo = RecoveryInfo(
                        sourcePageIndex = page.pageIndex,
                        sourceBoundsPt = updatedShape.bounds,
                        originalBackgroundSaved = true,
                        engineBackendUsed = "On-Device Vector Border Analyzer"
                    ),
                    origin = ElementOrigin.VECTOR_RECONSTRUCTED,
                    label = updatedShape.displayName,
                    shapeElement = updatedShape
                )
            }

        val combined = tables + stamps + signatures + visualGraphics + shapeObjects + textObjects
        val ordered = LayoutReconstructionEngine.analyzeAndAnnotate(combined, page)

        // 6. Compute overlapping object relationships explicitly
        val overlapMap = HashMap<String, MutableList<String>>()
        val overlapPairs = mutableListOf<Pair<String, String>>()
        for (i in ordered.indices) {
            for (j in i + 1 until ordered.size) {
                val a = ordered[i]; val b = ordered[j]
                if (LayoutReconstructionEngine.computeIoU(a.reconstructedCoords, b.reconstructedCoords) > 0.08f) {
                    overlapMap.getOrPut(a.id) { mutableListOf() }.add(b.id)
                    overlapMap.getOrPut(b.id) { mutableListOf() }.add(a.id)
                    overlapPairs.add(a.id to b.id)
                }
            }
        }
        val annotated = ordered.map { obj ->
            val overlaps = overlapMap[obj.id].orEmpty()
            obj.copy(
                overlappingObjectIds = overlaps,
                relationships = (obj.relationships + if (overlaps.isNotEmpty()) listOf("overlaps_${overlaps.size}_layer") else emptyList()).distinct()
            )
        }

        val logoCount = visualGraphics.count { it.category == LayerCategory.LOGO }
        val otherGraphicsCount = visualGraphics.size - logoCount
        val zones = buildList {
            if (annotated.any { it.reconstructedCoords.bottom <= pageH * 0.16f }) add("Header")
            if (tables.isNotEmpty()) add("Table Grid (${tables.size})")
            if (stamps.isNotEmpty()) add("Official Stamp/Seal (${stamps.size})")
            if (signatures.isNotEmpty()) add("Handwritten Signature (${signatures.size})")
            if (logoCount > 0) add("Logo/Emblem ($logoCount)")
            if (otherGraphicsCount > 0) add("Graphics/Panels ($otherGraphicsCount)")
            if (annotated.any { it.reconstructedCoords.top >= pageH * 0.84f }) add("Footer")
        }

        return VisualSceneDescription(
            pageIndex = page.pageIndex,
            backgroundStyle = bgStyle,
            objects = annotated,
            structuralZones = zones,
            overlappingPairs = overlapPairs,
            rawTextLineCount = flattened.textElements.size,
            groupedTextBlockCount = groupedTexts.size
        )
    }

    /**
     * Converts a rich [VisualSceneDescription] directly into editable [PdfElement]s while building
     * a pixel-accurate foreground mask so the raster background is cleaned cleanly without
     * wiping gradients or underlying textures.
     */
    fun buildEditablePosterLayers(
        page: PdfPageModel,
        sourceBitmap: Bitmap,
        scene: VisualSceneDescription,
        isolateFromBackground: Boolean = true
    ): JsonRebuildResult {
        val pageW = page.widthPt.coerceAtLeast(1f)
        val pageH = page.heightPt.coerceAtLeast(1f)
        val elements = mutableListOf<PdfElement>()

        val maskBitmap = if (isolateFromBackground) {
            Bitmap.createBitmap(sourceBitmap.width, sourceBitmap.height, Bitmap.Config.ARGB_8888).apply {
                eraseColor(Color.TRANSPARENT)
            }
        } else null

        for (obj in scene.objects.sortedBy { it.zIndex }) {
            val el: PdfElement = when {
                obj.tableElement != null -> obj.tableElement.copy(
                    pageIndex = page.pageIndex,
                    zIndex = obj.zIndex,
                    confidenceScore = obj.confidenceScore
                )
                obj.shapeElement != null -> obj.shapeElement.copy(
                    pageIndex = page.pageIndex,
                    zIndex = obj.zIndex,
                    confidenceScore = obj.confidenceScore
                )
                !obj.textContent.isNullOrBlank() -> PdfTextElement(
                    id = obj.id,
                    pageIndex = page.pageIndex,
                    bounds = obj.reconstructedCoords,
                    zIndex = obj.zIndex,
                    isModified = true,
                    name = obj.label,
                    origin = obj.origin,
                    confidenceScore = obj.confidenceScore,
                    ocrConfidence = obj.confidenceScore,
                    categoryOverride = obj.category,
                    editingStatus = obj.editingStatus,
                    text = obj.textContent,
                    originalText = obj.textContent,
                    fontFamily = obj.estimatedFontFamily ?: "Sans-Serif",
                    fontSizePt = obj.estimatedFontSizePt ?: 12f,
                    isBold = obj.isBold ?: false,
                    isItalic = obj.isItalic ?: false,
                    colorArgb = obj.textColorArgb ?: 0xFF0F172AL,
                    alignment = obj.textAlignment ?: TextAlignment.LEFT
                )
                obj.extractedBitmap != null -> PdfImageElement(
                    id = obj.id,
                    pageIndex = page.pageIndex,
                    bounds = obj.reconstructedCoords,
                    zIndex = obj.zIndex,
                    isModified = true,
                    name = obj.label,
                    origin = obj.origin,
                    confidenceScore = obj.confidenceScore,
                    categoryOverride = obj.category,
                    editingStatus = obj.editingStatus,
                    originalResourceName = obj.label,
                    bitmap = obj.extractedBitmap,
                    alphaMaskBitmap = obj.alphaMask,
                    fitMode = ImageFitMode.FIT_CENTER
                )
                else -> continue
            }
            elements.add(el)

            if (maskBitmap != null) {
                if (obj.alphaMask != null &&
                    obj.alphaMask.width == maskBitmap.width &&
                    obj.alphaMask.height == maskBitmap.height
                ) {
                    val w = maskBitmap.width; val h = maskBitmap.height
                    val dst = IntArray(w * h); val src = IntArray(w * h)
                    maskBitmap.getPixels(dst, 0, w, 0, 0, w, h)
                    obj.alphaMask.getPixels(src, 0, w, 0, 0, w, h)
                    for (k in dst.indices) {
                        if (Color.alpha(src[k]) > 64) dst[k] = Color.WHITE
                    }
                    maskBitmap.setPixels(dst, 0, w, 0, 0, w, h)
                } else {
                    // Use true foreground ink mask inside bounding box so gradients & decorative frames stay intact!
                    DesignPreservationEngine.extractForegroundInkMaskInBox(
                        sourceBitmap = sourceBitmap,
                        targetMask = maskBitmap,
                        boxPdfRect = obj.reconstructedCoords,
                        pageWidthPt = pageW,
                        pageHeightPt = pageH,
                        padPx = 2
                    )
                }
            }
        }

        val warnings = mutableListOf<String>()
        val cleanedBg = if (isolateFromBackground && maskBitmap != null && elements.isNotEmpty()) {
            val inpaint = BackgroundInpaintingEngine.inpaintWithMask(sourceBitmap, maskBitmap, dilatePx = 2)
            inpaint.warningMessage?.let { warnings.add(it) }
            inpaint.cleanedBitmap
        } else null
        maskBitmap?.recycle()

        val sceneDoc = JsonSceneReconstructor.fromPageElements(
            page = page.copy(
                backgroundConfig = page.backgroundConfig.copy(colorArgb = scene.backgroundStyle.primaryColorArgb)
            ),
            elements = elements,
            sourceBitmap = cleanedBg ?: sourceBitmap
        ).let { doc ->
            doc.copy(
                background = doc.background.copy(
                    type = scene.backgroundStyle.type,
                    primaryColorHex = JsonSceneReconstructor.formatColorHex(scene.backgroundStyle.primaryColorArgb),
                    secondaryColorHex = scene.backgroundStyle.secondaryColorArgb?.let(JsonSceneReconstructor::formatColorHex),
                    gradientAngleDeg = scene.backgroundStyle.gradientAngleDeg
                )
            )
        }

        return JsonRebuildResult(
            elements = elements,
            cleanedBackgroundBitmap = cleanedBg,
            sceneJsonString = JsonSceneReconstructor.serializeToJson(sceneDoc, pretty = true),
            isolatedLayerCount = elements.size,
            backgroundErased = cleanedBg != null,
            warnings = warnings
        )
    }
}
