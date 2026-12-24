package com.example

import android.graphics.Bitmap
import android.graphics.Color
import com.example.ai.SelectionCombineMode
import com.example.ai.SelectionEngine
import com.example.ai.SelectionState
import com.example.model.PdfRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SelectionEngineTest {

    @Test
    fun rectMarqueeAndCombineModes_produceExactPixelAlpha() {
        val base = SelectionEngine.rasterizeRectToMask(PdfRect(10f, 10f, 60f, 60f), 100, 100, 100f, 100f)
        val second = SelectionEngine.rasterizeRectToMask(PdfRect(40f, 10f, 90f, 60f), 100, 100, 100f, 100f)

        val added = SelectionEngine.combineMasks(base, second, SelectionCombineMode.ADD)
        assertEquals(255, Color.alpha(added.getPixel(20, 30)))
        assertEquals(255, Color.alpha(added.getPixel(80, 30)))

        val sub = SelectionEngine.combineMasks(base, second, SelectionCombineMode.SUBTRACT)
        assertEquals(255, Color.alpha(sub.getPixel(20, 30)))
        assertEquals(0, Color.alpha(sub.getPixel(50, 30)))

        val inter = SelectionEngine.combineMasks(base, second, SelectionCombineMode.INTERSECT)
        assertEquals(0, Color.alpha(inter.getPixel(20, 30)))
        assertEquals(255, Color.alpha(inter.getPixel(50, 30)))
        assertEquals(0, Color.alpha(inter.getPixel(80, 30)))
    }

    @Test
    fun polygonLassoUndoAndFreehandSmoothing_workAccurately() {
        val draft = SelectionState(
            polygonVerticesPdf = listOf(10f to 10f, 50f to 10f, 50f to 50f, 10f to 50f)
        )
        assertEquals(3, draft.withUndoLastPolygonVertex().polygonVerticesPdf.size)
        assertTrue(draft.withClearedDraft().polygonVerticesPdf.isEmpty())

        val smoothed = SelectionEngine.smoothFreehandPoints(
            listOf(10f to 10f, 80f to 10f, 80f to 80f, 10f to 80f),
            passes = 1
        )
        assertTrue(smoothed.size > 4)

        val polyMask = SelectionEngine.rasterizePolygonToMask(smoothed, 100, 100, 100f, 100f, smoothFreehand = true)
        assertEquals(255, Color.alpha(polyMask.getPixel(45, 45)))
        assertEquals(0, Color.alpha(polyMask.getPixel(2, 2)))
    }

    @Test
    fun softBrushAddAndErase_createSmoothRadialFalloff() {
        val empty = SelectionEngine.clearMask(100, 100)
        val painted = SelectionEngine.applyBrushStroke(
            mask = empty,
            centerPdfX = 50f,
            centerPdfY = 50f,
            radiusPdf = 20f,
            isErase = false,
            pageWidthPt = 100f,
            pageHeightPt = 100f,
            hardness = 0.4f
        )
        val centerA = Color.alpha(painted.getPixel(50, 50))
        val midEdgeA = Color.alpha(painted.getPixel(64, 50))
        val outsideA = Color.alpha(painted.getPixel(80, 50))
        assertEquals(255, centerA)
        assertTrue("Expected soft falloff mid-edge alpha in 1..254, got $midEdgeA", midEdgeA in 1..254)
        assertEquals(0, outsideA)

        val erased = SelectionEngine.applyBrushStroke(
            mask = painted,
            centerPdfX = 50f,
            centerPdfY = 50f,
            radiusPdf = 10f,
            isErase = true,
            pageWidthPt = 100f,
            pageHeightPt = 100f,
            hardness = 1.0f
        )
        assertEquals(0, Color.alpha(erased.getPixel(50, 50)))
    }

    @Test
    fun invertExpandContractFeatherSelectAllAndClear_behaveAsExpected() {
        val all = SelectionEngine.selectAllMask(40, 40)
        assertFalse(SelectionEngine.isSelectionEmpty(all))
        val cleared = SelectionEngine.clearMask(40, 40)
        assertTrue(SelectionEngine.isSelectionEmpty(cleared))

        val rect = SelectionEngine.rasterizeRectToMask(PdfRect(15f, 15f, 25f, 25f), 40, 40, 40f, 40f)
        val inverted = SelectionEngine.invertMask(rect)
        assertEquals(255, Color.alpha(inverted.getPixel(2, 2)))
        assertEquals(0, Color.alpha(inverted.getPixel(20, 20)))

        val expanded = SelectionEngine.expandOrContractMask(rect, deltaPx = 3)
        assertEquals(255, Color.alpha(expanded.getPixel(13, 20)))
        val contracted = SelectionEngine.expandOrContractMask(rect, deltaPx = -2)
        assertEquals(0, Color.alpha(contracted.getPixel(15, 20)))
        assertEquals(255, Color.alpha(contracted.getPixel(20, 20)))

        val feathered = SelectionEngine.featherMask(rect, radiusPx = 3)
        val edgeA = Color.alpha(feathered.getPixel(15, 20))
        assertTrue("Expected feathered border alpha in 1..254, got $edgeA", edgeA in 1..254)
    }

    @Test
    fun liftSelectionToTransparentElement_autoComputesTightBoundsAndZeroOutsideAlpha() {
        val src = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.WHITE)
            for (y in 25..65) for (x in 30..70) setPixel(x, y, Color.rgb(20, 90, 210))
        }
        val mask = SelectionEngine.rasterizeRectToMask(PdfRect(30f, 25f, 70f, 65f), 100, 100, 200f, 200f)
        //Wait: mask uses 200pt page so 30..70pt maps to px 15..35
        val lifted = SelectionEngine.liftSelectionToTransparentElement(
            sourceBitmap = src,
            maskBitmap = mask,
            pageIndex = 0,
            boundsPdf = null,
            pageWidthPt = 200f,
            pageHeightPt = 200f,
            zIndex = 5
        )
        assertNotNull(lifted)
        assertEquals(30f, lifted!!.bounds.left, 2.5f)
        assertEquals(25f, lifted.bounds.top, 2.5f)
        assertTrue((lifted.bitmap?.width ?: 0) >= 18)

        val empty = SelectionEngine.clearMask(100, 100)
        assertNull(
            SelectionEngine.liftSelectionToTransparentElement(src, empty, 0, null, 200f, 200f, 1)
        )
    }
}
