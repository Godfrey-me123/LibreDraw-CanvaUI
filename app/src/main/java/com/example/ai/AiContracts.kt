package com.example.ai

import android.graphics.Bitmap
import com.example.model.EditingStatus
import com.example.model.ElementOrigin
import com.example.model.LayerCategory
import com.example.model.PdfElement
import com.example.model.PdfPageModel
import com.example.model.PdfRect
import com.example.model.PdfShapeElement
import java.util.UUID

enum class AgentCapability {
    PDF_EXTRACTION,
    OCR,
    OBJECT_SEGMENTATION,
    VECTOR_RECOGNITION,
    TABLE_AND_FORM_RECOGNITION,
    BACKGROUND_RECONSTRUCTION,
    OBJECT_CLASSIFICATION,
    LAYOUT_RECONSTRUCTION,
    QUALITY_ASSURANCE
}

data class RecoveryInfo(
    val sourcePageIndex: Int,
    val sourceBoundsPt: PdfRect,
    val recoverableOriginalElementId: String? = null,
    val originalBackgroundSaved: Boolean = false,
    val engineBackendUsed: String = "On-Device",
    val createdAtMs: Long = System.currentTimeMillis()
)

/**
 * Common unified contract returned by every specialized AI reconstruction agent.
 * Agents NEVER mutate PdfDocumentModel directly; results are applied through PdfEditorViewModel.
 */
data class ReconstructedObject(
    val id: String = UUID.randomUUID().toString(),
    val category: LayerCategory,
    val pageIndex: Int,
    val originalCoords: PdfRect,
    val reconstructedCoords: PdfRect = originalCoords,
    val zIndex: Int,
    val alphaMask: Bitmap? = null,
    val confidenceScore: Float,
    val originalSourceRef: String,
    val reconstructedAssetRef: String,
    val editingStatus: EditingStatus = EditingStatus.AI_RECONSTRUCTED,
    val recoveryInfo: RecoveryInfo,
    val origin: ElementOrigin = ElementOrigin.AI_SEGMENTED,
    val label: String = "",
    val textContent: String? = null,
    val textColorArgb: Long? = null,
    val estimatedFontFamily: String? = null,
    val estimatedFontSizePt: Float? = null,
    val isBold: Boolean? = null,
    val isItalic: Boolean? = null,
    val textAlignment: com.example.model.TextAlignment? = null,
    val extractedBitmap: Bitmap? = null,
    val shapeElement: PdfShapeElement? = null,
    val tableElement: com.example.model.PdfTableElement? = null,
    val suggestedGroupKey: String? = null,
    val overlappingObjectIds: List<String> = emptyList(),
    val relationships: List<String> = emptyList(),
    val needsManualReview: Boolean = confidenceScore < 0.72f
)

data class QualityIssue(
    val code: String,
    val message: String,
    val severity: Severity,
    val elementId: String? = null,
    val regionPdf: PdfRect? = null
) {
    enum class Severity { INFO, WARNING, CRITICAL }
}

data class VisualDiffReport(
    val pageIndex: Int,
    val visualSimilarityScore: Float,
    val meanColorDeltaPercent: Float,
    val missingObjectRegions: List<PdfRect>,
    val tableStructureIssues: List<String>,
    val missingSignatureOrStampCount: Int,
    val passedVisualThreshold: Boolean,
    val summary: String
)

data class QualityAssuranceReport(
    val pageIndex: Int,
    val overallConfidence: Float,
    val duplicateCount: Int,
    val lowConfidenceCount: Int,
    val missingMaskCount: Int,
    val overlapWarnings: Int,
    val colorDeltaPercent: Float,
    val issues: List<QualityIssue>,
    val passedAutoAccept: Boolean,
    val visualSimilarityScore: Float = 1.0f,
    val missingRegionCount: Int = 0,
    val visualDiffReport: VisualDiffReport? = null
)

data class AgentResult(
    val agentName: String,
    val capability: AgentCapability,
    val backendUsed: String,
    val objects: List<ReconstructedObject> = emptyList(),
    val cleanedBackgroundBitmap: Bitmap? = null,
    val qaReport: QualityAssuranceReport? = null,
    val warnings: List<String> = emptyList(),
    val durationMs: Long = 0L,
    val success: Boolean = true,
    val errorMessage: String? = null
)

