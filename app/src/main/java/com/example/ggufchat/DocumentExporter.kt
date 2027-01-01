package com.example.ggufchat

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import java.io.OutputStream
import java.nio.charset.StandardCharsets.UTF_8
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object DocumentExporter {
    fun writeDocument(output: OutputStream, document: PendingDocument) {
        when (document.format.lowercase()) {
            "pdf" -> writePdf(output, Chat("", document.title, listOf(Msg("", document.content))))
            "docx" -> writeDocx(output, Chat("", document.title, listOf(Msg("", document.content))))
            "xlsx" -> writeXlsxTable(output, document.title, document.content)
            else -> error("Unsupported document format: " + document.format)
        }
    }

    private data class PdfBlock(val kind: String, val text: String, val cells: List<String> = emptyList())

    private fun pdfBlocks(content: String): List<PdfBlock> {
        val cleaned = content
            .replace(Regex("""<\s*think\s*>[\s\S]*?<\s*/\s*think\s*>""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""(?im)^\s*(?:let me |i should |i will |i'll |first,? let me |now i will ).*$"""), "")
            .replace(Regex("""(?m)^\s*\[\[/?GEOMIND_[^\]]*]]\s*$"""), "")
            .replace(Regex("""[ \t]+"""), " ")
            .replace(Regex("""\n{3,}"""), "\n\n")
            .trim()
        val lines = cleaned.lines()
        val blocks = mutableListOf<PdfBlock>()
        var i = 0
        while (i < lines.size) {
            val line = lines[i].trim()
            if (line.isBlank()) { i++; continue }
            if (line.startsWith("|") && line.count { it == '|' } >= 2) {
                val table = mutableListOf<List<String>>()
                while (i < lines.size) {
                    val row = lines[i].trim()
                    if (!row.startsWith("|") || row.count { it == '|' } < 2) break
                    val cells = row.trim('|').split('|').map { it.trim() }
                    if (!cells.all { it.matches(Regex("""[:\-\s]+""")) }) table += cells
                    i++
                }
                if (table.isNotEmpty()) {
                    val width = table.maxOf { it.size }
                    table.forEach { row -> blocks += PdfBlock("table", "", row + List((width-row.size).coerceAtLeast(0)) { "" }) }
                }
                continue
            }
            when {
                line.matches(Regex("""#{1,3}\s+.*""")) -> {
                    val level = line.takeWhile { it == '#' }.length
                    blocks += PdfBlock("h$level", line.drop(level).trim())
                }
                line.matches(Regex("""[-*+]\s+.*""")) -> blocks += PdfBlock("bullet", line.dropWhile { it in "-*+ " })
                line.matches(Regex("""\d+[.)]\s+.*""")) -> {
                    val marker = line.takeWhile { it.isDigit() || it == '.' || it == ')' }
                    blocks += PdfBlock("number", marker + " " + line.drop(marker.length).trim())
                }
                line.matches(Regex("""[-=_]{3,}""")) -> blocks += PdfBlock("rule", "")
                else -> blocks += PdfBlock("body", line)
            }
            i++
        }
        return blocks
    }

    private fun pdfPlain(value: String): String =
        value.replace(Regex("""\[([^\]]+)]\((https?://[^)]+)\)"""), "$1 ($2)")
            .replace(Regex("""\*\*(.*?)\*\*"""), "$1")
            .replace(Regex("""__(.*?)__"""), "$1")
            .replace(Regex("""\*([^*]+)\*"""), "$1")
            .replace(Regex("""^\s{0,3}#{1,6}\s*"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim()

    fun writePdf(output: OutputStream, chat: Chat) {
        val pdf = PdfDocument()
        val pageWidth = 595
        val pageHeight = 842
        val margin = 48f
        val contentWidth = pageWidth - margin * 2
        val ink = android.graphics.Color.rgb(42, 45, 50)
        val muted = android.graphics.Color.rgb(112, 118, 126)
        val lineColor = android.graphics.Color.rgb(218, 223, 228)
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink; textSize = 23f
            typeface = Typeface.create("serif", Typeface.BOLD)
        }
        val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = muted; textSize = 9f
            typeface = Typeface.create("serif", Typeface.NORMAL)
        }
        val headingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink; textSize = 16f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
        }
        val subHeadingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink; textSize = 13f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
        }
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink; textSize = 10.5f
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        }
        val bulletPaint = Paint(bodyPaint).apply { color = ink; textSize = 11f }
        val tableHeaderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink; textSize = 9f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
        }
        val tableBodyPaint = Paint(bodyPaint).apply { textSize = 8.7f }
        val rulePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = lineColor; strokeWidth = 1f }
        var pageNumber = 1
        var page = pdf.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
        var canvas = page.canvas
        var y = 58f

        fun footer() {
            canvas.drawLine(margin, pageHeight - 34f, pageWidth - margin, pageHeight - 34f, rulePaint)
            val label = pageNumber.toString()
            canvas.drawText(label, pageWidth - margin - metaPaint.measureText(label), pageHeight - 20f, metaPaint)
        }
        fun newPage() {
            footer()
            pdf.finishPage(page)
            pageNumber++
            page = pdf.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
            canvas = page.canvas
            y = 54f
        }
        fun ensure(height: Float) {
            if (y + height > pageHeight - 52f) newPage()
        }
        fun wrap(value: String, paint: Paint, maxWidth: Float): List<String> {
            val text = pdfPlain(value)
            if (text.isBlank()) return listOf("")
            val result = mutableListOf<String>()
            var rest = text
            while (rest.isNotEmpty()) {
                var count = paint.breakText(rest, true, maxWidth, null).coerceAtLeast(1)
                if (count < rest.length) {
                    val space = rest.lastIndexOf(' ', count - 1)
                    if (space > 0) count = space
                }
                result += rest.substring(0, count).trim()
                rest = rest.substring(count).trimStart()
            }
            return result
        }
        fun paragraph(value: String, paint: Paint, indent: Float = 0f, after: Float = 7f) {
            val lineHeight = paint.textSize * 1.55f
            val lines = wrap(value, paint, contentWidth - indent)
            lines.forEach { text ->
                ensure(lineHeight)
                canvas.drawText(text, margin + indent, y, paint)
                y += lineHeight
            }
            y += after
        }

        val title = chat.title.ifBlank { "Document" }
        canvas.drawText(pdfPlain(title).take(70), margin, y, titlePaint)
        y += 31f
        canvas.drawLine(margin, y, pageWidth - margin, y, rulePaint)
        y += 24f

        val messages = chat.msgs.filter { it.content.isNotBlank() }
        val documentContent = if (messages.size == 1 && messages[0].role.isBlank()) {
            messages[0].content
        } else {
            messages.joinToString("\n\n") { message ->
                if (message.role.equals("user", true)) "## User\n" + message.content else message.content
            }
        }
        val blocks = pdfBlocks(documentContent)
        var index = 0
        while (index < blocks.size) {
            val block = blocks[index]
            when (block.kind) {
                "h1" -> { y += 8f; paragraph(block.text, headingPaint, after = 8f) }
                "h2" -> { y += 5f; paragraph(block.text, subHeadingPaint, after = 5f) }
                "h3" -> paragraph(block.text, Paint(subHeadingPaint).apply { textSize = 11f }, after = 4f)
                "bullet" -> {
                    val lines = wrap(block.text, bodyPaint, contentWidth - 20f)
                    lines.forEachIndexed { lineIndex, text ->
                        ensure(17f)
                        if (lineIndex == 0) canvas.drawText("•", margin + 3f, y, bulletPaint)
                        canvas.drawText(text, margin + 17f, y, bodyPaint)
                        y += 16f
                    }
                    y += 3f
                }
                "number" -> paragraph(block.text, bodyPaint, indent = 12f, after = 3f)
                "rule" -> {
                    ensure(12f); y += 3f
                    canvas.drawLine(margin, y, pageWidth - margin, y, rulePaint)
                    y += 12f
                }
                "table" -> {
                    val tableRows = mutableListOf<List<String>>()
                    while (index < blocks.size && blocks[index].kind == "table") {
                        tableRows += blocks[index].cells
                        index++
                    }
                    index--
                    val columns = tableRows.maxOfOrNull { it.size } ?: 1
                    val colWidth = contentWidth / columns
                    tableRows.forEachIndexed { rowIndex, cells ->
                        val cellLines = cells.map { value ->
                            wrap(value, if (rowIndex == 0) tableHeaderPaint else tableBodyPaint, (colWidth - 12f).coerceAtLeast(24f))
                        }
                        val rowHeight = (cellLines.maxOfOrNull { it.size } ?: 1).coerceAtLeast(1) * 13f + 10f
                        ensure(rowHeight)
                        val top = y - 10f
                        val rowBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = if (rowIndex == 0) android.graphics.Color.rgb(235, 238, 241) else if (rowIndex % 2 == 0) android.graphics.Color.rgb(249, 250, 251) else android.graphics.Color.WHITE
                        }
                        canvas.drawRect(margin, top, pageWidth - margin, top + rowHeight, rowBg)
                        cells.forEachIndexed { col, _ ->
                            val x = margin + col * colWidth
                            canvas.drawLine(x, top, x, top + rowHeight, rulePaint)
                            cellLines[col].forEachIndexed { lineIndex, text ->
                                val paint = if (rowIndex == 0) tableHeaderPaint else tableBodyPaint
                                canvas.drawText(text, x + 6f, y + lineIndex * 13f, paint)
                            }
                        }
                        canvas.drawLine(margin, top + rowHeight, pageWidth - margin, top + rowHeight, rulePaint)
                        y += rowHeight
                    }
                    y += 9f
                }
                else -> paragraph(block.text, bodyPaint, after = 6f)
            }
            index++
        }
        footer()
        pdf.finishPage(page)
        try {
            pdf.writeTo(output)
            output.flush()
        } finally {
            pdf.close()
        }
    }

    fun writeDocx(output: OutputStream, chat: Chat) {
        val zip = ZipOutputStream(output)
        val body = buildString {
            append(wordParagraph(chat.title.ifBlank { "Document" }, bold = true, style = "Title"))
            
            append("<w:p/>")
            chat.msgs.forEach { message ->
                if (message.role.isNotBlank()) {
                    append(wordParagraph(if (message.role.equals("user", true)) "User" else "Assistant", bold = true))
                }
                message.content.replace("\r", "").lines().forEach { sourceLine ->
                    val line = sourceLine.trim()
                    when {
                        line.startsWith("# ") -> append(wordParagraph(line.drop(2), bold = true, style = "Heading1"))
                        line.startsWith("## ") -> append(wordParagraph(line.drop(3), bold = true, style = "Heading2"))
                        line.startsWith("### ") -> append(wordParagraph(line.drop(4), bold = true, style = "Heading3"))
                        line.matches(Regex("""[-*+]\s+.*""")) -> append(wordParagraph("• " + line.dropWhile { it in "-*+ " }, style = "ListParagraph"))
                        line.matches(Regex("""\d+[.)]\s+.*""")) -> append(wordParagraph(line, style = "ListParagraph"))
                        line.isBlank() -> append("<w:p/>")
                        else -> append(wordParagraph(line))
                    }
                }
            }
            append("<w:sectPr><w:pgSz w:w=\"11906\" w:h=\"16838\"/><w:pgMar w:top=\"1440\" w:right=\"1440\" w:bottom=\"1440\" w:left=\"1440\"/></w:sectPr>")
        }
        addZipEntry(zip, "[Content_Types].xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/></Types>""")
        addZipEntry(zip, "_rels/.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/></Relationships>""")
        addZipEntry(zip, "word/_rels/document.xml.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rIdStyles" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/></Relationships>""")
        addZipEntry(zip, "word/styles.xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:docDefaults><w:rPrDefault><w:rPr><w:rFonts w:ascii="Times New Roman" w:hAnsi="Times New Roman"/><w:sz w:val="22"/></w:rPr></w:rPrDefault><w:pPrDefault><w:pPr><w:spacing w:after="120" w:line="276" w:lineRule="auto"/></w:pPr></w:pPrDefault></w:docDefaults><w:style w:type="paragraph" w:default="1" w:styleId="Normal"><w:name w:val="Normal"/></w:style><w:style w:type="paragraph" w:styleId="Title"><w:name w:val="Title"/><w:basedOn w:val="Normal"/><w:pPr><w:spacing w:after="300"/></w:pPr><w:rPr><w:b/><w:sz w:val="32"/></w:rPr></w:style><w:style w:type="paragraph" w:styleId="Heading1"><w:name w:val="heading 1"/><w:basedOn w:val="Normal"/><w:next w:val="Normal"/><w:pPr><w:keepNext/><w:spacing w:before="320" w:after="120"/></w:pPr><w:rPr><w:b/><w:sz w:val="28"/></w:rPr></w:style><w:style w:type="paragraph" w:styleId="Heading2"><w:name w:val="heading 2"/><w:basedOn w:val="Normal"/><w:next w:val="Normal"/><w:pPr><w:keepNext/><w:spacing w:before="240" w:after="100"/></w:pPr><w:rPr><w:b/><w:sz w:val="24"/></w:rPr></w:style><w:style w:type="paragraph" w:styleId="Heading3"><w:name w:val="heading 3"/><w:basedOn w:val="Normal"/><w:pPr><w:keepNext/><w:spacing w:before="180" w:after="80"/></w:pPr><w:rPr><w:b/><w:sz w:val="22"/></w:rPr></w:style><w:style w:type="paragraph" w:styleId="ListParagraph"><w:name w:val="List Paragraph"/><w:basedOn w:val="Normal"/><w:pPr><w:ind w:left="360"/></w:pPr></w:style></w:styles>""")
        addZipEntry(zip, "word/document.xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>$body</w:body></w:document>""")
        zip.finish()
        zip.flush()
    }

    fun writeXlsx(output: OutputStream, chat: Chat) {
        val rows = mutableListOf(listOf("Role", "Message"))
        chat.msgs.forEach { message ->
            rows += listOf(if (message.role.equals("user", true)) "User" else "Assistant", message.content)
        }
        writeWorkbook(output, "Chat Export", rows)
    }

    private fun writeXlsxTable(output: OutputStream, title: String, content: String) {
        val rows = content.lines()
            .filter { it.isNotBlank() }
            .filterNot { it.trim().matches(Regex("""\|?[\s:|-]+\|?""")) }
            .map { line ->
                val cells = when {
                    line.contains('\t') -> line.split('\t')
                    line.contains('|') -> line.trim().trim('|').split('|')
                    else -> listOf(line)
                }
                cells.map { it.trim() }
            }
        writeWorkbook(output, title.take(31).ifBlank { "Data" }, rows.ifEmpty { listOf(listOf("Content")) })
    }

    private fun writeWorkbook(output: OutputStream, sheetName: String, rows: List<List<String>>) {
        val sheetRows = buildString {
            rows.forEachIndexed { rowIndex, cells ->
                val rowNumber = rowIndex + 1
                append("<row r=\"").append(rowNumber).append("\">")
                cells.forEachIndexed { columnIndex, value ->
                    append(inlineCell(columnName(columnIndex) + rowNumber, value))
                }
                append("</row>")
            }
        }
        val safeSheetName = xmlEscape(sheetName)
        val zip = ZipOutputStream(output)
        addZipEntry(zip, "[Content_Types].xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/></Types>""")
        addZipEntry(zip, "_rels/.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>""")
        addZipEntry(zip, "xl/workbook.xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="$safeSheetName" sheetId="1" r:id="rId1"/></sheets></workbook>""")
        addZipEntry(zip, "xl/_rels/workbook.xml.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/></Relationships>""")
        addZipEntry(zip, "xl/worksheets/sheet1.xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>$sheetRows</sheetData></worksheet>""")
        zip.finish()
        zip.flush()
    }

    private fun columnName(index: Int): String {
        var number = index + 1
        var result = ""
        while (number > 0) {
            val remainder = (number - 1) % 26
            result = (('A'.code + remainder).toChar().toString()) + result
            number = (number - 1) / 26
        }
        return result
    }

    private fun wordParagraph(value: String, bold: Boolean = false, style: String? = null): String {
        val paragraphStyle = style?.let { "<w:pPr><w:pStyle w:val=\"$it\"/></w:pPr>" } ?: ""
        val runs = value.replace("\r", "").split("\n").mapIndexed { index, line ->
            val properties = if (bold && style == null) "<w:rPr><w:b/></w:rPr>" else ""
            val text = "<w:t xml:space=\"preserve\">" + xmlEscape(line) + "</w:t>"
            (if (index > 0) "<w:r><w:br/></w:r>" else "") + "<w:r>$properties$text</w:r>"
        }.joinToString("")
        return "<w:p>$paragraphStyle$runs</w:p>"
    }
    private fun inlineCell(reference: String, value: String): String =
        "<c r=\"$reference\" t=\"inlineStr\"><is><t xml:space=\"preserve\">" + xmlEscape(value) + "</t></is></c>"

    private fun xmlEscape(value: String): String = buildString {
        value.forEach { character ->
            append(when (character) {
                '&' -> "&amp;"
                '<' -> "&lt;"
                '>' -> "&gt;"
                '"' -> "&quot;"
                '\'' -> "&apos;"
                else -> if (character.code < 0x20 && character != '\n' && character != '\r' && character != '\t') "" else character.toString()
            })
        }
    }

    private fun addZipEntry(zip: ZipOutputStream, name: String, value: String) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(value.toByteArray(UTF_8))
        zip.closeEntry()
    }
}
