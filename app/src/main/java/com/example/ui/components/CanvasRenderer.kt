package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.PointF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.ai.DocumentStructureEngine
import com.example.ai.ObjectSegmentationEngine
import com.example.model.BlendModeType
import com.example.model.HandleType
import com.example.model.MagicToolMode
import com.example.model.PageBackgroundConfig
import com.example.model.PdfDocumentModel
import com.example.model.PdfElement
import com.example.model.PdfImageElement
import com.example.model.PdfRect
import com.example.model.PdfShapeElement
import com.example.model.PdfTableElement
import com.example.model.PdfTextElement
import com.example.model.ShapeType
import com.example.model.TextAlignment
import com.example.pdf.PdfCoordinateTransformer
import com.example.pdf.ViewportFitMode
import com.example.pdf.ViewportTransform
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

private val WorkspaceGrey = Color(0xFFE5E7EB)
private val PageShadowColor = Color(0x260F172A)
private val PageBorderColor = Color(0xFFCBD5E1)

@Composable
fun PdfCanvasView(
    document: PdfDocumentModel?,
    currentPageIndex: Int,
    documentLoadId: Int,
    fitMode: ViewportFitMode,
    resetFitZoomTrigger: Int,
    scrollToPageRequest: Pair<Int, Int>?,
    selectedElementIds: Set<String>,
    canvasScale: Float,
    canvasPanOffset: Offset,
    editingTextElementId: String?,
    isReaderMode: Boolean = true,
    showGrid: Boolean = false,
    showRulers: Boolean = false,
    magicToolMode: MagicToolMode = MagicToolMode.NONE,
    onMagicPointTap: (pageIndex: Int, pdfX: Float, pdfY: Float) -> Unit = { _, _, _ -> },
    onMaskBrushStroke: (pageIndex: Int, pdfX: Float, pdfY: Float) -> Unit = { _, _, _ -> },
    onRectSelect: (pageIndex: Int, rectPdf: PdfRect) -> Unit = { _, _ -> },
    onLassoSelect: (pageIndex: Int, pointsPdf: List<PointF>) -> Unit = { _, _ -> },
    onFreehandDrawComplete: (pageIndex: Int, pointsPdf: List<PointF>, isSignature: Boolean) -> Unit = { _, _, _ -> },
    cloneSourcePointPdf: Pair<Float, Float>? = null,
    onEyedropperTap: (pageIndex: Int, pdfX: Float, pdfY: Float) -> Unit = { _, _, _ -> },
    onCloneSourceTap: (pdfX: Float, pdfY: Float) -> Unit = { _, _ -> },
    onClonePaintStroke: (pageIndex: Int, targetPdfX: Float, targetPdfY: Float) -> Unit = { _, _, _ -> },
    onSelectObject: (String?, Boolean) -> Unit,
    onDoubleTapText: (String) -> Unit,
    onLongPressObject: (String) -> Unit = {},
    onStartTransform: (HandleType, PointF) -> Unit,
    onUpdateTransform: (PointF) -> Unit,
    onEndTransform: () -> Unit,
    onViewportTransformChanged: (Float, Offset, Boolean) -> Unit,
    onVisiblePageChanged: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    if (document == null || document.pages.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(WorkspaceGrey),
            contentAlignment = Alignment.Center
        ) {
            Text("No Document Loaded", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }

    val density = LocalDensity.current
    val viewConfig = LocalViewConfiguration.current
    val documentLayout = remember(document) {
        ViewportTransform.buildLayout(document, pageGapPt = 18f)
    }

    var localScale by remember { mutableFloatStateOf(canvasScale) }
    var localPan by remember { mutableStateOf(canvasPanOffset) }
    var lastFittedLoadId by remember { mutableIntStateOf(-1) }
    var lastHandledScrollCounter by remember { mutableIntStateOf(-1) }
    var measurePoints by remember { mutableStateOf<List<Pair<Int, PointF>>>(emptyList()) }
    var activeDrawPageIndex by remember { mutableIntStateOf(-1) }
    var activeStrokePdfPoints by remember { mutableStateOf<List<PointF>>(emptyList()) }
    var activeRectStartPdf by remember { mutableStateOf<PointF?>(null) }
    var activeRectEndPdf by remember { mutableStateOf<PointF?>(null) }

    val blurredBackgroundCache = remember(document.pages.map { Triple(it.pageIndex, it.backgroundConfig.imageBitmap, it.backgroundConfig.backgroundBlurRadiusPx) }) {
        document.pages.associate { page ->
            val src = page.backgroundConfig.imageBitmap
            val radius = page.backgroundConfig.backgroundBlurRadiusPx
            val bmp = if (src != null && radius > 0.5f) {
                DocumentStructureEngine.blurBitmap(src, radius)
            } else null
            page.pageIndex to bmp
        }
    }

    val latestDocument by rememberUpdatedState(document)
    val latestLayout by rememberUpdatedState(documentLayout)
    val latestSelection by rememberUpdatedState(selectedElementIds)
    val latestReaderMode by rememberUpdatedState(isReaderMode)
    val latestEditingId by rememberUpdatedState(editingTextElementId)
    val latestMagicMode by rememberUpdatedState(magicToolMode)
    val latestOnMagicTap by rememberUpdatedState(onMagicPointTap)
    val latestOnMaskBrush by rememberUpdatedState(onMaskBrushStroke)
    val latestOnRectSelect by rememberUpdatedState(onRectSelect)
    val latestOnLassoSelect by rememberUpdatedState(onLassoSelect)
    val latestOnFreehandComplete by rememberUpdatedState(onFreehandDrawComplete)
    val latestOnEyedropperTap by rememberUpdatedState(onEyedropperTap)
    val latestOnCloneSourceTap by rememberUpdatedState(onCloneSourceTap)
    val latestOnClonePaint by rememberUpdatedState(onClonePaintStroke)
    val latestCloneSource by rememberUpdatedState(cloneSourcePointPdf)
    var polygonVertices by remember { mutableStateOf<List<Pair<Int, PointF>>>(emptyList()) }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(WorkspaceGrey)
            .testTag("pdf_canvas_workspace")
    ) {
        val viewportWidthPx = constraints.maxWidth.toFloat()
        val viewportHeightPx = constraints.maxHeight.toFloat()
        val workspacePaddingPx = with(density) { 14.dp.toPx() }
        val rotHandleOffsetPx = with(density) { 24.dp.toPx() }
        val handleTouchRadiusPx = with(density) { 22.dp.toPx() }

        LaunchedEffect(documentLoadId, fitMode, resetFitZoomTrigger, viewportWidthPx, viewportHeightPx) {
            if (viewportWidthPx <= 0f || viewportHeightPx <= 0f || documentLayout.pages.isEmpty()) {
                return@LaunchedEffect
            }
            if (fitMode == ViewportFitMode.FIT_PAGE || fitMode == ViewportFitMode.FIT_WIDTH) {
                val targetPage = if (lastFittedLoadId != documentLoadId) {
                    0
                } else {
                    currentPageIndex.coerceIn(0, documentLayout.pages.lastIndex)
                }
                val slot = documentLayout.pages[targetPage]
                val fittedScale = if (fitMode == ViewportFitMode.FIT_PAGE) {
                    ViewportTransform.computeFitPageScale(
                        pageWidthPt = slot.widthPt,
                        pageHeightPt = slot.heightPt,
                        viewportWidthPx = viewportWidthPx,
                        viewportHeightPx = viewportHeightPx,
                        marginPx = workspacePaddingPx * 2f
                    )
                } else {
                    ViewportTransform.computeFitWidthScale(
                        pageWidthPt = slot.widthPt,
                        viewportWidthPx = viewportWidthPx,
                        marginPx = workspacePaddingPx * 2f
                    )
                }
                val fittedPan = ViewportTransform.computePanForPage(
                    layout = documentLayout,
                    pageIndex = targetPage,
                    scale = fittedScale,
                    viewportWidthPx = viewportWidthPx,
                    viewportHeightPx = viewportHeightPx,
                    paddingPx = workspacePaddingPx
                )
                localScale = fittedScale
                localPan = fittedPan
                lastFittedLoadId = documentLoadId
                onViewportTransformChanged(fittedScale, fittedPan, false)
            }
        }

        LaunchedEffect(scrollToPageRequest, viewportWidthPx, viewportHeightPx) {
            val req = scrollToPageRequest ?: return@LaunchedEffect
            val (targetIndex, counter) = req
            if (counter == lastHandledScrollCounter) return@LaunchedEffect
            if (viewportWidthPx <= 0f || viewportHeightPx <= 0f) return@LaunchedEffect
            if (targetIndex !in documentLayout.pages.indices) return@LaunchedEffect

            lastHandledScrollCounter = counter
            val targetPan = ViewportTransform.computePanForPage(
                layout = documentLayout,
                pageIndex = targetIndex,
                scale = localScale,
                viewportWidthPx = viewportWidthPx,
                viewportHeightPx = viewportHeightPx,
                paddingPx = workspacePaddingPx
            )
            localPan = targetPan
            onViewportTransformChanged(localScale, targetPan, false)
        }

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                // 1. Multi-touch pinch-zoom around midpoint + free 2D panning + handle/object dragging
                .pointerInput(documentLoadId, documentLayout, viewportWidthPx, viewportHeightPx) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val touchSlop = viewConfig.touchSlop
                        val doc = latestDocument
                        val layout = latestLayout

                        var handleHit = HandleType.NONE
                        var selectedBodyHit = false
                        var targetPageSlotIndex = -1
                        var targetPageTopLeft = Offset.Zero

                        // Interactive drag modes: Rect Select, Freehand Lasso, Selection Brush, Clone Brush, Freehand Draw, Signature Draw
                        val modeNow = latestMagicMode
                        if (modeNow == MagicToolMode.RECT_SELECT ||
                            modeNow == MagicToolMode.FREEHAND_LASSO ||
                            modeNow == MagicToolMode.SELECTION_BRUSH ||
                            (modeNow == MagicToolMode.CLONE_BRUSH && latestCloneSource != null) ||
                            modeNow == MagicToolMode.FREEHAND_DRAW ||
                            modeNow == MagicToolMode.SIGNATURE_DRAW
                        ) {
                            val drawSlot = ViewportTransform.findPageAtScreenPoint(layout, down.position, localPan, localScale)
                            if (drawSlot != null) {
                                val topLeft = ViewportTransform.pageTopLeftOnScreen(drawSlot, localScale, localPan)
                                val startPdf = PdfCoordinateTransformer.screenToPdf(down.position, topLeft, localScale)
                                activeDrawPageIndex = drawSlot.pageIndex
                                if (modeNow == MagicToolMode.RECT_SELECT) {
                                    activeRectStartPdf = startPdf
                                    activeRectEndPdf = startPdf
                                } else if (modeNow == MagicToolMode.CLONE_BRUSH) {
                                    latestOnClonePaint(drawSlot.pageIndex, startPdf.x, startPdf.y)
                                    activeStrokePdfPoints = listOf(startPdf)
                                } else if (modeNow == MagicToolMode.SELECTION_BRUSH) {
                                    latestOnMaskBrush(drawSlot.pageIndex, startPdf.x, startPdf.y)
                                    activeStrokePdfPoints = listOf(startPdf)
                                } else {
                                    activeStrokePdfPoints = listOf(startPdf)
                                }
                                down.consume()
                                try {
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val pressed = event.changes.firstOrNull { it.id == down.id }
                                            ?: event.changes.firstOrNull()
                                            ?: break
                                        if (!pressed.pressed) break
                                        if (pressed.positionChange() != Offset.Zero) {
                                            pressed.consume()
                                            val curPdf = PdfCoordinateTransformer.screenToPdf(pressed.position, topLeft, localScale)
                                            if (modeNow == MagicToolMode.RECT_SELECT) {
                                                activeRectEndPdf = curPdf
                                            } else if (modeNow == MagicToolMode.CLONE_BRUSH) {
                                                latestOnClonePaint(drawSlot.pageIndex, curPdf.x, curPdf.y)
                                                activeStrokePdfPoints = activeStrokePdfPoints + curPdf
                                            } else if (modeNow == MagicToolMode.SELECTION_BRUSH) {
                                                latestOnMaskBrush(drawSlot.pageIndex, curPdf.x, curPdf.y)
                                                activeStrokePdfPoints = activeStrokePdfPoints + curPdf
                                            } else {
                                                activeStrokePdfPoints = activeStrokePdfPoints + curPdf
                                            }
                                        }
                                    }
                                    when (modeNow) {
                                        MagicToolMode.RECT_SELECT -> {
                                            val s = activeRectStartPdf
                                            val e = activeRectEndPdf
                                            if (s != null && e != null) {
                                                val rect = PdfRect(
                                                    minOf(s.x, e.x), minOf(s.y, e.y),
                                                    maxOf(s.x, e.x), maxOf(s.y, e.y)
                                                )
                                                if (rect.width >= 4f && rect.height >= 4f) {
                                                    latestOnRectSelect(drawSlot.pageIndex, rect)
                                                }
                                            }
                                        }
                                        MagicToolMode.FREEHAND_LASSO -> {
                                            if (activeStrokePdfPoints.size >= 3) {
                                                latestOnLassoSelect(drawSlot.pageIndex, activeStrokePdfPoints)
                                            }
                                        }
                                        MagicToolMode.SELECTION_BRUSH -> {
                                            if (activeStrokePdfPoints.size >= 3) {
                                                latestOnLassoSelect(drawSlot.pageIndex, activeStrokePdfPoints)
                                            }
                                        }
                                        MagicToolMode.FREEHAND_DRAW -> {
                                            if (activeStrokePdfPoints.size >= 2) {
                                                latestOnFreehandComplete(drawSlot.pageIndex, activeStrokePdfPoints, false)
                                            }
                                        }
                                        MagicToolMode.SIGNATURE_DRAW -> {
                                            if (activeStrokePdfPoints.size >= 2) {
                                                latestOnFreehandComplete(drawSlot.pageIndex, activeStrokePdfPoints, true)
                                            }
                                        }
                                        else -> Unit
                                    }
                                } finally {
                                    activeDrawPageIndex = -1
                                    activeStrokePdfPoints = emptyList()
                                    activeRectStartPdf = null
                                    activeRectEndPdf = null
                                }
                                return@awaitEachGesture
                            }
                        }

                        if (!latestReaderMode && latestEditingId == null && latestSelection.size == 1) {
                            val selectedId = latestSelection.first()
                            for (page in doc.pages) {
                                val elem = page.findElementById(selectedId)
                                if (elem != null && elem.isVisible && !page.isEffectivelyLocked(elem)) {
                                    val slot = layout.pages.getOrNull(page.pageIndex) ?: continue
                                    val topLeft = ViewportTransform.pageTopLeftOnScreen(slot, localScale, localPan)
                                    val h = PdfCoordinateTransformer.hitTestHandle(
                                        touchScreenPoint = down.position,
                                        bounds = elem.bounds,
                                        rotationDeg = elem.rotation,
                                        pageTopLeftOnScreen = topLeft,
                                        scale = localScale,
                                        touchRadiusPx = handleTouchRadiusPx,
                                        rotationHandleOffsetPx = rotHandleOffsetPx
                                    )
                                    if (h != HandleType.NONE) {
                                        handleHit = h
                                        targetPageSlotIndex = page.pageIndex
                                        targetPageTopLeft = topLeft
                                        break
                                    }
                                    val pdfPt = PdfCoordinateTransformer.screenToPdf(down.position, topLeft, localScale)
                                    if (elem.bounds.contains(pdfPt.x, pdfPt.y, (8f / localScale).coerceIn(3f, 12f))) {
                                        selectedBodyHit = true
                                        targetPageSlotIndex = page.pageIndex
                                        targetPageTopLeft = topLeft
                                        break
                                    }
                                }
                            }
                        }

                        if (handleHit != HandleType.NONE && targetPageSlotIndex >= 0) {
                            val startPdfPt = PdfCoordinateTransformer.screenToPdf(down.position, targetPageTopLeft, localScale)
                            onVisiblePageChanged(targetPageSlotIndex)
                            onStartTransform(handleHit, startPdfPt)
                            down.consume()

                            try {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id }
                                        ?: event.changes.firstOrNull()
                                        ?: break
                                    if (!change.pressed) break
                                    if (change.positionChange() != Offset.Zero) {
                                        change.consume()
                                        val curPdfPt = PdfCoordinateTransformer.screenToPdf(change.position, targetPageTopLeft, localScale)
                                        onUpdateTransform(curPdfPt)
                                    }
                                }
                            } finally {
                                onEndTransform()
                            }
                            return@awaitEachGesture
                        }

                        var panOrZoomActive = false
                        var objectMoveActive = false
                        var totalSingleDelta = Offset.Zero

                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val pressedCount = event.changes.count { it.pressed }
                                if (pressedCount == 0) break

                                if (pressedCount >= 2 && !objectMoveActive) {
                                    panOrZoomActive = true
                                    val zoomChange = event.calculateZoom()
                                    val panDelta = event.calculatePan()
                                    val centroid = event.calculateCentroid(useCurrent = true)
                                    if (centroid != Offset.Unspecified && (abs(zoomChange - 1f) > 0.001f || panDelta != Offset.Zero)) {
                                        val (rawScale, rawPan) = ViewportTransform.zoomAroundPoint(
                                            currentScale = localScale,
                                            currentPan = localPan,
                                            zoomFactor = zoomChange,
                                            centroid = centroid,
                                            panDelta = panDelta
                                        )
                                        val clampedPan = ViewportTransform.clampPan(
                                            pan = rawPan,
                                            scale = rawScale,
                                            layout = layout,
                                            viewportWidthPx = viewportWidthPx,
                                            viewportHeightPx = viewportHeightPx,
                                            paddingPx = workspacePaddingPx
                                        )
                                        localScale = rawScale
                                        localPan = clampedPan
                                        onViewportTransformChanged(rawScale, clampedPan, true)
                                        onVisiblePageChanged(
                                            ViewportTransform.findVisiblePageIndex(
                                                layout = layout,
                                                panOffset = clampedPan,
                                                scale = rawScale,
                                                viewportHeightPx = viewportHeightPx
                                            )
                                        )
                                    }
                                    event.changes.forEach { it.consume() }
                                } else if (pressedCount == 1) {
                                    val dragDelta = event.calculatePan()
                                    if (objectMoveActive) {
                                        val pointer = event.changes.firstOrNull { it.pressed }
                                        if (pointer != null && pointer.positionChange() != Offset.Zero) {
                                            pointer.consume()
                                            val curPdfPt = PdfCoordinateTransformer.screenToPdf(
                                                pointer.position,
                                                targetPageTopLeft,
                                                localScale
                                            )
                                            onUpdateTransform(curPdfPt)
                                        }
                                    } else if (panOrZoomActive) {
                                        if (dragDelta != Offset.Zero) {
                                            val clampedPan = ViewportTransform.clampPan(
                                                pan = localPan + dragDelta,
                                                scale = localScale,
                                                layout = layout,
                                                viewportWidthPx = viewportWidthPx,
                                                viewportHeightPx = viewportHeightPx,
                                                paddingPx = workspacePaddingPx
                                            )
                                            localPan = clampedPan
                                            onViewportTransformChanged(localScale, clampedPan, true)
                                            onVisiblePageChanged(
                                                ViewportTransform.findVisiblePageIndex(
                                                    layout = layout,
                                                    panOffset = clampedPan,
                                                    scale = localScale,
                                                    viewportHeightPx = viewportHeightPx
                                                )
                                            )
                                            event.changes.forEach { it.consume() }
                                        }
                                    } else {
                                        totalSingleDelta += dragDelta
                                        if (totalSingleDelta.getDistance() > touchSlop) {
                                            if (selectedBodyHit && targetPageSlotIndex >= 0) {
                                                objectMoveActive = true
                                                val startPdfPt = PdfCoordinateTransformer.screenToPdf(
                                                    down.position,
                                                    targetPageTopLeft,
                                                    localScale
                                                )
                                                onVisiblePageChanged(targetPageSlotIndex)
                                                onStartTransform(HandleType.NONE, startPdfPt)
                                                val pointer = event.changes.firstOrNull { it.pressed }
                                                if (pointer != null) {
                                                    pointer.consume()
                                                    val curPdfPt = PdfCoordinateTransformer.screenToPdf(
                                                        pointer.position,
                                                        targetPageTopLeft,
                                                        localScale
                                                    )
                                                    onUpdateTransform(curPdfPt)
                                                }
                                            } else {
                                                panOrZoomActive = true
                                                val clampedPan = ViewportTransform.clampPan(
                                                    pan = localPan + totalSingleDelta,
                                                    scale = localScale,
                                                    layout = layout,
                                                    viewportWidthPx = viewportWidthPx,
                                                    viewportHeightPx = viewportHeightPx,
                                                    paddingPx = workspacePaddingPx
                                                )
                                                localPan = clampedPan
                                                onViewportTransformChanged(localScale, clampedPan, true)
                                                onVisiblePageChanged(
                                                    ViewportTransform.findVisiblePageIndex(
                                                        layout = layout,
                                                        panOffset = clampedPan,
                                                        scale = localScale,
                                                        viewportHeightPx = viewportHeightPx
                                                    )
                                                )
                                                event.changes.forEach { it.consume() }
                                            }
                                        }
                                    }
                                }
                            }
                        } finally {
                            if (objectMoveActive) {
                                onEndTransform()
                            }
                        }
                    }
                }
                // 2. Tap, double-tap, and long-press object contextual trigger
                .pointerInput(documentLoadId, documentLayout) {
                    detectTapGestures(
                        onDoubleTap = { screenOffset ->
                            val doc = latestDocument
                            val layout = latestLayout
                            val slot = ViewportTransform.findPageAtScreenPoint(layout, screenOffset, localPan, localScale)
                                ?: return@detectTapGestures
                            val page = doc.pages.getOrNull(slot.pageIndex) ?: return@detectTapGestures
                            val pageTopLeft = ViewportTransform.pageTopLeftOnScreen(slot, localScale, localPan)
                            val pdfPt = PdfCoordinateTransformer.screenToPdf(screenOffset, pageTopLeft, localScale)
                            val tolerancePt = (6f / localScale).coerceIn(2f, 10f)
                            val hit = PdfCoordinateTransformer.hitTestElement(pdfPt, page.visibleActiveElements, tolerancePt)
                            if (hit is PdfTextElement) {
                                onVisiblePageChanged(slot.pageIndex)
                                onDoubleTapText(hit.id)
                            }
                        },
                        onLongPress = { screenOffset ->
                            val doc = latestDocument
                            val layout = latestLayout
                            val slot = ViewportTransform.findPageAtScreenPoint(layout, screenOffset, localPan, localScale)
                                ?: return@detectTapGestures
                            val page = doc.pages.getOrNull(slot.pageIndex) ?: return@detectTapGestures
                            val pageTopLeft = ViewportTransform.pageTopLeftOnScreen(slot, localScale, localPan)
                            val pdfPt = PdfCoordinateTransformer.screenToPdf(screenOffset, pageTopLeft, localScale)
                            val tolerancePt = (6f / localScale).coerceIn(2f, 10f)
                            val hit = PdfCoordinateTransformer.hitTestElement(pdfPt, page.visibleActiveElements, tolerancePt)
                            if (hit != null) {
                                onVisiblePageChanged(slot.pageIndex)
                                onLongPressObject(hit.id)
                            }
                        },
                        onTap = { screenOffset ->
                            val doc = latestDocument
                            val layout = latestLayout
                            val slot = ViewportTransform.findPageAtScreenPoint(layout, screenOffset, localPan, localScale)
                            if (slot == null) {
                                onSelectObject(null, false)
                                return@detectTapGestures
                            }
                            val page = doc.pages.getOrNull(slot.pageIndex) ?: return@detectTapGestures
                            val pageTopLeft = ViewportTransform.pageTopLeftOnScreen(slot, localScale, localPan)
                            val pdfPt = PdfCoordinateTransformer.screenToPdf(screenOffset, pageTopLeft, localScale)

                            // Route interactive Magic / Mask / Ruler taps before normal object selection
                            when (latestMagicMode) {
                                MagicToolMode.MAGIC_SELECT,
                                MagicToolMode.MAGIC_GRAB,
                                MagicToolMode.MAGIC_ERASER -> {
                                    onVisiblePageChanged(slot.pageIndex)
                                    latestOnMagicTap(slot.pageIndex, pdfPt.x, pdfPt.y)
                                    return@detectTapGestures
                                }
                                MagicToolMode.MAGIC_MASK_BRUSH,
                                MagicToolMode.SELECTION_BRUSH -> {
                                    onVisiblePageChanged(slot.pageIndex)
                                    latestOnMaskBrush(slot.pageIndex, pdfPt.x, pdfPt.y)
                                    return@detectTapGestures
                                }
                                MagicToolMode.EYEDROPPER -> {
                                    onVisiblePageChanged(slot.pageIndex)
                                    latestOnEyedropperTap(slot.pageIndex, pdfPt.x, pdfPt.y)
                                    return@detectTapGestures
                                }
                                MagicToolMode.CLONE_BRUSH -> {
                                    onVisiblePageChanged(slot.pageIndex)
                                    latestOnCloneSourceTap(pdfPt.x, pdfPt.y)
                                    return@detectTapGestures
                                }
                                MagicToolMode.POLYGON_LASSO -> {
                                    onVisiblePageChanged(slot.pageIndex)
                                    val samePage = polygonVertices.filter { it.first == slot.pageIndex }
                                    if (samePage.size >= 3) {
                                        val first = samePage.first().second
                                        val closeDist = hypot((pdfPt.x - first.x).toDouble(), (pdfPt.y - first.y).toDouble())
                                        if (closeDist < (18f / localScale).coerceIn(8f, 32f)) {
                                            latestOnLassoSelect(slot.pageIndex, samePage.map { it.second })
                                            polygonVertices = emptyList()
                                            return@detectTapGestures
                                        }
                                    }
                                    polygonVertices = samePage + (slot.pageIndex to pdfPt)
                                    return@detectTapGestures
                                }
                                MagicToolMode.MEASURE_RULER -> {
                                    val entry = slot.pageIndex to pdfPt
                                    measurePoints = if (measurePoints.size >= 2) listOf(entry) else measurePoints + entry
                                    return@detectTapGestures
                                }
                                MagicToolMode.RECT_SELECT,
                                MagicToolMode.FREEHAND_LASSO,
                                MagicToolMode.FREEHAND_DRAW,
                                MagicToolMode.SIGNATURE_DRAW,
                                MagicToolMode.NONE -> Unit
                            }

                            val tolerancePt = (6f / localScale).coerceIn(2f, 10f)
                            val hit = PdfCoordinateTransformer.hitTestElement(pdfPt, page.visibleActiveElements, tolerancePt)
                            onVisiblePageChanged(slot.pageIndex)
                            if (hit != null) {
                                onSelectObject(hit.id, false)
                            } else {
                                onSelectObject(null, false)
                            }
                        }
                    )
                }
        ) {
            val scale = localScale
            val pan = localPan
            val shadowOffsetX = 2.dp.toPx()
            val shadowOffsetY = 4.dp.toPx()
            val pageBorderPx = 1.dp.toPx()

            for (slot in documentLayout.pages) {
                val page = document.pages.getOrNull(slot.pageIndex) ?: continue
                val pageTopLeft = ViewportTransform.pageTopLeftOnScreen(slot, scale, pan)
                val pageW = slot.widthPt * scale
                val pageH = slot.heightPt * scale

                if (pageTopLeft.y + pageH < -64f || pageTopLeft.y > size.height + 64f ||
                    pageTopLeft.x + pageW < -64f || pageTopLeft.x > size.width + 64f
                ) {
                    continue
                }

                // 1. Soft paper drop shadow & white base
                drawRect(
                    color = PageShadowColor,
                    topLeft = Offset(pageTopLeft.x + shadowOffsetX, pageTopLeft.y + shadowOffsetY),
                    size = Size(pageW, pageH)
                )
                drawRect(
                    color = Color.White,
                    topLeft = pageTopLeft,
                    size = Size(pageW, pageH)
                )

                // 2. Render custom background & visible PDF objects clipped within page edges
                val bg = page.backgroundConfig
                clipRect(
                    left = pageTopLeft.x,
                    top = pageTopLeft.y,
                    right = pageTopLeft.x + pageW,
                    bottom = pageTopLeft.y + pageH
                ) {
                    if (bg.isTransparent || bg.isRemoved) {
                        drawTransparencyCheckerboard(pageTopLeft, pageW, pageH, tilePx = 12.dp.toPx())
                    }
                    if (!bg.isRemoved) {
                        drawPageBackground(bg, pageTopLeft, pageW, pageH, scale, blurredBackgroundCache[page.pageIndex])
                    }

                    val visibleElements = page.visibleActiveElements
                    for (element in visibleElements) {
                        if (element is PdfImageElement && element.isBackgroundImage && (bg.isRemoved || bg.imageBitmap != null)) {
                            continue
                        }
                        drawPdfElement(
                            element = element,
                            pageTopLeft = pageTopLeft,
                            scale = scale,
                            isBeingEditedInline = (element.id == editingTextElementId)
                        )
                    }
                    if (showGrid) {
                        val gridStepPt = 36f
                        val gridColor = Color(0x1F0284C7)
                        var gx = gridStepPt
                        while (gx < slot.widthPt) {
                            val sx = pageTopLeft.x + gx * scale
                            drawLine(gridColor, Offset(sx, pageTopLeft.y), Offset(sx, pageTopLeft.y + pageH), strokeWidth = 1f)
                            gx += gridStepPt
                        }
                        var gy = gridStepPt
                        while (gy < slot.heightPt) {
                            val sy = pageTopLeft.y + gy * scale
                            drawLine(gridColor, Offset(pageTopLeft.x, sy), Offset(pageTopLeft.x + pageW, sy), strokeWidth = 1f)
                            gy += gridStepPt
                        }
                    }
                }

                // 3. Crisp page border around white paper
                drawRect(
                    color = PageBorderColor,
                    topLeft = pageTopLeft,
                    size = Size(pageW, pageH),
                    style = Stroke(width = pageBorderPx)
                )

                // 4. LibreOffice Draw selection bounds, handles, smart center guides & vector anchor points
                if (!isReaderMode && selectedElementIds.isNotEmpty()) {
                    val showHandles = selectedElementIds.size == 1
                    for (selectedId in selectedElementIds) {
                        val elem = page.findElementById(selectedId) ?: continue
                        if (!elem.isVisible) continue
                        // Smart alignment center guides
                        if (abs(elem.bounds.centerX - slot.widthPt / 2f) < 6f) {
                            val cx = pageTopLeft.x + (slot.widthPt / 2f) * scale
                            drawLine(
                                color = Color(0x88EC4899),
                                start = Offset(cx, pageTopLeft.y),
                                end = Offset(cx, pageTopLeft.y + pageH),
                                strokeWidth = 1.dp.toPx(),
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
                            )
                        }
                        if (abs(elem.bounds.centerY - slot.heightPt / 2f) < 6f) {
                            val cy = pageTopLeft.y + (slot.heightPt / 2f) * scale
                            drawLine(
                                color = Color(0x88EC4899),
                                start = Offset(pageTopLeft.x, cy),
                                end = Offset(pageTopLeft.x + pageW, cy),
                                strokeWidth = 1.dp.toPx(),
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
                            )
                        }
                        drawLibreOfficeSelection(
                            elem = elem,
                            isEffectivelyLocked = page.isEffectivelyLocked(elem),
                            showHandles = showHandles,
                            pageTopLeft = pageTopLeft,
                            scale = scale
                        )
                        // Draw vector anchor points when available
                        if (showHandles && elem is PdfShapeElement && elem.anchorPoints.isNotEmpty()) {
                            for (pt in elem.anchorPoints) {
                                val sPt = Offset(pageTopLeft.x + pt.xPt * scale, pageTopLeft.y + pt.yPt * scale)
                                drawCircle(Color(0xFF10B981), radius = 3.5.dp.toPx(), center = sPt)
                                drawCircle(Color.White, radius = 3.5.dp.toPx(), center = sPt, style = Stroke(width = 1.dp.toPx()))
                            }
                        }
                    }
                }

                // 5. Live measurement ruler overlay
                if (magicToolMode == MagicToolMode.MEASURE_RULER && measurePoints.isNotEmpty()) {
                    val pagePts = measurePoints.filter { it.first == slot.pageIndex }
                    if (pagePts.size == 1) {
                        val p = Offset(pageTopLeft.x + pagePts[0].second.x * scale, pageTopLeft.y + pagePts[0].second.y * scale)
                        drawCircle(Color(0xFFEF4444), radius = 5.dp.toPx(), center = p)
                    } else if (pagePts.size >= 2) {
                        val p1 = pagePts[0].second; val p2 = pagePts[1].second
                        val s1 = Offset(pageTopLeft.x + p1.x * scale, pageTopLeft.y + p1.y * scale)
                        val s2 = Offset(pageTopLeft.x + p2.x * scale, pageTopLeft.y + p2.y * scale)
                        drawLine(Color(0xFFEF4444), s1, s2, strokeWidth = 2.dp.toPx())
                        drawCircle(Color(0xFFEF4444), radius = 4.dp.toPx(), center = s1)
                        drawCircle(Color(0xFFEF4444), radius = 4.dp.toPx(), center = s2)
                        val distPt = hypot((p2.x - p1.x).toDouble(), (p2.y - p1.y).toDouble()).toFloat()
                        val distMm = distPt * 25.4f / 72f
                        val labelPaint = android.graphics.Paint().apply {
                            color = android.graphics.Color.rgb(220, 38, 38)
                            textSize = 12.dp.toPx()
                            isAntiAlias = true
                            isFakeBoldText = true
                        }
                        val mid = Offset((s1.x + s2.x) / 2f, (s1.y + s2.y) / 2f - 8.dp.toPx())
                        drawContext.canvas.nativeCanvas.drawText(
                            String.format("%.1f pt (%.1f mm)", distPt, distMm),
                            mid.x, mid.y, labelPaint
                        )
                    }
                }

                // 5b. Live Clone Source anchor marker
                if (magicToolMode == MagicToolMode.CLONE_BRUSH) {
                    val srcPt = latestCloneSource
                    if (srcPt != null) {
                        val cx = pageTopLeft.x + srcPt.first * scale
                        val cy = pageTopLeft.y + srcPt.second * scale
                        val r = 10.dp.toPx()
                        drawCircle(Color(0xFF0EA5E9), radius = r, center = Offset(cx, cy), style = Stroke(width = 2.dp.toPx()))
                        drawLine(Color(0xFF0EA5E9), Offset(cx - r * 1.4f, cy), Offset(cx + r * 1.4f, cy), strokeWidth = 1.5.dp.toPx())
                        drawLine(Color(0xFF0EA5E9), Offset(cx, cy - r * 1.4f), Offset(cx, cy + r * 1.4f), strokeWidth = 1.5.dp.toPx())
                    }
                }

                // 5c. Live Polygon Lasso vertices & edges
                if (magicToolMode == MagicToolMode.POLYGON_LASSO && polygonVertices.isNotEmpty()) {
                    val polyPts = polygonVertices.filter { it.first == slot.pageIndex }.map { it.second }
                    if (polyPts.isNotEmpty()) {
                        val pPath = Path()
                        polyPts.forEachIndexed { idx, pt ->
                            val px = pageTopLeft.x + pt.x * scale
                            val py = pageTopLeft.y + pt.y * scale
                            if (idx == 0) pPath.moveTo(px, py) else pPath.lineTo(px, py)
                        }
                        drawPath(
                            path = pPath,
                            color = Color(0xFF7C3AED),
                            style = Stroke(width = 2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f))
                        )
                        polyPts.forEachIndexed { idx, pt ->
                            val px = pageTopLeft.x + pt.x * scale
                            val py = pageTopLeft.y + pt.y * scale
                            drawCircle(
                                color = if (idx == 0) Color(0xFF16A34A) else Color(0xFF7C3AED),
                                radius = if (idx == 0) 6.dp.toPx() else 4.dp.toPx(),
                                center = Offset(px, py)
                            )
                        }
                    }
                }

                // 6. Live overlay for Rect Select / Lasso / Freehand Draw / Signature Draw
                if (activeDrawPageIndex == slot.pageIndex) {
                    val s = activeRectStartPdf
                    val e = activeRectEndPdf
                    if (magicToolMode == MagicToolMode.RECT_SELECT && s != null && e != null) {
                        val l = pageTopLeft.x + minOf(s.x, e.x) * scale
                        val t = pageTopLeft.y + minOf(s.y, e.y) * scale
                        val r = pageTopLeft.x + maxOf(s.x, e.x) * scale
                        val b = pageTopLeft.y + maxOf(s.y, e.y) * scale
                        drawRect(Color(0x220284C7), Offset(l, t), Size(r - l, b - t))
                        drawRect(
                            Color(0xFF0284C7),
                            Offset(l, t),
                            Size(r - l, b - t),
                            style = Stroke(width = 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f))
                        )
                    }
                    if (activeStrokePdfPoints.size >= 2) {
                        val previewPath = Path()
                        activeStrokePdfPoints.forEachIndexed { idx, pt ->
                            val sx = pageTopLeft.x + pt.x * scale
                            val sy = pageTopLeft.y + pt.y * scale
                            if (idx == 0) previewPath.moveTo(sx, sy) else previewPath.lineTo(sx, sy)
                        }
                        val previewColor = when (magicToolMode) {
                            MagicToolMode.FREEHAND_LASSO -> Color(0xFF7C3AED)
                            MagicToolMode.SIGNATURE_DRAW -> Color(0xFF0F172A)
                            else -> Color(0xFF0284C7)
                        }
                        drawPath(
                            path = previewPath,
                            color = previewColor,
                            style = Stroke(
                                width = if (magicToolMode == MagicToolMode.FREEHAND_LASSO) 1.5.dp.toPx() else 2.5.dp.toPx(),
                                pathEffect = if (magicToolMode == MagicToolMode.FREEHAND_LASSO) PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f) else null
                            )
                        )
                    }
                }
            }

            // Optional Workspace Rulers (PDF points)
            if (showRulers) {
                val rulerBg = Color(0xEEFFFFFF)
                val rulerLine = Color(0xFF64748B)
                val rulerThickness = 18.dp.toPx()
                drawRect(rulerBg, topLeft = Offset.Zero, size = Size(size.width, rulerThickness))
                drawRect(rulerBg, topLeft = Offset.Zero, size = Size(rulerThickness, size.height))
                val activeSlot = documentLayout.pages.getOrNull(currentPageIndex)
                if (activeSlot != null) {
                    val pTopLeft = ViewportTransform.pageTopLeftOnScreen(activeSlot, scale, pan)
                    val tickPaint = android.graphics.Paint().apply {
                        color = android.graphics.Color.rgb(71, 85, 105)
                        textSize = 8.dp.toPx()
                        isAntiAlias = true
                    }
                    var pt = 0f
                    while (pt <= activeSlot.widthPt) {
                        val sx = pTopLeft.x + pt * scale
                        if (sx in rulerThickness..size.width) {
                            drawLine(rulerLine, Offset(sx, rulerThickness - 6.dp.toPx()), Offset(sx, rulerThickness), strokeWidth = 1f)
                            if (pt.toInt() % 144 == 0) {
                                drawContext.canvas.nativeCanvas.drawText("${pt.toInt()}", sx + 2f, 10.dp.toPx(), tickPaint)
                            }
                        }
                        pt += 72f
                    }
                    var py = 0f
                    while (py <= activeSlot.heightPt) {
                        val sy = pTopLeft.y + py * scale
                        if (sy in rulerThickness..size.height) {
                            drawLine(rulerLine, Offset(rulerThickness - 6.dp.toPx(), sy), Offset(rulerThickness, sy), strokeWidth = 1f)
                        }
                        py += 72f
                    }
                }
            }
        }
    }
}

