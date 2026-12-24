package com.example.ai

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import com.example.model.ElementOrigin
import com.example.model.ImageFitMode
import com.example.model.LayerCategory
import com.example.model.PdfElement
import com.example.model.PdfImageElement
import com.example.model.PdfPageModel
import com.example.model.PdfRect
import com.example.model.PdfShapeElement
import com.example.model.PdfTableCell
import com.example.model.PdfTableElement
import com.example.model.PdfTextElement
import com.example.model.ShapeType
import com.example.model.TextAlignment
import com.example.pdf.BackgroundInpaintingEngine
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

data class SceneBackgroundJson(
    val type: String = "SOLID",
    val primaryColorHex: String = "#FFFFFF",
    val secondaryColorHex: String? = null,
    val gradientAngleDeg: Float = 90f,
    val description: String = "Background layer"
)

data class SceneLayerJson(
    val id: String = UUID.randomUUID().toString(),
    val role: String = "BODY_TEXT",
    val label: String = "Layer",
    val text: String? = null,
    val xNorm: Float,
    val yNorm: Float,
    val wNorm: Float,
    val hNorm: Float,
    val zIndex: Int = 1,
    val textColorHex: String? = null,
    val fillColorHex: String? = null,
    val strokeColorHex: String? = null,
    val fontSizeRatio: Float? = null,
    val isBold: Boolean = false,
    val alignment: String = "LEFT",
    val shapeKind: String = "RECTANGLE",
    val fontFamily: String? = null,
    val tableRows: Int = 0,
    val tableCols: Int = 0,
    val tableCellsJson: String? = null,
    val eraseFromBackground: Boolean = true,
    val confidence: Float = 0.9f
)

data class SceneJsonDocument(
    val version: Int = 1,
    val sourceKind: String = "FLATTENED_POSTER",
    val pageWidthPt: Float,
    val pageHeightPt: Float,
    val background: SceneBackgroundJson,
    val layers: List<SceneLayerJson>
)

data class JsonRebuildResult(
    val elements: List<PdfElement>,
    val cleanedBackgroundBitmap: Bitmap?,
    val sceneJsonString: String,
    val isolatedLayerCount: Int,
    val backgroundErased: Boolean,
    val warnings: List<String> = emptyList()
)

/**
 * Serializes, parses, and rebuilds editable multi-layer pages directly from a structured JSON
 * scene graph while isolating extracted layers out of the raster background itself (so moved
 * or edited text/objects do not leave baked-in duplicates underneath).
 */
object JsonSceneReconstructor {

    fun serializeToJson(scene: SceneJsonDocument, pretty: Boolean = true): String {
        val root = JSONObject().apply {
            put("version", scene.version)
            put("sourceKind", scene.sourceKind)
            put("pageWidthPt", scene.pageWidthPt.toDouble())
            put("pageHeightPt", scene.pageHeightPt.toDouble())
            put(
                "background",
                JSONObject().apply {
                    put("type", scene.background.type)
                    put("primaryColorHex", scene.background.primaryColorHex)
                    if (!scene.background.secondaryColorHex.isNullOrBlank()) {
                        put("secondaryColorHex", scene.background.secondaryColorHex)
                    }
                    put("gradientAngleDeg", scene.background.gradientAngleDeg.toDouble())
                    put("description", scene.background.description)
                }
            )
            val arr = JSONArray()
            for (layer in scene.layers.sortedBy { it.zIndex }) {
                arr.put(
                    JSONObject().apply {
                        put("id", layer.id)
                        put("role", layer.role)
                        put("label", layer.label)
                        if (layer.text != null) put("text", layer.text)
                        put("xNorm", layer.xNorm.toDouble())
                        put("yNorm", layer.yNorm.toDouble())
                        put("wNorm", layer.wNorm.toDouble())
                        put("hNorm", layer.hNorm.toDouble())
                        put("zIndex", layer.zIndex)
                        if (!layer.textColorHex.isNullOrBlank()) put("textColorHex", layer.textColorHex)
                        if (!layer.fillColorHex.isNullOrBlank()) put("fillColorHex", layer.fillColorHex)
                        if (!layer.strokeColorHex.isNullOrBlank()) put("strokeColorHex", layer.strokeColorHex)
                        layer.fontSizeRatio?.let { put("fontSizeRatio", it.toDouble()) }
                        put("isBold", layer.isBold)
                        put("alignment", layer.alignment)
                        put("shapeKind", layer.shapeKind)
                        if (!layer.fontFamily.isNullOrBlank()) put("fontFamily", layer.fontFamily)
                        if (layer.tableRows > 0 && layer.tableCols > 0) {
                            put("tableRows", layer.tableRows)
                            put("tableCols", layer.tableCols)
                        }
                        if (!layer.tableCellsJson.isNullOrBlank()) put("tableCellsJson", layer.tableCellsJson)
                        put("eraseFromBackground", layer.eraseFromBackground)
                        put("confidence", layer.confidence.toDouble())
                    }
                )
            }
            put("layers", arr)
        }
        return if (pretty) root.toString(2) else root.toString()
    }

