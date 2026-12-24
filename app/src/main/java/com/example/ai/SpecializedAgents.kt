package com.example.ai

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import com.example.model.EditingStatus
import kotlin.math.roundToInt
import com.example.model.ElementOrigin
import com.example.model.LayerCategory
import com.example.model.PdfImageElement
import com.example.model.PdfShapeElement
import com.example.model.PdfTableElement
import com.example.model.PdfTextElement
import com.example.pdf.BackgroundInpaintingEngine
import com.example.pdf.FlattenedReconstructionEngine
import java.util.UUID

/**
 * A. PDF Extraction Agent — wraps native PdfParser-extracted objects into the unified contract.
 */
class PdfExtractionAgent : AiReconstructionAgent {
    override val name = "PDF Extraction Agent"
    override val capability = AgentCapability.PDF_EXTRACTION
    override fun isAvailable(): Boolean = true
    override fun activeBackendDescription(): String = "PDFBox 2.0.27 Native Stream Engine"

    override suspend fun execute(context: AgentContext): AgentResult {
        val start = System.currentTimeMillis()
        val objects = context.page.activeElements.map { elem ->
            ReconstructedObject(
                id = elem.id,
                category = elem.layerCategory,
                pageIndex = elem.pageIndex,
                originalCoords = elem.bounds,
                reconstructedCoords = elem.bounds,
                zIndex = elem.zIndex,
                alphaMask = (elem as? PdfImageElement)?.alphaMaskBitmap,
                confidenceScore = 1.0f,
                originalSourceRef = "native_pdf_p${elem.pageIndex}_${elem.id.take(6)}",
                reconstructedAssetRef = "native_${elem.id.take(6)}",
                editingStatus = EditingStatus.ORIGINAL,
                recoveryInfo = RecoveryInfo(
                    sourcePageIndex = elem.pageIndex,
                    sourceBoundsPt = elem.bounds,
                    recoverableOriginalElementId = elem.id,
                    originalBackgroundSaved = context.page.backgroundConfig.hasOriginalRasterBackground,
                    engineBackendUsed = activeBackendDescription()
                ),
                origin = elem.origin,
                label = elem.displayName,
                textContent = (elem as? PdfTextElement)?.text,
                textColorArgb = (elem as? PdfTextElement)?.colorArgb,
                estimatedFontFamily = (elem as? PdfTextElement)?.fontFamily,
                estimatedFontSizePt = (elem as? PdfTextElement)?.fontSizePt,
                isBold = (elem as? PdfTextElement)?.isBold,
                isItalic = (elem as? PdfTextElement)?.isItalic,
                textAlignment = (elem as? PdfTextElement)?.alignment,
                extractedBitmap = (elem as? PdfImageElement)?.bitmap,
                shapeElement = elem as? PdfShapeElement,
                tableElement = elem as? PdfTableElement,
                needsManualReview = false
            )
        }
        return AgentResult(
            agentName = name,
            capability = capability,
            backendUsed = activeBackendDescription(),
            objects = objects,
            durationMs = System.currentTimeMillis() - start
        )
    }
}

enum class OcrMode(val displayName: String) {
    AUTOMATIC("Auto (Best Available)"),
    QUICK_MLKIT("Quick (ML Kit)"),
    ADVANCED_PADDLE("Advanced (PaddleOCR ONNX)"),
    COMPARE("Compare Engines")
}

/**
 * B. OCR Agent — supports Dual OCR modes (`AUTOMATIC`, `QUICK_MLKIT`, `ADVANCED_PADDLE`, `COMPARE`).
 * Uses PaddleOCR ONNX when weights are installed & selected, falling back cleanly to
 * real on-device Google ML Kit Text Recognition (and scanline band fallback under JVM unit tests).
 */