private fun DrawScope.drawPageBackground(
    bg: PageBackgroundConfig,
    pageTopLeft: Offset,
    pageW: Float,
    pageH: Float,
    scale: Float,
    cachedBlurredBitmap: android.graphics.Bitmap? = null
) {
    val bgAlpha = bg.opacity.coerceIn(0f, 1f)
    if (bg.colorArgb != null) {
        drawRect(
            color = Color(bg.colorArgb).copy(alpha = bgAlpha),
            topLeft = pageTopLeft,
            size = Size(pageW, pageH)
        )
    }

    val bmp = bg.imageBitmap
    if (bmp != null) {
        val displayBmp = cachedBlurredBitmap ?: bmp
        val crop = bg.cropRectNormalized
        val srcX = (crop.left.coerceIn(0f, 0.98f) * displayBmp.width).roundToInt().coerceIn(0, (displayBmp.width - 1).coerceAtLeast(0))
        val srcY = (crop.top.coerceIn(0f, 0.98f) * displayBmp.height).roundToInt().coerceIn(0, (displayBmp.height - 1).coerceAtLeast(0))
        val srcW = ((crop.right - crop.left).coerceIn(0.02f, 1f) * displayBmp.width).roundToInt().coerceIn(1, displayBmp.width - srcX)
        val srcH = ((crop.bottom - crop.top).coerceIn(0.02f, 1f) * displayBmp.height).roundToInt().coerceIn(1, displayBmp.height - srcY)

        val dstLeft = (pageTopLeft.x + bg.offsetXPt * scale).roundToInt()
        val dstTop = (pageTopLeft.y + bg.offsetYPt * scale).roundToInt()
        val dstW = (pageW * bg.scale).roundToInt().coerceAtLeast(1)
        val dstH = (pageH * bg.scale).roundToInt().coerceAtLeast(1)

        drawImage(
            image = displayBmp.asImageBitmap(),
            srcOffset = IntOffset(srcX, srcY),
            srcSize = IntSize(srcW, srcH),
            dstOffset = IntOffset(dstLeft, dstTop),
            dstSize = IntSize(dstW, dstH),
            alpha = bgAlpha
        )
    }
}

