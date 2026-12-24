package com.example

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import org.robolectric.Shadows
import com.example.ai.JsonSceneReconstructor
import com.example.ai.SceneBackgroundJson
import com.example.ai.SceneJsonDocument
import com.example.ai.SceneLayerJson
import com.example.model.PageBackgroundConfig
import com.example.model.PageContentClassification
import com.example.model.PdfDocumentModel
import com.example.model.PdfPageModel
import com.example.model.PdfShapeElement
import com.example.model.PdfTextElement
import com.example.model.ShapeType
import com.example.model.TextAlignment
import com.example.viewmodel.PdfEditorViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class JsonSceneAndOriginalEditTest {

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
    }

    @Test
    fun testJsonSceneSerializeAndParseRoundTrip() {
        val scene = SceneJsonDocument(
            version = 1,
            sourceKind = "FLATTENED_POSTER",
            pageWidthPt = 600f,
            pageHeightPt = 800f,
            background = SceneBackgroundJson(
                type = "GRADIENT",
                primaryColorHex = "#1E293B",
                secondaryColorHex = "#0F172A",
                gradientAngleDeg = 45f,
                description = "Dark slate poster backdrop"
            ),
            layers = listOf(
                SceneLayerJson(
                    id = "headline_1",
                    role = "HEADLINE_TEXT",
                    label = "Event Title",
                    text = "SUMMER FESTIVAL",
                    xNorm = 0.1f,
                    yNorm = 0.1f,
                    wNorm = 0.8f,
                    hNorm = 0.12f,
                    zIndex = 1,
                    textColorHex = "#F8FAFC",
                    fontSizeRatio = 0.08f,
                    isBold = true,
                    alignment = "CENTER",
                    eraseFromBackground = true
                ),
                SceneLayerJson(
                    id = "badge_1",
                    role = "SHAPE",
                    label = "Badge Box",
                    xNorm = 0.2f,
                    yNorm = 0.3f,
                    wNorm = 0.6f,
                    hNorm = 0.15f,
                    zIndex = 2,
                    fillColorHex = "#EF4444",
                    strokeColorHex = "#FFFFFF",
                    shapeKind = "ROUNDED_RECT",
                    eraseFromBackground = true
                )
            )
        )

        val jsonText = JsonSceneReconstructor.serializeToJson(scene, pretty = true)
        val parsed = JsonSceneReconstructor.parseFromJson(jsonText)
        assertNotNull(parsed)
        assertEquals("GRADIENT", parsed!!.background.type)
        assertEquals("#1E293B", parsed.background.primaryColorHex)
        assertEquals("#0F172A", parsed.background.secondaryColorHex)
        assertEquals(2, parsed.layers.size)
        assertEquals("SUMMER FESTIVAL", parsed.layers[0].text)
        assertEquals("CENTER", parsed.layers[0].alignment)
        assertTrue(parsed.layers[0].isBold)
        assertEquals(ShapeType.ROUNDED_RECT.name, parsed.layers[1].shapeKind)
    }

    @Test
    fun testRebuildFromSceneIsolatesTextAndShapesOutOfRasterBackground() {
        // Create a white poster bitmap with a bold dark rectangle painted in the center (simulating baked flattened text/object)
        val bmpW = 240
        val bmpH = 320
        val posterBmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
        posterBmp.eraseColor(Color.WHITE)
        val darkInk = Color.rgb(15, 20, 30)
        // Paint dark "baked text/object" block at x in 48..192 (0.2..0.8), y in 64..96 (0.2..0.3)
        for (y in 64 until 96) {
            for (x in 48 until 192) {
                posterBmp.setPixel(x, y, darkInk)
            }
        }

        // Confirm center pixel is dark and outer pixel is white before isolation
        assertTrue(Color.red(posterBmp.getPixel(120, 80)) < 40)
        assertTrue(Color.red(posterBmp.getPixel(10, 10)) > 240)

        val page = PdfPageModel(
            pageIndex = 0,
            widthPt = 600f,
            heightPt = 800f,
            isScannedPage = true,
            pageBackgroundBitmap = posterBmp,
            contentClassification = PageContentClassification.FLATTENED_IMAGE,
            backgroundConfig = PageBackgroundConfig(
                colorArgb = 0xFFFFFFFFL,
                imageBitmap = posterBmp,
                hasOriginalRasterBackground = true
            ),
            originalBackgroundConfig = PageBackgroundConfig(
                colorArgb = 0xFFFFFFFFL,
                imageBitmap = posterBmp,
                hasOriginalRasterBackground = true
            )
        )

        val scene = SceneJsonDocument(
            pageWidthPt = 600f,
            pageHeightPt = 800f,
            background = SceneBackgroundJson(type = "SOLID", primaryColorHex = "#FFFFFF"),
            layers = listOf(
                SceneLayerJson(
                    id = "title_txt",
                    role = "HEADLINE_TEXT",
                    label = "Title",
                    text = "HELLO WORLD",
                    xNorm = 0.2f,
                    yNorm = 0.2f,
                    wNorm = 0.6f,
                    hNorm = 0.1f,
                    zIndex = 1,
                    textColorHex = "#0F141E",
                    eraseFromBackground = true
                )
            )
        )

        val result = JsonSceneReconstructor.rebuildPageFromScene(
            page = page,
            sourceBitmap = posterBmp,
            scene = scene,
            isolateAndCleanBackground = true
        )

        assertTrue(result.backgroundErased)
        assertEquals(1, result.elements.size)
        val txt = result.elements.first() as PdfTextElement
        assertEquals("HELLO WORLD", txt.text)

        val cleanedBg = result.cleanedBackgroundBitmap!!
        // Center pixel of the baked dark block must now be cleanly inpainted close to white (> 180)
        val centerPixel = cleanedBg.getPixel(120, 80)
        assertTrue(
            "Expected cleaned background pixel to be lightened, got R=${Color.red(centerPixel)}",
            Color.red(centerPixel) > 180 && Color.green(centerPixel) > 180 && Color.blue(centerPixel) > 180
        )
    }

    @Test
    fun testSynthesizeCleanBackgroundSupportsSolidAndGradient() {
        val solidScene = SceneJsonDocument(
            pageWidthPt = 300f,
            pageHeightPt = 400f,
            background = SceneBackgroundJson(type = "SOLID", primaryColorHex = "#224466"),
            layers = emptyList()
        )
        val solidBmp = JsonSceneReconstructor.synthesizeCleanBackground(solidScene, maxEdgePx = 200)
        val solidPx = solidBmp.getPixel(solidBmp.width / 2, solidBmp.height / 2)
        assertEquals(0x22, Color.red(solidPx))
        assertEquals(0x44, Color.green(solidPx))
        assertEquals(0x66, Color.blue(solidPx))

        val gradScene = SceneJsonDocument(
            pageWidthPt = 300f,
            pageHeightPt = 400f,
            background = SceneBackgroundJson(
                type = "GRADIENT",
                primaryColorHex = "#FF0000",
                secondaryColorHex = "#0000FF",
                gradientAngleDeg = 0f
            ),
            layers = emptyList()
        )
        val gradBmp = JsonSceneReconstructor.synthesizeCleanBackground(gradScene, maxEdgePx = 200)
        val leftPx = gradBmp.getPixel(1, gradBmp.height / 2)
        val rightPx = gradBmp.getPixel(gradBmp.width - 2, gradBmp.height / 2)
        assertTrue(Color.red(leftPx) > Color.blue(leftPx))
        assertTrue(Color.blue(rightPx) > Color.red(rightPx))
    }

    @Test
    fun testViewModelEditBothCopyAndOriginalBackgroundAndJsonRebuild() {
        val vm = PdfEditorViewModel(app)
        vm.createBlankDocument(title = "Poster Test", widthPt = 600f, heightPt = 800f, bgColorArgb = 0xFFFFFFFFL)

        // Initially editing working copy only -> Restore Original returns to white
        assertFalse(vm.uiState.value.editOriginalBackground)
        vm.setPageBackgroundColor(0xFFDCFCE7L, applyToAllPages = false)
        assertEquals(0xFFDCFCE7L, vm.uiState.value.currentPage?.backgroundConfig?.colorArgb)
        assertEquals(0xFFFFFFFFL, vm.uiState.value.currentPage?.originalBackgroundConfig?.colorArgb)

        vm.restoreOriginalBackground()
        assertEquals(0xFFFFFFFFL, vm.uiState.value.currentPage?.backgroundConfig?.colorArgb)

        // Enable "Also update Original background" -> updates both copy AND original snapshot
        vm.toggleEditOriginalBackground()
        assertTrue(vm.uiState.value.editOriginalBackground)
        vm.setPageBackgroundColor(0xFF1E293BL, applyToAllPages = false)
        assertEquals(0xFF1E293BL, vm.uiState.value.currentPage?.backgroundConfig?.colorArgb)
        assertEquals(0xFF1E293BL, vm.uiState.value.currentPage?.originalBackgroundConfig?.colorArgb)

        // Restoring original now keeps 0xFF1E293BL because original was intentionally updated too!
        vm.restoreOriginalBackground()
        assertEquals(0xFF1E293BL, vm.uiState.value.currentPage?.backgroundConfig?.colorArgb)

        // Turn off editOriginalBackground, change copy color, then commit active as new original
        vm.toggleEditOriginalBackground()
        vm.setPageBackgroundColor(0xFFE0F2FEL, applyToAllPages = false)
        assertEquals(0xFF1E293BL, vm.uiState.value.currentPage?.originalBackgroundConfig?.colorArgb)
        vm.commitCurrentBackgroundAsOriginal(applyToAllPages = false)
        assertEquals(0xFFE0F2FEL, vm.uiState.value.currentPage?.originalBackgroundConfig?.colorArgb)

        // Test JSON Scene Rebuild
        val sceneJson = """
            {
              "version": 1,
              "pageWidthPt": 600.0,
              "pageHeightPt": 800.0,
              "background": {"type": "SOLID", "primaryColorHex": "#FFFFFF"},
              "layers": [
                {
                  "id": "t1",
                  "role": "HEADLINE_TEXT",
                  "label": "Hero",
                  "text": "ISOLATED TITLE",
                  "xNorm": 0.1,
                  "yNorm": 0.1,
                  "wNorm": 0.8,
                  "hNorm": 0.1,
                  "zIndex": 1
                },
                {
                  "id": "s1",
                  "role": "SHAPE",
                  "label": "Card",
                  "xNorm": 0.1,
                  "yNorm": 0.25,
                  "wNorm": 0.8,
                  "hNorm": 0.2,
                  "zIndex": 2,
                  "fillColorHex": "#3B82F6",
                  "shapeKind": "ROUNDED_RECT"
                }
              ]
            }
        """.trimIndent()
        vm.rebuildPageFromJsonText(sceneJson, isolateBg = false)

        // Wait briefly for Dispatchers.Default + Main looper inside rebuildPageFromJsonText
        val deadline = System.currentTimeMillis() + 3000L
        while (System.currentTimeMillis() < deadline &&
            (vm.uiState.value.currentPage?.activeElements?.size ?: 0) < 2
        ) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(25)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val elements = vm.uiState.value.currentPage?.activeElements.orEmpty()
        assertEquals(2, elements.size)
        assertTrue(elements.any { it is PdfTextElement && it.text == "ISOLATED TITLE" })
        assertTrue(elements.any { it is PdfShapeElement && it.shapeType == ShapeType.ROUNDED_RECT })
        assertNotNull(vm.uiState.value.currentPage?.sceneJson)
    }
}