class OcrAgent(
    var ocrMode: OcrMode = OcrMode.AUTOMATIC
) : AiReconstructionAgent {
    override val name = "OCR Agent"
    override val capability = AgentCapability.OCR
    override fun isAvailable(): Boolean = true

    override fun activeBackendDescription(): String = when {
        ocrMode == OcrMode.QUICK_MLKIT -> "Google ML Kit Text Recognition"
        OnnxModelManager.isModelReady(OnnxModelSlot.PADDLE_OCR_DET) &&
            OnnxModelManager.isModelReady(OnnxModelSlot.PADDLE_OCR_REC) &&
            OnnxModelManager.hasPaddleOcrDictionary() -> "PaddleOCR ONNX"
        ocrMode == OcrMode.ADVANCED_PADDLE -> "PaddleOCR Unavailable → Google ML Kit Fallback"
        ocrMode == OcrMode.COMPARE -> "Dual OCR Compare (ML Kit + PaddleOCR check)"
        else -> "Google ML Kit Text Recognition"
    }

    override suspend fun execute(context: AgentContext): AgentResult {
        val start = System.currentTimeMillis()
        val warnings = mutableListOf<String>()
        val paddleReady = OnnxModelManager.isModelReady(OnnxModelSlot.PADDLE_OCR_DET) &&
            OnnxModelManager.isModelReady(OnnxModelSlot.PADDLE_OCR_REC) &&
            OnnxModelManager.hasPaddleOcrDictionary()

        val sourceBmp = context.sourceBitmap
            ?: context.page.backgroundConfig.imageBitmap
            ?: context.page.pageBackgroundBitmap

        // Run real PaddleOCR ONNX when selected (or auto) and all assets are verified ready
        if (paddleReady && ocrMode != OcrMode.QUICK_MLKIT && sourceBmp != null) {
            val paddleRes = PaddleOcrEngine.runPaddleOcr(
                sourceBitmap = sourceBmp,
                pageWidthPt = context.page.widthPt,
                pageHeightPt = context.page.heightPt
            )
            if (paddleRes.isSuccess) {
                val pageRes = paddleRes.getOrThrow()
                warnings.addAll(pageRes.warnings)
                val objects = pageRes.lines.mapIndexed { idx, line ->
                    val estSizePt = (line.boundsPdf.height * 0.78f).coerceIn(6f, 72f)
                    ReconstructedObject(
                        id = UUID.randomUUID().toString(),
                        category = LayerCategory.TEXT,
                        pageIndex = context.page.pageIndex,
                        originalCoords = line.boundsPdf,
                        reconstructedCoords = line.boundsPdf,
                        zIndex = idx,
                        confidenceScore = line.confidence,
                        originalSourceRef = "paddleocr_p${context.page.pageIndex}",
                        reconstructedAssetRef = "paddle_line_$idx",
                        editingStatus = if (line.confidence < 0.72f) EditingStatus.LOW_CONFIDENCE_REVIEW else EditingStatus.AI_RECONSTRUCTED,
                        recoveryInfo = RecoveryInfo(
                            sourcePageIndex = context.page.pageIndex,
                            sourceBoundsPt = line.boundsPdf,
                            originalBackgroundSaved = true,
                            engineBackendUsed = "PaddleOCR ONNX"
                        ),
                        origin = ElementOrigin.RECONSTRUCTED_OCR,
                        label = line.text.take(28),
                        textContent = line.text,
                        textColorArgb = Color.BLACK.toLong() and 0xFFFFFFFFL,
                        estimatedFontFamily = "Sans",
                        estimatedFontSizePt = estSizePt,
                        isBold = false,
                        isItalic = false,
                        needsManualReview = line.confidence < 0.72f
                    )
                }
                if (ocrMode != OcrMode.COMPARE) {
                    return AgentResult(
                        agentName = name,
                        capability = capability,
                        backendUsed = "PaddleOCR ONNX",
                        objects = objects,
                        warnings = warnings,
                        durationMs = System.currentTimeMillis() - start
                    )
                }
                warnings.add("Compare mode: PaddleOCR ONNX detected ${objects.size} line(s).")
            } else {
                warnings.add("PaddleOCR ONNX failed (${paddleRes.exceptionOrNull()?.message}) — falling back to Google ML Kit.")
            }
        } else if ((context.preferOnnxModels || ocrMode == OcrMode.ADVANCED_PADDLE || ocrMode == OcrMode.COMPARE) && !paddleReady) {
            val missingReason = if (OnnxModelManager.isModelInstalled(OnnxModelSlot.PADDLE_OCR_REC) && !OnnxModelManager.hasPaddleOcrDictionary()) {
                "PaddleOCR dictionary (${PaddleOcrEngine.DICT_FILENAME}) missing"
            } else {
                "PaddleOCR ONNX model not installed or runtime unavailable"
            }
            warnings.add("$missingReason — running on-device Google ML Kit fallback.")
        }

        val pageToProcess = if (context.sourceBitmap != null) {
            context.page.copy(pageBackgroundBitmap = context.sourceBitmap)
        } else {
            context.page
        }
        val recon = FlattenedReconstructionEngine.reconstructPage(pageToProcess)
        recon.warningMessage?.let { warnings.add(it) }

        val backendUsed = if (recon.usedMlKit) "Google ML Kit Text Recognition" else "On-Device Text Region Analyzer"
        val objects = recon.textElements.map { te ->
            val conf = te.ocrConfidence ?: 0.78f
            ReconstructedObject(
                id = te.id,
                category = LayerCategory.TEXT,
                pageIndex = te.pageIndex,
                originalCoords = te.bounds,
                reconstructedCoords = te.bounds,
                zIndex = te.zIndex,
                confidenceScore = conf,
                originalSourceRef = "ocr_p${te.pageIndex}",
                reconstructedAssetRef = "text_${te.id.take(8)}",
                editingStatus = if (conf < 0.72f) EditingStatus.LOW_CONFIDENCE_REVIEW else EditingStatus.AI_RECONSTRUCTED,
                recoveryInfo = RecoveryInfo(
                    sourcePageIndex = te.pageIndex,
                    sourceBoundsPt = te.bounds,
                    originalBackgroundSaved = true,
                    engineBackendUsed = backendUsed
                ),
                origin = ElementOrigin.RECONSTRUCTED_OCR,
                label = te.text.take(28),
                textContent = te.text,
                textColorArgb = te.colorArgb,
                estimatedFontFamily = te.fontFamily,
                estimatedFontSizePt = te.fontSizePt,
                isBold = te.isBold,
                isItalic = te.isItalic,
                textAlignment = te.alignment,
                needsManualReview = conf < 0.72f
            )
        }
        return AgentResult(
            agentName = name,
            capability = capability,
            backendUsed = backendUsed,
            objects = objects,
            warnings = warnings,
            durationMs = System.currentTimeMillis() - start
        )
    }
}