private fun DrawScope.drawTransparencyCheckerboard(
    pageTopLeft: Offset,
    pageW: Float,
    pageH: Float,
    tilePx: Float
) {
    val light = Color(0xFFF8FAFC)
    val dark = Color(0xFFE2E8F0)
    val cols = (pageW / tilePx).toInt() + 1
    val rows = (pageH / tilePx).toInt() + 1
    for (r in 0 until rows) {
        val y = pageTopLeft.y + r * tilePx
        val h = tilePx.coerceAtMost(pageTopLeft.y + pageH - y)
        if (h <= 0f) continue
        for (c in 0 until cols) {
            val x = pageTopLeft.x + c * tilePx
            val w = tilePx.coerceAtMost(pageTopLeft.x + pageW - x)
            if (w <= 0f) continue
            drawRect(
                color = if ((r + c) % 2 == 0) light else dark,
                topLeft = Offset(x, y),
                size = Size(w, h)
            )
        }
    }
}

private fun mapComposeBlendMode(blend: BlendModeType): BlendMode = when (blend) {
    BlendModeType.NORMAL -> BlendMode.SrcOver
    BlendModeType.MULTIPLY -> BlendMode.Multiply
    BlendModeType.SCREEN -> BlendMode.Screen
    BlendModeType.OVERLAY -> BlendMode.Overlay
    BlendModeType.DARKEN -> BlendMode.Darken
    BlendModeType.LIGHTEN -> BlendMode.Lighten
}

