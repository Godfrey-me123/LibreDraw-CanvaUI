package com.example.pdf

import android.graphics.PointF
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import com.example.model.HandleType
import com.example.model.PdfElement
import com.example.model.PdfRect
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

object PdfCoordinateTransformer {

    fun pdfToScreen(
        pdfX: Float,
        pdfY: Float,
        pageTopLeftOnScreen: Offset,
        scale: Float
    ): Offset {
        return Offset(
            x = pageTopLeftOnScreen.x + (pdfX * scale),
            y = pageTopLeftOnScreen.y + (pdfY * scale)
        )
    }

    fun screenToPdf(
        screenPoint: Offset,
        pageTopLeftOnScreen: Offset,
        scale: Float
    ): PointF {
        val pdfX = (screenPoint.x - pageTopLeftOnScreen.x) / scale
        val pdfY = (screenPoint.y - pageTopLeftOnScreen.y) / scale
        return PointF(pdfX, pdfY)
    }

    fun pdfRectToScreenRect(
        bounds: PdfRect,
        pageTopLeftOnScreen: Offset,
        scale: Float
    ): Rect {
        val left = pageTopLeftOnScreen.x + (bounds.left * scale)
        val top = pageTopLeftOnScreen.y + (bounds.top * scale)
        val right = pageTopLeftOnScreen.x + (bounds.right * scale)
        val bottom = pageTopLeftOnScreen.y + (bounds.bottom * scale)
        return Rect(left, top, right, bottom)
    }

    /**
     * Hit test against the 8 resize handles and 1 rotation handle of a selected element.
     * Handles are tested in screen coordinates with a generous touch radius.
     */
    fun hitTestHandle(
        touchScreenPoint: Offset,
        bounds: PdfRect,
        rotationDeg: Float,
        pageTopLeftOnScreen: Offset,
        scale: Float,
        touchRadiusPx: Float = 32f,
        rotationHandleOffsetPx: Float = (28f * scale)
    ): HandleType {
        val screenRect = pdfRectToScreenRect(bounds, pageTopLeftOnScreen, scale)
        val center = Offset(screenRect.center.x, screenRect.center.y)

        // Rotate touch point back by -rotationDeg around center to test in unrotated space
        val rad = Math.toRadians(-rotationDeg.toDouble())
        val cosA = cos(rad).toFloat()
        val sinA = sin(rad).toFloat()
        val dx = touchScreenPoint.x - center.x
        val dy = touchScreenPoint.y - center.y
        val unrotatedTouch = Offset(
            center.x + (dx * cosA - dy * sinA),
            center.y + (dx * sinA + dy * cosA)
        )

        // Evaluate rotation handle and all 8 resize handles, returning the closest match within touchRadiusPx
        val allHandles = listOf(
            HandleType.ROTATE to Offset(screenRect.center.x, screenRect.top - rotationHandleOffsetPx),
            HandleType.TOP_LEFT to Offset(screenRect.left, screenRect.top),
            HandleType.TOP_CENTER to Offset(screenRect.center.x, screenRect.top),
            HandleType.TOP_RIGHT to Offset(screenRect.right, screenRect.top),
            HandleType.CENTER_RIGHT to Offset(screenRect.right, screenRect.center.y),
            HandleType.BOTTOM_RIGHT to Offset(screenRect.right, screenRect.bottom),
            HandleType.BOTTOM_CENTER to Offset(screenRect.center.x, screenRect.bottom),
            HandleType.BOTTOM_LEFT to Offset(screenRect.left, screenRect.bottom),
            HandleType.CENTER_LEFT to Offset(screenRect.left, screenRect.center.y)
        )

        return allHandles
            .map { (type, pos) -> type to (unrotatedTouch - pos).getDistance() }
            .filter { (_, dist) -> dist <= touchRadiusPx }
            .minByOrNull { (_, dist) -> dist }
            ?.first ?: HandleType.NONE
    }

    /**
     * Hit tests all elements on page. Returns top-most (highest zIndex) matching element.
     */
    fun hitTestElement(
        pdfPoint: PointF,
        activeElements: List<PdfElement>,
        touchTolerancePt: Float = 4f
    ): PdfElement? {
        // Search in reverse zIndex order (top-most first)
        val sorted = activeElements.sortedByDescending { it.zIndex }
        for (elem in sorted) {
            if (elem.rotation != 0f) {
                // rotate point around elem center
                val center = PointF(elem.bounds.centerX, elem.bounds.centerY)
                val rad = Math.toRadians(-elem.rotation.toDouble())
                val cosA = cos(rad).toFloat()
                val sinA = sin(rad).toFloat()
                val dx = pdfPoint.x - center.x
                val dy = pdfPoint.y - center.y
                val unrotX = center.x + (dx * cosA - dy * sinA)
                val unrotY = center.y + (dx * sinA + dy * cosA)
                if (elem.bounds.contains(unrotX, unrotY, touchTolerancePt)) {
                    return elem
                }
            } else {
                if (elem.bounds.contains(pdfPoint.x, pdfPoint.y, touchTolerancePt)) {
                    return elem
                }
            }
        }
        return null
    }

    /**
     * Computes the angle in degrees between the object's center and a touch point.
     */
    fun computeRotationAngle(
        touchPdfPoint: PointF,
        centerPdfPoint: PointF
    ): Float {
        val dx = touchPdfPoint.x - centerPdfPoint.x
        val dy = touchPdfPoint.y - centerPdfPoint.y
        // angle where straight up (negative dy) is 0 degrees
        var angle = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat() + 90f
        if (angle < 0f) angle += 360f
        return angle % 360f
    }
}
