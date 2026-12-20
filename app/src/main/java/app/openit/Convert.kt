package app.openit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import kotlin.math.max
import kotlin.math.min

// A4 page in PDF points (1/72 inch).
private const val A4_W = 595
private const val A4_H = 842
private const val TEXT_MARGIN = 48
private const val PAGE_MARGIN = 36

/** Pixel width used when a PDF page is turned into a picture. About 150 dpi on A4. */
private const val PAGE_PX = 1240

private const val DOCX_MIME = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
private const val XLSX_MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

/**
 * Conversions between the formats Openit reads. Each one writes new files into
 * Downloads/Openit; the original file is never changed.
 */
object Converter {
    /** Extensions this file can be converted to. Empty when nothing applies. */
    fun targets(kind: DocKind, name: String): List<String> {
        val ext = normalExt(extOf(name))
        return when (kind) {
            DocKind.IMAGE -> listOf("png", "jpg", "webp", "pdf").filter { it != ext }
            DocKind.PDF -> listOf("docx", "txt", "png", "jpg")
            DocKind.DOCX -> listOf("txt", "pdf")
            DocKind.TEXT -> if (ext == "csv" || ext == "tsv") {
                listOf("docx", "pdf", "xlsx")
            } else {
                listOf("docx", "pdf")
            }
            DocKind.XLSX -> listOf("csv", "pdf")
            DocKind.OTHER -> emptyList()
        }
    }

    /** Runs the conversion and returns the names of the files written. */
    fun run(ctx: Context, opened: Opened, target: String): List<String> {
        val base = opened.name.substringBeforeLast('.', opened.name)
        val src = opened.uri
        return when (opened.kind) {
            DocKind.IMAGE -> convertImage(ctx, src, base, target)
            DocKind.PDF -> convertPdf(ctx, src, base, target)
            DocKind.DOCX -> {
                val paragraphs = ctx.contentResolver.openInputStream(src)?.use { Formats.readDocx(it) }
                    ?: throw IOException("Cannot open the file")
                val text = paragraphs.joinToString("\n")
                if (target == "txt") {
                    listOf(save(ctx, base, "txt", "text/plain") { it.write(text.toByteArray(Charsets.UTF_8)) })
                } else {
                    listOf(save(ctx, base, "pdf", "application/pdf") { TextPdf.write(it, text) })
                }
            }
            DocKind.TEXT -> {
                val text = readText(ctx, src)
                when (target) {
                    "docx" -> {
                        val paragraphs = text.split('\n').map { it.trimEnd('\r') }
                        listOf(save(ctx, base, "docx", DOCX_MIME) { Formats.writeDocx(it, paragraphs) })
                    }
                    "xlsx" -> {
                        val sep = if (extOf(opened.name) == "tsv") '\t' else ','
                        val rows = parseDelimited(text, sep)
                        listOf(save(ctx, base, "xlsx", XLSX_MIME) { Formats.writeXlsx(it, rows) })
                    }
                    else -> listOf(save(ctx, base, "pdf", "application/pdf") { TextPdf.write(it, text) })
                }
            }
            DocKind.XLSX -> {
                val sheet = ctx.contentResolver.openInputStream(src)?.use { Formats.readXlsx(it) }
                    ?: throw IOException("Cannot open the file")
                val grid = (0 until sheet.rows).map { r -> (0 until sheet.cols).map { c -> sheet.cells[r to c] ?: "" } }
                if (target == "csv") {
                    val csv = grid.joinToString("\n") { row -> row.joinToString(",") { csvField(it) } }
                    listOf(save(ctx, base, "csv", "text/csv") { it.write(csv.toByteArray(Charsets.UTF_8)) })
                } else {
                    val lines = grid.joinToString("\n") { row -> row.joinToString(" | ") }
                    listOf(save(ctx, base, "pdf", "application/pdf") { TextPdf.write(it, lines) })
                }
            }
            DocKind.OTHER -> throw IOException("This file type cannot be converted.")
        }
    }

    private fun normalExt(ext: String): String = if (ext == "jpeg") "jpg" else ext

    private fun save(ctx: Context, base: String, ext: String, mime: String, writer: (OutputStream) -> Unit): String =
        Storage.write(ctx, "$base.$ext", mime, writer)

    private fun readText(ctx: Context, uri: Uri): String =
        ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
            ?: throw IOException("Cannot open the file")

    // ---------- Pictures ----------

