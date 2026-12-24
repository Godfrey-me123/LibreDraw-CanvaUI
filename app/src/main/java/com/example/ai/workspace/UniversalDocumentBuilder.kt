package com.example.ai.workspace

import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import java.io.File
import java.util.Locale

enum class DocumentOutputFormat(val ext: String, val mimeType: String, val label: String) {
    PDF("pdf", "application/pdf", "PDF Document"),
    DOCX("docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "Word (DOCX)"),
    XLSX("xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "Excel (XLSX)"),
    PPTX("pptx", "application/vnd.openxmlformats-officedocument.presentationml.presentation", "PowerPoint (PPTX)"),
    CSV("csv", "text/csv", "CSV Spreadsheet"),
    TXT("txt", "text/plain", "Plain Text"),
    MD("md", "text/markdown", "Markdown"),
    HTML("html", "text/html", "HTML Document"),
    XML("xml", "application/xml", "XML Document"),
    JSON("json", "application/json", "JSON Data"),
    SVG("svg", "image/svg+xml", "SVG Vector")
}

data class DocumentTableData(
    val headers: List<String>,
    val rows: List<List<String>>,
    val includeNumericTotalRow: Boolean = false
)

data class StructuredDocumentSpec(
    val title: String,
    val subtitle: String = "",
    val sections: List<Pair<String, String>> = emptyList(), // heading to body text
    val table: DocumentTableData? = null,
    val format: DocumentOutputFormat = DocumentOutputFormat.DOCX
)

data class GeneratedDocumentResult(
    val file: File,
    val format: DocumentOutputFormat,
    val summary: String,
    val isEditableStructured: Boolean = true
)

/**
 * Real document generator producing genuine, editable output files (never flattened images!):
 * - PDF via PDFBox-Android (already bundled in LibreDraw).
 * - DOCX, XLSX (with real typed numeric cells & SUM formulas), and PPTX (editable slide shapes)
 *   via standards-compliant OpenXML archives using built-in `java.util.zip` (0 MB APK bloat;
 *   avoids Android-incompatible Apache POI / XMLBeans runtime failures).
 * - CSV, TXT, MD, HTML, XML, JSON, SVG as clean structured text files.
 */
object UniversalDocumentBuilder {

    fun generate(outputDir: File, spec: StructuredDocumentSpec): Result<GeneratedDocumentResult> = runCatching {
        if (!outputDir.exists()) outputDir.mkdirs()
        val safeBase = spec.title
            .replace(Regex("[^A-Za-z0-9_\\- ]"), "")
            .trim()
            .replace(Regex("\\s+"), "_")
            .ifBlank { "LibreDraw_Document" }
            .take(48)
        val outFile = File(outputDir, "$safeBase.${spec.format.ext}")

        when (spec.format) {
            DocumentOutputFormat.PDF -> writePdf(outFile, spec)
            DocumentOutputFormat.DOCX -> writeDocx(outFile, spec)
            DocumentOutputFormat.XLSX -> writeXlsx(outFile, spec)
            DocumentOutputFormat.PPTX -> writePptx(outFile, spec)
            DocumentOutputFormat.CSV -> writeCsv(outFile, spec)
            DocumentOutputFormat.TXT -> outFile.writeText(renderPlainText(spec), Charsets.UTF_8)
            DocumentOutputFormat.MD -> outFile.writeText(renderMarkdown(spec), Charsets.UTF_8)
            DocumentOutputFormat.HTML -> outFile.writeText(renderHtml(spec), Charsets.UTF_8)
            DocumentOutputFormat.XML -> outFile.writeText(renderXml(spec), Charsets.UTF_8)
            DocumentOutputFormat.JSON -> outFile.writeText(renderJson(spec), Charsets.UTF_8)
            DocumentOutputFormat.SVG -> outFile.writeText(renderSvg(spec), Charsets.UTF_8)
        }

        val summary = "Generated editable ${spec.format.label} '${outFile.name}' (${outFile.length()} bytes)."
        GeneratedDocumentResult(outFile, spec.format, summary, isEditableStructured = true)
    }

    private fun writePdf(outFile: File, spec: StructuredDocumentSpec) {
        PDDocument().use { doc ->
            val page = PDPage(PDRectangle.A4)
            doc.addPage(page)
            val margin = 50f
            var y = page.mediaBox.height - margin
            PDPageContentStream(doc, page).use { cs ->
                cs.beginText()
                cs.setFont(PDType1Font.HELVETICA_BOLD, 18f)
                cs.newLineAtOffset(margin, y)
                cs.showText(sanitizePdfText(spec.title))
                cs.endText()
                y -= 26f

                if (spec.subtitle.isNotBlank()) {
                    cs.beginText()
                    cs.setFont(PDType1Font.HELVETICA, 11f)
                    cs.newLineAtOffset(margin, y)
                    cs.showText(sanitizePdfText(spec.subtitle))
                    cs.endText()
                    y -= 24f
                }

                for ((heading, body) in spec.sections) {
                    if (y < 90f) break
                    cs.beginText()
                    cs.setFont(PDType1Font.HELVETICA_BOLD, 13f)
                    cs.newLineAtOffset(margin, y)
                    cs.showText(sanitizePdfText(heading))
                    cs.endText()
                    y -= 18f
                    for (line in wrapText(body, 78)) {
                        if (y < 70f) break
                        cs.beginText()
                        cs.setFont(PDType1Font.HELVETICA, 10.5f)
                        cs.newLineAtOffset(margin, y)
                        cs.showText(sanitizePdfText(line))
                        cs.endText()
                        y -= 14f
                    }
                    y -= 10f
                }

                spec.table?.let { tbl ->
                    val cols = maxOf(tbl.headers.size, 1)
                    val colW = (page.mediaBox.width - margin * 2) / cols
                    if (y > 90f) {
                        tbl.headers.forEachIndexed { c, h ->
                            cs.beginText()
                            cs.setFont(PDType1Font.HELVETICA_BOLD, 10f)
                            cs.newLineAtOffset(margin + c * colW, y)
                            cs.showText(sanitizePdfText(h.take(22)))
                            cs.endText()
                        }
                        y -= 16f
                    }
                    for (row in tbl.rows) {
                        if (y < 60f) break
                        row.forEachIndexed { c, cell ->
                            if (c >= cols) return@forEachIndexed
                            cs.beginText()
                            cs.setFont(PDType1Font.HELVETICA, 9.5f)
                            cs.newLineAtOffset(margin + c * colW, y)
                            cs.showText(sanitizePdfText(cell.take(24)))
                            cs.endText()
                        }
                        y -= 14f
                    }
                }
            }
            doc.save(outFile)
        }
    }

    private fun writeDocx(outFile: File, spec: StructuredDocumentSpec) {
        val contentTypes = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
              <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
              <Default Extension="xml" ContentType="application/xml"/>
              <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
              <Override PartName="/word/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"/>
            </Types>
        """.trimIndent()

        val rootRels = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
            </Relationships>
        """.trimIndent()

        val docRels = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
            </Relationships>
        """.trimIndent()

        val stylesXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:style w:type="paragraph" w:default="1" w:styleId="Normal"><w:name w:val="Normal"/></w:style>
              <w:style w:type="paragraph" w:styleId="Title"><w:name w:val="Title"/><w:rPr><w:b/><w:sz w:val="40"/></w:rPr></w:style>
              <w:style w:type="paragraph" w:styleId="Heading1"><w:name w:val="heading 1"/><w:rPr><w:b/><w:sz w:val="28"/></w:rPr></w:style>
            </w:styles>
        """.trimIndent()

        val body = buildString {
            append("""<w:p><w:pPr><w:pStyle w:val="Title"/></w:pPr><w:r><w:t>${xmlEsc(spec.title)}</w:t></w:r></w:p>""")
            if (spec.subtitle.isNotBlank()) {
                append("""<w:p><w:r><w:rPr><w:i/></w:rPr><w:t>${xmlEsc(spec.subtitle)}</w:t></w:r></w:p>""")
            }
            for ((heading, text) in spec.sections) {
                append("""<w:p><w:pPr><w:pStyle w:val="Heading1"/></w:pPr><w:r><w:t>${xmlEsc(heading)}</w:t></w:r></w:p>""")
                text.lines().filter { it.isNotBlank() }.forEach { line ->
                    append("""<w:p><w:r><w:t xml:space="preserve">${xmlEsc(line)}</w:t></w:r></w:p>""")
                }
            }
            spec.table?.let { tbl ->
                append("""<w:tbl><w:tblPr><w:tblBorders><w:top w:val="single" w:sz="4"/><w:bottom w:val="single" w:sz="4"/><w:left w:val="single" w:sz="4"/><w:right w:val="single" w:sz="4"/><w:insideH w:val="single" w:sz="4"/><w:insideV w:val="single" w:sz="4"/></w:tblBorders></w:tblPr>""")
                if (tbl.headers.isNotEmpty()) {
                    append("<w:tr>")
                    tbl.headers.forEach { h ->
                        append("""<w:tc><w:p><w:r><w:rPr><w:b/></w:rPr><w:t>${xmlEsc(h)}</w:t></w:r></w:p></w:tc>""")
                    }
                    append("</w:tr>")
                }
                tbl.rows.forEach { row ->
                    append("<w:tr>")
                    row.forEach { cell ->
                        append("""<w:tc><w:p><w:r><w:t>${xmlEsc(cell)}</w:t></w:r></w:p></w:tc>""")
                    }
                    append("</w:tr>")
                }
                append("</w:tbl>")
            }
        }

        val documentXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body>$body<w:sectPr/></w:body>
            </w:document>
        """.trimIndent()

        SafeZipManager.createZipFromEntries(
            entries = mapOf(
                "[Content_Types].xml" to contentTypes.toByteArray(Charsets.UTF_8),
                "_rels/.rels" to rootRels.toByteArray(Charsets.UTF_8),
                "word/_rels/document.xml.rels" to docRels.toByteArray(Charsets.UTF_8),
                "word/styles.xml" to stylesXml.toByteArray(Charsets.UTF_8),
                "word/document.xml" to documentXml.toByteArray(Charsets.UTF_8)
            ),
            outputZip = outFile
        ).getOrThrow()
    }

    private fun writeXlsx(outFile: File, spec: StructuredDocumentSpec) {
        val contentTypes = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
              <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
              <Default Extension="xml" ContentType="application/xml"/>
              <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
              <Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
            </Types>
        """.trimIndent()

        val rootRels = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
            </Relationships>
        """.trimIndent()

        val wbRels = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
            </Relationships>
        """.trimIndent()

        val workbookXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
              <sheets><sheet name="Sheet1" sheetId="1" r:id="rId1"/></sheets>
            </workbook>
        """.trimIndent()

        val rowsXml = buildString {
            var r = 1
            fun strCell(ref: String, text: String) =
                """<c r="$ref" t="inlineStr"><is><t>${xmlEsc(text)}</t></is></c>"""
            fun numCell(ref: String, num: Double) =
                """<c r="$ref"><v>$num</v></c>"""
            fun formulaCell(ref: String, formula: String) =
                """<c r="$ref"><f>$formula</f></c>"""

            append("""<row r="$r">${strCell("A$r", spec.title)}</row>""")
            r++
            if (spec.subtitle.isNotBlank()) {
                append("""<row r="$r">${strCell("A$r", spec.subtitle)}</row>""")
                r++
            }
            val tbl = spec.table
            if (tbl != null) {
                r++
                val headerRow = r
                append("""<row r="$headerRow">""")
                tbl.headers.forEachIndexed { c, h -> append(strCell("${colLetter(c)}$headerRow", h)) }
                append("</row>")
                val firstDataRow = headerRow + 1
                var lastDataRow = firstDataRow - 1
                val numericCols = mutableSetOf<Int>()
                tbl.rows.forEachIndexed { idx, row ->
                    val rn = firstDataRow + idx
                    lastDataRow = rn
                    append("""<row r="$rn">""")
                    row.forEachIndexed { c, cell ->
                        val num = cell.trim().toDoubleOrNull()
                        if (num != null) {
                            numericCols.add(c)
                            append(numCell("${colLetter(c)}$rn", num))
                        } else {
                            append(strCell("${colLetter(c)}$rn", cell))
                        }
                    }
                    append("</row>")
                }
                if (tbl.includeNumericTotalRow && numericCols.isNotEmpty() && lastDataRow >= firstDataRow) {
                    val totalRow = lastDataRow + 1
                    append("""<row r="$totalRow">""")
                    append(strCell("A$totalRow", "TOTAL"))
                    numericCols.filter { it > 0 }.forEach { c ->
                        val col = colLetter(c)
                        append(formulaCell("$col$totalRow", "SUM($col$firstDataRow:$col$lastDataRow)"))
                    }
                    append("</row>")
                }
            } else {
                spec.sections.forEach { (h, body) ->
                    append("""<row r="$r">${strCell("A$r", h)}${strCell("B$r", body)}</row>""")
                    r++
                }
            }
        }

        val sheetXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <sheetData>$rowsXml</sheetData>
            </worksheet>
        """.trimIndent()

        SafeZipManager.createZipFromEntries(
            entries = mapOf(
                "[Content_Types].xml" to contentTypes.toByteArray(Charsets.UTF_8),
                "_rels/.rels" to rootRels.toByteArray(Charsets.UTF_8),
                "xl/_rels/workbook.xml.rels" to wbRels.toByteArray(Charsets.UTF_8),
                "xl/workbook.xml" to workbookXml.toByteArray(Charsets.UTF_8),
                "xl/worksheets/sheet1.xml" to sheetXml.toByteArray(Charsets.UTF_8)
            ),
            outputZip = outFile
        ).getOrThrow()
    }

    private fun writePptx(outFile: File, spec: StructuredDocumentSpec) {
        val slides = mutableListOf<Pair<String, String>>()
        slides.add(spec.title to spec.subtitle.ifBlank { "Created with LibreDraw Document Builder" })
        spec.sections.forEach { slides.add(it) }
        spec.table?.let { tbl ->
            val tblText = (listOf(tbl.headers.joinToString(" | ")) + tbl.rows.map { it.joinToString(" | ") }).joinToString("\n")
            slides.add("Data Table" to tblText)
        }

        val entries = linkedMapOf<String, ByteArray>()
        val slideOverrides = slides.indices.joinToString("\n") { i ->
            """  <Override PartName="/ppt/slides/slide${i + 1}.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slide+xml"/>"""
        }
        entries["[Content_Types].xml"] = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
              <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
              <Default Extension="xml" ContentType="application/xml"/>
              <Override PartName="/ppt/presentation.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.presentation.main+xml"/>
            $slideOverrides
            </Types>
        """.trimIndent().toByteArray(Charsets.UTF_8)

        entries["_rels/.rels"] = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="ppt/presentation.xml"/>
            </Relationships>
        """.trimIndent().toByteArray(Charsets.UTF_8)

        val presRels = slides.indices.joinToString("\n") { i ->
            """  <Relationship Id="rId${i + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slide" Target="slides/slide${i + 1}.xml"/>"""
        }
        entries["ppt/_rels/presentation.xml.rels"] = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
            $presRels
            </Relationships>
        """.trimIndent().toByteArray(Charsets.UTF_8)

        val sldIdLst = slides.indices.joinToString("") { i ->
            """<p:sldId id="${256 + i}" r:id="rId${i + 1}"/>"""
        }
        entries["ppt/presentation.xml"] = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <p:presentation xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main">
              <p:sldIdLst>$sldIdLst</p:sldIdLst>
              <p:sldSz cx="9144000" cy="6858000" type="screen4x3"/>
            </p:presentation>
        """.trimIndent().toByteArray(Charsets.UTF_8)

        slides.forEachIndexed { i, (heading, body) ->
            entries["ppt/slides/slide${i + 1}.xml"] = """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <p:sld xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main">
                  <p:cSld>
                    <p:spTree>
                      <p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr>
                      <p:grpSpPr/>
                      <p:sp>
                        <p:nvSpPr><p:cNvPr id="2" name="Title"/><p:cNvSpPr/><p:nvPr/></p:nvSpPr>
                        <p:spPr><a:xfrm><a:off x="457200" y="457200"/><a:ext cx="8229600" cy="914400"/></a:xfrm></p:spPr>
                        <p:txBody><a:bodyPr/><a:lstStyle/><a:p><a:r><a:rPr sz="2800" b="1"/><a:t>${xmlEsc(heading)}</a:t></a:r></a:p></p:txBody>
                      </p:sp>
                      <p:sp>
                        <p:nvSpPr><p:cNvPr id="3" name="Body"/><p:cNvSpPr/><p:nvPr/></p:nvSpPr>
                        <p:spPr><a:xfrm><a:off x="457200" y="1600200"/><a:ext cx="8229600" cy="4572000"/></a:xfrm></p:spPr>
                        <p:txBody><a:bodyPr/><a:lstStyle/>${body.lines().joinToString("") { "<a:p><a:r><a:rPr sz=\"1800\"/><a:t>${xmlEsc(it)}</a:t></a:r></a:p>" }}</p:txBody>
                      </p:sp>
                    </p:spTree>
                  </p:cSld>
                </p:sld>
            """.trimIndent().toByteArray(Charsets.UTF_8)
        }

        SafeZipManager.createZipFromEntries(entries, outFile).getOrThrow()
    }

    private fun writeCsv(outFile: File, spec: StructuredDocumentSpec) {
        val text = buildString {
            val tbl = spec.table
            if (tbl != null) {
                appendLine(tbl.headers.joinToString(",") { csvEsc(it) })
                tbl.rows.forEach { r -> appendLine(r.joinToString(",") { csvEsc(it) }) }
            } else {
                appendLine("Section,Content")
                spec.sections.forEach { (h, b) -> appendLine("${csvEsc(h)},${csvEsc(b)}") }
            }
        }
        outFile.writeText(text, Charsets.UTF_8)
    }

    private fun renderPlainText(spec: StructuredDocumentSpec) = buildString {
        appendLine(spec.title)
        if (spec.subtitle.isNotBlank()) appendLine(spec.subtitle)
        appendLine()
        spec.sections.forEach { (h, b) ->
            appendLine(h.uppercase(Locale.ROOT))
            appendLine(b)
            appendLine()
        }
        spec.table?.let { tbl ->
            appendLine(tbl.headers.joinToString("\t"))
            tbl.rows.forEach { appendLine(it.joinToString("\t")) }
        }
    }.trim()

    private fun renderMarkdown(spec: StructuredDocumentSpec) = buildString {
        appendLine("# ${spec.title}")
        if (spec.subtitle.isNotBlank()) appendLine("*${spec.subtitle}*")
        appendLine()
        spec.sections.forEach { (h, b) ->
            appendLine("## $h")
            appendLine(b)
            appendLine()
        }
        spec.table?.let { tbl ->
            appendLine("| ${tbl.headers.joinToString(" | ")} |")
            appendLine("| ${tbl.headers.joinToString(" | ") { "---" }} |")
            tbl.rows.forEach { appendLine("| ${it.joinToString(" | ")} |") }
        }
    }.trim()

    private fun renderHtml(spec: StructuredDocumentSpec) = buildString {
        appendLine("<!doctype html><html><head><meta charset=\"utf-8\"><title>${xmlEsc(spec.title)}</title></head><body>")
        appendLine("<h1>${xmlEsc(spec.title)}</h1>")
        if (spec.subtitle.isNotBlank()) appendLine("<p><em>${xmlEsc(spec.subtitle)}</em></p>")
        spec.sections.forEach { (h, b) ->
            appendLine("<h2>${xmlEsc(h)}</h2><p>${xmlEsc(b).replace("\n", "<br/>")}</p>")
        }
        spec.table?.let { tbl ->
            appendLine("<table border=\"1\" cellpadding=\"6\" cellspacing=\"0\"><thead><tr>")
            tbl.headers.forEach { append("<th>${xmlEsc(it)}</th>") }
            appendLine("</tr></thead><tbody>")
            tbl.rows.forEach { r ->
                append("<tr>")
                r.forEach { append("<td>${xmlEsc(it)}</td>") }
                appendLine("</tr>")
            }
            appendLine("</tbody></table>")
        }
        appendLine("</body></html>")
    }

    private fun renderXml(spec: StructuredDocumentSpec) = buildString {
        appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
        appendLine("""<document title="${xmlEsc(spec.title)}">""")
        if (spec.subtitle.isNotBlank()) appendLine("  <subtitle>${xmlEsc(spec.subtitle)}</subtitle>")
        spec.sections.forEach { (h, b) -> appendLine("""  <section heading="${xmlEsc(h)}">${xmlEsc(b)}</section>""") }
        spec.table?.let { tbl ->
            appendLine("  <table>")
            appendLine("    <headers>${tbl.headers.joinToString("") { "<col>${xmlEsc(it)}</col>" }}</headers>")
            tbl.rows.forEach { r -> appendLine("    <row>${r.joinToString("") { "<cell>${xmlEsc(it)}</cell>" }}</row>") }
            appendLine("  </table>")
        }
        appendLine("</document>")
    }

    private fun renderJson(spec: StructuredDocumentSpec) = org.json.JSONObject().apply {
        put("title", spec.title)
        put("subtitle", spec.subtitle)
        val secs = org.json.JSONArray()
        spec.sections.forEach { (h, b) ->
            secs.put(org.json.JSONObject().put("heading", h).put("body", b))
        }
        put("sections", secs)
        spec.table?.let { tbl ->
            put("table", org.json.JSONObject().apply {
                put("headers", org.json.JSONArray(tbl.headers))
                put("rows", org.json.JSONArray().apply { tbl.rows.forEach { put(org.json.JSONArray(it)) } })
            })
        }
    }.toString(2)

    private fun renderSvg(spec: StructuredDocumentSpec) = buildString {
        appendLine("""<svg xmlns="http://www.w3.org/2000/svg" width="800" height="500" viewBox="0 0 800 500">""")
        appendLine("""  <rect width="800" height="500" fill="#FFFFFF"/>""")
        appendLine("""  <text x="40" y="64" font-family="sans-serif" font-size="28" font-weight="bold" fill="#111827">${xmlEsc(spec.title)}</text>""")
        if (spec.subtitle.isNotBlank()) {
            appendLine("""  <text x="40" y="96" font-family="sans-serif" font-size="16" fill="#4B5563">${xmlEsc(spec.subtitle)}</text>""")
        }
        var y = 140
        spec.sections.take(6).forEach { (h, b) ->
            appendLine("""  <text x="40" y="$y" font-family="sans-serif" font-size="18" font-weight="bold" fill="#1F2937">${xmlEsc(h)}</text>""")
            y += 24
            appendLine("""  <text x="40" y="$y" font-family="sans-serif" font-size="14" fill="#374151">${xmlEsc(b.take(90))}</text>""")
            y += 36
        }
        appendLine("</svg>")
    }

    private fun colLetter(index: Int): String {
        var n = index
        val sb = StringBuilder()
        while (n >= 0) {
            sb.insert(0, ('A' + (n % 26)))
            n = n / 26 - 1
        }
        return sb.toString()
    }

    private fun wrapText(text: String, maxChars: Int): List<String> {
        val out = mutableListOf<String>()
        text.lines().forEach { para ->
            val words = para.split(" ").filter { it.isNotEmpty() }
            if (words.isEmpty()) {
                out.add("")
                return@forEach
            }
            var cur = StringBuilder()
            for (w in words) {
                if (cur.length + w.length + 1 > maxChars && cur.isNotEmpty()) {
                    out.add(cur.toString())
                    cur = StringBuilder(w)
                } else {
                    if (cur.isNotEmpty()) cur.append(' ')
                    cur.append(w)
                }
            }
            if (cur.isNotEmpty()) out.add(cur.toString())
        }
        return out
    }

    private fun sanitizePdfText(raw: String): String =
        raw.replace(Regex("[^\\x20-\\x7E]"), " ")

    private fun xmlEsc(raw: String): String = raw
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")

    private fun csvEsc(raw: String): String =
        if (raw.contains(',') || raw.contains('"') || raw.contains('\n')) {
            "\"" + raw.replace("\"", "\"\"") + "\""
        } else raw
}
