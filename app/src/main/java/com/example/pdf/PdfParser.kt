package com.example.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PointF
import android.net.Uri
import com.example.model.BackgroundComplexity
import com.example.model.ElementOrigin
import com.example.model.ImageFitMode
import com.example.model.NativeOcgLayer
import com.example.model.PageBackgroundConfig
import com.example.model.PageContentClassification
import com.example.model.PdfColorSpaceType
import com.example.model.PdfDocumentModel
import com.example.model.PdfElement
import com.example.model.PdfImageElement
import com.example.model.PdfMetadataSnapshot
import com.example.model.PdfPageModel
import com.example.model.PdfRect
import com.example.model.PdfRenderDiagnostic
import com.example.model.PdfShapeElement
import com.example.model.PdfTableCell
import com.example.model.PdfTableElement
import com.example.model.PdfTextElement
import com.example.model.PdfTextFragment
import com.example.model.ShapeType
import com.example.model.TextAlignment
import com.example.model.TextRenderCategory
import com.example.model.VectorAnchorPoint
import com.tom_roush.pdfbox.contentstream.PDFGraphicsStreamEngine
import com.tom_roush.pdfbox.contentstream.operator.color.SetNonStrokingColor
import com.tom_roush.pdfbox.contentstream.operator.color.SetNonStrokingColorN
import com.tom_roush.pdfbox.contentstream.operator.color.SetNonStrokingColorSpace
import com.tom_roush.pdfbox.contentstream.operator.color.SetNonStrokingDeviceCMYKColor
import com.tom_roush.pdfbox.contentstream.operator.color.SetNonStrokingDeviceGrayColor
import com.tom_roush.pdfbox.contentstream.operator.color.SetNonStrokingDeviceRGBColor
import com.tom_roush.pdfbox.contentstream.operator.color.SetStrokingColor
import com.tom_roush.pdfbox.contentstream.operator.color.SetStrokingColorN
import com.tom_roush.pdfbox.contentstream.operator.color.SetStrokingColorSpace
import com.tom_roush.pdfbox.contentstream.operator.color.SetStrokingDeviceCMYKColor
import com.tom_roush.pdfbox.contentstream.operator.color.SetStrokingDeviceGrayColor
import com.tom_roush.pdfbox.contentstream.operator.color.SetStrokingDeviceRGBColor
import com.tom_roush.pdfbox.contentstream.operator.state.SetGraphicsStateParameters
import com.tom_roush.pdfbox.contentstream.operator.state.SetLineWidth
import com.tom_roush.pdfbox.contentstream.operator.text.SetTextRenderingMode
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import java.io.File
import java.io.InputStream
import java.util.IdentityHashMap
import java.util.UUID

object PdfParser {

    private const val MAX_PDF_IMAGE_EDGE_PX = 2048

    internal fun downsampleBitmapIfNeeded(src: Bitmap?, maxEdgePx: Int = MAX_PDF_IMAGE_EDGE_PX): Bitmap? {
        if (src == null) return null
        val longest = maxOf(src.width, src.height)
        if (longest <= maxEdgePx) return src
        val scale = maxEdgePx.toFloat() / longest.toFloat()
        val dstW = (src.width * scale).toInt().coerceAtLeast(1)
        val dstH = (src.height * scale).toInt().coerceAtLeast(1)
        return try {
            val scaled = Bitmap.createScaledBitmap(src, dstW, dstH, true)
            if (scaled !== src) src.recycle()
            scaled
        } catch (oom: OutOfMemoryError) {
            System.gc()
            src
        }
    }

    fun parse(context: Context, inputStream: InputStream, title: String = "Document", sourceUri: Uri? = null, sourceFile: File? = null): PdfDocumentModel {
        val pdDoc = PDDocument.load(inputStream)
        return try {
            parseDocument(pdDoc, title, sourceUri, sourceFile)
        } finally {
            pdDoc.close()
        }
    }

    fun parse(context: Context, file: File): PdfDocumentModel {
        val pdDoc = PDDocument.load(file)
        return try {
            parseDocument(pdDoc, file.nameWithoutExtension, null, file)
        } finally {
            pdDoc.close()
        }
    }