private fun DrawScope.drawPdfElement(
    element: PdfElement,
    pageTopLeft: Offset,
    scale: Float,
    isBeingEditedInline: Boolean
) {
    val screenRect = PdfCoordinateTransformer.pdfRectToScreenRect(element.bounds, pageTopLeft, scale)
    val alpha = element.opacity.coerceIn(0f, 1f)
    if (alpha <= 0.001f) return

    rotate(degrees = element.rotation, pivot = screenRect.center) {
        scale(
            scaleX = if (element.isFlippedH) -1f else 1f,
            scaleY = if (element.isFlippedV) -1f else 1f,
            pivot = screenRect.center
        ) {
            when (element) {
                is PdfShapeElement -> drawShape(element, screenRect, pageTopLeft, scale, alpha)
                is PdfImageElement -> drawImage(element, screenRect, alpha)
                is PdfTableElement -> drawTable(element, screenRect, scale, alpha)
                is PdfTextElement -> {
                    if (!isBeingEditedInline && !element.isInvisibleOcrLayer) {
                        drawTextElement(element, screenRect, scale, alpha)
                    }
                }
            }
        }
    }
}

private fun DrawScope.drawShape(shape: PdfShapeElement, screenRect: Rect, pageTopLeft: Offset, scale: Float, alpha: Float) {
    val strokeWidthPx = (shape.strokeWidthPt * scale).coerceAtLeast(1f)
    val strokeColor = Color(shape.strokeColorArgb).let { it.copy(alpha = it.alpha * alpha) }
    val fillColor = shape.fillColorArgb?.let { Color(it) }?.let { it.copy(alpha = it.alpha * alpha) }

    if (shape.anchorPoints.size >= 2) {
        val path = Path()
        shape.anchorPoints.forEachIndexed { idx, pt ->
            val sx = pageTopLeft.x + pt.xPt * scale
            val sy = pageTopLeft.y + pt.yPt * scale
            if (idx == 0) path.moveTo(sx, sy) else path.lineTo(sx, sy)
        }
        if (shape.isClosedPath) path.close()
        if (fillColor != null && fillColor.alpha > 0.002f) {
            drawPath(path = path, color = fillColor, blendMode = mapComposeBlendMode(shape.blendMode))
        }
        if (strokeColor.alpha > 0.002f) {
            drawPath(
                path = path,
                color = strokeColor,
                style = Stroke(width = strokeWidthPx),
                blendMode = mapComposeBlendMode(shape.blendMode)
            )
        }
        return
    }

    when (shape.shapeType) {
        ShapeType.RECTANGLE -> {
            if (fillColor != null && fillColor.alpha > 0.002f) {
                drawRect(color = fillColor, topLeft = screenRect.topLeft, size = screenRect.size)
            }
            if (strokeColor.alpha > 0.002f) {
                drawRect(
                    color = strokeColor,
                    topLeft = screenRect.topLeft,
                    size = screenRect.size,
                    style = Stroke(width = strokeWidthPx)
                )
            }
        }
        ShapeType.ROUNDED_RECT -> {
            val cornerRadius = CornerRadius(8f * scale, 8f * scale)
            if (fillColor != null) {
                drawRoundRect(color = fillColor, topLeft = screenRect.topLeft, size = screenRect.size, cornerRadius = cornerRadius)
            }
            drawRoundRect(
                color = strokeColor,
                topLeft = screenRect.topLeft,
                size = screenRect.size,
                cornerRadius = cornerRadius,
                style = Stroke(width = strokeWidthPx)
            )
        }
        ShapeType.CIRCLE -> {
            if (fillColor != null) {
                drawOval(color = fillColor, topLeft = screenRect.topLeft, size = screenRect.size)
            }
            drawOval(
                color = strokeColor,
                topLeft = screenRect.topLeft,
                size = screenRect.size,
                style = Stroke(width = strokeWidthPx)
            )
        }
        ShapeType.LINE -> {
            if (screenRect.width >= screenRect.height) {
                drawLine(
                    color = strokeColor,
                    start = Offset(screenRect.left, screenRect.center.y),
                    end = Offset(screenRect.right, screenRect.center.y),
                    strokeWidth = strokeWidthPx
                )
            } else {
                drawLine(
                    color = strokeColor,
                    start = Offset(screenRect.center.x, screenRect.top),
                    end = Offset(screenRect.center.x, screenRect.bottom),
                    strokeWidth = strokeWidthPx
                )
            }
        }
        ShapeType.ARROW -> {
            val s = Offset(screenRect.left, screenRect.center.y)
            val e = Offset(screenRect.right, screenRect.center.y)
            drawLine(color = strokeColor, start = s, end = e, strokeWidth = strokeWidthPx)
            val angle = atan2((e.y - s.y).toDouble(), (e.x - s.x).toDouble())
            val headLen = (strokeWidthPx * 4.5f).coerceIn(8f, 22f)
            val a1 = angle + Math.toRadians(150.0)
            val a2 = angle - Math.toRadians(150.0)
            drawLine(
                color = strokeColor,
                start = e,
                end = Offset((e.x + headLen * cos(a1)).toFloat(), (e.y + headLen * sin(a1)).toFloat()),
                strokeWidth = strokeWidthPx
            )
            drawLine(
                color = strokeColor,
                start = e,
                end = Offset((e.x + headLen * cos(a2)).toFloat(), (e.y + headLen * sin(a2)).toFloat()),
                strokeWidth = strokeWidthPx
            )
        }
    }
}

