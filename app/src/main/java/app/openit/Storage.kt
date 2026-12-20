package app.openit

import android.content.ContentValues
import android.content.Context
import android.provider.MediaStore
import java.io.IOException
import java.io.OutputStream

/** Saves a new file into Downloads/Openit through MediaStore. Returns the file name. */
object Storage {
    fun write(ctx: Context, name: String, mime: String, writer: (OutputStream) -> Unit): String {
        val resolver = ctx.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, mime)
            put(MediaStore.Downloads.RELATIVE_PATH, "Download/Openit")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("Cannot create the file in Downloads")
        try {
            val out = resolver.openOutputStream(uri) ?: throw IOException("Cannot open the file")
            out.use { writer(it) }
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
        resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
        return name
    }
}