    private fun parseDocument(pdDoc: PDDocument, title: String, sourceUri: Uri?, sourceFile: File?): PdfDocumentModel {
        val pageModels = mutableListOf<PdfPageModel>()
        val pageCount = pdDoc.numberOfPages

        // Extract document-level metadata, OutputIntents, ICC profiles, color spaces, and fonts
        val docColorSpaces = mutableSetOf<String>()
        val docFonts = mutableSetOf<String>()
        val info = pdDoc.documentInformation
        val outputIntents = try { pdDoc.documentCatalog?.outputIntents ?: emptyList() } catch (_: Exception) { emptyList() }
        val firstIntent = outputIntents.firstOrNull()
        val hasIccInIntent = try {
            outputIntents.any { it.destOutputIntent != null }
        } catch (_: Exception) { false }

        // Extract native PDF Optional Content Groups (OCGs) when present
        val ocgLayers = try {
            val ocProps = pdDoc.documentCatalog?.ocProperties
            ocProps?.groupNames?.mapNotNull { groupName ->
                if (groupName.isNullOrBlank()) return@mapNotNull null
                NativeOcgLayer(
                    name = groupName,
                    visible = try { ocProps.isGroupEnabled(groupName) } catch (_: Exception) { true }
                )
            } ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }

        var hasAnyIccProfile = hasIccInIntent

        for (pageIndex in 0 until pageCount) {
            val pdPage = pdDoc.getPage(pageIndex)
            val mediaBox = pdPage.mediaBox
            val cropBox = pdPage.cropBox
            val pageWidth = mediaBox.width
            val pageHeight = mediaBox.height
            val rotation = pdPage.rotation
            val pageColorSpaces = mutableSetOf<String>()

            // Inspect page resources for color spaces, ICC profiles, and fonts
            try {
                val res = pdPage.resources
                if (res != null) {
                    res.colorSpaceNames?.forEach { csName ->
                        try {
                            val cs = res.getColorSpace(csName)
                            if (cs != null) {
                                pageColorSpaces.add(cs.name)
                                docColorSpaces.add(cs.name)
                                if (cs.name.contains("ICC", ignoreCase = true)) hasAnyIccProfile = true
                            }
                        } catch (_: Exception) {}
                    }
                    res.fontNames?.forEach { fName ->
                        try {
                            val font = res.getFont(fName)
                            if (font?.name != null) docFonts.add(font.name)
                        } catch (_: Exception) {}
                    }
                }
            } catch (_: Exception) {}

            val elements = mutableListOf<PdfElement>()
            var zCounter = 0

            // Extract Images and Vector Paths using GraphicsStreamEngine
            var graphicsExtractedImagesCount = 0
            val graphicsEngine = PageGraphicsEngine(pdPage, pageIndex, pageHeight)
            try {
                graphicsEngine.processPage(pdPage)
                graphicsExtractedImagesCount = graphicsEngine.extractedImages.size
                for (img in graphicsEngine.extractedImages) {
                    elements.add(img.copy(zIndex = zCounter++))
                }
                for (shape in graphicsEngine.extractedShapes) {
                    elements.add(shape.copy(zIndex = zCounter++))
                }
            } catch (e: Exception) {
                graphicsEngine.warnings.add("GraphicsEngine error: ${e.message}")
            }

            // Fallback for images in resources only if stream engine extracted none
            if (graphicsExtractedImagesCount == 0) {
                try {
                    val resources = pdPage.resources
                    if (resources != null) {
                        for (name in resources.xObjectNames) {
                            if (resources.isImageXObject(name)) {
                                val imgXObj = resources.getXObject(name) as? PDImageXObject ?: continue
                                val alreadyHas = elements.any { it is PdfImageElement && it.originalResourceName == name.name }
                                if (!alreadyHas) {
                                    val bmp = try {
                                        downsampleBitmapIfNeeded(imgXObj.image)
                                    } catch (oom: OutOfMemoryError) {
                                        System.gc()
                                        graphicsEngine.warnings.add("Resource image skipped due to memory limit")
                                        null
                                    } catch (e: Exception) {
                                        null
                                    }
                                    elements.add(
                                        PdfImageElement(
                                            pageIndex = pageIndex,
                                            bounds = PdfRect.fromLtwh(36f, 36f, (bmp?.width?.toFloat() ?: 200f).coerceAtMost(pageWidth - 72f), (bmp?.height?.toFloat() ?: 150f).coerceAtMost(pageHeight - 72f)),
                                            originalResourceName = name.name,
                                            bitmap = bmp,
                                            zIndex = zCounter++
                                        )
                                    )
                                }
                            }
                        }
                    }
                } catch (e: Exception) {
                    graphicsEngine.warnings.add("Resource image fallback error: ${e.message}")
                }
            }

            // 2. Extract Text Objects using TextStripper
            val textExtractor = PageTextExtractor(pdDoc, pageIndex, pageHeight)
            try {
                val textElements = textExtractor.extractTextElements()
                for (te in textElements) {
                    elements.add(te.copy(zIndex = zCounter++))
                }
            } catch (e: Exception) {
                graphicsEngine.warnings.add("TextExtractor error: ${e.message}")
            }

            // 3. Extract PDF Annotations (text notes, highlights, links, stamps)
            val pageAnnotations = try { pdPage.annotations ?: emptyList() } catch (_: Exception) { emptyList() }
            var extractedAnnotCount = 0
            for (annot in pageAnnotations) {
                val rect = try { annot.rectangle } catch (_: Exception) { null } ?: continue
                val uiTop = pageHeight - rect.upperRightY
                val annotBounds = PdfRect(rect.lowerLeftX, uiTop, rect.upperRightX, pageHeight - rect.lowerLeftY)
                if (annotBounds.width <= 1f || annotBounds.height <= 1f) continue
                val subtype = annot.subtype ?: "Annotation"
                val content = annot.contents.orEmpty()
                if (content.isNotBlank()) {
                    elements.add(
                        PdfTextElement(
                            pageIndex = pageIndex,
                            bounds = annotBounds,
                            zIndex = zCounter++,
                            name = "Annotation ($subtype)",
                            isAnnotation = true,
                            text = content,
                            originalText = content,
                            fontSizePt = 10f,
                            colorArgb = 0xFF1E3A8AL
                        )
                    )
                    extractedAnnotCount++
                } else if (!subtype.equals("Link", ignoreCase = true)) {
                    elements.add(
                        PdfShapeElement(
                            pageIndex = pageIndex,
                            bounds = annotBounds,
                            zIndex = zCounter++,
                            name = "Annotation ($subtype)",
                            isAnnotation = true,
                            shapeType = ShapeType.RECTANGLE,
                            fillColorArgb = 0x33FACC15L,
                            strokeColorArgb = 0xFFEAB308L,
                            strokeWidthPt = 1f
                        )
                    )
                    extractedAnnotCount++
                }
            }

            // Collect color spaces from extracted elements too
            elements.forEach { elem ->
                pageColorSpaces.add(elem.colorSpaceType.name)
                docColorSpaces.add(elem.colorSpaceType.name)
            }

            // 3-way page classification (Native Editable vs Flattened Image vs Mixed)
            val totalTextCount = elements.count { it is PdfTextElement && !it.isAnnotation && !it.isInvisibleOcrLayer }
            val pageArea = (pageWidth * pageHeight).coerceAtLeast(1f)
            val largeImages = elements.filterIsInstance<PdfImageElement>().filter { img ->
                (img.bounds.width * img.bounds.height) >= pageArea * 0.55f
            }
            val fullPageBgImage = elements.filterIsInstance<PdfImageElement>().maxByOrNull {
                it.bounds.width * it.bounds.height
            }?.takeIf { (it.bounds.width * it.bounds.height) >= pageArea * 0.80f }

            val taggedElements = if (fullPageBgImage != null) {
                elements.map { elem ->
                    if (elem is PdfImageElement && elem.id == fullPageBgImage.id) {
                        elem.copy(isBackgroundImage = true, name = "Original Page Background")
                    } else elem
                }
            } else {
                elements
            }

            // Reconstruct native PDF tables from intersecting lines and cell text
            val (finalElements, reconstructedTablesCount) = reconstructNativeTables(
                pageIndex = pageIndex,
                pageWidth = pageWidth,
                pageHeight = pageHeight,
                elements = taggedElements
            )

            val classification = when {
                totalTextCount == 0 && (largeImages.isNotEmpty() || finalElements.isEmpty()) ->
                    PageContentClassification.FLATTENED_IMAGE
                totalTextCount > 0 && largeImages.isNotEmpty() ->
                    PageContentClassification.MIXED_NATIVE_AND_FLATTENED
                else ->
                    PageContentClassification.NATIVE_EDITABLE
            }
            val isScanned = classification == PageContentClassification.FLATTENED_IMAGE
            val initialBgConfig = PageBackgroundConfig(
                hasOriginalRasterBackground = fullPageBgImage != null,
                isLocked = true,
                label = if (fullPageBgImage != null) "Original Scanned Background" else "Default White Paper"
            )

            val cropBoxRect = if (cropBox != null && (cropBox.width != mediaBox.width || cropBox.height != mediaBox.height || cropBox.lowerLeftX != mediaBox.lowerLeftX)) {
                PdfRect(cropBox.lowerLeftX, pageHeight - cropBox.upperRightY, cropBox.upperRightX, pageHeight - cropBox.lowerLeftY)
            } else null

            val invisibleOcrCount = finalElements.count { it is PdfTextElement && it.isInvisibleOcrLayer }
            val diagnostic = PdfRenderDiagnostic(
                pageIndex = pageIndex,
                totalElementsParsed = finalElements.size,
                clipPathOperationsHandled = graphicsEngine.clipPathCount,
                colorSpacesDetected = pageColorSpaces.toList(),
                invisibleTextLayersPreserved = invisibleOcrCount,
                hairlineRulesPreserved = graphicsEngine.hairlineCount,
                tablesReconstructed = reconstructedTablesCount,
                imagesLazyDecoded = graphicsEngine.extractedImages.size,
                warnings = graphicsEngine.warnings + textExtractor.warnings
            )

            pageModels.add(
                PdfPageModel(
                    pageIndex = pageIndex,
                    widthPt = pageWidth,
                    heightPt = pageHeight,
                    rotation = rotation,
                    elements = finalElements,
                    isScannedPage = isScanned,
                    pageBackgroundBitmap = fullPageBgImage?.bitmap,
                    contentClassification = classification,
                    backgroundConfig = initialBgConfig,
                    originalBackgroundConfig = initialBgConfig,
                    nativeOcgLayers = ocgLayers,
                    cropBoxPt = cropBoxRect,
                    originalColorSpaces = pageColorSpaces.toSet(),
                    annotationCount = extractedAnnotCount,
                    hasUntouchedNativeContent = true,
                    diagnostics = diagnostic
                )
            )
        }

        val metadata = PdfMetadataSnapshot(
            author = info?.author.orEmpty(),
            subject = info?.subject.orEmpty(),
            keywords = info?.keywords.orEmpty(),
            creator = info?.creator.orEmpty(),
            producer = info?.producer.orEmpty(),
            hasOutputIntent = outputIntents.isNotEmpty(),
            outputIntentCondition = firstIntent?.outputConditionIdentifier.orEmpty()
                .ifBlank { firstIntent?.outputCondition.orEmpty() },
            hasEmbeddedIccProfile = hasAnyIccProfile,
            colorSpacesDetected = docColorSpaces.toSet(),
            embeddedFontsDetected = docFonts.toSet(),
            pdfVersion = try { pdDoc.version.toString() } catch (_: Exception) { "1.7" }
        )

        return PdfDocumentModel(
            title = title,
            sourceUri = sourceUri,
            sourceFile = sourceFile,
            pages = pageModels,
            isModified = false,
            fileSizeBytes = sourceFile?.length() ?: 0L,
            nativeOcgPresent = ocgLayers.isNotEmpty(),
            metadataSnapshot = metadata,
            originalBytesRefPath = sourceFile?.absolutePath
        )
    }

