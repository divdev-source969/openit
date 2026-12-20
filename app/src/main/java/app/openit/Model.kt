package app.openit

import android.net.Uri
import java.util.Locale

enum class DocKind { IMAGE, PDF, TEXT, DOCX, XLSX, OTHER }

/** A file that was opened, kept in the Recent list. */
data class Recent(val name: String, val uri: String, val kind: DocKind, val date: Long)

/** The file currently shown in the viewer. */
data class Opened(val uri: Uri, val name: String, val kind: DocKind)

private val IMAGE_EXT = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp")
private val TEXT_EXT = setOf(
    "txt", "md", "csv", "tsv", "json", "xml", "html", "htm", "log", "yaml", "yml", "ini", "conf",
    "kt", "java", "py", "js", "ts", "css", "sh", "gradle",
)

/** Works out what kind of file this is from its name, then from its MIME type. */
fun detectKind(name: String, mime: String?): DocKind {
    val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
    return when {
        ext == "pdf" || mime == "application/pdf" -> DocKind.PDF
        ext == "docx" -> DocKind.DOCX
        ext == "xlsx" -> DocKind.XLSX
        ext in IMAGE_EXT || mime?.startsWith("image/") == true -> DocKind.IMAGE
        ext in TEXT_EXT || mime?.startsWith("text/") == true -> DocKind.TEXT
        else -> DocKind.OTHER
    }
}

/** Lower-case extension of a file name, or "txt" if it has none. */
fun extOf(name: String): String =
    name.substringAfterLast('.', "").lowercase(Locale.ROOT).ifEmpty { "txt" }