/**
 * C. Object Segmentation Agent — MobileSAM ONNX slot + real OpenCV GrabCut / Contour extraction.
 */
class ObjectSegmentationAgent : AiReconstructionAgent {
    override val name = "Object Segmentation Agent"
    override val capability = AgentCapability.OBJECT_SEGMENTATION
    override fun isAvailable(): Boolean = true
    override fun activeBackendDescription(): String = ObjectSegmentationEngine.activeBackendDescription()

    override suspend fun execute(context: AgentContext): AgentResult {
        val start = System.currentTimeMillis()
        val bmp = context.sourceBitmap ?: context.page.backgroundConfig.imageBitmap ?: context.page.pageBackgroundBitmap
            ?: return AgentResult(
                agentName = name,
                capability = capability,
                backendUsed = activeBackendDescription(),
                warnings = listOf("No raster source available on this page to segment."),
                durationMs = System.currentTimeMillis() - start
            )

        val warnings = mutableListOf<String>()
        val samReady = OnnxModelManager.isModelReady(OnnxModelSlot.MOBILE_SAM_ENCODER) &&
            OnnxModelManager.isModelReady(OnnxModelSlot.MOBILE_SAM_DECODER)
        if (context.preferOnnxModels && !samReady) {
            warnings.add("MobileSAM ONNX weights not installed — using ${activeBackendDescription()}.")
        }

        val startZ = (context.page.activeElements.maxOfOrNull { it.zIndex } ?: 0) + 1
        val pointHint = context.pointHintPdf
        val boxHint = context.boxHintPdf

        val objects: List<ReconstructedObject> = when {
            pointHint != null -> {
                val seg = ObjectSegmentationEngine.segmentAtPoint(
                    sourceBitmap = bmp,
                    pointPdfX = pointHint.first,
                    pointPdfY = pointHint.second,
                    pageWidthPt = context.page.widthPt,
                    pageHeightPt = context.page.heightPt,
                    pageIndex = context.page.pageIndex
                )
                if (seg == null) {
                    warnings.add("No distinct foreground object found at tapped location.")
                    emptyList()
                } else {
                    warnings.addAll(seg.warnings)
                    val cls = ObjectClassificationEngine.classify(
                        bitmap = seg.extractedTransparentBitmap,
                        boundsPdf = seg.boundingBoxPdf,
                        pageWidthPt = context.page.widthPt,
                        pageHeightPt = context.page.heightPt
                    )
                    val id = UUID.randomUUID().toString()
                    listOf(
                        ReconstructedObject(
                            id = id,
                            category = cls.category,
                            pageIndex = context.page.pageIndex,
                            originalCoords = seg.boundingBoxPdf,
                            reconstructedCoords = seg.boundingBoxPdf,
                            zIndex = startZ,
                            alphaMask = seg.alphaMaskFullRes,
                            confidenceScore = seg.confidence,
                            originalSourceRef = "page_${context.page.pageIndex}_point",
                            reconstructedAssetRef = "seg_${id.take(8)}.png",
                            editingStatus = if (seg.confidence < 0.72f) EditingStatus.LOW_CONFIDENCE_REVIEW else EditingStatus.AI_RECONSTRUCTED,
                            recoveryInfo = RecoveryInfo(
                                sourcePageIndex = context.page.pageIndex,
                                sourceBoundsPt = seg.boundingBoxPdf,
                                originalBackgroundSaved = true,
                                engineBackendUsed = seg.backendUsed
                            ),
                            origin = ElementOrigin.AI_SEGMENTED,
                            label = cls.label,
                            extractedBitmap = seg.extractedTransparentBitmap,
                            needsManualReview = cls.needsManualReview || seg.confidence < 0.72f
                        )
                    )
                }
            }
            boxHint != null -> {
                val seg = ObjectSegmentationEngine.segmentInBox(
                    sourceBitmap = bmp,
                    boxPdfRect = boxHint,
                    pageWidthPt = context.page.widthPt,
                    pageHeightPt = context.page.heightPt
                )
                if (seg == null) {
                    warnings.add("No foreground object detected inside the selected box.")
                    emptyList()
                } else {
                    warnings.addAll(seg.warnings)
                    val cls = ObjectClassificationEngine.classify(
                        bitmap = seg.extractedTransparentBitmap,
                        boundsPdf = seg.boundingBoxPdf,
                        pageWidthPt = context.page.widthPt,
                        pageHeightPt = context.page.heightPt
                    )
                    val id = UUID.randomUUID().toString()
                    listOf(
                        ReconstructedObject(
                            id = id,
                            category = cls.category,
                            pageIndex = context.page.pageIndex,
                            originalCoords = seg.boundingBoxPdf,
                            reconstructedCoords = seg.boundingBoxPdf,
                            zIndex = startZ,
                            alphaMask = seg.alphaMaskFullRes,
                            confidenceScore = seg.confidence,
                            originalSourceRef = "page_${context.page.pageIndex}_box",
                            reconstructedAssetRef = "seg_${id.take(8)}.png",
                            editingStatus = EditingStatus.AI_RECONSTRUCTED,
                            recoveryInfo = RecoveryInfo(
                                sourcePageIndex = context.page.pageIndex,
                                sourceBoundsPt = seg.boundingBoxPdf,
                                originalBackgroundSaved = true,
                                engineBackendUsed = seg.backendUsed
                            ),
                            origin = ElementOrigin.AI_SEGMENTED,
                            label = cls.label,
                            extractedBitmap = seg.extractedTransparentBitmap,
                            needsManualReview = cls.needsManualReview || seg.confidence < 0.72f
                        )
                    )
                }
            }
            else -> ObjectSegmentationEngine.autoDetectForegroundObjects(
                sourceBitmap = bmp,
                pageIndex = context.page.pageIndex,
                pageWidthPt = context.page.widthPt,
                pageHeightPt = context.page.heightPt,
                startZIndex = startZ
            )
        }

        return AgentResult(
            agentName = name,
            capability = capability,
            backendUsed = activeBackendDescription(),
            objects = objects,
            warnings = warnings,
            durationMs = System.currentTimeMillis() - start
        )
    }
}

