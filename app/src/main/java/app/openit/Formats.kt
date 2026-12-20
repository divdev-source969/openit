package app.openit

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Reads and writes .docx and .xlsx files as plain XML inside a zip.
 * Only text and layout that fit in simple cells and paragraphs are kept.
 */
object Formats {
    /** Element name without its namespace prefix, e.g. "w:p" becomes "p". */
    private fun local(name: String?): String = name?.substringAfter(':') ?: ""

    private fun readParts(input: InputStream, wanted: Set<String>): Map<String, ByteArray> {
        val out = HashMap<String, ByteArray>()
        ZipInputStream(input).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (entry.name in wanted) out[entry.name] = zip.readBytes()
                entry = zip.nextEntry
            }
        }
        return out
    }

    private fun parser(bytes: ByteArray): XmlPullParser =
        Xml.newPullParser().apply { setInput(bytes.inputStream(), "UTF-8") }

    // ---------- Word (.docx) ----------

    /** The text of each paragraph in a .docx file. */
    fun readDocx(input: InputStream): List<String> {
        val bytes = readParts(input, setOf("word/document.xml"))["word/document.xml"]
            ?: throw IllegalArgumentException("Not a Word document")
        val paragraphs = ArrayList<String>()
        val p = parser(bytes)
        var current: StringBuilder? = null
        var event = p.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> when (local(p.name)) {
                    "p" -> current = StringBuilder()
                    "t" -> current?.append(p.nextText() ?: "")
                    "tab" -> current?.append('\t')
                    "br" -> current?.append('\n')
                }
                XmlPullParser.END_TAG -> if (local(p.name) == "p") {
                    paragraphs.add(current?.toString() ?: "")
                    current = null
                }
            }
            event = p.next()
        }
        return paragraphs
    }

    fun writeDocx(out: OutputStream, paragraphs: List<String>) {
        ZipOutputStream(out).use { zip ->
            zip.putText("[Content_Types].xml", DOCX_CONTENT_TYPES)
            zip.putText("_rels/.rels", DOCX_RELS)
            zip.putText("word/document.xml", docxDocument(paragraphs))
        }
    }

    /** A picture of one page, as JPEG bytes, with its size in pixels. */
    class PageImage(val jpeg: ByteArray, val width: Int, val height: Int)

    /** Writes a .docx with one picture per page, each on its own A4 page. */
    fun writeDocxScan(out: OutputStream, pages: List<PageImage>) {
        val cx = 5486400L // 6 inches in EMU, leaving room inside A4 margins
        val body = StringBuilder()
        val rels = StringBuilder()
        for ((i, page) in pages.withIndex()) {
            val id = i + 1
            val cy = cx * page.height / page.width
            rels.append("<Relationship Id=\"rId$id\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/image\" Target=\"media/image$id.jpeg\"/>")
            body.append("<w:p><w:r><w:drawing><wp:inline distT=\"0\" distB=\"0\" distL=\"0\" distR=\"0\">")
                .append("<wp:extent cx=\"$cx\" cy=\"$cy\"/>")
                .append("<wp:docPr id=\"$id\" name=\"Page $id\"/>")
                .append("<a:graphic><a:graphicData uri=\"http://schemas.openxmlformats.org/drawingml/2006/picture\">")
                .append("<pic:pic><pic:nvPicPr><pic:cNvPr id=\"$id\" name=\"page$id.jpeg\"/><pic:cNvPicPr/></pic:nvPicPr>")
                .append("<pic:blipFill><a:blip r:embed=\"rId$id\"/><a:stretch><a:fillRect/></a:stretch></pic:blipFill>")
                .append("<pic:spPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"$cx\" cy=\"$cy\"/></a:xfrm>")
                .append("<a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></pic:spPr>")
                .append("</pic:pic></a:graphicData></a:graphic></wp:inline></w:drawing></w:r>")
            if (i < pages.size - 1) body.append("<w:r><w:br w:type=\"page\"/></w:r>")
            body.append("</w:p>")
        }
        val document = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
            "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\" " +
            "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\" " +
            "xmlns:wp=\"http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing\" " +
            "xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" " +
            "xmlns:pic=\"http://schemas.openxmlformats.org/drawingml/2006/picture\"><w:body>" +
            body +
            "<w:sectPr><w:pgSz w:w=\"11906\" w:h=\"16838\"/>" +
            "<w:pgMar w:top=\"1440\" w:right=\"1440\" w:bottom=\"1440\" w:left=\"1440\" w:header=\"708\" w:footer=\"708\" w:gutter=\"0\"/>" +
            "</w:sectPr></w:body></w:document>"
        val contentTypes = DOCX_CONTENT_TYPES.replace(
            "<Default Extension=\"xml\"",
            "<Default Extension=\"jpeg\" ContentType=\"image/jpeg\"/><Default Extension=\"xml\"",
        )
        val imageRels = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
            "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
            rels + "</Relationships>"

        ZipOutputStream(out).use { zip ->
            zip.putText("[Content_Types].xml", contentTypes)
            zip.putText("_rels/.rels", DOCX_RELS)
            zip.putText("word/document.xml", document)
            zip.putText("word/_rels/document.xml.rels", imageRels)
            for ((i, page) in pages.withIndex()) zip.putBytes("word/media/image${i + 1}.jpeg", page.jpeg)
        }
    }

    private fun docxDocument(paragraphs: List<String>): String {
        val body = StringBuilder()
        for (para in paragraphs) {
            body.append("<w:p>")
            for ((i, line) in para.split('\n').withIndex()) {
                if (i > 0) body.append("<w:r><w:br/></w:r>")
                body.append("<w:r><w:t xml:space=\"preserve\">").append(escape(line)).append("</w:t></w:r>")
            }
            body.append("</w:p>")
        }
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
            "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:body>" +
            body + "</w:body></w:document>"
    }

    private const val DOCX_CONTENT_TYPES =
        "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
            "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">" +
            "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
            "<Default Extension=\"xml\" ContentType=\"application/xml\"/>" +
            "<Override PartName=\"/word/document.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/>" +
            "</Types>"

    private const val DOCX_RELS =
        "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
            "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
            "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"word/document.xml\"/>" +
            "</Relationships>"

    // ---------- Excel (.xlsx) ----------

    /** Cells of the first sheet, keyed by (row, column), both starting at 0. */
    class Sheet(val cells: Map<Pair<Int, Int>, String>, val rows: Int, val cols: Int)

    fun readXlsx(input: InputStream): Sheet {
        val parts = readParts(input, setOf("xl/sharedStrings.xml", "xl/worksheets/sheet1.xml"))
        val sheetBytes = parts["xl/worksheets/sheet1.xml"] ?: throw IllegalArgumentException("No first sheet")
        val shared = parts["xl/sharedStrings.xml"]?.let { readSharedStrings(it) } ?: emptyList()

        val cells = HashMap<Pair<Int, Int>, String>()
        var rows = 0
        var cols = 0
        val p = parser(sheetBytes)
        var ref = ""
        var type = ""
        var raw = StringBuilder()
        var event = p.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> when (local(p.name)) {
                    "c" -> {
                        ref = p.getAttributeValue(null, "r") ?: ""
                        type = p.getAttributeValue(null, "t") ?: ""
                        raw = StringBuilder()
                    }
                    "v", "t" -> raw.append(p.nextText() ?: "")
                }
                XmlPullParser.END_TAG -> if (local(p.name) == "c") {
                    val value = if (type == "s") shared.getOrNull(raw.toString().toIntOrNull() ?: -1) ?: "" else raw.toString()
                    val pos = parseRef(ref)
                    if (pos != null) {
                        rows = maxOf(rows, pos.first + 1)
                        cols = maxOf(cols, pos.second + 1)
                        if (value.isNotEmpty()) cells[pos] = value
                    }
                }
            }
            event = p.next()
        }
        return Sheet(cells, rows, cols)
    }

    private fun readSharedStrings(bytes: ByteArray): List<String> {
        val list = ArrayList<String>()
        val p = parser(bytes)
        var current: StringBuilder? = null
        var event = p.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> when (local(p.name)) {
                    "si" -> current = StringBuilder()
                    "t" -> current?.append(p.nextText() ?: "")
                }
                XmlPullParser.END_TAG -> if (local(p.name) == "si") {
                    list.add(current?.toString() ?: "")
                    current = null
                }
            }
            event = p.next()
        }
        return list
    }

    /** "B3" becomes (row 2, column 1). */
    private fun parseRef(ref: String): Pair<Int, Int>? {
        val letters = ref.takeWhile { it.isLetter() }.uppercase()
        val digits = ref.drop(letters.length).toIntOrNull() ?: return null
        if (letters.isEmpty() || digits < 1) return null
        var col = 0
        for (ch in letters) col = col * 26 + (ch - 'A' + 1)
        return Pair(digits - 1, col - 1)
    }

    private fun columnName(index: Int): String {
        var n = index + 1
        val sb = StringBuilder()
        while (n > 0) {
            val rem = (n - 1) % 26
            sb.insert(0, 'A' + rem)
            n = (n - 1) / 26
        }
        return sb.toString()
    }

    /** Writes rows of text as a workbook with one sheet. Numbers stay numbers. */
    fun writeXlsx(out: OutputStream, rows: List<List<String>>) {
        val sheet = StringBuilder()
        sheet.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
        sheet.append("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetData>")
        for ((r, row) in rows.withIndex()) {
            sheet.append("<row r=\"").append(r + 1).append("\">")
            for ((c, value) in row.withIndex()) {
                if (value.isEmpty()) continue
                val address = columnName(c) + (r + 1)
                if (NUMBER.matches(value)) {
                    sheet.append("<c r=\"").append(address).append("\"><v>").append(value).append("</v></c>")
                } else {
                    sheet.append("<c r=\"").append(address).append("\" t=\"inlineStr\"><is><t xml:space=\"preserve\">")
                        .append(escape(value)).append("</t></is></c>")
                }
            }
            sheet.append("</row>")
        }
        sheet.append("</sheetData></worksheet>")

        ZipOutputStream(out).use { zip ->
            zip.putText("[Content_Types].xml", XLSX_CONTENT_TYPES)
            zip.putText("_rels/.rels", XLSX_RELS)
            zip.putText("xl/workbook.xml", XLSX_WORKBOOK)
            zip.putText("xl/_rels/workbook.xml.rels", XLSX_WORKBOOK_RELS)
            zip.putText("xl/worksheets/sheet1.xml", sheet.toString())
        }
    }

    private val NUMBER = Regex("-?\\d+(\\.\\d+)?")

    private const val XLSX_CONTENT_TYPES =
        "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
            "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">" +
            "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
            "<Default Extension=\"xml\" ContentType=\"application/xml\"/>" +
            "<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>" +
            "<Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>" +
            "</Types>"

    private const val XLSX_RELS =
        "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
            "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
            "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/>" +
            "</Relationships>"

    private const val XLSX_WORKBOOK =
        "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
            "<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" " +
            "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">" +
            "<sheets><sheet name=\"Sheet1\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>"

    private const val XLSX_WORKBOOK_RELS =
        "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
            "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
            "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet1.xml\"/>" +
            "</Relationships>"

    // ---------- helpers ----------

    private fun ZipOutputStream.putBytes(name: String, bytes: ByteArray) {
        putNextEntry(ZipEntry(name))
        write(bytes)
        closeEntry()
    }

    private fun ZipOutputStream.putText(name: String, text: String) {
        putNextEntry(ZipEntry(name))
        write(text.toByteArray(Charsets.UTF_8))
        closeEntry()
    }

    private fun escape(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")
}
