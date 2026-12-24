package com.example.pdf

import com.example.model.PdfElement
import com.example.model.PdfRect
import com.example.model.PdfTextElement
import com.example.model.PdfTextFragment
import java.util.UUID
import kotlin.math.abs

object TextConsolidationEngine {

    /**
     * Finds related adjacent text fragments on the page that visually belong
     * to the same paragraph or text block as the target element.
     */
    fun findRelatedFragments(
        target: PdfTextElement,
        allElements: List<PdfElement>
    ): List<PdfTextElement> {
        val textElements = allElements.filterIsInstance<PdfTextElement>().filterNot { it.isDeleted }
        val related = mutableSetOf<PdfTextElement>()
        related.add(target)

        var addedAny = true
        while (addedAny) {
            addedAny = false
            for (candidate in textElements) {
                if (candidate in related) continue
                // Check if candidate is adjacent to ANY element currently in the related cluster
                val isAdjacent = related.any { areAdjacent(it, candidate) }
                if (isAdjacent) {
                    related.add(candidate)
                    addedAny = true
                }
            }
        }

        // Return ordered top-to-bottom, then left-to-right
        return related.sortedWith(
            compareBy<PdfTextElement> { it.bounds.top }
                .thenBy { it.bounds.left }
        )
    }

    private fun areAdjacent(a: PdfTextElement, b: PdfTextElement): Boolean {
        // 1. Same line adjacent check
        val onSameLine = abs(a.bounds.top - b.bounds.top) < 6f &&
                         abs(a.bounds.bottom - b.bounds.bottom) < 6f
        if (onSameLine) {
            val horizontalGap = if (b.bounds.left >= a.bounds.right) {
                b.bounds.left - a.bounds.right
            } else {
                a.bounds.left - b.bounds.right
            }
            if (horizontalGap <= (maxOf(a.fontSizePt, b.fontSizePt) * 2f)) {
                return true
            }
        }

        // 2. Consecutive lines in same column check
        val verticalOverlap = if (b.bounds.top >= a.bounds.bottom) {
            b.bounds.top - a.bounds.bottom
        } else {
            a.bounds.top - b.bounds.bottom
        }
        val normalLineGap = maxOf(a.fontSizePt, b.fontSizePt) * 1.5f
        if (verticalOverlap in -2f..normalLineGap) {
            // Check horizontal column overlap or alignment
            val leftAlignDiff = abs(a.bounds.left - b.bounds.left)
            val overlapWidth = minOf(a.bounds.right, b.bounds.right) - maxOf(a.bounds.left, b.bounds.left)
            if (leftAlignDiff < 20f || overlapWidth > 10f) {
                return true
            }
        }

        return false
    }

    /**
     * Consolidates multiple adjacent text elements into one unified editable text object.
     * Retains all original fragments for traceability and formatting.
     */
    fun consolidate(elements: List<PdfTextElement>): PdfTextElement {
        require(elements.isNotEmpty()) { "Cannot consolidate empty list" }
        if (elements.size == 1) return elements.first().copy(isConsolidated = true)

        val sorted = elements.sortedWith(
            compareBy<PdfTextElement> { it.bounds.top }
                .thenBy { it.bounds.left }
        )

        val first = sorted.first()
        val pageIndex = first.pageIndex

        val minLeft = sorted.minOf { it.bounds.left }
        val minTop = sorted.minOf { it.bounds.top }
        val maxRight = sorted.maxOf { it.bounds.right }
        val maxBottom = sorted.maxOf { it.bounds.bottom }
        val unionBounds = PdfRect(minLeft, minTop, maxRight, maxBottom)

        val textBuilder = StringBuilder()
        val allFragments = mutableListOf<PdfTextFragment>()

        var previousTop = sorted[0].bounds.top
        for (i in sorted.indices) {
            val elem = sorted[i]
            allFragments.addAll(elem.fragments)

            if (i > 0) {
                // Determine whether to insert newline or space
                val isNewLine = abs(elem.bounds.top - previousTop) > (elem.fontSizePt * 0.7f)
                if (isNewLine) {
                    textBuilder.append("\n")
                } else if (!textBuilder.endsWith(" ")) {
                    textBuilder.append(" ")
                }
            }
            textBuilder.append(elem.text.trim())
            previousTop = elem.bounds.top
        }

        return PdfTextElement(
            id = UUID.randomUUID().toString(),
            pageIndex = pageIndex,
            bounds = unionBounds,
            rotation = first.rotation,
            zIndex = sorted.maxOf { it.zIndex },
            isModified = true,
            text = textBuilder.toString(),
            originalText = textBuilder.toString(),
            fontFamily = first.fontFamily,
            fontSizePt = first.fontSizePt,
            isBold = first.isBold,
            isItalic = first.isItalic,
            isUnderline = first.isUnderline,
            colorArgb = first.colorArgb,
            alignment = first.alignment,
            fragments = allFragments,
            isConsolidated = true
        )
    }
}