private object CanvasMaskedBitmapCache {
    private val cache = android.util.LruCache<String, Bitmap>(24)
    fun getMasked(img: PdfImageElement): Bitmap? {
        val raw = img.bitmap ?: return null
        val mask = img.alphaMaskBitmap ?: return raw
        if (mask.width != raw.width || mask.height != raw.height) return raw
        val key = "${img.id}_${raw.generationId}_${mask.generationId}"
        cache.get(key)?.let { return it }
        val masked = ObjectSegmentationEngine.applyAlphaMask(raw, mask)
        cache.put(key, masked)
        return masked
    }
}

private fun DrawScope.drawImage(img: PdfImageElement, screenRect: Rect, alpha: Float) {
    val bmp = CanvasMaskedBitmapCache.getMasked(img)
    if (bmp != null) {
        val crop = img.cropNormalizedRect
        val srcX = (crop.left.coerceIn(0f, 0.98f) * bmp.width).roundToInt().coerceIn(0, (bmp.width - 1).coerceAtLeast(0))
        val srcY = (crop.top.coerceIn(0f, 0.98f) * bmp.height).roundToInt().coerceIn(0, (bmp.height - 1).coerceAtLeast(0))
        val srcW = ((crop.right - crop.left).coerceIn(0.02f, 1f) * bmp.width).roundToInt().coerceIn(1, bmp.width - srcX)
        val srcH = ((crop.bottom - crop.top).coerceIn(0.02f, 1f) * bmp.height).roundToInt().coerceIn(1, bmp.height - srcY)

        drawImage(
            image = bmp.asImageBitmap(),
            srcOffset = IntOffset(srcX, srcY),
            srcSize = IntSize(srcW, srcH),
            dstOffset = IntOffset(screenRect.left.toInt(), screenRect.top.toInt()),
            dstSize = IntSize(screenRect.width.toInt().coerceAtLeast(1), screenRect.height.toInt().coerceAtLeast(1)),
            alpha = alpha,
            blendMode = mapComposeBlendMode(img.blendMode)
        )
    } else {
        drawRect(
            color = Color(0xFFF1F5F9),
            topLeft = screenRect.topLeft,
            size = screenRect.size
        )
        drawRect(
            color = Color(0xFF94A3B8),
            topLeft = screenRect.topLeft,
            size = screenRect.size,
            style = Stroke(width = 1f)
        )
    }
}