    private fun reconstructNativeTables(
        pageIndex: Int,
        pageWidth: Float,
        pageHeight: Float,
        elements: List<PdfElement>
    ): Pair<List<PdfElement>, Int> {
        val shapes = elements.filterIsInstance<PdfShapeElement>()
        val texts = elements.filterIsInstance<PdfTextElement>()
        val rules = shapes.filter { it.isHairline || it.strokeWidthPt <= 3f || it.bounds.width <= 3f || it.bounds.height <= 3f }
        if (rules.size < 4) return elements to 0

        val hRules = rules.filter { it.bounds.width >= 16f && it.bounds.height <= 4f }
        val vRules = rules.filter { it.bounds.height >= 16f && it.bounds.width <= 4f }
        if (hRules.size < 2 || vRules.size < 2) return elements to 0

        val yPositions = hRules.map { it.bounds.centerY }.distinct().sorted()
        val xPositions = vRules.map { it.bounds.centerX }.distinct().sorted()
        val clusteredY = clusterCoordinates(yPositions, 4f)
        val clusteredX = clusterCoordinates(xPositions, 4f)
        if (clusteredY.size < 2 || clusteredX.size < 2) return elements to 0

        val minX = clusteredX.first()
        val maxX = clusteredX.last()
        val minY = clusteredY.first()
        val maxY = clusteredY.last()
        val tableW = maxX - minX
        val tableH = maxY - minY
        if (tableW < 24f || tableH < 16f) return elements to 0

        val numRows = clusteredY.size - 1
        val numCols = clusteredX.size - 1
        if (numRows * numCols < 2) return elements to 0

        val tableBounds = PdfRect(minX, minY, maxX, maxY)
        val constituentShapeIds = mutableSetOf<String>()
        for (r in rules) {
            if (tableBounds.contains(r.bounds.centerX, r.bounds.centerY, 4f)) {
                constituentShapeIds.add(r.id)
            }
        }
        if (constituentShapeIds.size < 4) return elements to 0

        val colWidths = (0 until numCols).map { (clusteredX[it + 1] - clusteredX[it]) / tableW }
        val rowHeights = (0 until numRows).map { clusteredY[it + 1] - clusteredY[it] }

        val constituentTextIds = mutableSetOf<String>()
        val cells = mutableListOf<PdfTableCell>()

        for (r in 0 until numRows) {
            val rTop = clusteredY[r]
            val rBottom = clusteredY[r + 1]
            for (c in 0 until numCols) {
                val cLeft = clusteredX[c]
                val cRight = clusteredX[c + 1]
                val cellRect = PdfRect(cLeft, rTop, cRight, rBottom)

                val cellTexts = texts.filter {
                    cellRect.contains(it.bounds.centerX, it.bounds.centerY, 2f)
                }
                cellTexts.forEach { constituentTextIds.add(it.id) }
                val combinedText = cellTexts.sortedBy { it.bounds.top }.joinToString("\n") { it.text.trim() }.trim()
                val firstText = cellTexts.firstOrNull()

                val fillShape = shapes.find {
                    it.fillColorArgb != null &&
                        it.bounds.width >= (cellRect.width * 0.6f) &&
                        it.bounds.height >= (cellRect.height * 0.6f) &&
                        cellRect.contains(it.bounds.centerX, it.bounds.centerY)
                }
                if (fillShape != null) {
                    constituentShapeIds.add(fillShape.id)
                }

                cells.add(
                    PdfTableCell(
                        row = r,
                        col = c,
                        text = combinedText,
                        textColorArgb = firstText?.colorArgb ?: 0xFF0F172AL,
                        fillColorArgb = fillShape?.fillColorArgb,
                        fontFamily = firstText?.fontFamily ?: "Sans-Serif",
                        fontSizePt = firstText?.fontSizePt ?: 10f,
                        isBold = firstText?.isBold ?: (r == 0),
                        alignment = firstText?.alignment ?: TextAlignment.LEFT
                    )
                )
            }
        }

        val visibleRuleColor = rules.firstOrNull { ((it.strokeColorArgb ushr 24) and 0xFFL) > 0L }?.strokeColorArgb
        val tableElement = PdfTableElement(
            pageIndex = pageIndex,
            bounds = tableBounds,
            rows = numRows,
            cols = numCols,
            colWidthsRatio = colWidths,
            rowHeightsPt = rowHeights,
            cells = cells,
            name = "Table (${numRows}×${numCols})",
            borderColorArgb = visibleRuleColor ?: 0xFF334155L,
            borderWidthPt = rules.map { it.strokeWidthPt }.average().toFloat().coerceIn(0.5f, 2f),
            headerRowCount = 1,
            origin = ElementOrigin.NATIVE_PDF
        )

        val remainingElements: List<PdfElement> = elements.filterNot { it.id in constituentShapeIds || it.id in constituentTextIds }
        return (remainingElements + (tableElement as PdfElement)) to 1
    }