    private fun convertImage(ctx: Context, src: Uri, base: String, target: String): List<String> {
        val bmp = decodeFull(ctx, src) ?: throw IOException("This picture could not be read.")
        val written = when (target) {
            "pdf" -> save(ctx, base, "pdf", "application/pdf") { writeImagePdf(it, bmp) }
            "png" -> save(ctx, base, "png", "image/png") { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            "webp" -> save(ctx, base, "webp", "image/webp") { bmp.compress(Bitmap.CompressFormat.WEBP_LOSSY, 90, it) }
            else -> save(ctx, base, "jpg", "image/jpeg") { onWhite(bmp).compress(Bitmap.CompressFormat.JPEG, 92, it) }
        }
        return listOf(written)
    }

    private fun decodeFull(ctx: Context, uri: Uri): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / sample > 4096) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
    }

    /** JPEG has no transparency, so transparent areas are filled with white first. */
    private fun onWhite(src: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        Canvas(out).apply {
            drawColor(android.graphics.Color.WHITE)
            drawBitmap(src, 0f, 0f, null)
        }
        return out
    }

    /** One picture, scaled to fit an A4 page and centred. */
    private fun writeImagePdf(out: OutputStream, bmp: Bitmap) {
        val doc = PdfDocument()
        try {
            val page = doc.startPage(PdfDocument.PageInfo.Builder(A4_W, A4_H, 1).create())
            val area = min((A4_W - 2 * PAGE_MARGIN).toFloat() / bmp.width, (A4_H - 2 * PAGE_MARGIN).toFloat() / bmp.height)
            val w = bmp.width * area
            val h = bmp.height * area
            val left = (A4_W - w) / 2f
            val top = (A4_H - h) / 2f
            page.canvas.drawBitmap(bmp, null, RectF(left, top, left + w, top + h), null)
            doc.finishPage(page)
            doc.writeTo(out)
        } finally {
            doc.close()
        }
    }

    // ---------- PDF ----------

    private fun convertPdf(ctx: Context, src: Uri, base: String, target: String): List<String> {
        if (target == "txt" || target == "docx") {
            val text = extractText(ctx, src)
            if (target == "txt") {
                return listOf(save(ctx, base, "txt", "text/plain") { it.write(text.toByteArray(Charsets.UTF_8)) })
            }
            if (text.isNotBlank()) {
                val paragraphs = text.split('\n').map { it.trimEnd('\r') }
                return listOf(save(ctx, base, "docx", DOCX_MIME) { Formats.writeDocx(it, paragraphs) })
            }
            // No text layer means a scanned PDF, so its pages are kept as pictures instead.
        }
        return convertPdfPages(ctx, src, base, target)
    }

    /** Text from the PDF's text layer, one line per printed line. Empty for scanned PDFs. */
    private fun extractText(ctx: Context, uri: Uri): String {
        PDFBoxResourceLoader.init(ctx)
        val file = copyToCache(ctx, uri)
        val doc = PDDocument.load(file)
        try {
            return PDFTextStripper().getText(doc).trim()
        } finally {
            doc.close()
        }
    }

    private fun copyToCache(ctx: Context, uri: Uri): File {
        val file = File(ctx.cacheDir, "convert.pdf")
        ctx.contentResolver.openInputStream(uri)?.use { input ->
            file.outputStream().use { input.copyTo(it) }
        } ?: throw IOException("Cannot open the file")
        return file
    }

    /** Each page as a picture: one Word file, or one image file per page. */
    private fun convertPdfPages(ctx: Context, src: Uri, base: String, target: String): List<String> =
        withPdf(ctx, src) { renderer ->
            val count = renderer.pageCount
            if (target == "docx") {
                val pages = (0 until count).map { i ->
                    val bmp = renderPage(renderer, i)
                    val bytes = ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
                    val page = Formats.PageImage(bytes, bmp.width, bmp.height)
                    bmp.recycle()
                    page
                }
                listOf(save(ctx, base, "docx", DOCX_MIME) { Formats.writeDocxScan(it, pages) })
            } else {
                (0 until count).map { i ->
                    val bmp = renderPage(renderer, i)
                    val name = "${base}_page${i + 1}"
                    val written = if (target == "png") {
                        save(ctx, name, "png", "image/png") { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    } else {
                        save(ctx, name, "jpg", "image/jpeg") { onWhite(bmp).compress(Bitmap.CompressFormat.JPEG, 92, it) }
                    }
                    bmp.recycle()
                    written
                }
            }
        }

    /** Copies the PDF to the cache, opens it, runs the block and closes everything again. */
    private fun <T> withPdf(ctx: Context, uri: Uri, block: (PdfRenderer) -> T): T {
        val file = File(ctx.cacheDir, "convert.pdf")
        ctx.contentResolver.openInputStream(uri)?.use { input ->
            file.outputStream().use { input.copyTo(it) }
        } ?: throw IOException("Cannot open the file")
        val fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        try {
            val renderer = PdfRenderer(fd)
            try {
                return block(renderer)
            } finally {
                renderer.close()
            }
        } finally {
            fd.close()
        }
    }

    private fun renderPage(renderer: PdfRenderer, index: Int): Bitmap {
        val page = renderer.openPage(index)
        try {
            val height = (PAGE_PX.toFloat() * page.height / page.width).toInt().coerceAtLeast(1)
            val bmp = Bitmap.createBitmap(PAGE_PX, height, Bitmap.Config.ARGB_8888)
            bmp.eraseColor(android.graphics.Color.WHITE)
            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
            return bmp
        } finally {
            page.close()
        }
    }

    // ---------- Table text ----------

    /** Splits CSV or TSV text into rows, honouring quoted fields. */
    fun parseDelimited(text: String, sep: Char): List<List<String>> {
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val field = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            if (inQuotes) {
                if (ch == '"') {
                    if (text.getOrNull(i + 1) == '"') {
                        field.append('"')
                        i++
                    } else {
                        inQuotes = false
                    }
                } else {
                    field.append(ch)
                }
            } else if (ch == '"') {
                inQuotes = true
            } else if (ch == sep) {
                row.add(field.toString())
                field.clear()
            } else if (ch == '\n' || ch == '\r') {
                if (ch == '\r' && text.getOrNull(i + 1) == '\n') i++
                row.add(field.toString())
                field.clear()
                rows.add(row)
                row = ArrayList()
            } else {
                field.append(ch)
            }
            i++
        }
        if (field.isNotEmpty() || row.isNotEmpty()) {
            row.add(field.toString())
            rows.add(row)
        }
        return rows
    }

    private fun csvField(v: String): String =
        if (v.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) {
            "\"" + v.replace("\"", "\"\"") + "\""
        } else {
            v
        }
}

