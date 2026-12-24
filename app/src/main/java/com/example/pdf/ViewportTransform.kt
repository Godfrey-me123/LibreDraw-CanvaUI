package com.example.pdf

import androidx.compose.ui.geometry.Offset
import com.example.model.PdfDocumentModel
import kotlin.math.abs
import kotlin.math.min

enum class ViewportFitMode {
    FIT_PAGE,
    FIT_WIDTH,
    CUSTOM
}

data class PageLayoutSlot(
    val pageIndex: Int,
    val leftPt: Float,
    val topPt: Float,
    val widthPt: Float,
    val heightPt: Float
) {
    val rightPt: Float get() = leftPt + widthPt
    val bottomPt: Float get() = topPt + heightPt
    val centerXPt: Float get() = leftPt + (widthPt / 2f)
    val centerYPt: Float get() = topPt + (heightPt / 2f)
}

data class DocumentLayout(
    val pages: List<PageLayoutSlot>,
    val maxPageWidthPt: Float,
    val totalHeightPt: Float,
    val pageGapPt: Float
)

/**
 * Pure viewing transformation engine strictly separated from PDF document coordinates.
 * None of these functions mutate PDF page dimensions, object coordinates, or formatting.
 */
object ViewportTransform {

    const val MIN_ZOOM_SCALE = 0.25f
    const val MAX_ZOOM_SCALE = 6.0f

    fun buildLayout(
        document: PdfDocumentModel?,
        pageGapPt: Float = 18f
    ): DocumentLayout {
        if (document == null || document.pages.isEmpty()) {
            return DocumentLayout(
                pages = emptyList(),
                maxPageWidthPt = 612f,
                totalHeightPt = 792f,
                pageGapPt = pageGapPt
            )
        }

        val maxW = document.pages.maxOf { it.widthPt }.coerceAtLeast(1f)
        val slots = ArrayList<PageLayoutSlot>(document.pages.size)
        var currentTopPt = 0f

        for ((index, page) in document.pages.withIndex()) {
            val leftPt = (maxW - page.widthPt) / 2f
            slots.add(
                PageLayoutSlot(
                    pageIndex = index,
                    leftPt = leftPt,
                    topPt = currentTopPt,
                    widthPt = page.widthPt,
                    heightPt = page.heightPt
                )
            )
            currentTopPt += page.heightPt + pageGapPt
        }

        val totalH = (currentTopPt - pageGapPt).coerceAtLeast(1f)
        return DocumentLayout(
            pages = slots,
            maxPageWidthPt = maxW,
            totalHeightPt = totalH,
            pageGapPt = pageGapPt
        )
    }

    fun computeFitPageScale(
        pageWidthPt: Float,
        pageHeightPt: Float,
        viewportWidthPx: Float,
        viewportHeightPx: Float,
        marginPx: Float
    ): Float {
        if (viewportWidthPx <= 0f || viewportHeightPx <= 0f || pageWidthPt <= 0f || pageHeightPt <= 0f) {
            return 1.0f
        }
        val availW = (viewportWidthPx - marginPx).coerceAtLeast(48f)
        val availH = (viewportHeightPx - marginPx).coerceAtLeast(48f)
        return min(availW / pageWidthPt, availH / pageHeightPt).coerceIn(MIN_ZOOM_SCALE, MAX_ZOOM_SCALE)
    }

    fun computeFitWidthScale(
        pageWidthPt: Float,
        viewportWidthPx: Float,
        marginPx: Float
    ): Float {
        if (viewportWidthPx <= 0f || pageWidthPt <= 0f) {
            return 1.0f
        }
        val availW = (viewportWidthPx - marginPx).coerceAtLeast(48f)
        return (availW / pageWidthPt).coerceIn(MIN_ZOOM_SCALE, MAX_ZOOM_SCALE)
    }

    /**
     * Scales around the midpoint (centroid) between the user's fingers while optionally applying
     * simultaneous two-finger pan. Keeps the document coordinate beneath [centroid] anchored.
     */
    fun zoomAroundPoint(
        currentScale: Float,
        currentPan: Offset,
        zoomFactor: Float,
        centroid: Offset,
        panDelta: Offset = Offset.Zero,
        minScale: Float = MIN_ZOOM_SCALE,
        maxScale: Float = MAX_ZOOM_SCALE
    ): Pair<Float, Offset> {
        val safeCurrentScale = currentScale.coerceAtLeast(0.01f)
        val newScale = (safeCurrentScale * zoomFactor).coerceIn(minScale, maxScale)
        val effectiveFactor = newScale / safeCurrentScale
        val newPan = Offset(
            x = centroid.x - (centroid.x - currentPan.x) * effectiveFactor + panDelta.x,
            y = centroid.y - (centroid.y - currentPan.y) * effectiveFactor + panDelta.y
        )
        return newScale to newPan
    }

