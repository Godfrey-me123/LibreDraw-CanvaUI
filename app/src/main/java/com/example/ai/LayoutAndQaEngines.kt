package com.example.ai

import android.graphics.Bitmap
import com.example.model.LayerCategory
import com.example.model.PdfElement
import com.example.model.PdfPageModel
import com.example.model.PdfRect
import kotlin.math.abs

/**
 * Analyzes document layout structure: alignment rows/columns, overlapping/occluding objects,
 * and logical grouping candidates (e.g., tables, header blocks, signature lines).
 */
object LayoutReconstructionEngine {

    fun analyzeAndAnnotate(objects: List<ReconstructedObject>, page: PdfPageModel): List<ReconstructedObject> {
        if (objects.isEmpty()) return emptyList()

        // Sort top-to-bottom, left-to-right for reading-order group hints
        val sorted = objects.sortedWith(compareBy<ReconstructedObject> { it.reconstructedCoords.top }.thenBy { it.reconstructedCoords.left })
        val updated = sorted.toMutableList()

        // Group horizontal lines + boxes close together as table candidates
        val lineIndices = updated.indices.filter {
            val cat = updated[it].category
            cat == LayerCategory.LINE || cat == LayerCategory.VECTOR_GRAPHICS
        }
        if (lineIndices.size >= 3) {
            for (idx in lineIndices) {
                val obj = updated[idx]
                updated[idx] = obj.copy(suggestedGroupKey = "table_region_${page.pageIndex}")
            }
        }

        // Detect vertically stacked header/footer blocks
        for (i in updated.indices) {
            val obj = updated[i]
            if (obj.suggestedGroupKey != null) continue
            val groupKey = when {
                obj.reconstructedCoords.bottom <= page.heightPt * 0.14f -> "header_${page.pageIndex}"
                obj.reconstructedCoords.top >= page.heightPt * 0.86f -> "footer_${page.pageIndex}"
                else -> null
            }
            if (groupKey != null) {
                updated[i] = obj.copy(suggestedGroupKey = groupKey)
            }
        }

        // Assign stable monotonic zIndex respecting background -> lines/shapes -> images/logos -> text/signatures
        val zPriority: (LayerCategory) -> Int = { cat ->
            when (cat) {
                LayerCategory.BACKGROUND, LayerCategory.WATERMARK -> 0
                LayerCategory.SHAPES, LayerCategory.VECTOR_GRAPHICS, LayerCategory.TABLE, LayerCategory.TABLE_CELL -> 1
                LayerCategory.LINE, LayerCategory.CHART -> 2
                LayerCategory.IMAGES, LayerCategory.PERSON, LayerCategory.LOGO -> 3
                LayerCategory.STAMP, LayerCategory.SIGNATURE, LayerCategory.FORM_FIELD, LayerCategory.CHECKBOX -> 4
                LayerCategory.TEXT, LayerCategory.RECONSTRUCTED, LayerCategory.ANNOTATIONS, LayerCategory.PAGE -> 5
            }
        }

        val ordered = updated.sortedBy { zPriority(it.category) }
        val baseZ = (page.activeElements.maxOfOrNull { it.zIndex } ?: 0) + 1
        return ordered.mapIndexed { idx, item -> item.copy(zIndex = baseZ + idx) }
    }

    fun detectOverlaps(rects: List<PdfRect>, minIoU: Float = 0.25f): List<Pair<Int, Int>> {
        val pairs = mutableListOf<Pair<Int, Int>>()
        for (i in rects.indices) {
            for (j in i + 1 until rects.size) {
                if (computeIoU(rects[i], rects[j]) >= minIoU) {
                    pairs.add(i to j)
                }
            }
        }
        return pairs
    }

    fun computeIoU(a: PdfRect, b: PdfRect): Float {
        val interLeft = maxOf(a.left, b.left)
        val interTop = maxOf(a.top, b.top)
        val interRight = minOf(a.right, b.right)
        val interBottom = minOf(a.bottom, b.bottom)
        val interW = (interRight - interLeft).coerceAtLeast(0f)
        val interH = (interBottom - interTop).coerceAtLeast(0f)
        val interArea = interW * interH
        if (interArea <= 0f) return 0f
        val unionArea = (a.width * a.height) + (b.width * b.height) - interArea
        return if (unionArea > 0f) interArea / unionArea else 0f
    }
}

/**
 * Compares reconstructed objects against the original page to prevent silent low-confidence
 * acceptance, duplicates, missing masks, or severe resolution/color degradation.
 */
object QualityAssuranceEngine {