/**
 * D. Vector Recognition Agent — detects lines, borders, rectangles, and vector shapes.
 */
class VectorRecognitionAgent : AiReconstructionAgent {
    override val name = "Vector Recognition Agent"
    override val capability = AgentCapability.VECTOR_RECOGNITION
    override fun isAvailable(): Boolean = true
    override fun activeBackendDescription(): String = if (BackgroundInpaintingEngine.ensureOpenCvLoaded()) {
        "OpenCV Canny & Contours"
    } else {
        "On-Device Scanline Border Detector"
    }

    override suspend fun execute(context: AgentContext): AgentResult {
        val start = System.currentTimeMillis()
        val bmp = context.sourceBitmap ?: context.page.backgroundConfig.imageBitmap ?: context.page.pageBackgroundBitmap
            ?: return AgentResult(name, capability, activeBackendDescription(), durationMs = System.currentTimeMillis() - start)

        val startZ = (context.page.activeElements.maxOfOrNull { it.zIndex } ?: 0) + 1
        val shapes = FlattenedReconstructionEngine.detectBordersAndShapes(
            bitmap = bmp,
            pageIndex = context.page.pageIndex,
            pageWidthPt = context.page.widthPt,
            pageHeightPt = context.page.heightPt,
            startZIndex = startZ
        )
        val objects = shapes.map { s ->
            val cls = ObjectClassificationEngine.classify(
                bitmap = null,
                boundsPdf = s.bounds,
                pageWidthPt = context.page.widthPt,
                pageHeightPt = context.page.heightPt,
                isVectorShape = true
            )
            ReconstructedObject(
                id = s.id,
                category = cls.category,
                pageIndex = s.pageIndex,
                originalCoords = s.bounds,
                reconstructedCoords = s.bounds,
                zIndex = s.zIndex,
                confidenceScore = cls.confidence,
                originalSourceRef = "vec_p${s.pageIndex}",
                reconstructedAssetRef = "shape_${s.id.take(8)}",
                editingStatus = EditingStatus.AI_RECONSTRUCTED,
                recoveryInfo = RecoveryInfo(
                    sourcePageIndex = s.pageIndex,
                    sourceBoundsPt = s.bounds,
                    originalBackgroundSaved = true,
                    engineBackendUsed = activeBackendDescription()
                ),
                origin = ElementOrigin.VECTOR_RECONSTRUCTED,
                label = s.name.ifBlank { cls.label },
                shapeElement = s.copy(origin = ElementOrigin.VECTOR_RECONSTRUCTED),
                needsManualReview = false
            )
        }
        return AgentResult(
            agentName = name,
            capability = capability,
            backendUsed = activeBackendDescription(),
            objects = objects,
            durationMs = System.currentTimeMillis() - start
        )
    }
}

