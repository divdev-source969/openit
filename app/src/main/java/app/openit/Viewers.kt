package app.openit

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.math.max

/** The viewer: a file's name, its content, and save notices. */
@Composable
fun ViewerHost(vm: OpenitVM, opened: Opened) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier
                .glass(RoundedCornerShape(20.dp), Color.White, 0.10f)
                .clickable { vm.close() }
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Text("‹ " + stringResource(R.string.back), color = Color.White, fontSize = 14.sp)
        }
        Text(
            opened.name,
            color = Color.White,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Box(Modifier.fillMaxWidth().weight(1f)) {
            when (opened.kind) {
                DocKind.IMAGE -> ImageViewer(vm, opened)
                DocKind.PDF -> PdfViewer(vm, opened)
                DocKind.TEXT -> TextEditor(vm, opened)
                DocKind.DOCX -> DocxEditor(vm, opened)
                DocKind.XLSX -> XlsxEditor(vm, opened)
                DocKind.OTHER -> OtherFile(opened)
            }
        }
        ConvertBar(vm, opened)
        vm.saved?.let { Text(stringResource(R.string.saved_to, it), color = OK_TEXT, fontSize = 14.sp) }
        vm.failure?.let { Text(stringResource(R.string.failed, it), color = ERROR_TEXT, fontSize = 14.sp) }
    }
}

private fun baseName(name: String): String = name.substringBeforeLast('.', name)

private fun readBytes(ctx: Context, uri: Uri): ByteArray =
    ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        ?: throw IOException("Cannot open the file")

// ---------- Image ----------

@Composable
private fun ImageViewer(vm: OpenitVM, opened: Opened) {
    val ctx = LocalContext.current
    var angle by remember { mutableStateOf(0) }
    val bitmap by produceState<Bitmap?>(null, opened.uri) {
        try {
            value = withContext(Dispatchers.IO) { decodeBitmap(ctx, opened.uri) }
        } catch (e: Exception) {
            vm.reportFailure(e.message ?: e.javaClass.simpleName)
        }
    }
    val shown = bitmap
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            if (shown != null) {
                Image(
                    bitmap = shown.asImageBitmap(),
                    contentDescription = null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer { rotationZ = angle.toFloat() },
                )
            } else {
                Text(stringResource(R.string.loading), color = MUTED_TEXT)
            }
        }
        Text(stringResource(R.string.image_note), color = MUTED_TEXT, fontSize = 13.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GlassButton(stringResource(R.string.rotate_left), onClick = { angle = (angle + 270) % 360 }, modifier = Modifier.weight(1f))
            GlassButton(stringResource(R.string.rotate_right), onClick = { angle = (angle + 90) % 360 }, modifier = Modifier.weight(1f))
        }
        GlassButton(
            stringResource(R.string.save_copy),
            onClick = {
                if (shown != null) {
                    val turned = rotated(shown, angle)
                    vm.saveCopy(baseName(opened.name), "png", "image/png") { out ->
                        turned.compress(Bitmap.CompressFormat.PNG, 100, out)
                    }
                }
            },
            enabled = shown != null,
        )
    }
}

private fun decodeBitmap(ctx: Context, uri: Uri): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    var sample = 1
    while (max(bounds.outWidth, bounds.outHeight) / sample > 2048) sample *= 2
    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
    return ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
}

private fun rotated(bmp: Bitmap, angle: Int): Bitmap =
    Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(angle.toFloat()) }, true)

// ---------- PDF (read only) ----------

@Composable
private fun PdfViewer(vm: OpenitVM, opened: Opened) {
    val ctx = LocalContext.current
    val renderer by produceState<PdfRenderer?>(null, opened.uri) {
        try {
            value = withContext(Dispatchers.IO) { openRenderer(ctx, opened.uri) }
        } catch (e: Exception) {
            vm.reportFailure(e.message ?: e.javaClass.simpleName)
        }
    }
    // Capture the value now: reading the delegate inside onDispose would close the
    // renderer that has just loaded, and the first page would then crash.
    val loadedRenderer = renderer
    DisposableEffect(loadedRenderer) {
        onDispose { loadedRenderer?.close() }
    }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(R.string.pdf_note), color = MUTED_TEXT, fontSize = 13.sp)
        val r = renderer
        if (r == null) {
            Text(stringResource(R.string.loading), color = MUTED_TEXT)
        } else {
            LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items((0 until r.pageCount).toList()) { index -> PdfPage(r, index) }
            }
        }
    }
}