private fun DrawScope.drawTextElement(textElem: PdfTextElement, screenRect: Rect, scale: Float, alpha: Float) {
    val fontSizePx = (textElem.fontSizePt * scale).coerceAtLeast(1f)

    val baseTypeface = when {
        textElem.fontFamily.contains("Times", ignoreCase = true) ||
        textElem.fontFamily.contains("Liberation", ignoreCase = true) ||
        textElem.fontFamily.contains("Serif", ignoreCase = true) ->
            android.graphics.Typeface.SERIF
        textElem.fontFamily.contains("Courier", ignoreCase = true) ||
        textElem.fontFamily.contains("Mono", ignoreCase = true) ->
            android.graphics.Typeface.MONOSPACE
        else ->
            android.graphics.Typeface.SANS_SERIF
    }
    val style = when {
        textElem.isBold && textElem.isItalic -> android.graphics.Typeface.BOLD_ITALIC
        textElem.isBold -> android.graphics.Typeface.BOLD
        textElem.isItalic -> android.graphics.Typeface.ITALIC
        else -> android.graphics.Typeface.NORMAL
    }

    val bakedAlpha = ((textElem.colorArgb ushr 24) and 0xFFL).toFloat() / 255f
    val combinedAlpha = (bakedAlpha * alpha).coerceIn(0f, 1f)
    if (combinedAlpha <= 0.002f) return
    val nativePaint = android.graphics.Paint().apply {
        isAntiAlias = true
        isSubpixelText = true
        color = textElem.colorArgb.toInt()
        this.alpha = (combinedAlpha * 255f).roundToInt().coerceIn(0, 255)
        textSize = fontSizePx
        typeface = android.graphics.Typeface.create(baseTypeface, style)
        isUnderlineText = textElem.isUnderline
        if (textElem.letterSpacing != 0f) {
            letterSpacing = textElem.letterSpacing
        }
    }

    val lines = textElem.text.split("\n")
    val lineHeightPx = fontSizePx * textElem.lineSpacingMultiplier

    for (i in lines.indices) {
        val line = lines[i]
        val textWidth = nativePaint.measureText(line)

        val lineX = when (textElem.alignment) {
            TextAlignment.LEFT -> screenRect.left
            TextAlignment.CENTER -> screenRect.left + ((screenRect.width - textWidth) / 2f).coerceAtLeast(0f)
            TextAlignment.RIGHT -> screenRect.right - textWidth
            TextAlignment.JUSTIFY -> screenRect.left
        }
        val lineY = screenRect.top + (fontSizePx * 0.85f) + (i * lineHeightPx)

        drawContext.canvas.nativeCanvas.drawText(line, lineX, lineY, nativePaint)
    }
}