    private fun clusterCoordinates(coords: List<Float>, tolerance: Float): List<Float> {
        if (coords.isEmpty()) return emptyList()
        val result = mutableListOf<Float>()
        var currentCluster = mutableListOf(coords[0])
        for (i in 1 until coords.size) {
            val v = coords[i]
            if (v - currentCluster.last() <= tolerance) {
                currentCluster.add(v)
            } else {
                result.add(currentCluster.average().toFloat())
                currentCluster = mutableListOf(v)
            }
        }
        result.add(currentCluster.average().toFloat())
        return result
    }

    private class PageTextExtractor(
        val pdfDoc: PDDocument,
        val targetPageIndex: Int,
        val pageHeight: Float
    ) : PDFTextStripper() {

        private data class GlyphStyle(
            val parsedColor: ParsedColor,
            val opacity: Float,
            val isInvisibleOcr: Boolean,
            val isStrokeOnly: Boolean,
            val isStroke: Boolean,
            val strokeColorArgb: Long?,
            val strokeWidthPt: Float
        )

        val extractedTextList = mutableListOf<PdfTextElement>()
        val warnings = mutableListOf<String>()
        private val glyphStyles = IdentityHashMap<TextPosition, GlyphStyle>()

        init {
            startPage = targetPageIndex + 1
            endPage = targetPageIndex + 1
            sortByPosition = true
            // PDFTextStripper does not register color, ExtGState, or rendering-mode operators by default,
            // which previously caused all PDF text colors to fall back to black and alpha to stay 1.0.
            addOperator(SetStrokingColorSpace())
            addOperator(SetNonStrokingColorSpace())
            addOperator(SetStrokingColor())
            addOperator(SetNonStrokingColor())
            addOperator(SetStrokingColorN())
            addOperator(SetNonStrokingColorN())
            addOperator(SetStrokingDeviceGrayColor())
            addOperator(SetNonStrokingDeviceGrayColor())
            addOperator(SetStrokingDeviceRGBColor())
            addOperator(SetNonStrokingDeviceRGBColor())
            addOperator(SetStrokingDeviceCMYKColor())
            addOperator(SetNonStrokingDeviceCMYKColor())
            addOperator(SetGraphicsStateParameters())
            addOperator(SetTextRenderingMode())
            addOperator(SetLineWidth())
        }

        fun extractTextElements(): List<PdfTextElement> {
            extractedTextList.clear()
            glyphStyles.clear()
            getText(pdfDoc)
            return consolidateAdjacentRuns(extractedTextList)
        }

        override fun processTextPosition(text: TextPosition) {
            glyphStyles[text] = snapshotCurrentGlyphStyle()
            super.processTextPosition(text)
        }

        private fun snapshotCurrentGlyphStyle(): GlyphStyle {
            val state = graphicsState
            val textState = state?.textState
            val renderingMode = textState?.renderingMode
            val modeInt = try { renderingMode?.intValue() ?: 0 } catch (_: Exception) { 0 }
            val isFill = try { renderingMode?.isFill ?: true } catch (_: Exception) { true }
            val isStroke = try { renderingMode?.isStroke ?: false } catch (_: Exception) { false }
            val isInvisibleOcr = modeInt == 3 || (!isFill && !isStroke)
            val isStrokeOnly = isStroke && !isFill
            val parsedColor = readColorFromState(isStroking = isStrokeOnly, fallback = 0xFF000000L)
            val strokeColor = if (isStroke) readColorFromState(isStroking = true, fallback = parsedColor.argb).argb else null
            val effectiveOpacity = if (isInvisibleOcr) {
                0.0f
            } else {
                val ca = (if (isStrokeOnly) state?.alphaConstant else state?.nonStrokeAlphaConstant)?.toFloat() ?: 1f
                ca.coerceIn(0f, 1f)
            }
            return GlyphStyle(
                parsedColor = parsedColor,
                opacity = effectiveOpacity,
                isInvisibleOcr = isInvisibleOcr,
                isStrokeOnly = isStrokeOnly,
                isStroke = isStroke,
                strokeColorArgb = strokeColor,
                strokeWidthPt = if (isStroke) (state?.lineWidth ?: 1f) else 0f
            )
        }

        override fun writeString(text: String, textPositions: MutableList<TextPosition>?) {
            if (text.isBlank() || textPositions.isNullOrEmpty()) return

            // Partition consecutive glyphs that share the same snapshotted color/rendering style
            // so mixed-color lines (e.g., red label + dark value) retain their exact colors.
            var runStart = 0
            while (runStart < textPositions.size) {
                val firstTp = textPositions[runStart]
                val style = glyphStyles[firstTp] ?: snapshotCurrentGlyphStyle()
                var runEnd = runStart + 1
                while (runEnd < textPositions.size) {
                    val nextStyle = glyphStyles[textPositions[runEnd]] ?: style
                    val sameStyle = nextStyle.parsedColor.argb == style.parsedColor.argb &&
                        nextStyle.isInvisibleOcr == style.isInvisibleOcr &&
                        nextStyle.isStrokeOnly == style.isStrokeOnly &&
                        kotlin.math.abs(nextStyle.opacity - style.opacity) < 0.02f
                    if (!sameStyle) break
                    runEnd++
                }
                val slice = textPositions.subList(runStart, runEnd)
                emitTextRun(slice, style)
                runStart = runEnd
            }
        }

        private fun emitTextRun(textPositions: List<TextPosition>, style: GlyphStyle) {
            if (textPositions.isEmpty()) return
            val runText = buildString {
                for (i in textPositions.indices) {
                    val tp = textPositions[i]
                    if (i > 0) {
                        val prev = textPositions[i - 1]
                        val gap = tp.xDirAdj - (prev.xDirAdj + prev.widthDirAdj)
                        if (gap > prev.widthOfSpace * 0.35f && !endsWith(' ') && !tp.unicode.startsWith(' ')) {
                            append(' ')
                        }
                    }
                    append(tp.unicode)
                }
            }
            if (runText.isBlank()) return

            val first = textPositions.first()
            val last = textPositions.last()

            val left = first.xDirAdj
            val right = last.xDirAdj + last.widthDirAdj
            val width = (right - left).coerceAtLeast(4f)
            val top = textPositions.minOfOrNull { it.yDirAdj - it.heightDir } ?: (first.yDirAdj - first.heightDir)
            val bottom = textPositions.maxOfOrNull { it.yDirAdj } ?: first.yDirAdj
            val height = (bottom - top).coerceAtLeast(textPositions.maxOfOrNull { it.heightDir } ?: first.fontSizeInPt)
            val bounds = PdfRect(left, top, left + width, top + height)

            val fontName = first.font?.name ?: "Helvetica"
            val fontSize = first.fontSizeInPt.coerceAtLeast(5f)
            val isBold = fontName.contains("Bold", ignoreCase = true) || fontName.contains("Black", ignoreCase = true)
            val isItalic = fontName.contains("Italic", ignoreCase = true) || fontName.contains("Oblique", ignoreCase = true)

            val fontLower = fontName.lowercase()
            val isDecorativeFont = fontLower.contains("display") || fontLower.contains("script") ||
                fontLower.contains("brush") || fontLower.contains("poster") ||
                fontLower.contains("gothic") || fontLower.contains("calligraph") ||
                fontLower.contains("impact") || fontLower.contains("stencil")
            val renderCategory = when {
                isDecorativeFont -> TextRenderCategory.DECORATIVE_TYPOGRAPHY
                runText.length <= 4 && fontSize >= 36f -> TextRenderCategory.LOGO_LIKE_TEXT
                style.isStrokeOnly -> TextRenderCategory.OUTLINED_VECTOR
                else -> TextRenderCategory.NATIVE_EDITABLE
            }

            val parsedColor = style.parsedColor
            val fragment = PdfTextFragment(
                text = runText,
                bounds = bounds,
                fontFamily = fontName,
                fontSizePt = fontSize,
                isBold = isBold,
                isItalic = isItalic,
                colorArgb = parsedColor.argb
            )

            extractedTextList.add(
                PdfTextElement(
                    pageIndex = targetPageIndex,
                    bounds = bounds,
                    text = runText,
                    originalText = runText,
                    fontFamily = fontName,
                    fontSizePt = fontSize,
                    isBold = isBold,
                    isItalic = isItalic,
                    colorArgb = parsedColor.argb,
                    opacity = style.opacity,
                    fragments = listOf(fragment),
                    colorSpaceType = parsedColor.csType,
                    cmykComponents = parsedColor.cmyk,
                    renderCategory = renderCategory,
                    isInvisibleOcrLayer = style.isInvisibleOcr,
                    isStrokeOnly = style.isStrokeOnly,
                    strokeColorArgb = style.strokeColorArgb,
                    strokeWidthPt = style.strokeWidthPt
                )
            )
        }

        private data class ParsedColor(val argb: Long, val csType: PdfColorSpaceType, val cmyk: FloatArray?)

        private fun readColorFromState(isStroking: Boolean, fallback: Long): ParsedColor {
            return try {
                val state = graphicsState
                val c = if (isStroking) state?.strokingColor else state?.nonStrokingColor
                if (c == null) return ParsedColor(fallback, PdfColorSpaceType.DEVICE_RGB, null)
                val alphaVal = (if (isStroking) state.alphaConstant else state.nonStrokeAlphaConstant).toFloat().coerceIn(0f, 1f)
                val alpha = (alphaVal * 255).toInt()
                val csName = try { c.colorSpace?.name.orEmpty() } catch (_: Exception) { "" }
                val csType = when {
                    csName.contains("CMYK", ignoreCase = true) -> PdfColorSpaceType.DEVICE_CMYK
                    csName.contains("Indexed", ignoreCase = true) -> PdfColorSpaceType.INDEXED
                    csName.contains("ICC", ignoreCase = true) -> PdfColorSpaceType.ICC_BASED
                    csName.contains("Separation", ignoreCase = true) -> PdfColorSpaceType.SEPARATION
                    csName.contains("CalRGB", ignoreCase = true) -> PdfColorSpaceType.CAL_RGB
                    csName.contains("CalGray", ignoreCase = true) -> PdfColorSpaceType.CAL_GRAY
                    csName.contains("Gray", ignoreCase = true) -> PdfColorSpaceType.DEVICE_GRAY
                    csName.contains("Pattern", ignoreCase = true) -> PdfColorSpaceType.PATTERN
                    else -> when (c.components.size) {
                        4 -> PdfColorSpaceType.DEVICE_CMYK
                        1 -> PdfColorSpaceType.DEVICE_GRAY
                        else -> PdfColorSpaceType.DEVICE_RGB
                    }
                }

                val rgbInt = try {
                    c.toRGB()
                } catch (_: Exception) {
                    try {
                        val rgbFloats = c.colorSpace?.toRGB(c.components)
                        if (rgbFloats != null && rgbFloats.size >= 3) {
                            val r = (rgbFloats[0] * 255).toInt().coerceIn(0, 255)
                            val g = (rgbFloats[1] * 255).toInt().coerceIn(0, 255)
                            val b = (rgbFloats[2] * 255).toInt().coerceIn(0, 255)
                            (r shl 16) or (g shl 8) or b
                        } else fallback.toInt()
                    } catch (_: Exception) { fallback.toInt() }
                }
                val argb = (alpha.toLong() shl 24) or (rgbInt.toLong() and 0xFFFFFFL)
                val cmyk = if (csType == PdfColorSpaceType.DEVICE_CMYK && c.components.size == 4) c.components else null
                ParsedColor(argb, csType, cmyk)
            } catch (_: Exception) {
                ParsedColor(fallback, PdfColorSpaceType.DEVICE_RGB, null)
            }
        }

        private fun consolidateAdjacentRuns(raw: List<PdfTextElement>): List<PdfTextElement> {
            if (raw.isEmpty()) return raw
            val result = mutableListOf<PdfTextElement>()
            var current = raw[0]

            for (i in 1 until raw.size) {
                val next = raw[i]
                val sameMode = current.isInvisibleOcrLayer == next.isInvisibleOcrLayer &&
                    current.isStrokeOnly == next.isStrokeOnly
                val sameLine = kotlin.math.abs(current.bounds.top - next.bounds.top) < 4f &&
                    kotlin.math.abs(current.bounds.height - next.bounds.height) < 4f
                val closeX = next.bounds.left >= current.bounds.right - 2f &&
                    next.bounds.left <= current.bounds.right + (current.fontSizePt * 1.5f)
                val sameFont = current.fontFamily == next.fontFamily &&
                    kotlin.math.abs(current.fontSizePt - next.fontSizePt) < 1f &&
                    current.colorArgb == next.colorArgb

                if (sameMode && sameLine && closeX && sameFont) {
                    val combinedText = current.text + (if (next.bounds.left > current.bounds.right + 2f) " " else "") + next.text
                    val combinedBounds = PdfRect(
                        left = minOf(current.bounds.left, next.bounds.left),
                        top = minOf(current.bounds.top, next.bounds.top),
                        right = maxOf(current.bounds.right, next.bounds.right),
                        bottom = maxOf(current.bounds.bottom, next.bounds.bottom)
                    )
                    current = current.copy(
                        text = combinedText,
                        originalText = combinedText,
                        bounds = combinedBounds,
                        fragments = current.fragments + next.fragments
                    )
                } else {
                    result.add(current)
                    current = next
                }
            }
            result.add(current)
            return result
        }
    }

