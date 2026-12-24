package com.example.model

import android.graphics.Bitmap
import android.net.Uri
import java.io.File
import java.util.UUID

data class PageBackgroundConfig(
    val colorArgb: Long? = null,
    val imageBitmap: Bitmap? = null,
    val imageUri: Uri? = null,
    val opacity: Float = 1.0f,
    val cropRectNormalized: PdfRect = PdfRect(0f, 0f, 1f, 1f),
    val offsetXPt: Float = 0f,
    val offsetYPt: Float = 0f,
    val scale: Float = 1.0f,
    val isLocked: Boolean = true,
    val isRemoved: Boolean = false,
    val hasOriginalRasterBackground: Boolean = false,
    val isCustomBackground: Boolean = false,
    val label: String = "Default Paper",
    val backgroundBlurRadiusPx: Float = 0f,
    val isTransparent: Boolean = false
)

data class ObjectGroup(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val parentGroupId: String? = null,
    val isExpanded: Boolean = true,
    val isLocked: Boolean = false,
    val isVisible: Boolean = true
)

data class NativeOcgLayer(
    val name: String,
    val visible: Boolean = true,
    val intent: String = "View"
)

data class PdfMetadataSnapshot(
    val author: String = "",
    val subject: String = "",
    val keywords: String = "",
    val creator: String = "",
    val producer: String = "",
    val hasOutputIntent: Boolean = false,
    val outputIntentCondition: String = "",
    val hasEmbeddedIccProfile: Boolean = false,
    val colorSpacesDetected: Set<String> = emptySet(),
    val embeddedFontsDetected: Set<String> = emptySet(),
    val pdfVersion: String = "1.7"
)

data class PdfPageModel(
    val pageIndex: Int,
    val widthPt: Float,
    val heightPt: Float,
    val rotation: Int = 0,
    val elements: List<PdfElement> = emptyList(),
    val isScannedPage: Boolean = false,
    val pageBackgroundBitmap: Bitmap? = null,
    val contentClassification: PageContentClassification = PageContentClassification.NATIVE_EDITABLE,
    val backgroundConfig: PageBackgroundConfig = PageBackgroundConfig(),
    val originalBackgroundConfig: PageBackgroundConfig = backgroundConfig,
    val groups: List<ObjectGroup> = emptyList(),
    val nativeOcgLayers: List<NativeOcgLayer> = emptyList(),
    val backgroundComplexity: BackgroundComplexity = BackgroundComplexity.SOLID_UNIFORM,
    val cropBoxPt: PdfRect? = null,
    val originalColorSpaces: Set<String> = emptySet(),
    val annotationCount: Int = 0,
    val hasUntouchedNativeContent: Boolean = true,
    val sceneJson: String? = null,
    val diagnostics: PdfRenderDiagnostic? = null
) {
    val activeElements: List<PdfElement>
        get() = elements.filterNot { it.isDeleted }.sortedBy { it.zIndex }

    val deletedElements: List<PdfElement>
        get() = elements.filter { it.isDeleted }.sortedByDescending { it.zIndex }

    val visibleActiveElements: List<PdfElement>
        get() = activeElements.filter { elem ->
            elem.isVisible && isGroupChainVisible(elem.groupId) && isOcgVisible(elem.nativeOcgName)
        }

    fun isGroupChainVisible(groupId: String?): Boolean {
        var gid = groupId
        var guard = 0
        while (gid != null && guard++ < 16) {
            val g = groups.find { it.id == gid } ?: break
            if (!g.isVisible) return false
            gid = g.parentGroupId
        }
        return true
    }

    fun isGroupChainLocked(groupId: String?): Boolean {
        var gid = groupId
        var guard = 0
        while (gid != null && guard++ < 16) {
            val g = groups.find { it.id == gid } ?: break
            if (g.isLocked) return true
            gid = g.parentGroupId
        }
        return false
    }

    fun isEffectivelyLocked(element: PdfElement): Boolean {
        return element.isLocked || isGroupChainLocked(element.groupId)
    }

    fun isOcgVisible(ocgName: String?): Boolean {
        if (ocgName == null) return true
        return nativeOcgLayers.find { it.name == ocgName }?.visible ?: true
    }

    fun findElementById(id: String): PdfElement? = elements.find { it.id == id }

    fun withUpdatedElement(updated: PdfElement): PdfPageModel {
        val newElements = elements.map { if (it.id == updated.id) updated else it }
        return copy(elements = newElements, hasUntouchedNativeContent = false)
    }

    fun withAddedElement(newElement: PdfElement): PdfPageModel {
        return copy(elements = elements + newElement)
    }

    fun withDeletedElement(id: String): PdfPageModel {
        val newElements = elements.map {
            if (it.id == id) it.copyWith(isDeleted = true, isModified = true) else it
        }
        return copy(elements = newElements, hasUntouchedNativeContent = false)
    }

    fun withRestoredElement(id: String): PdfPageModel {
        val newElements = elements.map {
            if (it.id == id) it.copyWith(
                isDeleted = false,
                isVisible = true,
                editingStatus = EditingStatus.RESTORED
            ) else it
        }
        return copy(elements = newElements)
    }
}

data class PdfDocumentModel(
    val title: String,
    val sourceUri: Uri? = null,
    val sourceFile: File? = null,
    val pages: List<PdfPageModel> = emptyList(),
    val isModified: Boolean = false,
    val createdAtMs: Long = System.currentTimeMillis(),
    val fileSizeBytes: Long = sourceFile?.length() ?: 0L,
    val nativeOcgPresent: Boolean = false,
    val metadataSnapshot: PdfMetadataSnapshot = PdfMetadataSnapshot(),
    val originalBytesRefPath: String? = sourceFile?.absolutePath,
    val sourceType: DocumentSourceType = DocumentSourceType.PDF,
    val originalImageRefPath: String? = null,
    val originalImageWidthPx: Int = 0,
    val originalImageHeightPx: Int = 0,
    val exifOrientationDegrees: Int = 0,
    val hasAlphaChannel: Boolean = false,
    val sourceMimeType: String = "application/pdf"
) {
    val pageCount: Int get() = pages.size
    val isImageDocument: Boolean get() = sourceType == DocumentSourceType.IMAGE || sourceType == DocumentSourceType.IMAGE_COMPOSITION
    val supportsNativePdfStreamReuse: Boolean
        get() = sourceType == DocumentSourceType.PDF && sourceFile != null && sourceFile.exists()

    fun getPage(index: Int): PdfPageModel? = pages.getOrNull(index)

    fun withUpdatedPage(page: PdfPageModel): PdfDocumentModel {
        val newPages = pages.map { if (it.pageIndex == page.pageIndex) page else it }
        return copy(pages = newPages, isModified = true)
    }
}