data class AgentContext(
    val page: PdfPageModel,
    val sourceBitmap: Bitmap? = null,
    val pointHintPdf: Pair<Float, Float>? = null,
    val boxHintPdf: PdfRect? = null,
    val eraseMaskBitmap: Bitmap? = null,
    val existingObjects: List<ReconstructedObject> = emptyList(),
    val preferOnnxModels: Boolean = true
)

data class AgentProgressUpdate(
    val stageName: String,
    val capability: AgentCapability,
    val progressFraction: Float,
    val detail: String
)

interface AiReconstructionAgent {
    val name: String
    val capability: AgentCapability
    fun isAvailable(): Boolean
    fun activeBackendDescription(): String
    suspend fun execute(context: AgentContext): AgentResult
}

data class OrchestrationResult(
    val pageIndex: Int,
    val agentResults: List<AgentResult>,
    val unifiedObjects: List<ReconstructedObject>,
    val reconstructedBackground: Bitmap? = null,
    val qaReport: QualityAssuranceReport? = null,
    val warnings: List<String> = emptyList(),
    val totalDurationMs: Long = 0L,
    val cancelled: Boolean = false
)

data class OrchestratorState(
    val isRunning: Boolean = false,
    val currentStage: String = "",
    val progress: Float = 0f,
    val lastBackendSummary: String = "",
    val lastError: String? = null,
    val activeJobId: String? = null,
    val activePriority: JobPriority? = null
)

enum class JobPriority {
    IMMEDIATE_USER,
    INTERACTIVE,
    BACKGROUND
}

data class DocumentInspectionResult(
    val pageCount: Int,
    val hasUntouchedNativeContent: Boolean,
    val hasVectorClippingPaths: Boolean,
    val fontTypesDetected: Set<String>,
    val colorSpacesDetected: Set<String>,
    val hasOcrInvisibleLayers: Boolean
)

data class OcrResult(
    val pageIndex: Int,
    val detectedTexts: List<com.example.model.PdfTextElement>,
    val averageConfidence: Float,
    val backendUsed: String,
    val durationMs: Long
)

data class SceneUnderstandingResult(
    val style: String,
    val panels: List<PdfRect>,
    val headlineText: String?,
    val dominantColors: List<Long>,
    val summary: String,
    val backendUsed: String
)

data class SelectionResult(
    val targetBoundsPdf: PdfRect,
    val alphaMask: Bitmap,
    val transparentCutout: Bitmap,
    val confidence: Float,
    val backendUsed: String
)

data class InpaintingResult(
    val pageIndex: Int,
    val cleanedBackground: Bitmap,
    val complexity: com.example.model.BackgroundComplexity,
    val backendUsed: String,
    val durationMs: Long
)

data class LayerOperationResult(
    val liftedObjects: List<ReconstructedObject>,
    val backgroundResult: InpaintingResult?,
    val zIndexRange: IntRange,
    val success: Boolean,
    val warnings: List<String>
)

enum class StageStatus {
    SUCCEEDED,
    SKIPPED,
    FAILED,
    CANCELLED
}

data class StageExecutionRecord(
    val stageName: String,
    val capability: AgentCapability?,
    val status: StageStatus,
    val backendUsed: String,
    val durationMs: Long,
    val objectCount: Int = 0,
    val detail: String = ""
)

data class CoordinatedReconstructionResult(
    val pageIndex: Int,
    val stageRecords: List<StageExecutionRecord>,
    val nativePreservedCount: Int,
    val sceneDocument: SceneJsonDocument? = null,
    val sceneBackendUsed: String = "None",
    val ocrBackendUsed: String = "None",
    val ocrObjectCount: Int = 0,
    val tableCount: Int = 0,
    val unifiedObjects: List<ReconstructedObject>,
    val originCounts: Map<ElementOrigin, Int>,
    val reconstructedBackground: Bitmap? = null,
    val qaReport: QualityAssuranceReport? = null,
    val needsUserReview: Boolean,
    val partialResult: Boolean,
    val cancelled: Boolean,
    val warnings: List<String>,
    val totalDurationMs: Long
)