private fun DrawScope.drawTable(table: PdfTableElement, screenRect: Rect, scale: Float, alpha: Float) {
    if (table.useOriginalCropFallback && table.originalTableCropBitmap != null && !table.originalTableCropBitmap.isRecycled) {
        drawImage(
            image = table.originalTableCropBitmap.asImageBitmap(),
            srcOffset = IntOffset.Zero,
            srcSize = IntSize(table.originalTableCropBitmap.width, table.originalTableCropBitmap.height),
            dstOffset = IntOffset(screenRect.left.toInt(), screenRect.top.toInt()),
            dstSize = IntSize(screenRect.width.toInt().coerceAtLeast(1), screenRect.height.toInt().coerceAtLeast(1)),
            alpha = alpha,
            blendMode = mapComposeBlendMode(table.blendMode)
        )
        return
    }

    val tableLeft = screenRect.left
    val tableTop = screenRect.top
    val tableW = screenRect.width.coerceAtLeast(1f)
    val tableH = screenRect.height.coerceAtLeast(1f)
    val boundsW = table.bounds.width.coerceAtLeast(1f)
    val boundsH = table.bounds.height.coerceAtLeast(1f)
    val borderStrokePx = (table.borderWidthPt * scale).coerceAtLeast(1f)
    val borderColor = Color(table.borderColorArgb).let { it.copy(alpha = it.alpha * alpha) }

    // 1. Cell fills & text inside merged span rects
    for (cell in table.cells) {
        val cellPdf = table.cellRectPt(cell)
        val cLeft = tableLeft + ((cellPdf.left - table.bounds.left) / boundsW) * tableW
        val cTop = tableTop + ((cellPdf.top - table.bounds.top) / boundsH) * tableH
        val cRight = tableLeft + ((cellPdf.right - table.bounds.left) / boundsW) * tableW
        val cBottom = tableTop + ((cellPdf.bottom - table.bounds.top) / boundsH) * tableH
        val cellSize = Size((cRight - cLeft).coerceAtLeast(1f), (cBottom - cTop).coerceAtLeast(1f))

        cell.fillColorArgb?.let { fc ->
            val fill = Color(fc).let { it.copy(alpha = it.alpha * alpha) }
            drawRect(color = fill, topLeft = Offset(cLeft, cTop), size = cellSize)
        }

        // Border around each cell (merged cells automatically omit interior borders!)
        drawRect(
            color = borderColor,
            topLeft = Offset(cLeft, cTop),
            size = cellSize,
            style = Stroke(width = borderStrokePx)
        )

        if (cell.text.isNotBlank()) {
            val fontSizePx = (cell.fontSizePt * scale).coerceAtLeast(4f)
            val baseTf = when {
                cell.fontFamily.contains("Serif", ignoreCase = true) -> android.graphics.Typeface.SERIF
                cell.fontFamily.contains("Mono", ignoreCase = true) -> android.graphics.Typeface.MONOSPACE
                else -> android.graphics.Typeface.SANS_SERIF
            }
            val tfStyle = when {
                cell.isBold && cell.isItalic -> android.graphics.Typeface.BOLD_ITALIC
                cell.isBold -> android.graphics.Typeface.BOLD
                cell.isItalic -> android.graphics.Typeface.ITALIC
                else -> android.graphics.Typeface.NORMAL
            }
            val cellBakedAlpha = ((cell.textColorArgb ushr 24) and 0xFFL).toFloat() / 255f
            val cellCombinedAlpha = (cellBakedAlpha * alpha).coerceIn(0f, 1f)
            val textPaint = android.graphics.Paint().apply {
                isAntiAlias = true
                color = cell.textColorArgb.toInt()
                this.alpha = (cellCombinedAlpha * 255f).roundToInt().coerceIn(0, 255)
                textSize = fontSizePx
                typeface = android.graphics.Typeface.create(baseTf, tfStyle)
            }
            val padPx = cell.paddingPt * scale
            val lines = cell.text.split("\n")
            val lineHeight = fontSizePx * 1.15f
            clipRect(cLeft + 1f, cTop + 1f, cRight - 1f, cBottom - 1f) {
                lines.forEachIndexed { lineIdx, line ->
                    val tw = textPaint.measureText(line)
                    val tx = when (cell.alignment) {
                        TextAlignment.LEFT, TextAlignment.JUSTIFY -> cLeft + padPx
                        TextAlignment.CENTER -> cLeft + ((cellSize.width - tw) / 2f).coerceAtLeast(padPx)
                        TextAlignment.RIGHT -> (cRight - padPx - tw).coerceAtLeast(cLeft + padPx)
                    }
                    val ty = cTop + padPx + fontSizePx * 0.85f + lineIdx * lineHeight
                    drawContext.canvas.nativeCanvas.drawText(line, tx, ty, textPaint)
                }
            }
        }
    }

    // Crisp outer border
    drawRect(
        color = borderColor,
        topLeft = screenRect.topLeft,
        size = screenRect.size,
        style = Stroke(width = (borderStrokePx * 1.15f).coerceAtLeast(1f))
    )
}