    /**
     * Constrains pan offset so the document remains accessible and centered when smaller than
     * the viewport, while allowing free 2D inspection when zoomed in or multi-page.
     */
    fun clampPan(
        pan: Offset,
        scale: Float,
        layout: DocumentLayout,
        viewportWidthPx: Float,
        viewportHeightPx: Float,
        paddingPx: Float
    ): Offset {
        if (viewportWidthPx <= 0f || viewportHeightPx <= 0f) return pan

        val contentWidthPx = layout.maxPageWidthPt * scale
        val contentHeightPx = layout.totalHeightPt * scale

        val clampedX = if (contentWidthPx + paddingPx * 2f <= viewportWidthPx) {
            (viewportWidthPx - contentWidthPx) / 2f
        } else {
            val minPanX = viewportWidthPx - paddingPx - contentWidthPx
            val maxPanX = paddingPx
            pan.x.coerceIn(minPanX, maxPanX)
        }

        val clampedY = if (contentHeightPx + paddingPx * 2f <= viewportHeightPx) {
            (viewportHeightPx - contentHeightPx) / 2f
        } else {
            val minPanY = viewportHeightPx - paddingPx - contentHeightPx
            val maxPanY = paddingPx
            pan.y.coerceIn(minPanY, maxPanY)
        }

        return Offset(clampedX, clampedY)
    }

    fun computePanForPage(
        layout: DocumentLayout,
        pageIndex: Int,
        scale: Float,
        viewportWidthPx: Float,
        viewportHeightPx: Float,
        paddingPx: Float
    ): Offset {
        val slot = layout.pages.getOrNull(pageIndex) ?: return Offset.Zero
        val pageWidthPx = slot.widthPt * scale
        val pageHeightPx = slot.heightPt * scale

        val rawPanX = if (pageWidthPx + paddingPx * 2f <= viewportWidthPx) {
            (viewportWidthPx - pageWidthPx) / 2f - (slot.leftPt * scale)
        } else {
            paddingPx - (slot.leftPt * scale)
        }

        val targetTopY = if (pageHeightPx + paddingPx * 2f <= viewportHeightPx) {
            (viewportHeightPx - pageHeightPx) / 2f
        } else {
            paddingPx
        }
        val rawPanY = targetTopY - (slot.topPt * scale)

        return clampPan(
            pan = Offset(rawPanX, rawPanY),
            scale = scale,
            layout = layout,
            viewportWidthPx = viewportWidthPx,
            viewportHeightPx = viewportHeightPx,
            paddingPx = paddingPx
        )
    }

    fun pageTopLeftOnScreen(
        slot: PageLayoutSlot,
        scale: Float,
        panOffset: Offset
    ): Offset {
        return Offset(
            x = (slot.leftPt * scale) + panOffset.x,
            y = (slot.topPt * scale) + panOffset.y
        )
    }

    fun findVisiblePageIndex(
        layout: DocumentLayout,
        panOffset: Offset,
        scale: Float,
        viewportHeightPx: Float
    ): Int {
        if (layout.pages.isEmpty()) return 0
        val viewportCenterY = viewportHeightPx / 2f
        return layout.pages.minByOrNull { slot ->
            val pageCenterY = (slot.centerYPt * scale) + panOffset.y
            abs(pageCenterY - viewportCenterY)
        }?.pageIndex ?: 0
    }

    fun findPageAtScreenPoint(
        layout: DocumentLayout,
        screenPoint: Offset,
        panOffset: Offset,
        scale: Float
    ): PageLayoutSlot? {
        if (scale <= 0f) return null
        val docX = (screenPoint.x - panOffset.x) / scale
        val docY = (screenPoint.y - panOffset.y) / scale
        return layout.pages.firstOrNull { slot ->
            docX in slot.leftPt..slot.rightPt && docY in slot.topPt..slot.bottomPt
        }
    }
}