private fun openRenderer(ctx: Context, uri: Uri): PdfRenderer {
    val file = File(ctx.cacheDir, "view.pdf")
    ctx.contentResolver.openInputStream(uri)?.use { input ->
        file.outputStream().use { input.copyTo(it) }
    } ?: throw IOException("Cannot open the file")
    val fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    return PdfRenderer(fd)
}

@Composable
private fun PdfPage(renderer: PdfRenderer, index: Int) {
    val page by produceState<ImageBitmap?>(null, renderer, index) {
        value = withContext(Dispatchers.IO) { renderPage(renderer, index) }
    }
    val shown = page
    if (shown != null) {
        Image(bitmap = shown, contentDescription = null, modifier = Modifier.fillMaxWidth())
    } else {
        Box(Modifier.fillMaxWidth().height(400.dp).glass(RoundedCornerShape(12.dp), Color.White, 0.06f))
    }
}

/** PdfRenderer allows one page open at a time, so rendering is serialised. */
private fun renderPage(renderer: PdfRenderer, index: Int): ImageBitmap {
    synchronized(renderer) {
        val page = renderer.openPage(index)
        try {
            val width = 1000
            val height = (width.toFloat() * page.height / page.width).toInt().coerceAtLeast(1)
            val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            bmp.eraseColor(android.graphics.Color.WHITE)
            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            return bmp.asImageBitmap()
        } finally {
            page.close()
        }
    }
}

// ---------- Text ----------

@Composable
private fun TextEditor(vm: OpenitVM, opened: Opened) {
    val ctx = LocalContext.current
    val loaded by produceState<String?>(null, opened.uri) {
        try {
            value = withContext(Dispatchers.IO) { readBytes(ctx, opened.uri).toString(Charsets.UTF_8) }
        } catch (e: Exception) {
            vm.reportFailure(e.message ?: e.javaClass.simpleName)
            value = ""
        }
    }
    val initial = loaded
    if (initial == null) {
        Text(stringResource(R.string.loading), color = MUTED_TEXT)
    } else {
        TextBody(vm, opened, initial)
    }
}

@Composable
private fun TextBody(vm: OpenitVM, opened: Opened, initial: String) {
    var text by remember(initial) { mutableStateOf(initial) }
    val ext = extOf(opened.name)
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .glass(RoundedCornerShape(18.dp), Color.White, 0.08f)
                .padding(12.dp),
        ) {
            BasicTextField(
                value = text,
                onValueChange = { text = it },
                textStyle = TextStyle(color = Color.White, fontSize = 15.sp),
                cursorBrush = SolidColor(Color.White),
                modifier = Modifier.fillMaxSize(),
            )
        }
        GlassButton(
            stringResource(R.string.save_copy),
            onClick = {
                val snapshot = text
                vm.saveCopy(baseName(opened.name), ext, if (ext == "csv") "text/csv" else "text/plain") { out ->
                    out.write(snapshot.toByteArray(Charsets.UTF_8))
                }
            },
        )
    }
}

// ---------- Word ----------

@Composable
private fun DocxEditor(vm: OpenitVM, opened: Opened) {
    val ctx = LocalContext.current
    val loaded by produceState<List<String>?>(null, opened.uri) {
        try {
            value = withContext(Dispatchers.IO) {
                ctx.contentResolver.openInputStream(opened.uri)?.use { Formats.readDocx(it) }
                    ?: throw IOException("Cannot open the file")
            }
        } catch (e: Exception) {
            vm.reportFailure(ctx.getString(R.string.read_error))
            value = emptyList()
        }
    }
    val initial = loaded
    if (initial == null) {
        Text(stringResource(R.string.loading), color = MUTED_TEXT)
    } else {
        DocxBody(vm, opened, initial)
    }
}