private fun DrawScope.drawLibreOfficeSelection(
    elem: PdfElement,
    isEffectivelyLocked: Boolean,
    showHandles: Boolean,
    pageTopLeft: Offset,
    scale: Float
) {
    val screenRect = PdfCoordinateTransformer.pdfRectToScreenRect(elem.bounds, pageTopLeft, scale)
    val handleHalfSize = 5.dp.toPx()
    val selectionColor = if (elem.groupId != null) Color(0xFF7C3AED) else Color(0xFF0284C7)
    val handleFillColor = Color.White
    val rotationHandleColor = Color(0xFFF59E0B)

    rotate(degrees = elem.rotation, pivot = screenRect.center) {
        drawRect(
            color = selectionColor,
            topLeft = screenRect.topLeft,
            size = screenRect.size,
            style = Stroke(
                width = 1.5.dp.toPx(),
                pathEffect = if (isEffectivelyLocked || !showHandles) PathEffect.dashPathEffect(floatArrayOf(10f, 10f), 0f) else null
            )
        )

        if (showHandles && !isEffectivelyLocked) {
            val topCenter = Offset(screenRect.center.x, screenRect.top)
            val rotHandlePos = Offset(screenRect.center.x, screenRect.top - 24.dp.toPx())
            drawLine(
                color = selectionColor,
                start = topCenter,
                end = rotHandlePos,
                strokeWidth = 1.5.dp.toPx()
            )

            drawCircle(
                color = rotationHandleColor,
                radius = 6.dp.toPx(),
                center = rotHandlePos
            )
            drawCircle(
                color = Color.White,
                radius = 6.dp.toPx(),
                center = rotHandlePos,
                style = Stroke(width = 1.5.dp.toPx())
            )

            val handleCenters = listOf(
                Offset(screenRect.left, screenRect.top),
                Offset(screenRect.center.x, screenRect.top),
                Offset(screenRect.right, screenRect.top),
                Offset(screenRect.right, screenRect.center.y),
                Offset(screenRect.right, screenRect.bottom),
                Offset(screenRect.center.x, screenRect.bottom),
                Offset(screenRect.left, screenRect.bottom),
                Offset(screenRect.left, screenRect.center.y)
            )

            for (hCenter in handleCenters) {
                val hTopLeft = Offset(hCenter.x - handleHalfSize, hCenter.y - handleHalfSize)
                val hSize = Size(handleHalfSize * 2f, handleHalfSize * 2f)

                drawRect(
                    color = handleFillColor,
                    topLeft = hTopLeft,
                    size = hSize
                )
                drawRect(
                    color = selectionColor,
                    topLeft = hTopLeft,
                    size = hSize,
                    style = Stroke(width = 1.5.dp.toPx())
                )
            }
        }
    }
}