/**
 * E. Background Reconstruction Agent — optional live ComfyUI (LAN + consent) → LaMa ONNX →
 * OpenCV Telea → pure-Kotlin directional boundary interpolation.
 */
class BackgroundReconstructionAgent(
    private val localAiProviderManager: LocalAiProviderManager? = null
) : AiReconstructionAgent {
    override val name = "Background Reconstruction Agent"
    override val capability = AgentCapability.BACKGROUND_RECONSTRUCTION
    override fun isAvailable(): Boolean = true

    override fun activeBackendDescription(): String {
        val routed = localAiProviderManager?.routeTask(capability)
        return when {
            routed?.type == LocalAiProviderType.COMFY_UI -> "ComfyUI (${routed.preferredModel.ifBlank { "LAN" }})"
            OnnxModelManager.isModelReady(OnnxModelSlot.LAMA_INPAINT) -> "LaMa ONNX Inpainting"
            BackgroundInpaintingEngine.ensureOpenCvLoaded() -> "OpenCV Telea Inpainting"
            else -> "On-Device Directional Boundary Interpolation"
        }
    }

    override suspend fun execute(context: AgentContext): AgentResult {
        val start = System.currentTimeMillis()
        val bmp = context.sourceBitmap ?: context.page.backgroundConfig.imageBitmap ?: context.page.pageBackgroundBitmap
            ?: return AgentResult(
                agentName = name,
                capability = capability,
                backendUsed = activeBackendDescription(),
                warnings = listOf("No raster background image to reconstruct."),
                durationMs = System.currentTimeMillis() - start
            )

        val warnings = mutableListOf<String>()
        val mask = context.eraseMaskBitmap
        val effectiveMask: Bitmap = when {
            mask != null -> mask
            context.boxHintPdf != null && context.page.widthPt > 0f && context.page.heightPt > 0f -> {
                val rect = context.boxHintPdf
                val sx = bmp.width.toFloat() / context.page.widthPt
                val sy = bmp.height.toFloat() / context.page.heightPt
                Bitmap.createBitmap(bmp.width, bmp.height, Bitmap.Config.ARGB_8888).also { m ->
                    val c = Canvas(m)
                    val p = Paint().apply { color = Color.WHITE; style = Paint.Style.FILL }
                    c.drawRect(
                        ((rect.left * sx).roundToInt() - 3).coerceIn(0, bmp.width - 1).toFloat(),
                        ((rect.top * sy).roundToInt() - 3).coerceIn(0, bmp.height - 1).toFloat(),
                        ((rect.right * sx).roundToInt() + 3).coerceIn(1, bmp.width).toFloat(),
                        ((rect.bottom * sy).roundToInt() + 3).coerceIn(1, bmp.height).toFloat(),
                        p
                    )
                }
            }
            else -> return AgentResult(
                agentName = name,
                capability = capability,
                backendUsed = activeBackendDescription(),
                warnings = listOf("No region or alpha mask specified for background reconstruction."),
                durationMs = System.currentTimeMillis() - start
            )
        }

        try {
            // 1. Try live ComfyUI over LAN if explicitly enabled and consented
            val routed = localAiProviderManager?.routeTask(capability)
            if (routed != null && routed.type == LocalAiProviderType.COMFY_UI) {
                val comfyRes = localAiProviderManager.inpaintWithComfyUi(routed, bmp, effectiveMask)
                comfyRes.getOrNull()?.let { cleaned ->
                    return AgentResult(
                        agentName = name,
                        capability = capability,
                        backendUsed = "ComfyUI (${routed.preferredModel.ifBlank { "LAN" }})",
                        cleanedBackgroundBitmap = cleaned,
                        warnings = warnings,
                        durationMs = System.currentTimeMillis() - start
                    )
                }
                warnings.add("ComfyUI inpainting failed (${comfyRes.exceptionOrNull()?.message ?: "unknown"}) — using on-device fallback.")
            }

            if (context.preferOnnxModels && !OnnxModelManager.isModelReady(OnnxModelSlot.LAMA_INPAINT)) {
                warnings.add("LaMa ONNX model not installed — using ${if (BackgroundInpaintingEngine.ensureOpenCvLoaded()) "OpenCV Telea" else "on-device boundary interpolation"}.")
            }

            // 2. On-device pipeline: LaMa ONNX -> OpenCV Telea -> Kotlin interpolation
            val result = if (mask != null) {
                BackgroundInpaintingEngine.inpaintWithMask(bmp, mask)
            } else {
                BackgroundInpaintingEngine.inpaintRegion(bmp, context.boxHintPdf!!, context.page.widthPt, context.page.heightPt)
            }
            result.warningMessage?.let { warnings.add(it) }

            return AgentResult(
                agentName = name,
                capability = capability,
                backendUsed = result.backendUsed,
                cleanedBackgroundBitmap = result.cleanedBitmap,
                warnings = warnings,
                durationMs = System.currentTimeMillis() - start
            )
        } finally {
            if (mask == null) {
                effectiveMask.recycle()
            }
        }
    }
}