@Composable
private fun DocxBody(vm: OpenitVM, opened: Opened, initial: List<String>) {
    val paragraphs = remember(initial) {
        mutableStateListOf<String>().apply { addAll(initial.ifEmpty { listOf("") }) }
    }
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(stringResource(R.string.docx_note), color = MUTED_TEXT, fontSize = 13.sp)
        paragraphs.forEachIndexed { i, text ->
            Box(
                Modifier
                    .fillMaxWidth()
                    .glass(RoundedCornerShape(14.dp), Color.White, 0.08f)
                    .padding(12.dp),
            ) {
                BasicTextField(
                    value = text,
                    onValueChange = { paragraphs[i] = it },
                    textStyle = TextStyle(color = Color.White, fontSize = 15.sp),
                    cursorBrush = SolidColor(Color.White),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        GlassButton(stringResource(R.string.add_paragraph), onClick = { paragraphs.add("") })
        GlassButton(
            stringResource(R.string.save_copy),
            onClick = {
                val snapshot = paragraphs.toList()
                vm.saveCopy(
                    baseName(opened.name),
                    "docx",
                    "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                ) { out -> Formats.writeDocx(out, snapshot) }
            },
        )
    }
}

// ---------- Excel ----------

@Composable
private fun XlsxEditor(vm: OpenitVM, opened: Opened) {
    val ctx = LocalContext.current
    val loaded by produceState<Formats.Sheet?>(null, opened.uri) {
        try {
            value = withContext(Dispatchers.IO) {
                ctx.contentResolver.openInputStream(opened.uri)?.use { Formats.readXlsx(it) }
                    ?: throw IOException("Cannot open the file")
            }
        } catch (e: Exception) {
            vm.reportFailure(ctx.getString(R.string.read_error))
            value = Formats.Sheet(emptyMap(), 0, 0)
        }
    }
    val sheet = loaded
    if (sheet == null) {
        Text(stringResource(R.string.loading), color = MUTED_TEXT)
    } else {
        XlsxBody(vm, opened, sheet)
    }
}

@Composable
private fun XlsxBody(vm: OpenitVM, opened: Opened, sheet: Formats.Sheet) {
    var rowCount by remember(sheet) { mutableStateOf(max(1, sheet.rows)) }
    var colCount by remember(sheet) { mutableStateOf(max(1, sheet.cols)) }
    var cells by remember(sheet) { mutableStateOf(sheet.cells) }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(R.string.xlsx_note), color = MUTED_TEXT, fontSize = 13.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GlassButton(stringResource(R.string.add_row), onClick = { rowCount++ }, modifier = Modifier.weight(1f))
            GlassButton(stringResource(R.string.add_column), onClick = { colCount++ }, modifier = Modifier.weight(1f))
        }
        Box(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .horizontalScroll(rememberScrollState()),
        ) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                for (r in 0 until rowCount) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (c in 0 until colCount) {
                            BasicTextField(
                                value = cells[r to c] ?: "",
                                onValueChange = { v -> cells = cells + ((r to c) to v) },
                                singleLine = true,
                                textStyle = TextStyle(color = Color.White, fontSize = 13.sp),
                                cursorBrush = SolidColor(Color.White),
                                modifier = Modifier
                                    .width(120.dp)
                                    .height(38.dp)
                                    .glass(RoundedCornerShape(6.dp), Color.White, 0.06f)
                                    .padding(horizontal = 6.dp, vertical = 10.dp),
                            )
                        }
                    }
                    Box(Modifier.height(6.dp))
                }
            }
        }
        GlassButton(
            stringResource(R.string.save_copy),
            onClick = {
                val grid = (0 until rowCount).map { r -> (0 until colCount).map { c -> cells[r to c] ?: "" } }
                vm.saveCopy(
                    baseName(opened.name),
                    "xlsx",
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                ) { out -> Formats.writeXlsx(out, grid) }
            },
        )
    }
}

// ---------- Anything else ----------

@Composable
private fun OtherFile(opened: Opened) {
    val ctx = LocalContext.current
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(stringResource(R.string.other_type), color = MUTED_TEXT, fontSize = 14.sp)
        GlassButton(stringResource(R.string.open_other), onClick = { openWith(ctx, opened.uri) })
    }
}
