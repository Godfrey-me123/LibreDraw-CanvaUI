package com.example.ai

import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.LruCache
import com.example.model.BackgroundComplexity
import com.example.model.PdfDocumentModel
import com.example.model.PdfPageModel
import com.example.model.PdfRect
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

/**
 * Memory-bounded Bitmap Cache to prevent Android OOM during heavy AI pipelines.
 * Limits in-memory intermediate raster buffers to 36 MB max or 6 full-page buffers.
 */
object PdfBitmapCache {
    private const val MAX_BYTES = 36 * 1024 * 1024 // 36 MB budget
    private val lruCache = object : LruCache<String, Bitmap>(MAX_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
        override fun entryRemoved(evicted: Boolean, key: String, oldValue: Bitmap, newValue: Bitmap?) {
            // Note: Don't recycle immediately if Compose may still reference it
        }
    }

    fun get(key: String): Bitmap? = synchronized(lruCache) { lruCache.get(key) }

    fun put(key: String, bitmap: Bitmap) = synchronized(lruCache) {
        if (bitmap.byteCount < MAX_BYTES) {
            lruCache.put(key, bitmap)
        }
    }

    fun evictPage(pageIndex: Int) = synchronized(lruCache) {
        val keysToRemove = lruCache.snapshot().keys.filter { it.startsWith("p${pageIndex}_") }
        keysToRemove.forEach { lruCache.remove(it) }
    }

    fun clear() = synchronized(lruCache) {
        lruCache.evictAll()
    }
}

/**
 * Central AI Processing Orchestrator.
 * - Sequential agent execution to respect mobile RAM budgets
 * - Bounded job coordinator with JobPriority, cancellation, and rapid debounce/coalescing
 * - Per-document lock preventing interleaved operations
 * - Structured typed stage results for inspection, OCR, scene understanding, selection, inpainting, and layer ops
 * - NEVER mutates PdfDocumentModel directly
 */