/**
 * F. Object Classification Agent — optional live Ollama vision classification (LAN + consent)
 * with seamless fallback to the on-device visual & structural classifier.
 */
class ObjectClassificationAgent(
    private val localAiProviderManager: LocalAiProviderManager? = null
) : AiReconstructionAgent {
    override val name = "Object Classification Agent"
    override val capability = AgentCapability.OBJECT_CLASSIFICATION
    override fun isAvailable(): Boolean = true

    override fun activeBackendDescription(): String {
        val routed = localAiProviderManager?.routeTask(capability)
        return if (routed?.type == LocalAiProviderType.OLLAMA) {
            "Ollama (${routed.preferredModel.ifBlank { "auto vision" }})"
        } else {
            "On-Device Visual & Structural Classifier"
        }
    }

    override suspend fun execute(context: AgentContext): AgentResult {
        val start = System.currentTimeMillis()
        val warnings = mutableListOf<String>()
        val routed = localAiProviderManager?.routeTask(capability)
        val useOllama = routed != null && routed.type == LocalAiProviderType.OLLAMA
        var ollamaUsed = false
        var ollamaCalls = 0
        val maxOllamaCalls = 6

        val classified = context.existingObjects.map { obj ->
            // Preserve high-precision structural categories emitted by TableAndFormAgent
            if (obj.category == LayerCategory.TABLE ||
                obj.category == LayerCategory.TABLE_CELL ||
                obj.category == LayerCategory.CHECKBOX ||
                obj.category == LayerCategory.FORM_FIELD
            ) {
                return@map obj
            }

            if (useOllama && obj.extractedBitmap != null && ollamaCalls < maxOllamaCalls) {
                ollamaCalls++
                val ollamaRes = localAiProviderManager!!.classifyWithOllama(routed!!, obj.extractedBitmap, obj.label)
                val parsed = ollamaRes.getOrNull()
                if (parsed != null) {
                    ollamaUsed = true
                    return@map obj.copy(
                        category = parsed.category,
                        label = parsed.label.ifBlank { obj.label },
                        confidenceScore = (obj.confidenceScore * 0.4f + parsed.confidence * 0.6f).coerceIn(0.25f, 1f),
                        needsManualReview = parsed.confidence < 0.65f,
                        recoveryInfo = obj.recoveryInfo.copy(engineBackendUsed = "Ollama (${parsed.modelUsed})")
                    )
                } else if (ollamaCalls == 1) {
                    warnings.add("Ollama classification unavailable (${ollamaRes.exceptionOrNull()?.message ?: "unknown"}) — using on-device classifier.")
                }
            }

            val cls = ObjectClassificationEngine.classify(
                bitmap = obj.extractedBitmap,
                boundsPdf = obj.reconstructedCoords,
                pageWidthPt = context.page.widthPt,
                pageHeightPt = context.page.heightPt,
                hasTextContent = !obj.textContent.isNullOrBlank(),
                isVectorShape = obj.shapeElement != null,
                textSample = obj.textContent
            )
            obj.copy(
                category = cls.category,
                label = obj.label.ifBlank { cls.label },
                confidenceScore = (obj.confidenceScore * 0.65f + cls.confidence * 0.35f).coerceIn(0.25f, 1f),
                needsManualReview = cls.needsManualReview || obj.confidenceScore < 0.72f
            )
        }
        val backend = if (ollamaUsed && routed != null) {
            "Ollama (${routed.preferredModel.ifBlank { "LAN vision" }})"
        } else {
            "On-Device Visual & Structural Classifier"
        }
        return AgentResult(
            agentName = name,
            capability = capability,
            backendUsed = backend,
            objects = classified,
            warnings = warnings,
            durationMs = System.currentTimeMillis() - start
        )
    }
}