    fun parseFromJson(
        rawJson: String,
        fallbackWidthPt: Float = 612f,
        fallbackHeightPt: Float = 792f
    ): SceneJsonDocument? {
        return try {
            val root = JSONObject(rawJson)
            val pageW = root.optDouble("pageWidthPt", fallbackWidthPt.toDouble()).toFloat().coerceAtLeast(72f)
            val pageH = root.optDouble("pageHeightPt", fallbackHeightPt.toDouble()).toFloat().coerceAtLeast(72f)

            val bgObj = root.optJSONObject("background") ?: JSONObject()
            val bg = SceneBackgroundJson(
                type = bgObj.optString("type", "SOLID").uppercase(),
                primaryColorHex = bgObj.optString("primaryColorHex", "#FFFFFF"),
                secondaryColorHex = bgObj.optString("secondaryColorHex", "").takeIf { it.isNotBlank() },
                gradientAngleDeg = bgObj.optDouble("gradientAngleDeg", 90.0).toFloat(),
                description = bgObj.optString("description", "Background layer")
            )

            val arr = root.optJSONArray("layers") ?: JSONArray()
            val layers = mutableListOf<SceneLayerJson>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val x = o.optDouble("xNorm", 0.05).toFloat().coerceIn(0f, 0.98f)
                val y = o.optDouble("yNorm", 0.05).toFloat().coerceIn(0f, 0.98f)
                val w = o.optDouble("wNorm", 0.2).toFloat().coerceIn(0.01f, 1f - x)
                val h = o.optDouble("hNorm", 0.08).toFloat().coerceIn(0.01f, 1f - y)
                layers.add(
                    SceneLayerJson(
                        id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                        role = o.optString("role", "BODY_TEXT").uppercase(),
                        label = o.optString("label", "Layer ${i + 1}"),
                        text = if (o.isNull("text")) null else o.optString("text", "").takeIf { it.isNotBlank() },
                        xNorm = x,
                        yNorm = y,
                        wNorm = w,
                        hNorm = h,
                        zIndex = o.optInt("zIndex", i + 1),
                        textColorHex = o.optString("textColorHex", "").takeIf { it.isNotBlank() },
                        fillColorHex = o.optString("fillColorHex", "").takeIf { it.isNotBlank() },
                        strokeColorHex = o.optString("strokeColorHex", "").takeIf { it.isNotBlank() },
                        fontSizeRatio = if (o.has("fontSizeRatio") && !o.isNull("fontSizeRatio")) {
                            o.optDouble("fontSizeRatio").toFloat().coerceIn(0.005f, 0.4f)
                        } else null,
                        isBold = o.optBoolean("isBold", false),
                        alignment = o.optString("alignment", "LEFT").uppercase(),
                        shapeKind = o.optString("shapeKind", "RECTANGLE").uppercase(),
                        fontFamily = o.optString("fontFamily", "").takeIf { it.isNotBlank() },
                        tableRows = o.optInt("tableRows", 0),
                        tableCols = o.optInt("tableCols", 0),
                        tableCellsJson = o.optString("tableCellsJson", "").takeIf { it.isNotBlank() },
                        eraseFromBackground = o.optBoolean("eraseFromBackground", true),
                        confidence = o.optDouble("confidence", 0.9).toFloat().coerceIn(0.1f, 1f)
                    )
                )
            }

            SceneJsonDocument(
                version = root.optInt("version", 1),
                sourceKind = root.optString("sourceKind", "FLATTENED_POSTER"),
                pageWidthPt = pageW,
                pageHeightPt = pageH,
                background = bg,
                layers = layers
            )
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Converts existing page elements or offline OCR/segmentation objects into the canonical JSON scene format.
     */
    fun fromPageElements(
        page: PdfPageModel,
        elements: List<PdfElement> = page.activeElements,
        sourceBitmap: Bitmap? = page.backgroundConfig.imageBitmap ?: page.pageBackgroundBitmap
    ): SceneJsonDocument {
        val w = page.widthPt.coerceAtLeast(1f)
        val h = page.heightPt.coerceAtLeast(1f)

        val bgAnalysis = sourceBitmap?.let { BackgroundInpaintingEngine.analyzeBackgroundComplexity(it) }
        val primaryHex = formatColorHex(
            page.backgroundConfig.colorArgb ?: bgAnalysis?.dominantBackgroundColorArgb ?: 0xFFFFFFFFL
        )
        val bgType = when (bgAnalysis?.complexity) {
            com.example.model.BackgroundComplexity.GRADIENT_OR_TINTED -> "GRADIENT"
            com.example.model.BackgroundComplexity.TEXTURED_OR_PHOTO -> "TEXTURED_PHOTO"
            else -> "SOLID"
        }

        val layers = elements.sortedBy { it.zIndex }.mapIndexed { idx, el ->
            val xNorm = (el.bounds.left / w).coerceIn(0f, 0.99f)
            val yNorm = (el.bounds.top / h).coerceIn(0f, 0.99f)
            val wNorm = (el.bounds.width / w).coerceIn(0.01f, 1f - xNorm)
            val hNorm = (el.bounds.height / h).coerceIn(0.01f, 1f - yNorm)

            when (el) {
                is PdfTextElement -> SceneLayerJson(
                    id = el.id,
                    role = if (el.fontSizePt >= 18f) "HEADLINE_TEXT" else "BODY_TEXT",
                    label = el.displayName,
                    text = el.text,
                    xNorm = xNorm,
                    yNorm = yNorm,
                    wNorm = wNorm,
                    hNorm = hNorm,
                    zIndex = idx + 1,
                    textColorHex = formatColorHex(el.colorArgb),
                    fontSizeRatio = (el.fontSizePt / h).coerceIn(0.01f, 0.3f),
                    isBold = el.isBold,
                    alignment = el.alignment.name,
                    eraseFromBackground = true,
                    fontFamily = el.fontFamily,
                    confidence = el.confidenceScore ?: 0.9f
                )
                is PdfTableElement -> SceneLayerJson(
                    id = el.id,
                    role = "TABLE",
                    label = el.displayName,
                    xNorm = xNorm,
                    yNorm = yNorm,
                    wNorm = wNorm,
                    hNorm = hNorm,
                    zIndex = idx + 1,
                    strokeColorHex = formatColorHex(el.borderColorArgb),
                    tableRows = el.rows,
                    tableCols = el.cols,
                    tableCellsJson = JSONArray().apply {
                        for (cell in el.cells) {
                            put(
                                JSONObject().apply {
                                    put("r", cell.row)
                                    put("c", cell.col)
                                    put("rs", cell.rowSpan)
                                    put("cs", cell.colSpan)
                                    put("text", cell.text)
                                    put("bold", cell.isBold)
                                    put("fg", formatColorHex(cell.textColorArgb))
                                    cell.fillColorArgb?.let { put("bg", formatColorHex(it)) }
                                }
                            )
                        }
                    }.toString(),
                    eraseFromBackground = true,
                    confidence = el.confidenceScore ?: 0.9f
                )
                is PdfShapeElement -> SceneLayerJson(
                    id = el.id,
                    role = if (el.layerCategory == LayerCategory.TABLE) "TABLE" else "SHAPE",
                    label = el.displayName,
                    xNorm = xNorm,
                    yNorm = yNorm,
                    wNorm = wNorm,
                    hNorm = hNorm,
                    zIndex = idx + 1,
                    fillColorHex = el.fillColorArgb?.let(::formatColorHex),
                    strokeColorHex = formatColorHex(el.strokeColorArgb),
                    shapeKind = el.shapeType.name,
                    eraseFromBackground = true,
                    confidence = el.confidenceScore ?: 0.9f
                )
                is PdfImageElement -> SceneLayerJson(
                    id = el.id,
                    role = when (el.layerCategory) {
                        LayerCategory.PERSON -> "PERSON"
                        LayerCategory.LOGO -> "LOGO"
                        LayerCategory.STAMP -> "STAMP"
                        LayerCategory.SIGNATURE -> "SIGNATURE"
                        LayerCategory.WATERMARK -> "WATERMARK"
                        else -> "PHOTO_OBJECT"
                    },
                    label = el.displayName,
                    xNorm = xNorm,
                    yNorm = yNorm,
                    wNorm = wNorm,
                    hNorm = hNorm,
                    zIndex = idx + 1,
                    eraseFromBackground = true,
                    confidence = el.confidenceScore ?: 0.9f
                )
            }
        }

        return SceneJsonDocument(
            pageWidthPt = w,
            pageHeightPt = h,
            background = SceneBackgroundJson(
                type = bgType,
                primaryColorHex = primaryHex,
                description = "Detected ${bgType.lowercase()} page background"
            ),
            layers = layers
        )
    }

    /**
     * Builds editable [PdfElement] layers from [scene] AND cleanly isolates them from [sourceBitmap]
     * by building a combined mask for every isolated layer and inpainting the holes underneath.
     */
    fun rebuildPageFromScene(
        page: PdfPageModel,
        sourceBitmap: Bitmap?,
        scene: SceneJsonDocument,
        isolateAndCleanBackground: Boolean = true,
        startZIndex: Int = (page.activeElements.maxOfOrNull { it.zIndex } ?: 0) + 1
    ): JsonRebuildResult {
        val pageW = page.widthPt.coerceAtLeast(1f)
        val pageH = page.heightPt.coerceAtLeast(1f)
        val warnings = mutableListOf<String>()

        val builtElements = mutableListOf<PdfElement>()
        val maskBitmap = if (isolateAndCleanBackground && sourceBitmap != null) {
            Bitmap.createBitmap(sourceBitmap.width, sourceBitmap.height, Bitmap.Config.ARGB_8888).apply {
                eraseColor(Color.TRANSPARENT)
            }
        } else null

        val sortedLayers = scene.layers.sortedBy { it.zIndex }
        var z = startZIndex

        for (layer in sortedLayers) {
            val leftPt = (layer.xNorm * pageW).coerceIn(0f, pageW - 8f)
            val topPt = (layer.yNorm * pageH).coerceIn(0f, pageH - 8f)
            val widthPt = (layer.wNorm * pageW).coerceIn(8f, pageW - leftPt)
            val heightPt = (layer.hNorm * pageH).coerceIn(8f, pageH - topPt)
            val boundsPdf = PdfRect.fromLtwh(leftPt, topPt, widthPt, heightPt)

            val role = layer.role.uppercase()
            when {
                !layer.text.isNullOrBlank() || "TEXT" in role -> {
                    val content = layer.text?.takeIf { it.isNotBlank() } ?: layer.label
                    val alignment = when (layer.alignment.uppercase()) {
                        "CENTER" -> TextAlignment.CENTER
                        "RIGHT" -> TextAlignment.RIGHT
                        else -> TextAlignment.LEFT
                    }
                    val typo = sourceBitmap?.let {
                        DesignPreservationEngine.estimateTypography(
                            bitmap = it,
                            boxPdfRect = boundsPdf,
                            pageWidthPt = pageW,
                            pageHeightPt = pageH,
                            text = content,
                            preferredAlignment = alignment
                        )
                    }
                    val parsedColor = parseColorHex(layer.textColorHex) ?: sourceBitmap?.let {
                        DesignPreservationEngine.sampleDualModeColors(it, boundsPdf, pageW, pageH).foregroundColorArgb
                    } ?: 0xFF0F172AL

                    val lineCount = content.lines().size.coerceAtLeast(1)
                    val fontSizePt = layer.fontSizeRatio?.let { (it * pageH).coerceIn(7f, 72f) }
                        ?: typo?.fontSizePt
                        ?: ((heightPt / lineCount) * 0.78f).coerceIn(7f, 64f)

                    builtElements.add(
                        PdfTextElement(
                            id = layer.id,
                            pageIndex = page.pageIndex,
                            bounds = boundsPdf,
                            zIndex = z++,
                            isModified = true,
                            name = layer.label.ifBlank { content.take(24) },
                            origin = ElementOrigin.RECONSTRUCTED_OCR,
                            confidenceScore = layer.confidence,
                            ocrConfidence = layer.confidence,
                            categoryOverride = LayerCategory.TEXT,
                            text = content,
                            originalText = content,
                            fontFamily = layer.fontFamily ?: typo?.fontFamily ?: "Sans-Serif",
                            fontSizePt = fontSizePt,
                            isBold = layer.isBold || (typo?.isBold == true),
                            colorArgb = parsedColor,
                            alignment = typo?.alignment ?: alignment
                        )
                    )
                    if (layer.eraseFromBackground && maskBitmap != null && sourceBitmap != null) {
                        DesignPreservationEngine.extractForegroundInkMaskInBox(
                            sourceBitmap = sourceBitmap,
                            targetMask = maskBitmap,
                            boxPdfRect = boundsPdf,
                            pageWidthPt = pageW,
                            pageHeightPt = pageH,
                            padPx = 3
                        )
                    }
                }

                role == "TABLE" && layer.tableRows > 0 && layer.tableCols > 0 && !layer.tableCellsJson.isNullOrBlank() -> {
                    val cellArr = runCatching { JSONArray(layer.tableCellsJson) }.getOrNull() ?: JSONArray()
                    val parsedCells = mutableListOf<PdfTableCell>()
                    for (ci in 0 until cellArr.length()) {
                        val co = cellArr.optJSONObject(ci) ?: continue
                        parsedCells.add(
                            PdfTableCell(
                                row = co.optInt("r", 0),
                                col = co.optInt("c", 0),
                                rowSpan = co.optInt("rs", 1).coerceAtLeast(1),
                                colSpan = co.optInt("cs", 1).coerceAtLeast(1),
                                text = co.optString("text", ""),
                                isBold = co.optBoolean("bold", false),
                                textColorArgb = parseColorHex(co.optString("fg", "")) ?: 0xFF0F172AL,
                                fillColorArgb = parseColorHex(co.optString("bg", ""))
                            )
                        )
                    }
                    val borderCol = parseColorHex(layer.strokeColorHex) ?: 0xFF334155L
                    builtElements.add(
                        PdfTableElement(
                            id = layer.id,
                            pageIndex = page.pageIndex,
                            bounds = boundsPdf,
                            zIndex = z++,
                            isModified = true,
                            name = layer.label.ifBlank { "Table (${layer.tableRows}×${layer.tableCols})" },
                            rows = layer.tableRows,
                            cols = layer.tableCols,
                            cells = parsedCells,
                            borderColorArgb = borderCol,
                            confidenceScore = layer.confidence
                        )
                    )
                    if (layer.eraseFromBackground && maskBitmap != null && sourceBitmap != null) {
                        DesignPreservationEngine.extractForegroundInkMaskInBox(
                            sourceBitmap, maskBitmap, boundsPdf, pageW, pageH, padPx = 2
                        )
                    }
                }

                role in setOf("SHAPE", "DECORATION", "BACKGROUND_PANEL", "TABLE", "BORDER", "LINE") -> {
                    val shapeType = when (layer.shapeKind.uppercase()) {
                        "CIRCLE", "OVAL" -> ShapeType.CIRCLE
                        "ROUNDED_RECT" -> ShapeType.ROUNDED_RECT
                        "LINE" -> ShapeType.LINE
                        "ARROW" -> ShapeType.ARROW
                        else -> ShapeType.RECTANGLE
                    }
                    val fill = parseColorHex(layer.fillColorHex)
                    val stroke = parseColorHex(layer.strokeColorHex) ?: 0xFF334155L
                    builtElements.add(
                        PdfShapeElement(
                            id = layer.id,
                            pageIndex = page.pageIndex,
                            bounds = boundsPdf,
                            zIndex = z++,
                            isModified = true,
                            name = layer.label.ifBlank { "Vector Shape" },
                            origin = ElementOrigin.VECTOR_RECONSTRUCTED,
                            confidenceScore = layer.confidence,
                            categoryOverride = if (role == "TABLE") LayerCategory.TABLE else LayerCategory.VECTOR_GRAPHICS,
                            shapeType = shapeType,
                            fillColorArgb = fill,
                            strokeColorArgb = stroke,
                            strokeWidthPt = 1.5f
                        )
                    )
                    if (layer.eraseFromBackground && maskBitmap != null && sourceBitmap != null) {
                        DesignPreservationEngine.extractForegroundInkMaskInBox(
                            sourceBitmap, maskBitmap, boundsPdf, pageW, pageH, padPx = 2
                        )
                    }
                }

                else -> {
                    if (sourceBitmap != null) {
                        val seg = ObjectSegmentationEngine.segmentInBox(
                            sourceBitmap = sourceBitmap,
                            boxPdfRect = boundsPdf,
                            pageWidthPt = pageW,
                            pageHeightPt = pageH
                        )
                        val category = roleToLayerCategory(role)
                        if (seg != null) {
                            builtElements.add(
                                PdfImageElement(
                                    id = layer.id,
                                    pageIndex = page.pageIndex,
                                    bounds = seg.boundingBoxPdf,
                                    zIndex = z++,
                                    isModified = true,
                                    name = layer.label.ifBlank { category.displayName },
                                    origin = ElementOrigin.AI_SEGMENTED,
                                    originalResourceName = layer.label,
                                    bitmap = seg.extractedTransparentBitmap,
                                    alphaMaskBitmap = seg.alphaMaskFullRes,
                                    confidenceScore = (layer.confidence * 0.6f + seg.confidence * 0.4f).coerceIn(0.25f, 1f),
                                    categoryOverride = category,
                                    fitMode = ImageFitMode.FIT_CENTER
                                )
                            )
                            if (layer.eraseFromBackground && maskBitmap != null) {
                                if (seg.alphaMaskFullRes.width == maskBitmap.width && seg.alphaMaskFullRes.height == maskBitmap.height) {
                                    mergeMaskBitmap(maskBitmap, seg.alphaMaskFullRes)
                                } else {
                                    fillPdfBoxOnMask(maskBitmap, boundsPdf, pageW, pageH, padPx = 3)
                                }
                            }
                        } else {
                            // Crop raw box region if segmentation returned empty
                            val crop = cropBitmapRegion(sourceBitmap, boundsPdf, pageW, pageH)
                            if (crop != null) {
                                builtElements.add(
                                    PdfImageElement(
                                        id = layer.id,
                                        pageIndex = page.pageIndex,
                                        bounds = boundsPdf,
                                        zIndex = z++,
                                        isModified = true,
                                        name = layer.label.ifBlank { category.displayName },
                                        origin = ElementOrigin.AI_SEGMENTED,
                                        originalResourceName = layer.label,
                                        bitmap = crop,
                                        confidenceScore = layer.confidence * 0.8f,
                                        categoryOverride = category,
                                        fitMode = ImageFitMode.FIT_CENTER
                                    )
                                )
                                if (layer.eraseFromBackground && maskBitmap != null) {
                                    fillPdfBoxOnMask(maskBitmap, boundsPdf, pageW, pageH, padPx = 3)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Clean extracted foreground layers out of the background bitmap itself!
        var cleanedBg: Bitmap? = null
        var bgErased = false
        if (isolateAndCleanBackground && maskBitmap != null && sourceBitmap != null && builtElements.isNotEmpty()) {
            val inpaint = BackgroundInpaintingEngine.inpaintWithMask(sourceBitmap, maskBitmap, dilatePx = 3)
            cleanedBg = inpaint.cleanedBitmap
            bgErased = true
            inpaint.warningMessage?.let { warnings.add(it) }
        } else if (sourceBitmap == null && scene.layers.isNotEmpty()) {
            cleanedBg = synthesizeCleanBackground(scene, pageW, pageH)
        }
        maskBitmap?.recycle()

        return JsonRebuildResult(
            elements = builtElements,
            cleanedBackgroundBitmap = cleanedBg,
            sceneJsonString = serializeToJson(scene, pretty = true),
            isolatedLayerCount = builtElements.size,
            backgroundErased = bgErased,
            warnings = warnings
        )
    }

    /**
     * Synthesizes a clean background bitmap from JSON background metadata (SOLID or GRADIENT)
     * when creating/rebuilding a poster background directly from JSON.
     */
    fun synthesizeCleanBackground(
        scene: SceneJsonDocument,
        pageW: Float = scene.pageWidthPt,
        pageH: Float = scene.pageHeightPt,
        maxEdgePx: Int = 1200
    ): Bitmap {
        val scale = maxEdgePx.toFloat() / maxOf(pageW, pageH).coerceAtLeast(1f)
        val w = (pageW * scale).roundToInt().coerceIn(64, maxEdgePx)
        val h = (pageH * scale).roundToInt().coerceIn(64, maxEdgePx)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c1 = (parseColorHex(scene.background.primaryColorHex) ?: 0xFFFFFFFFL).toInt()
        val c2 = scene.background.secondaryColorHex?.let { parseColorHex(it)?.toInt() }

        if (scene.background.type == "GRADIENT" && c2 != null) {
            val rad = Math.toRadians(scene.background.gradientAngleDeg.toDouble())
            val ux = cos(rad).toFloat()
            val uy = sin(rad).toFloat()
            val halfSpan = (kotlin.math.abs(ux) * w + kotlin.math.abs(uy) * h) * 0.5f
            val safeSpan = halfSpan.coerceAtLeast(1f)
            val cx = w * 0.5f
            val cy = h * 0.5f
            val r1 = Color.red(c1); val g1 = Color.green(c1); val b1 = Color.blue(c1)
            val r2 = Color.red(c2); val g2 = Color.green(c2); val b2 = Color.blue(c2)
            val pixels = IntArray(w * h)
            for (y in 0 until h) {
                val dy = y - cy
                for (x in 0 until w) {
                    val proj = (x - cx) * ux + dy * uy
                    val t = ((proj / safeSpan) * 0.5f + 0.5f).coerceIn(0f, 1f)
                    val r = (r1 + (r2 - r1) * t).roundToInt().coerceIn(0, 255)
                    val g = (g1 + (g2 - g1) * t).roundToInt().coerceIn(0, 255)
                    val b = (b1 + (b2 - b1) * t).roundToInt().coerceIn(0, 255)
                    pixels[y * w + x] = Color.rgb(r, g, b)
                }
            }
            out.setPixels(pixels, 0, w, 0, 0, w, h)
        } else {
            out.eraseColor(c1)
        }
        return out
    }

    /**
     * Creates a combined alpha erase mask for a list of extracted elements (used by OCR / Detect
     * to actually erase reconstructed text & objects from the raster background).
     */
    fun buildEraseMaskForElements(
        elements: List<PdfElement>,
        pageWidthPt: Float,
        pageHeightPt: Float,
        bitmapWidthPx: Int,
        bitmapHeightPx: Int,
        sourceBitmap: Bitmap? = null
    ): Bitmap? {
        if (elements.isEmpty() || pageWidthPt <= 0f || pageHeightPt <= 0f) return null
        val mask = Bitmap.createBitmap(bitmapWidthPx, bitmapHeightPx, Bitmap.Config.ARGB_8888)
        mask.eraseColor(Color.TRANSPARENT)
        for (el in elements) {
            if (el is PdfImageElement && el.alphaMaskBitmap != null &&
                el.alphaMaskBitmap.width == bitmapWidthPx &&
                el.alphaMaskBitmap.height == bitmapHeightPx
            ) {
                mergeMaskBitmap(mask, el.alphaMaskBitmap)
            } else if (sourceBitmap != null && sourceBitmap.width == bitmapWidthPx && sourceBitmap.height == bitmapHeightPx) {
                DesignPreservationEngine.extractForegroundInkMaskInBox(
                    sourceBitmap = sourceBitmap,
                    targetMask = mask,
                    boxPdfRect = el.bounds,
                    pageWidthPt = pageWidthPt,
                    pageHeightPt = pageHeightPt,
                    padPx = 2
                )
            } else {
                fillPdfBoxOnMask(mask, el.bounds, pageWidthPt, pageHeightPt, padPx = 4)
            }
        }
        return mask
    }

    private fun mergeMaskBitmap(targetMask: Bitmap, srcAlphaMask: Bitmap) {
        val w = targetMask.width
        val h = targetMask.height
        val dst = IntArray(w * h)
        val src = IntArray(w * h)
        targetMask.getPixels(dst, 0, w, 0, 0, w, h)
        srcAlphaMask.getPixels(src, 0, w, 0, 0, w, h)
        for (i in dst.indices) {
            if (Color.alpha(src[i]) > 64) {
                dst[i] = Color.WHITE
            }
        }
        targetMask.setPixels(dst, 0, w, 0, 0, w, h)
    }

    private fun fillPdfBoxOnMask(
        mask: Bitmap,
        rect: PdfRect,
        pageWidthPt: Float,
        pageHeightPt: Float,
        padPx: Int
    ) {
        val bmpW = mask.width
        val bmpH = mask.height
        val sx = bmpW.toFloat() / pageWidthPt
        val sy = bmpH.toFloat() / pageHeightPt
        val l = ((rect.left * sx).roundToInt() - padPx).coerceIn(0, bmpW - 1)
        val t = ((rect.top * sy).roundToInt() - padPx).coerceIn(0, bmpH - 1)
        val r = ((rect.right * sx).roundToInt() + padPx).coerceIn(l + 1, bmpW)
        val b = ((rect.bottom * sy).roundToInt() + padPx).coerceIn(t + 1, bmpH)
        val boxW = r - l
        val boxH = b - t
        if (boxW <= 0 || boxH <= 0) return
        val row = IntArray(boxW * boxH) { Color.WHITE }
        mask.setPixels(row, 0, boxW, l, t, boxW, boxH)
    }

    private fun cropBitmapRegion(
        source: Bitmap,
        rect: PdfRect,
        pageWidthPt: Float,
        pageHeightPt: Float
    ): Bitmap? {
        val sx = source.width.toFloat() / pageWidthPt
        val sy = source.height.toFloat() / pageHeightPt
        val l = (rect.left * sx).roundToInt().coerceIn(0, source.width - 1)
        val t = (rect.top * sy).roundToInt().coerceIn(0, source.height - 1)
        val w = ((rect.right - rect.left) * sx).roundToInt().coerceIn(1, source.width - l)
        val h = ((rect.bottom - rect.top) * sy).roundToInt().coerceIn(1, source.height - t)
        return runCatching { Bitmap.createBitmap(source, l, t, w, h) }.getOrNull()
    }

    private fun roleToLayerCategory(role: String): LayerCategory = when {
        "PERSON" in role -> LayerCategory.PERSON
        "LOGO" in role -> LayerCategory.LOGO
        "ICON" in role -> LayerCategory.LOGO
        "STAMP" in role -> LayerCategory.STAMP
        "SIGNATURE" in role -> LayerCategory.SIGNATURE
        "WATERMARK" in role -> LayerCategory.WATERMARK
        "TABLE" in role -> LayerCategory.TABLE
        "CHART" in role -> LayerCategory.CHART
        else -> LayerCategory.IMAGES
    }

    internal fun parseColorHex(hex: String?): Long? {
        if (hex.isNullOrBlank()) return null
        val cleaned = hex.trim().removePrefix("#")
        return try {
            when (cleaned.length) {
                6 -> 0xFF000000L or cleaned.toLong(16)
                8 -> cleaned.toLong(16)
                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }

    internal fun formatColorHex(argb: Long): String {
        val rgb = argb.toInt() and 0x00FFFFFF
        return String.format("#%06X", rgb)
    }
}