    private class PageGraphicsEngine(
        pdPage: PDPage,
        val pageIndex: Int,
        val pageHeight: Float
    ) : PDFGraphicsStreamEngine(pdPage) {

        val extractedImages = mutableListOf<PdfImageElement>()
        val extractedShapes = mutableListOf<PdfShapeElement>()
        var clipPathCount = 0
        var hairlineCount = 0
        val warnings = mutableListOf<String>()

        private var currentPoint = PointF(0f, 0f)
        private val pathPoints = mutableListOf<PointF>()
        private var isPathClosed = false
        private var isClipping = false

        override fun drawImage(image: com.tom_roush.pdfbox.pdmodel.graphics.image.PDImage) {
            val ctm = graphicsState.currentTransformationMatrix
            // Project unit square (0,0)-(1,1) through CTM so rotated/skewed/flipped images get accurate bounds
            val cornersX = floatArrayOf(
                ctm.translateX,
                ctm.scaleX + ctm.translateX,
                ctm.shearX + ctm.translateX,
                ctm.scaleX + ctm.shearX + ctm.translateX
            )
            val cornersY = floatArrayOf(
                ctm.translateY,
                ctm.shearY + ctm.translateY,
                ctm.scaleY + ctm.translateY,
                ctm.shearY + ctm.scaleY + ctm.translateY
            )
            val minX = cornersX.minOrNull() ?: 0f
            val maxX = cornersX.maxOrNull() ?: 1f
            val minY = cornersY.minOrNull() ?: 0f
            val maxY = cornersY.maxOrNull() ?: 1f
            val w = (maxX - minX).coerceAtLeast(1f)
            val h = (maxY - minY).coerceAtLeast(1f)
            val sx = ctm.scaleX
            val sy = ctm.scaleY
            val rotationDeg = if (kotlin.math.abs(ctm.shearY) > 0.001f || kotlin.math.abs(ctm.shearX) > 0.001f) {
                Math.toDegrees(kotlin.math.atan2(ctm.shearY.toDouble(), ctm.scaleX.toDouble())).toFloat()
            } else 0f

            val uiTop = pageHeight - maxY
            val bounds = PdfRect(minX, uiTop, minX + w, uiTop + h)

            val bmp = try {
                downsampleBitmapIfNeeded(image.image)
            } catch (oom: OutOfMemoryError) {
                System.gc()
                warnings.add("Large image skipped/downsampled due to memory bounds")
                null
            } catch (e: Exception) {
                warnings.add("Image decode failed: ${e.message}")
                null
            }

            val imgCsType = try {
                val csName = image.colorSpace?.name.orEmpty()
                when {
                    csName.contains("CMYK", ignoreCase = true) -> PdfColorSpaceType.DEVICE_CMYK
                    csName.contains("Indexed", ignoreCase = true) -> PdfColorSpaceType.INDEXED
                    csName.contains("ICC", ignoreCase = true) -> PdfColorSpaceType.ICC_BASED
                    csName.contains("Separation", ignoreCase = true) -> PdfColorSpaceType.SEPARATION
                    csName.contains("Gray", ignoreCase = true) -> PdfColorSpaceType.DEVICE_GRAY
                    csName.contains("RGB", ignoreCase = true) -> PdfColorSpaceType.DEVICE_RGB
                    else -> PdfColorSpaceType.UNKNOWN
                }
            } catch (_: Exception) {
                PdfColorSpaceType.DEVICE_RGB
            }

            val dpi = if (bmp != null && w > 1f) {
                ((bmp.width / (w / 72f)).toInt()).coerceIn(1, 2400)
            } else null

            val resName = "Image_${UUID.randomUUID().toString().take(6)}"
            extractedImages.add(
                PdfImageElement(
                    pageIndex = pageIndex,
                    bounds = bounds,
                    originalResourceName = resName,
                    bitmap = bmp,
                    fitMode = ImageFitMode.FIT_CENTER,
                    colorSpaceType = imgCsType,
                    originalDpi = dpi,
                    originalXObjectName = resName,
                    rotation = rotationDeg,
                    isFlippedH = sx < 0f && rotationDeg == 0f,
                    isFlippedV = sy < 0f && rotationDeg == 0f,
                    compressionType = if (image.suffix.equals("jpg", ignoreCase = true)) "JPEG" else "Lossless"
                )
            )
        }

        override fun appendRectangle(p0: android.graphics.PointF, p1: android.graphics.PointF, p2: android.graphics.PointF, p3: android.graphics.PointF) {
            // Append 4 vertices to the current graphics path; DO NOT emit shape until stroke/fill operator is processed
            pathPoints.add(PointF(p0.x, p0.y))
            pathPoints.add(PointF(p1.x, p1.y))
            pathPoints.add(PointF(p2.x, p2.y))
            pathPoints.add(PointF(p3.x, p3.y))
            currentPoint = PointF(p0.x, p0.y)
            isPathClosed = true
        }

        private data class ParsedColor(val argb: Long, val csType: PdfColorSpaceType, val cmyk: FloatArray?)

        private fun readColor(isStroking: Boolean, fallback: Long): ParsedColor {
            return try {
                val c = if (isStroking) graphicsState.strokingColor else graphicsState.nonStrokingColor
                if (c == null) return ParsedColor(fallback, PdfColorSpaceType.DEVICE_RGB, null)
                val alphaVal = (if (isStroking) graphicsState.alphaConstant else graphicsState.nonStrokeAlphaConstant).toFloat().coerceIn(0f, 1f)
                val alpha = (alphaVal * 255).toInt()
                val csName = try { c.colorSpace?.name.orEmpty() } catch (_: Exception) { "" }
                val csType = when {
                    csName.contains("CMYK", ignoreCase = true) -> PdfColorSpaceType.DEVICE_CMYK
                    csName.contains("Indexed", ignoreCase = true) -> PdfColorSpaceType.INDEXED
                    csName.contains("ICC", ignoreCase = true) -> PdfColorSpaceType.ICC_BASED
                    csName.contains("Separation", ignoreCase = true) -> PdfColorSpaceType.SEPARATION
                    csName.contains("CalRGB", ignoreCase = true) -> PdfColorSpaceType.CAL_RGB
                    csName.contains("CalGray", ignoreCase = true) -> PdfColorSpaceType.CAL_GRAY
                    csName.contains("Gray", ignoreCase = true) -> PdfColorSpaceType.DEVICE_GRAY
                    csName.contains("Pattern", ignoreCase = true) -> PdfColorSpaceType.PATTERN
                    else -> when (c.components.size) {
                        4 -> PdfColorSpaceType.DEVICE_CMYK
                        1 -> PdfColorSpaceType.DEVICE_GRAY
                        else -> PdfColorSpaceType.DEVICE_RGB
                    }
                }

                val rgbInt = try {
                    c.toRGB()
                } catch (_: Exception) {
                    try {
                        val rgbFloats = c.colorSpace?.toRGB(c.components)
                        if (rgbFloats != null && rgbFloats.size >= 3) {
                            val r = (rgbFloats[0] * 255).toInt().coerceIn(0, 255)
                            val g = (rgbFloats[1] * 255).toInt().coerceIn(0, 255)
                            val b = (rgbFloats[2] * 255).toInt().coerceIn(0, 255)
                            (r shl 16) or (g shl 8) or b
                        } else fallback.toInt()
                    } catch (_: Exception) { fallback.toInt() }
                }
                val argb = (alpha.toLong() shl 24) or (rgbInt.toLong() and 0xFFFFFFL)
                val cmyk = if (csType == PdfColorSpaceType.DEVICE_CMYK && c.components.size == 4) c.components else null
                ParsedColor(argb, csType, cmyk)
            } catch (_: Exception) {
                ParsedColor(fallback, PdfColorSpaceType.DEVICE_RGB, null)
            }
        }

        override fun clip(windingRule: android.graphics.Path.FillType) {
            isClipping = true
            clipPathCount++
        }

        override fun moveTo(x: Float, y: Float) {
            currentPoint = PointF(x, y)
            pathPoints.add(currentPoint)
        }

        override fun lineTo(x: Float, y: Float) {
            currentPoint = PointF(x, y)
            pathPoints.add(currentPoint)
        }

        override fun curveTo(x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float) {
            currentPoint = PointF(x3, y3)
            pathPoints.add(PointF(x1, y1))
            pathPoints.add(PointF(x2, y2))
            pathPoints.add(currentPoint)
        }

        override fun getCurrentPoint(): android.graphics.PointF = currentPoint

        override fun closePath() {
            isPathClosed = true
        }

        override fun endPath() {
            // Discard path points without stroking or filling (e.g. W n clipping or standalone n)
            pathPoints.clear()
            isPathClosed = false
            isClipping = false
        }

        override fun strokePath() {
            createShapeFromPath(isFilled = false, isStroked = true)
        }

        override fun fillPath(windingRule: android.graphics.Path.FillType) {
            createShapeFromPath(isFilled = true, isStroked = false)
        }

        override fun fillAndStrokePath(windingRule: android.graphics.Path.FillType) {
            createShapeFromPath(isFilled = true, isStroked = true)
        }

        override fun shadingFill(shadingName: COSName?) {}

        private fun createShapeFromPath(isFilled: Boolean, isStroked: Boolean) {
            if (isClipping) {
                // Clipping path only; never render as an opaque visible shape
                pathPoints.clear()
                isPathClosed = false
                isClipping = false
                return
            }

            if (pathPoints.size >= 2) {
                val minX = pathPoints.minOf { it.x }
                val maxX = pathPoints.maxOf { it.x }
                val minY = pathPoints.minOf { it.y }
                val maxY = pathPoints.maxOf { it.y }

                val uiTop = pageHeight - maxY
                val bounds = PdfRect(minX, uiTop, maxX, pageHeight - minY)

                // Preserve fine table divider lines and hairline strokes down to 0.1pt!
                // Preserve fine table divider lines and hairline strokes down to 0.1pt!
                if (bounds.width >= 0.1f || bounds.height >= 0.1f) {
                    val effectiveLineWidth = when {
                        graphicsState.lineWidth <= 0.001f -> 0.5f
                        else -> graphicsState.lineWidth.coerceIn(0.25f, 72f)
                    }
                    val halfLw = (effectiveLineWidth / 2f).coerceAtLeast(0.5f)
                    val safeLeft = if (bounds.width < 0.1f) minX - halfLw else minX
                    val safeRight = if (bounds.width < 0.1f) maxX + halfLw else maxX
                    val safeTop = if (bounds.height < 0.1f) uiTop - halfLw else uiTop
                    val safeBottom = if (bounds.height < 0.1f) (pageHeight - minY) + halfLw else (pageHeight - minY)
                    val safeBounds = PdfRect(safeLeft, safeTop, safeRight, safeBottom)

                    val isHairline = safeBounds.width < 2f || safeBounds.height < 2f || graphicsState.lineWidth <= 0.5f
                    if (isHairline) hairlineCount++

                    val shapeType = when {
                        safeBounds.width < 2.5f || safeBounds.height < 2.5f -> ShapeType.LINE
                        else -> ShapeType.RECTANGLE
                    }
                    val (strokeArgb, strokeCs, strokeCmyk) = readColor(isStroking = true, fallback = 0xFF000000L)
                    val (fillArgb, fillCs, fillCmyk) = readColor(isStroking = false, fallback = 0x00000000L)

                    val anchors = if (pathPoints.size > 2) {
                        pathPoints.take(64).map { pt ->
                            VectorAnchorPoint(pt.x, pageHeight - pt.y)
                        }
                    } else emptyList()

                    extractedShapes.add(
                        PdfShapeElement(
                            pageIndex = pageIndex,
                            bounds = safeBounds,
                            shapeType = shapeType,
                            fillColorArgb = if (isFilled) fillArgb else null,
                            strokeColorArgb = if (isStroked) strokeArgb else 0x00000000L,
                            strokeWidthPt = effectiveLineWidth,
                            isVectorPath = anchors.isNotEmpty() || isPathClosed,
                            anchorPoints = anchors,
                            isClosedPath = isPathClosed,
                            isHairline = isHairline,
                            colorSpaceType = if (isStroked) strokeCs else fillCs,
                            cmykComponents = if (isStroked) strokeCmyk else fillCmyk
                        )
                    )
                }
            }
            pathPoints.clear()
            isPathClosed = false
            isClipping = false
        }
    }
}