/**
 * F2. Table & Form Structure Agent — detects tables, cells, checkboxes, radio buttons,
 * blank underscore lines, and summarizes background sky/floor/transparency regions.
 */
class TableAndFormAgent : AiReconstructionAgent {
    override val name = "Table & Form Agent"
    override val capability = AgentCapability.TABLE_AND_FORM_RECOGNITION
    override fun isAvailable(): Boolean = true
    override fun activeBackendDescription(): String = "On-Device Structured Table & Form Analyzer"

    override suspend fun execute(context: AgentContext): AgentResult {
        val start = System.currentTimeMillis()
        val bmp = context.sourceBitmap ?: context.page.backgroundConfig.imageBitmap ?: context.page.pageBackgroundBitmap
            ?: return AgentResult(name, capability, activeBackendDescription(), durationMs = System.currentTimeMillis() - start)

        val startZ = (context.page.activeElements.maxOfOrNull { it.zIndex } ?: 0) + 1
        val observedText = context.existingObjects
            .filter { !it.textContent.isNullOrBlank() }
            .map {
                TextLineObservation(
                    text = it.textContent!!,
                    boundsPdf = it.reconstructedCoords,
                    textColorArgb = it.textColorArgb,
                    isBold = it.isBold ?: false,
                    fontSizePt = it.estimatedFontSizePt ?: 10f
                )
            }
        val structuredTables = TableReconstructionEngine.extractTables(
            sourceBitmap = bmp,
            pageIndex = context.page.pageIndex,
            pageWidthPt = context.page.widthPt,
            pageHeightPt = context.page.heightPt,
            startZIndex = startZ,
            observedTextLines = observedText
        )
        var nextZ = startZ + structuredTables.size
        val cellDescriptors = structuredTables.flatMap { tableObj ->
            val tbl = tableObj.tableElement ?: return@flatMap emptyList()
            tbl.cells.take(48).mapIndexed { cIdx, cell ->
                val cellRect = tbl.cellRectPt(cell)
                ReconstructedObject(
                    id = "${tbl.id}_cell_${cell.row}_${cell.col}",
                    category = LayerCategory.TABLE_CELL,
                    pageIndex = context.page.pageIndex,
                    originalCoords = cellRect,
                    reconstructedCoords = cellRect,
                    zIndex = nextZ++,
                    confidenceScore = 0.84f,
                    originalSourceRef = "${tableObj.originalSourceRef}_c$cIdx",
                    reconstructedAssetRef = "cell_${tbl.id.take(6)}_${cell.row}_${cell.col}",
                    editingStatus = EditingStatus.AI_RECONSTRUCTED,
                    recoveryInfo = RecoveryInfo(
                        sourcePageIndex = context.page.pageIndex,
                        sourceBoundsPt = cellRect,
                        originalBackgroundSaved = true,
                        engineBackendUsed = "On-Device Structured Table Cell Mapper"
                    ),
                    origin = ElementOrigin.VECTOR_RECONSTRUCTED,
                    label = "Table Cell R${cell.row + 1}C${cell.col + 1}",
                    suggestedGroupKey = tableObj.suggestedGroupKey,
                    needsManualReview = false
                )
            }
        }
        val forms = DocumentStructureEngine.detectFormFields(
            bitmap = bmp,
            pageIndex = context.page.pageIndex,
            pageWidthPt = context.page.widthPt,
            pageHeightPt = context.page.heightPt,
            startZIndex = nextZ
        )
        val bgSummary = DocumentStructureEngine.analyzeBackgroundRegions(bmp)
        val warnings = listOf("Background: ${bgSummary.summary}")
        return AgentResult(
            agentName = name,
            capability = capability,
            backendUsed = activeBackendDescription(),
            objects = structuredTables + cellDescriptors + forms,
            warnings = warnings,
            durationMs = System.currentTimeMillis() - start
        )
    }
}