    fun inspect(
        page: PdfPageModel,
        candidates: List<ReconstructedObject>,
        existingElements: List<PdfElement> = page.activeElements,
        sourceBitmap: Bitmap? = page.backgroundConfig.imageBitmap ?: page.pageBackgroundBitmap
    ): QualityAssuranceReport {
        val issues = mutableListOf<QualityIssue>()
        var duplicateCount = 0
        var lowConfidenceCount = 0
        var missingMaskCount = 0
        var overlapWarnings = 0

        // 1. Check for duplicates against existing elements & within candidates
        for (i in candidates.indices) {
            val c = candidates[i]
            if (c.confidenceScore < 0.72f) {
                lowConfidenceCount++
                issues.add(
                    QualityIssue(
                        code = "LOW_CONFIDENCE",
                        message = "${c.label.ifBlank { c.category.name }} has ${(c.confidenceScore * 100).toInt()}% confidence — review recommended.",
                        severity = QualityIssue.Severity.WARNING,
                        elementId = c.id
                    )
                )
            }
            if (c.origin == com.example.model.ElementOrigin.AI_SEGMENTED && c.alphaMask == null && c.extractedBitmap == null) {
                missingMaskCount++
                issues.add(
                    QualityIssue(
                        code = "MISSING_MASK",
                        message = "Segmented object '${c.label}' is missing its alpha mask.",
                        severity = QualityIssue.Severity.CRITICAL,
                        elementId = c.id
                    )
                )
            }
            // Check duplicate box vs existing page elements
            val dupExisting = existingElements.any { e ->
                !e.isDeleted && LayoutReconstructionEngine.computeIoU(c.reconstructedCoords, e.bounds) > 0.78f &&
                    ((c.textContent != null && e is com.example.model.PdfTextElement && e.text.trim().equals(c.textContent.trim(), ignoreCase = true)) ||
                        (c.category == LayerCategory.IMAGES && e is com.example.model.PdfImageElement))
            }
            if (dupExisting) {
                duplicateCount++
                issues.add(
                    QualityIssue(
                        code = "POSSIBLE_DUPLICATE",
                        message = "'${c.label}' closely overlaps an existing object on page ${page.pageIndex + 1}.",
                        severity = QualityIssue.Severity.WARNING,
                        elementId = c.id
                    )
                )
            }
            // Check severe overlap within batch
            for (j in i + 1 until candidates.size) {
                val iou = LayoutReconstructionEngine.computeIoU(c.reconstructedCoords, candidates[j].reconstructedCoords)
                if (iou > 0.85f && c.category == candidates[j].category) {
                    duplicateCount++
                } else if (iou > 0.35f) {
                    overlapWarnings++
                }
            }
            // Bounding box sanity check
            if (c.reconstructedCoords.width < 2f || c.reconstructedCoords.height < 2f ||
                c.reconstructedCoords.left < -10f || c.reconstructedCoords.top < -10f ||
                abs(c.reconstructedCoords.right - c.reconstructedCoords.left) <= 0f
            ) {
                issues.add(
                    QualityIssue(
                        code = "INVALID_BOUNDS",
                        message = "Object '${c.label}' has degenerate bounding coordinates.",
                        severity = QualityIssue.Severity.CRITICAL,
                        elementId = c.id
                    )
                )
            }
        }

        val visualDiff = if (sourceBitmap != null && candidates.isNotEmpty()) {
            VisualReconstructionValidator.compareAndValidate(sourceBitmap, page, candidates)
        } else null

        if (visualDiff != null) {
            for (missRect in visualDiff.missingObjectRegions) {
                issues.add(
                    QualityIssue(
                        code = "MISSING_REGION",
                        message = "Uncovered visual region at (${missRect.left.toInt()}, ${missRect.top.toInt()}) — tap Re-Analyze Region (2nd Pass).",
                        severity = QualityIssue.Severity.WARNING,
                        regionPdf = missRect
                    )
                )
            }
            for (tIssue in visualDiff.tableStructureIssues) {
                issues.add(
                    QualityIssue(
                        code = "TABLE_STRUCTURE",
                        message = tIssue,
                        severity = QualityIssue.Severity.WARNING
                    )
                )
            }
        }

        val overallConf = if (candidates.isEmpty()) 1f else candidates.map { it.confidenceScore }.average().toFloat()
        val criticalCount = issues.count { it.severity == QualityIssue.Severity.CRITICAL }
        val passedAuto = criticalCount == 0 && overallConf >= 0.65f

        return QualityAssuranceReport(
            pageIndex = page.pageIndex,
            overallConfidence = overallConf,
            duplicateCount = duplicateCount,
            lowConfidenceCount = lowConfidenceCount,
            missingMaskCount = missingMaskCount,
            overlapWarnings = overlapWarnings,
            colorDeltaPercent = visualDiff?.meanColorDeltaPercent ?: 0f,
            issues = issues,
            passedAutoAccept = passedAuto,
            visualSimilarityScore = visualDiff?.visualSimilarityScore ?: 1.0f,
            missingRegionCount = visualDiff?.missingObjectRegions?.size ?: 0,
            visualDiffReport = visualDiff
        )
    }
}
