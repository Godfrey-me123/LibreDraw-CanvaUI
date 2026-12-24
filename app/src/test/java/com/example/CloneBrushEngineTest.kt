package com.example

import android.graphics.Bitmap
import android.graphics.Color
import com.example.ai.CloneBrushConfig
import com.example.ai.CloneBrushEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CloneBrushEngineTest {

    @Test
    fun alignedAndFixedSampling_computeExpectedSourcePoints() {
        val initSrc = 20f to 30f
        val startDst = 100f to 100f
        val currDst = 115f to 108f

        assertEquals(35f to 38f, CloneBrushEngine.computeSampleSourcePoint(initSrc, startDst, currDst, isAligned = true))
        assertEquals(initSrc, CloneBrushEngine.computeSampleSourcePoint(initSrc, startDst, currDst, isAligned = false))
    }

    @Test
    fun applyCloneStamp_preservesTransparencySoftEdgesAndOutsidePixels() {
        val bmp = Bitmap.createBitmap(80, 80, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.TRANSPARENT)
        // Paint opaque red patch on left (source) and opaque blue patch on right (target)
        for (y in 10..30) {
            for (x in 10..30) {
                bmp.setPixel(x, y, Color.argb(128, 220, 40, 40)) // semi-transparent red
            }
            for (x in 45..65) {
                bmp.setPixel(x, y, Color.argb(255, 20, 40, 220)) // opaque blue
            }
        }

        val stroke = CloneBrushEngine.applyCloneStamp(
            canvasBitmap = bmp,
            sourceBitmap = bmp,
            sourcePdfX = 20f,
            sourcePdfY = 20f,
            targetPdfX = 55f,
            targetPdfY = 20f,
            pageWidthPt = 80f,
            pageHeightPt = 80f,
            config = CloneBrushConfig(radiusPt = 8f, hardness = 1.0f, opacity = 1.0f)
        )
        assertNotNull(stroke)
        // Center pixel adopts semi-transparent red (alpha preserved at 128!)
        assertEquals(Color.argb(128, 220, 40, 40), bmp.getPixel(55, 20))
        // Untouched corner stays transparent
        assertEquals(Color.TRANSPARENT, bmp.getPixel(2, 2))

        // Undo restores exact original opaque blue
        CloneBrushEngine.undoCloneDelta(bmp, stroke!!)
        assertEquals(Color.argb(255, 20, 40, 220), bmp.getPixel(55, 20))

        // Redo reapplies exact cloned semi-transparent red
        CloneBrushEngine.redoCloneDelta(bmp, stroke)
        assertEquals(Color.argb(128, 220, 40, 40), bmp.getPixel(55, 20))
    }

    @Test
    fun applyCloneStamp_handlesOpacityAndBoundaryClampingGracefully() {
        val bmp = Bitmap.createBitmap(40, 40, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.WHITE)
        for (y in 0..10) for (x in 0..10) bmp.setPixel(x, y, Color.BLACK)

        // Clone right near edge with 50% opacity
        val stroke = CloneBrushEngine.applyCloneStamp(
            canvasBitmap = bmp,
            sourceBitmap = bmp,
            sourcePdfX = 2f,
            sourcePdfY = 2f,
            targetPdfX = 38f,
            targetPdfY = 38f,
            pageWidthPt = 40f,
            pageHeightPt = 40f,
            config = CloneBrushConfig(radiusPt = 6f, hardness = 0.5f, opacity = 0.5f)
        )
        assertNotNull(stroke)
        val blended = Color.red(bmp.getPixel(38, 38))
        assertTrue("Expected ~50% gray blend near edge, got $blended", blended in 110..145)
    }
}