/** Writes plain text to an A4 PDF, wrapping lines and splitting them across pages. */
object TextPdf {
    fun write(out: OutputStream, text: String) {
        val content = text.ifEmpty { " " }
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 11f
            color = android.graphics.Color.BLACK
        }
        val layout = StaticLayout.Builder.obtain(content, 0, content.length, paint, A4_W - 2 * TEXT_MARGIN)
            .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_LTR)
            .setLineSpacing(0f, 1.3f)
            .setIncludePad(false)
            .build()

        val available = A4_H - 2 * TEXT_MARGIN
        val lines = layout.lineCount
        val doc = PdfDocument()
        try {
            var first = 0
            var pageNo = 1
            do {
                // Pages break between lines, never through one.
                val top = layout.getLineTop(first)
                var last = first
                while (last + 1 < lines && layout.getLineBottom(last + 1) - top <= available) last++
                val height = layout.getLineBottom(last) - top

                val page = doc.startPage(PdfDocument.PageInfo.Builder(A4_W, A4_H, pageNo).create())
                val canvas = page.canvas
                canvas.save()
                canvas.clipRect(TEXT_MARGIN, TEXT_MARGIN, A4_W - TEXT_MARGIN, TEXT_MARGIN + height)
                canvas.translate(TEXT_MARGIN.toFloat(), (TEXT_MARGIN - top).toFloat())
                layout.draw(canvas)
                canvas.restore()
                doc.finishPage(page)

                first = last + 1
                pageNo++
            } while (first < lines)
            doc.writeTo(out)
        } finally {
            doc.close()
        }
    }
}

/** The row of "convert to" buttons shown under a viewer. Hidden when nothing applies. */
@Composable
fun ConvertBar(vm: OpenitVM, opened: Opened) {
    val targets = Converter.targets(opened.kind, opened.name)
    if (targets.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.convert_title), color = MUTED_TEXT, fontSize = 13.sp)
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            targets.forEach { ext ->
                GlassChip("→ " + ext.uppercase(), selected = false, onClick = { vm.convert(opened, ext) })
            }
        }
        Text(
            stringResource(if (opened.kind == DocKind.PDF) R.string.convert_pdf_note else R.string.convert_note),
            color = MUTED_TEXT,
            fontSize = 12.sp,
        )
        if (vm.working) {
            Text(stringResource(R.string.converting), color = MUTED_TEXT, fontSize = 13.sp)
        }
    }
}