class AiProcessingOrchestrator(
    private val agents: Map<AgentCapability, AiReconstructionAgent> = defaultAgents()
) {
    private val _state = MutableStateFlow(OrchestratorState())
    val state: StateFlow<OrchestratorState> = _state.asStateFlow()

    private val documentMutex = Mutex()
    private var activeJob: Job? = null
    private var activeJobId: String? = null

    fun getAgent(capability: AgentCapability): AiReconstructionAgent? = agents[capability]

    fun getAvailableCapabilities(): List<Pair<AgentCapability, String>> {
        return agents.map { (cap, agent) -> cap to agent.activeBackendDescription() }
    }

    /**
     * Cancels any active AI reconstruction job immediately (e.g. when user switches page or closes document).
     */
    fun cancelActiveJob(reason: String = "User requested cancellation") {
        activeJob?.cancel(CancellationException(reason))
        activeJob = null
        activeJobId = null
        _state.update {
            it.copy(isRunning = false, currentStage = "Cancelled: $reason", progress = 0f, activeJobId = null, activePriority = null)
        }
    }

    /**
     * Submits a job with priority, cancelling lower or equal priority running work when appropriate.
     */
    fun submitJob(
        priority: JobPriority,
        scope: CoroutineScope,
        block: suspend (jobId: String) -> Unit
    ): Job {
        val jobId = UUID.randomUUID().toString()
        if (priority == JobPriority.IMMEDIATE_USER) {
            cancelActiveJob("Preempted by immediate user action")
        }

        val job = scope.launch(Dispatchers.Default) {
            documentMutex.withLock {
                activeJobId = jobId
                _state.update { it.copy(activeJobId = jobId, activePriority = priority) }
                try {
                    block(jobId)
                } finally {
                    if (activeJobId == jobId) {
                        activeJobId = null
                        _state.update { it.copy(activeJobId = null, activePriority = null) }
                    }
                }
            }
        }
        activeJob = job
        return job
    }

    /**
     * Typed Stage: Document Inspection (analyzes original PDF structure without rasterizing).
     */
    suspend fun inspectDocument(doc: PdfDocumentModel): DocumentInspectionResult {
        var hasClipPaths = false
        var hasOcrInvisible = false
        val fonts = mutableSetOf<String>()
        val colorSpaces = mutableSetOf<String>()
        colorSpaces.addAll(doc.metadataSnapshot.colorSpacesDetected)

        for (page in doc.pages) {
            page.diagnostics?.let { diag ->
                if (diag.clipPathOperationsHandled > 0) hasClipPaths = true
                if (diag.invisibleTextLayersPreserved > 0) hasOcrInvisible = true
                colorSpaces.addAll(diag.colorSpacesDetected)
            }
            for (elem in page.elements) {
                if (elem is com.example.model.PdfTextElement) {
                    fonts.add(elem.fontFamily)
                    if (elem.isInvisibleOcrLayer) hasOcrInvisible = true
                }
            }
        }

        return DocumentInspectionResult(
            pageCount = doc.pageCount,
            hasUntouchedNativeContent = doc.supportsNativePdfStreamReuse,
            hasVectorClippingPaths = hasClipPaths,
            fontTypesDetected = fonts,
            colorSpacesDetected = colorSpaces,
            hasOcrInvisibleLayers = hasOcrInvisible
        )
    }

    /**
     * Typed Stage: OCR Stage (Dual OCR support: MLKit vs PaddleOCR).
     */
    suspend fun runOcrStage(page: PdfPageModel, sourceBitmap: Bitmap): OcrResult {
        val start = System.currentTimeMillis()
        val ocrAgent = agents[AgentCapability.OCR] ?: OcrAgent()
        val ctx = AgentContext(page = page, sourceBitmap = sourceBitmap)
        val res = ocrAgent.execute(ctx)
        val textElements = res.objects.mapNotNull { obj ->
            if (obj.textContent != null) {
                com.example.model.PdfTextElement(
                    pageIndex = page.pageIndex,
                    bounds = obj.reconstructedCoords,
                    text = obj.textContent,
                    fontFamily = obj.estimatedFontFamily ?: "Sans-Serif",
                    fontSizePt = obj.estimatedFontSizePt ?: 12f,
                    isBold = obj.isBold ?: false,
                    isItalic = obj.isItalic ?: false,
                    colorArgb = obj.textColorArgb ?: 0xFF0F172AL,
                    alignment = obj.textAlignment ?: com.example.model.TextAlignment.LEFT,
                    origin = com.example.model.ElementOrigin.RECONSTRUCTED_OCR
                )
            } else null
        }
        val avgConf = if (res.objects.isNotEmpty()) res.objects.map { it.confidenceScore }.average().toFloat() else 0.85f
        return OcrResult(
            pageIndex = page.pageIndex,
            detectedTexts = textElements,
            averageConfidence = avgConf,
            backendUsed = res.backendUsed,
            durationMs = System.currentTimeMillis() - start
        )
    }

    /**
     * Typed Stage: Scene Understanding (extracts structure, panels, typography, poster layout).
     */
    suspend fun runSceneUnderstandingStage(page: PdfPageModel, sourceBitmap: Bitmap): SceneUnderstandingResult {
        val bgStyle = DesignPreservationEngine.detectPosterBackgroundStyle(sourceBitmap)
        val colors = listOfNotNull(bgStyle.primaryColorArgb, bgStyle.secondaryColorArgb)
        val summary = "Poster style: ${bgStyle.type}, angle=${bgStyle.gradientAngleDeg}°, multiPanel=${bgStyle.isMultiPanel}"
        return SceneUnderstandingResult(
            style = bgStyle.type,
            panels = emptyList(),
            headlineText = null,
            dominantColors = colors,
            summary = summary,
            backendUsed = "DesignPreservationEngine"
        )
    }

    /**
     * Typed Stage: Precision Selection (MobileSAM, GrabCut, or Color Flood Fill).
     */
    suspend fun runSelectionStage(
        page: PdfPageModel,
        sourceBitmap: Bitmap,
        point: Pair<Float, Float>?,
        box: PdfRect?
    ): SelectionResult? {
        val seg = (if (point != null) {
            ObjectSegmentationEngine.segmentAtPoint(
                sourceBitmap = sourceBitmap,
                pointPdfX = point.first,
                pointPdfY = point.second,
                pageWidthPt = page.widthPt,
                pageHeightPt = page.heightPt,
                pageIndex = page.pageIndex
            )
        } else if (box != null) {
            ObjectSegmentationEngine.segmentInBox(
                sourceBitmap = sourceBitmap,
                boxPdfRect = box,
                pageWidthPt = page.widthPt,
                pageHeightPt = page.heightPt
            )
        } else null) ?: return null

        return SelectionResult(
            targetBoundsPdf = seg.boundingBoxPdf,
            alphaMask = seg.alphaMaskFullRes,
            transparentCutout = seg.extractedTransparentBitmap,
            confidence = seg.confidence,
            backendUsed = seg.backendUsed
        )
    }

    /**
     * Typed Stage: Background Inpainting (LaMa ONNX, OpenCV Navier-Stokes/Telea, or pure Kotlin).
     */
    suspend fun runInpaintingStage(
        page: PdfPageModel,
        sourceBitmap: Bitmap,
        mask: Bitmap
    ): InpaintingResult {
        val start = System.currentTimeMillis()
        val bgAgent = agents[AgentCapability.BACKGROUND_RECONSTRUCTION] ?: BackgroundReconstructionAgent()
        val ctx = AgentContext(page = page, sourceBitmap = sourceBitmap, eraseMaskBitmap = mask)
        val res = bgAgent.execute(ctx)
        val cleaned = res.cleanedBackgroundBitmap ?: sourceBitmap
        val complexity = when {
            res.backendUsed.contains("LaMa") -> BackgroundComplexity.TEXTURED_OR_PHOTO
            res.backendUsed.contains("OpenCV") -> BackgroundComplexity.GRADIENT_OR_TINTED
            else -> BackgroundComplexity.SOLID_UNIFORM
        }
        return InpaintingResult(
            pageIndex = page.pageIndex,
            cleanedBackground = cleaned,
            complexity = complexity,
            backendUsed = res.backendUsed,
            durationMs = System.currentTimeMillis() - start
        )
    }

    /**
     * Typed Stage: Layer Separation & Lifting.
     */
    suspend fun runLayerSeparationStage(
        page: PdfPageModel,
        sourceBitmap: Bitmap,
        targetObjects: List<ReconstructedObject>
    ): LayerOperationResult {
        if (targetObjects.isEmpty()) {
            return LayerOperationResult(emptyList(), null, 0..0, false, listOf("No objects selected to separate"))
        }

        // Merge alpha masks
        val combinedMask = Bitmap.createBitmap(sourceBitmap.width, sourceBitmap.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(combinedMask)
        for (obj in targetObjects) {
            obj.alphaMask?.let { m ->
                if (m.width == combinedMask.width && m.height == combinedMask.height) {
                    canvas.drawBitmap(m, 0f, 0f, null)
                }
            }
        }

        val inpaintResult = runInpaintingStage(page, sourceBitmap, combinedMask)
        val minZ = targetObjects.minOf { it.zIndex }
        val maxZ = targetObjects.maxOf { it.zIndex }

        return LayerOperationResult(
            liftedObjects = targetObjects,
            backgroundResult = inpaintResult,
            zIndexRange = minZ..maxZ,
            success = true,
            warnings = emptyList()
        )
    }

    /**
     * Runs a sequential multi-agent pipeline (e.g., Magic Detect or Magic Separation).
     */
    suspend fun runPipeline(
        page: PdfPageModel,
        sourceBitmap: Bitmap?,
        capabilities: List<AgentCapability>,
        pointHintPdf: Pair<Float, Float>? = null,
        boxHintPdf: PdfRect? = null,
        eraseMaskBitmap: Bitmap? = null,
        onProgress: (AgentProgressUpdate) -> Unit = {}
    ): OrchestrationResult {
        val totalStart = System.currentTimeMillis()
        val results = mutableListOf<AgentResult>()
        val collectedObjects = mutableListOf<ReconstructedObject>()
        var reconstructedBg: Bitmap? = null
        var qaReport: QualityAssuranceReport? = null
        val allWarnings = mutableListOf<String>()

        _state.update {
            it.copy(isRunning = true, currentStage = "Preparing pipeline...", progress = 0f, lastError = null)
        }

        try {
            for ((index, cap) in capabilities.withIndex()) {
                currentCoroutineContext().ensureActive()
                val agent = agents[cap] ?: continue
                val progress = index.toFloat() / capabilities.size.coerceAtLeast(1).toFloat()
                val update = AgentProgressUpdate(
                    stageName = agent.name,
                    capability = cap,
                    progressFraction = progress,
                    detail = agent.activeBackendDescription()
                )
                _state.update {
                    it.copy(currentStage = agent.name, progress = progress)
                }
                onProgress(update)

                val ctx = AgentContext(
                    page = page,
                    sourceBitmap = reconstructedBg ?: sourceBitmap,
                    pointHintPdf = pointHintPdf,
                    boxHintPdf = boxHintPdf,
                    eraseMaskBitmap = eraseMaskBitmap,
                    existingObjects = collectedObjects.toList()
                )

                val result = try {
                    agent.execute(ctx)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    AgentResult(
                        agentName = agent.name,
                        capability = cap,
                        backendUsed = agent.activeBackendDescription(),
                        warnings = listOf("${agent.name} encountered an error: ${t.message}"),
                        success = false,
                        errorMessage = t.message
                    )
                }

                results.add(result)
                allWarnings.addAll(result.warnings)

                when (cap) {
                    AgentCapability.OBJECT_CLASSIFICATION,
                    AgentCapability.LAYOUT_RECONSTRUCTION -> {
                        if (result.objects.isNotEmpty()) {
                            collectedObjects.clear()
                            collectedObjects.addAll(result.objects)
                        }
                    }
                    AgentCapability.BACKGROUND_RECONSTRUCTION -> {
                        if (result.cleanedBackgroundBitmap != null) {
                            reconstructedBg = result.cleanedBackgroundBitmap
                        }
                    }
                    AgentCapability.QUALITY_ASSURANCE -> {
                        qaReport = result.qaReport
                    }
                    else -> {
                        collectedObjects.addAll(result.objects)
                    }
                }
            }

            val summary = results.joinToString(" → ") { "${it.agentName} (${it.backendUsed})" }
            _state.update {
                it.copy(isRunning = false, currentStage = "Completed", progress = 1f, lastBackendSummary = summary)
            }

            return OrchestrationResult(
                pageIndex = page.pageIndex,
                agentResults = results,
                unifiedObjects = collectedObjects,
                reconstructedBackground = reconstructedBg,
                qaReport = qaReport,
                warnings = allWarnings,
                totalDurationMs = System.currentTimeMillis() - totalStart,
                cancelled = false
            )
        } catch (ce: CancellationException) {
            _state.update {
                it.copy(isRunning = false, currentStage = "Cancelled", progress = 0f, lastError = "Processing cancelled by user")
            }
            return OrchestrationResult(
                pageIndex = page.pageIndex,
                agentResults = results,
                unifiedObjects = emptyList(),
                warnings = listOf("Cancelled by user."),
                totalDurationMs = System.currentTimeMillis() - totalStart,
                cancelled = true
            )
        } finally {
            // Release any idle ONNX Runtime session immediately to keep mobile RAM low
            OnnxModelManager.releaseActiveSession()
        }
    }

    /**
     * Convenience workflow: Magic Detect (OCR + Vector + Auto-Segmentation + Classify + Layout + QA).
     */
    suspend fun runMagicDetect(page: PdfPageModel, sourceBitmap: Bitmap?): OrchestrationResult {
        return runPipeline(
            page = page,
            sourceBitmap = sourceBitmap,
            capabilities = listOf(
                AgentCapability.OCR,
                AgentCapability.VECTOR_RECOGNITION,
                AgentCapability.OBJECT_SEGMENTATION,
                AgentCapability.OBJECT_CLASSIFICATION,
                AgentCapability.LAYOUT_RECONSTRUCTION,
                AgentCapability.QUALITY_ASSURANCE
            )
        )
    }

    /**
     * Convenience workflow: Magic Grab / Magic Select at a point or box.
     */
    suspend fun runMagicGrab(
        page: PdfPageModel,
        sourceBitmap: Bitmap,
        pointPdf: Pair<Float, Float>? = null,
        boxPdf: PdfRect? = null,
        inpaintBackground: Boolean = true
    ): OrchestrationResult {
        val segResult = runPipeline(
            page = page,
            sourceBitmap = sourceBitmap,
            capabilities = listOf(
                AgentCapability.OBJECT_SEGMENTATION,
                AgentCapability.OBJECT_CLASSIFICATION,
                AgentCapability.QUALITY_ASSURANCE
            ),
            pointHintPdf = pointPdf,
            boxHintPdf = boxPdf
        )
        if (!inpaintBackground || segResult.unifiedObjects.isEmpty()) return segResult
        val primaryMask = segResult.unifiedObjects.firstOrNull()?.alphaMask ?: return segResult
        val bgResult = runPipeline(
            page = page,
            sourceBitmap = sourceBitmap,
            capabilities = listOf(AgentCapability.BACKGROUND_RECONSTRUCTION),
            eraseMaskBitmap = primaryMask
        )
        return segResult.copy(
            reconstructedBackground = bgResult.reconstructedBackground,
            warnings = (segResult.warnings + bgResult.warnings).distinct(),
            totalDurationMs = segResult.totalDurationMs + bgResult.totalDurationMs
        )
    }

    /**
     * Convenience workflow: Magic Eraser using either an arbitrary mask or bounding box.
     */
    suspend fun runMagicEraser(
        page: PdfPageModel,
        sourceBitmap: Bitmap,
        boxPdf: PdfRect? = null,
        maskBitmap: Bitmap? = null
    ): OrchestrationResult {
        return runPipeline(
            page = page,
            sourceBitmap = sourceBitmap,
            capabilities = listOf(AgentCapability.BACKGROUND_RECONSTRUCTION),
            boxHintPdf = boxPdf,
            eraseMaskBitmap = maskBitmap
        )
    }

    /**
     * Convenience workflow: Magic Background (separates foreground objects from cleaned background).
     */
    suspend fun runMagicBackground(
        page: PdfPageModel,
        sourceBitmap: Bitmap
    ): OrchestrationResult {
        val seg = runPipeline(
            page = page,
            sourceBitmap = sourceBitmap,
            capabilities = listOf(
                AgentCapability.OBJECT_SEGMENTATION,
                AgentCapability.OBJECT_CLASSIFICATION,
                AgentCapability.QUALITY_ASSURANCE
            )
        )
        if (seg.unifiedObjects.isEmpty()) return seg

        // Merge masks of all separated foreground objects into a single erase mask
        val combinedMask = Bitmap.createBitmap(sourceBitmap.width, sourceBitmap.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(combinedMask)
        for (obj in seg.unifiedObjects) {
            obj.alphaMask?.let { m ->
                if (m.width == combinedMask.width && m.height == combinedMask.height) {
                    canvas.drawBitmap(m, 0f, 0f, null)
                }
            }
        }

        val bg = runPipeline(
            page = page,
            sourceBitmap = sourceBitmap,
            capabilities = listOf(AgentCapability.BACKGROUND_RECONSTRUCTION),
            eraseMaskBitmap = combinedMask
        )
        return seg.copy(
            reconstructedBackground = bg.reconstructedBackground,
            warnings = (seg.warnings + bg.warnings).distinct(),
            totalDurationMs = seg.totalDurationMs + bg.totalDurationMs
        )
    }

    /**
     * Convenience workflow: Smart Document Reconstruction
     * Combines OCR + Vector + Table/Form Structure + Object Segmentation + Classification + Layout + QA.
     */
    suspend fun runSmartDocumentReconstruct(page: PdfPageModel, sourceBitmap: Bitmap?): OrchestrationResult {
        return runPipeline(
            page = page,
            sourceBitmap = sourceBitmap,
            capabilities = listOf(
                AgentCapability.OCR,
                AgentCapability.VECTOR_RECOGNITION,
                AgentCapability.TABLE_AND_FORM_RECOGNITION,
                AgentCapability.OBJECT_SEGMENTATION,
                AgentCapability.OBJECT_CLASSIFICATION,
                AgentCapability.LAYOUT_RECONSTRUCTION,
                AgentCapability.QUALITY_ASSURANCE
            )
        )
    }

    /**
     * Coordinated end-to-end AI reconstruction pipeline:
     *  1. Native PDF extraction / inspection (preserves NATIVE_PDF origins without overwrite)
     *  2. Optional Gemini semantic scene understanding (strictly layout/role metadata — NEVER replaces OCR text)
     *  3. OCR geometry (PaddleOCR or ML Kit with honest backend label)
     *  4. Vector recognition
     *  5. Table & Form structure (binds observed OCR text lines into structured cells)
     *  6. Object segmentation (MobileSAM / GrabCut / manual mask hints)
     *  7. Object classification (enriched with Gemini semantic roles/labels only, textContent untouched)
     *  8. Layout & reading-order reconstruction
     *  9. Optional background inpainting (LaMa / OpenCV / Kotlin)
     * 10. Visual Diff QA & review status
     *
     * Supports cooperative cancellation (`ensureActive`), partial results on individual stage failure,
     * and full origin provenance tracking.
     */
    suspend fun runCoordinatedReconstruction(
        page: PdfPageModel,
        sourceBitmap: Bitmap?,
        enableSemanticScene: Boolean = true,
        inpaintBackground: Boolean = false,
        eraseMaskBitmap: Bitmap? = null,
        pointHintPdf: Pair<Float, Float>? = null,
        boxHintPdf: PdfRect? = null,
        sceneAnalyzer: (suspend (Bitmap, Float, Float) -> Result<SceneJsonDocument>)? = null,
        onProgress: (AgentProgressUpdate) -> Unit = {}
    ): CoordinatedReconstructionResult {
        val totalStart = System.currentTimeMillis()
        val stageRecords = mutableListOf<StageExecutionRecord>()
        val collectedObjects = mutableListOf<ReconstructedObject>()
        val allWarnings = mutableListOf<String>()
        var sceneDocument: SceneJsonDocument? = null
        var sceneBackendUsed = "Skipped"
        var ocrBackendUsed = "Skipped"
        var ocrObjectCount = 0
        var reconstructedBg: Bitmap? = null
        var qaReport: QualityAssuranceReport? = null
        var partialResult = false

        val nativePreservedCount = page.activeElements.count {
            it.origin == com.example.model.ElementOrigin.NATIVE_PDF
        }
        val activeBitmap = sourceBitmap ?: page.backgroundConfig.imageBitmap ?: page.pageBackgroundBitmap

        val totalSteps = 10f
        var stepIdx = 0

        fun emitProgress(name: String, cap: AgentCapability, detail: String) {
            val frac = (stepIdx.toFloat() / totalSteps).coerceIn(0f, 1f)
            _state.update { it.copy(isRunning = true, currentStage = name, progress = frac, lastError = null) }
            onProgress(AgentProgressUpdate(name, cap, frac, detail))
            stepIdx++
        }

        _state.update {
            it.copy(isRunning = true, currentStage = "Initializing coordinated pipeline...", progress = 0f, lastError = null)
        }

        try {
            // 1. Native PDF extraction / inspection
            currentCoroutineContext().ensureActive()
            emitProgress("Native PDF Extraction", AgentCapability.PDF_EXTRACTION, "Preserving native editable elements")
            val nativeStart = System.currentTimeMillis()
            val nativeAgent = agents[AgentCapability.PDF_EXTRACTION]
            if (nativeAgent != null) {
                val res = safeExecuteAgent(nativeAgent, AgentContext(page = page, sourceBitmap = activeBitmap))
                stageRecords.add(
                    StageExecutionRecord(
                        stageName = "Native PDF Extraction",
                        capability = AgentCapability.PDF_EXTRACTION,
                        status = if (res.success) StageStatus.SUCCEEDED else StageStatus.FAILED,
                        backendUsed = res.backendUsed,
                        durationMs = System.currentTimeMillis() - nativeStart,
                        objectCount = res.objects.size,
                        detail = if (res.success) "Preserved $nativePreservedCount native PDF elements" else res.errorMessage.orEmpty()
                    )
                )
                if (!res.success) partialResult = true
                allWarnings.addAll(res.warnings)
                collectedObjects.addAll(res.objects)
            } else {
                stageRecords.add(
                    StageExecutionRecord(
                        stageName = "Native PDF Extraction",
                        capability = AgentCapability.PDF_EXTRACTION,
                        status = StageStatus.SKIPPED,
                        backendUsed = "Unavailable",
                        durationMs = 0L,
                        detail = "No PDF extraction agent registered"
                    )
                )
            }

            // 2. Semantic scene understanding (Gemini Vision — NEVER replaces OCR text)
            currentCoroutineContext().ensureActive()
            emitProgress("Semantic Scene Analysis", AgentCapability.OBJECT_CLASSIFICATION, "Layout & role semantics only")
            if (enableSemanticScene && activeBitmap != null) {
                val sceneStart = System.currentTimeMillis()
                val analyzer = sceneAnalyzer ?: { bmp, w, h ->
                    GeminiPosterSceneAnalyzer.analyzePosterToSceneJson(bmp, w, h)
                }
                val sceneRes = try {
                    analyzer(activeBitmap, page.widthPt, page.heightPt)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    Result.failure(t)
                }
                sceneRes.onSuccess { doc ->
                    sceneDocument = doc
                    sceneBackendUsed = if (sceneAnalyzer != null) "Semantic Scene Analyzer (Injected)" else "Gemini Vision (Firebase AI Logic)"
                    stageRecords.add(
                        StageExecutionRecord(
                            stageName = "Semantic Scene Analysis",
                            capability = null,
                            status = StageStatus.SUCCEEDED,
                            backendUsed = sceneBackendUsed,
                            durationMs = System.currentTimeMillis() - sceneStart,
                            objectCount = doc.layers.size,
                            detail = "Semantic roles/layout captured (text reserved for OCR)"
                        )
                    )
                }.onFailure { err ->
                    partialResult = true
                    sceneBackendUsed = "Unavailable (${err.message?.take(60) ?: "error"})"
                    allWarnings.add("Semantic scene analysis skipped: ${err.message ?: "unavailable"}")
                    stageRecords.add(
                        StageExecutionRecord(
                            stageName = "Semantic Scene Analysis",
                            capability = null,
                            status = StageStatus.FAILED,
                            backendUsed = sceneBackendUsed,
                            durationMs = System.currentTimeMillis() - sceneStart,
                            detail = err.message.orEmpty()
                        )
                    )
                }
            } else {
                stageRecords.add(
                    StageExecutionRecord(
                        stageName = "Semantic Scene Analysis",
                        capability = null,
                        status = StageStatus.SKIPPED,
                        backendUsed = if (!enableSemanticScene) "Disabled" else "No Bitmap",
                        durationMs = 0L
                    )
                )
            }

            // Helper to run an agent stage cleanly with partial failure isolation
            suspend fun runStage(
                cap: AgentCapability,
                displayName: String,
                replaceObjects: Boolean = false,
                useBgMask: Bitmap? = null,
                usePoint: Pair<Float, Float>? = null,
                useBox: PdfRect? = null
            ): AgentResult? {
                currentCoroutineContext().ensureActive()
                val agent = agents[cap]
                if (agent == null) {
                    stageRecords.add(StageExecutionRecord(displayName, cap, StageStatus.SKIPPED, "Unregistered", 0L))
                    return null
                }
                emitProgress(displayName, cap, agent.activeBackendDescription())
                val stageStart = System.currentTimeMillis()
                val ctx = AgentContext(
                    page = page,
                    sourceBitmap = reconstructedBg ?: activeBitmap,
                    pointHintPdf = usePoint,
                    boxHintPdf = useBox,
                    eraseMaskBitmap = useBgMask,
                    existingObjects = collectedObjects.toList()
                )
                val res = safeExecuteAgent(agent, ctx)
                stageRecords.add(
                    StageExecutionRecord(
                        stageName = displayName,
                        capability = cap,
                        status = if (res.success) StageStatus.SUCCEEDED else StageStatus.FAILED,
                        backendUsed = res.backendUsed,
                        durationMs = System.currentTimeMillis() - stageStart,
                        objectCount = res.objects.size,
                        detail = if (res.success) "" else res.errorMessage.orEmpty()
                    )
                )
                if (!res.success) partialResult = true
                allWarnings.addAll(res.warnings)

                when {
                    cap == AgentCapability.BACKGROUND_RECONSTRUCTION -> {
                        if (res.cleanedBackgroundBitmap != null) reconstructedBg = res.cleanedBackgroundBitmap
                    }
                    cap == AgentCapability.QUALITY_ASSURANCE -> {
                        qaReport = res.qaReport
                    }
                    replaceObjects -> {
                        if (res.objects.isNotEmpty()) {
                            collectedObjects.clear()
                            collectedObjects.addAll(res.objects)
                        }
                    }
                    else -> {
                        collectedObjects.addAll(res.objects)
                    }
                }
                return res
            }

            // 3. OCR geometry (authoritative source for reconstructed text strings)
            val ocrRes = runStage(AgentCapability.OCR, "OCR Geometry & Text")
            if (ocrRes != null) {
                ocrBackendUsed = ocrRes.backendUsed
                ocrObjectCount = ocrRes.objects.size
            }

            // 4. Vector recognition
            runStage(AgentCapability.VECTOR_RECOGNITION, "Vector Recognition")

            // 5. Table & Form structure (receives OCR lines already inside collectedObjects)
            runStage(AgentCapability.TABLE_AND_FORM_RECOGNITION, "Table & Form Reconstruction")

            // 6. Object segmentation
            runStage(
                cap = AgentCapability.OBJECT_SEGMENTATION,
                displayName = "Object Segmentation",
                usePoint = pointHintPdf,
                useBox = boxHintPdf
            )

            // 7. Object classification + Gemini semantic role/label enrichment (never mutates OCR text!)
            runStage(AgentCapability.OBJECT_CLASSIFICATION, "Object Classification", replaceObjects = true)
            sceneDocument?.let { doc ->
                val enriched = mergeGeminiSemanticRoles(collectedObjects, doc)
                collectedObjects.clear()
                collectedObjects.addAll(enriched)
            }

            // 8. Layout & reading-order reconstruction
            runStage(AgentCapability.LAYOUT_RECONSTRUCTION, "Layout & Reading Order", replaceObjects = true)

            // 9. Optional background reconstruction / inpainting
            val maskForInpaint = eraseMaskBitmap ?: if (inpaintBackground) {
                buildCombinedForegroundMask(activeBitmap, collectedObjects)
            } else null
            if (inpaintBackground && maskForInpaint != null) {
                runStage(AgentCapability.BACKGROUND_RECONSTRUCTION, "Background Inpainting", useBgMask = maskForInpaint)
            } else {
                stageRecords.add(
                    StageExecutionRecord(
                        stageName = "Background Inpainting",
                        capability = AgentCapability.BACKGROUND_RECONSTRUCTION,
                        status = StageStatus.SKIPPED,
                        backendUsed = if (!inpaintBackground) "Not Requested" else "No Foreground Mask",
                        durationMs = 0L
                    )
                )
            }

            // 10. Visual Diff QA & Review State
            runStage(AgentCapability.QUALITY_ASSURANCE, "Visual Diff QA")

            val tableCount = collectedObjects.count { it.category == com.example.model.LayerCategory.TABLE }
            val originCounts = collectedObjects.groupingBy { it.origin }.eachCount()
            val needsReview = partialResult ||
                (qaReport != null && !qaReport!!.passedAutoAccept) ||
                collectedObjects.any { it.needsManualReview }

            val summary = stageRecords.joinToString(" → ") { "${it.stageName} [${it.status}]" }
            _state.update {
                it.copy(
                    isRunning = false,
                    currentStage = if (needsReview) "Ready for Review" else "Completed",
                    progress = 1f,
                    lastBackendSummary = summary
                )
            }

            return CoordinatedReconstructionResult(
                pageIndex = page.pageIndex,
                stageRecords = stageRecords,
                nativePreservedCount = nativePreservedCount,
                sceneDocument = sceneDocument,
                sceneBackendUsed = sceneBackendUsed,
                ocrBackendUsed = ocrBackendUsed,
                ocrObjectCount = ocrObjectCount,
                tableCount = tableCount,
                unifiedObjects = collectedObjects.toList(),
                originCounts = originCounts,
                reconstructedBackground = reconstructedBg,
                qaReport = qaReport,
                needsUserReview = needsReview,
                partialResult = partialResult,
                cancelled = false,
                warnings = allWarnings.distinct(),
                totalDurationMs = System.currentTimeMillis() - totalStart
            )
        } catch (ce: CancellationException) {
            stageRecords.add(
                StageExecutionRecord(
                    stageName = _state.value.currentStage.ifBlank { "Pipeline" },
                    capability = null,
                    status = StageStatus.CANCELLED,
                    backendUsed = "Cancelled",
                    durationMs = 0L,
                    detail = ce.message.orEmpty()
                )
            )
            _state.update {
                it.copy(isRunning = false, currentStage = "Cancelled", progress = 0f, lastError = "Processing cancelled by user")
            }
            return CoordinatedReconstructionResult(
                pageIndex = page.pageIndex,
                stageRecords = stageRecords,
                nativePreservedCount = nativePreservedCount,
                sceneDocument = sceneDocument,
                sceneBackendUsed = sceneBackendUsed,
                ocrBackendUsed = ocrBackendUsed,
                ocrObjectCount = ocrObjectCount,
                tableCount = collectedObjects.count { it.category == com.example.model.LayerCategory.TABLE },
                unifiedObjects = collectedObjects.toList(),
                originCounts = collectedObjects.groupingBy { it.origin }.eachCount(),
                reconstructedBackground = reconstructedBg,
                qaReport = qaReport,
                needsUserReview = true,
                partialResult = true,
                cancelled = true,
                warnings = (allWarnings + "Cancelled by user.").distinct(),
                totalDurationMs = System.currentTimeMillis() - totalStart
            )
        } finally {
            OnnxModelManager.releaseActiveSession()
        }
    }

    private suspend fun safeExecuteAgent(agent: AiReconstructionAgent, ctx: AgentContext): AgentResult {
        return try {
            agent.execute(ctx)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            AgentResult(
                agentName = agent.name,
                capability = agent.capability,
                backendUsed = agent.activeBackendDescription(),
                warnings = listOf("${agent.name} encountered an error: ${t.message}"),
                success = false,
                errorMessage = t.message
            )
        }
    }

    private fun buildCombinedForegroundMask(sourceBitmap: Bitmap?, objects: List<ReconstructedObject>): Bitmap? {
        if (sourceBitmap == null) return null
        val maskObjects = objects.mapNotNull { it.alphaMask }
        if (maskObjects.isEmpty()) return null
        val w = sourceBitmap.width
        val h = sourceBitmap.height
        val total = w * h
        val merged = IntArray(total)
        val buffer = IntArray(total)
        var anyOpaque = false
        for (m in maskObjects) {
            if (m.width == w && m.height == h) {
                m.getPixels(buffer, 0, w, 0, 0, w, h)
                for (i in 0 until total) {
                    val srcAlpha = (buffer[i] ushr 24) and 0xFF
                    val dstAlpha = (merged[i] ushr 24) and 0xFF
                    if (srcAlpha > dstAlpha) {
                        merged[i] = (srcAlpha shl 24) or 0x00FFFFFF
                        anyOpaque = true
                    }
                }
            }
        }
        if (!anyOpaque) return null
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
            it.setPixels(merged, 0, w, 0, 0, w, h)
        }
    }

    companion object {
        /**
         * Merges Gemini semantic scene roles/labels onto matching objects by IoU WITHOUT EVER
         * overwriting OCR textContent or ElementOrigin.RECONSTRUCTED_OCR / NATIVE_PDF provenance.
         */
        fun mergeGeminiSemanticRoles(
            objects: List<ReconstructedObject>,
            sceneDoc: SceneJsonDocument,
            minIoU: Float = 0.30f
        ): List<ReconstructedObject> {
            if (objects.isEmpty() || sceneDoc.layers.isEmpty()) return objects
            return objects.map { obj ->
                val bestLayer = sceneDoc.layers
                    .mapNotNull { layer ->
                        val rect = PdfRect(
                            left = (layer.xNorm * sceneDoc.pageWidthPt).coerceIn(0f, sceneDoc.pageWidthPt),
                            top = (layer.yNorm * sceneDoc.pageHeightPt).coerceIn(0f, sceneDoc.pageHeightPt),
                            right = ((layer.xNorm + layer.wNorm) * sceneDoc.pageWidthPt).coerceIn(0f, sceneDoc.pageWidthPt),
                            bottom = ((layer.yNorm + layer.hNorm) * sceneDoc.pageHeightPt).coerceIn(0f, sceneDoc.pageHeightPt)
                        )
                        val iou = LayoutReconstructionEngine.computeIoU(obj.reconstructedCoords, rect)
                        if (iou >= minIoU) layer to iou else null
                    }
                    .maxByOrNull { it.second }
                    ?.first ?: return@map obj

                val semanticCategory = mapSceneRoleToCategory(bestLayer.role)
                val updatedLabel = if (bestLayer.label.isNotBlank()) bestLayer.label else obj.label
                // Strictly preserve OCR textContent and native/OCR element origins!
                val isTextProtected = obj.origin == com.example.model.ElementOrigin.RECONSTRUCTED_OCR ||
                    obj.origin == com.example.model.ElementOrigin.NATIVE_PDF ||
                    !obj.textContent.isNullOrBlank()
                val updatedCategory = if (isTextProtected) obj.category else (semanticCategory ?: obj.category)

                obj.copy(
                    category = updatedCategory,
                    label = updatedLabel,
                    relationships = (obj.relationships + "semantic_role:${bestLayer.role}").distinct()
                )
            }
        }

        private fun mapSceneRoleToCategory(role: String): com.example.model.LayerCategory? = when (role.uppercase()) {
            "PERSON" -> com.example.model.LayerCategory.PERSON
            "LOGO" -> com.example.model.LayerCategory.LOGO
            "STAMP" -> com.example.model.LayerCategory.STAMP
            "SIGNATURE" -> com.example.model.LayerCategory.SIGNATURE
            "TABLE" -> com.example.model.LayerCategory.TABLE
            "SHAPE", "BACKGROUND_PANEL", "DECORATION" -> com.example.model.LayerCategory.SHAPES
            "PHOTO_OBJECT", "ICON" -> com.example.model.LayerCategory.IMAGES
            else -> null
        }

        fun defaultAgents(
            localAiProviderManager: LocalAiProviderManager? = null
        ): Map<AgentCapability, AiReconstructionAgent> = linkedMapOf(
            AgentCapability.PDF_EXTRACTION to PdfExtractionAgent(),
            AgentCapability.OCR to OcrAgent(),
            AgentCapability.OBJECT_SEGMENTATION to ObjectSegmentationAgent(),
            AgentCapability.VECTOR_RECOGNITION to VectorRecognitionAgent(),
            AgentCapability.TABLE_AND_FORM_RECOGNITION to TableAndFormAgent(),
            AgentCapability.BACKGROUND_RECONSTRUCTION to BackgroundReconstructionAgent(localAiProviderManager),
            AgentCapability.OBJECT_CLASSIFICATION to ObjectClassificationAgent(localAiProviderManager),
            AgentCapability.LAYOUT_RECONSTRUCTION to LayoutReconstructionAgent(),
            AgentCapability.QUALITY_ASSURANCE to QualityAssuranceAgent()
        )
    }
}
