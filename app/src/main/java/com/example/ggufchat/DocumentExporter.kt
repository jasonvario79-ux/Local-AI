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
    fun writePdf(output: OutputStream, chat: Chat) {
        val pdf = PdfDocument()
        val pageWidth = 595
        val pageHeight = 842
        val margin = 48f
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(35, 35, 35)
            textSize = 21f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(100, 100, 100)
            textSize = 10f
        }
        val rolePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(185, 82, 54)
            textSize = 11f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(40, 40, 40)
            textSize = 10.5f
        }
        var pageNumber = 1
        var page = pdf.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
        var canvas: Canvas = page.canvas
        var y = 58f
        val usableWidth = pageWidth - margin * 2
        fun nextPage() {
            pdf.finishPage(page)
            pageNumber += 1
            page = pdf.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
            canvas = page.canvas
            y = 52f
        }
        fun drawWrapped(value: String, paint: Paint, indent: Float = 0f, gap: Float = 0f) {
            val lineHeight = paint.textSize * 1.45f
            val maxWidth = usableWidth - indent
            value.replace("\r", "").split("\n").forEach { paragraph ->
                var remaining = paragraph
                if (remaining.isEmpty()) {
                    y += lineHeight
                } else {
                    while (remaining.isNotEmpty()) {
                        if (y + lineHeight > pageHeight - margin) nextPage()
                        var count = paint.breakText(remaining, true, maxWidth, null).coerceAtLeast(1)
                        if (count < remaining.length) {
                            val space = remaining.lastIndexOf(' ', count - 1)
                            if (space > 0) count = space
                        }
                        canvas.drawText(remaining.substring(0, count).trimEnd(), margin + indent, y, paint)
                        y += lineHeight
                        remaining = remaining.substring(count).trimStart()
                    }
                }
            }
            y += gap
        }
        canvas.drawText(chat.title.ifBlank { "Conversation" }, margin, y, titlePaint)
        y += 27f
        canvas.drawText("Exported from GeoMind AI", margin, y, metaPaint)
        y += 30f
        chat.msgs.forEach { message ->
            if (y > pageHeight - 100f) nextPage()
            drawWrapped(if (message.role.equals("user", true)) "USER" else "ASSISTANT", rolePaint, gap = 3f)
            drawWrapped(message.content, bodyPaint, indent = 8f, gap = 14f)
        }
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
            append(wordParagraph(chat.title.ifBlank { "Conversation" }, bold = true))
            append(wordParagraph("Exported from GeoMind AI"))
            append("<w:p/>")
            chat.msgs.forEach { message ->
                append(wordParagraph(if (message.role.equals("user", true)) "USER" else "ASSISTANT", bold = true))
                append(wordParagraph(message.content))
            }
            append("<w:sectPr><w:pgSz w:w=\"11906\" w:h=\"16838\"/><w:pgMar w:top=\"1440\" w:right=\"1440\" w:bottom=\"1440\" w:left=\"1440\"/></w:sectPr>")
        }
        addZipEntry(zip, "[Content_Types].xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/></Types>""")
        addZipEntry(zip, "_rels/.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/></Relationships>""")
        addZipEntry(zip, "word/document.xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>$body</w:body></w:document>""")
        zip.finish()
        zip.flush()
    }

    fun writeXlsx(output: OutputStream, chat: Chat) {
        val rows = buildString {
            append("<row r=\"1\">${inlineCell("A1", "Role")}${inlineCell("B1", "Message")}</row>")
            chat.msgs.forEachIndexed { index, message ->
                val row = index + 2
                val role = if (message.role.equals("user", true)) "User" else "Assistant"
                append("<row r=\"$row\">${inlineCell("A$row", role)}${inlineCell("B$row", message.content)}</row>")
            }
        }
        val zip = ZipOutputStream(output)
        addZipEntry(zip, "[Content_Types].xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/></Types>""")
        addZipEntry(zip, "_rels/.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>""")
        addZipEntry(zip, "xl/workbook.xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="Chat Export" sheetId="1" r:id="rId1"/></sheets></workbook>""")
        addZipEntry(zip, "xl/_rels/workbook.xml.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/></Relationships>""")
        addZipEntry(zip, "xl/worksheets/sheet1.xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>$rows</sheetData></worksheet>""")
        zip.finish()
        zip.flush()
    }

    private fun wordParagraph(value: String, bold: Boolean = false): String {
        val runs = value.replace("\r", "").split("\n").mapIndexed { index, line ->
            val properties = if (bold) "<w:rPr><w:b/></w:rPr>" else ""
            val text = "<w:t xml:space=\"preserve\">${xmlEscape(line)}</w:t>"
            (if (index > 0) "<w:r><w:br/></w:r>" else "") + "<w:r>$properties$text</w:r>"
        }.joinToString("")
        return "<w:p>$runs</w:p>"
    }

    private fun inlineCell(reference: String, value: String): String =
        "<c r=\"$reference\" t=\"inlineStr\"><is><t xml:space=\"preserve\">${xmlEscape(value)}</t></is></c>"

    private fun xmlEscape(value: String): String = buildString {
        value.forEach { character ->
            append(when (character) {
                '&' -> "&amp;"
                '<' -> "&lt;"
                '>' -> "&gt;"
                '"' -> "&quot;"
                '\'' -> "&apos;"
                else -> character
            })
        }
    }

    private fun addZipEntry(zip: ZipOutputStream, name: String, value: String) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(value.toByteArray(UTF_8))
        zip.closeEntry()
    }
}