/**
 * G. Layout Reconstruction Agent.
 */
class LayoutReconstructionAgent : AiReconstructionAgent {
    override val name = "Layout Reconstruction Agent"
    override val capability = AgentCapability.LAYOUT_RECONSTRUCTION
    override fun isAvailable(): Boolean = true
    override fun activeBackendDescription(): String = "Spatial Alignment & Z-Order Analyzer"

    override suspend fun execute(context: AgentContext): AgentResult {
        val start = System.currentTimeMillis()
        val annotated = LayoutReconstructionEngine.analyzeAndAnnotate(context.existingObjects, context.page)
        return AgentResult(name, capability, activeBackendDescription(), objects = annotated, durationMs = System.currentTimeMillis() - start)
    }
}

/**
 * H. Quality Assurance Agent.
 */
class QualityAssuranceAgent : AiReconstructionAgent {
    override val name = "Quality Assurance Agent"
    override val capability = AgentCapability.QUALITY_ASSURANCE
    override fun isAvailable(): Boolean = true
    override fun activeBackendDescription(): String = "Visual Diff & Integrity Validator"

    override suspend fun execute(context: AgentContext): AgentResult {
        val start = System.currentTimeMillis()
        val bmp = context.sourceBitmap ?: context.page.backgroundConfig.imageBitmap ?: context.page.pageBackgroundBitmap
        val report = QualityAssuranceEngine.inspect(
            page = context.page,
            candidates = context.existingObjects,
            sourceBitmap = bmp
        )
        val warnings = report.issues.map { it.message }
        return AgentResult(
            agentName = name,
            capability = capability,
            backendUsed = activeBackendDescription(),
            objects = context.existingObjects,
            qaReport = report,
            warnings = warnings,
            durationMs = System.currentTimeMillis() - start
        )
    }
}
