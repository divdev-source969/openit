package app.openit

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class OpenitVM(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences(Lang.PREFS, Context.MODE_PRIVATE)

    /** The file shown in the viewer, or null for the main tabs. */
    var current by mutableStateOf<Opened?>(null)

    /** Name of the last saved copy, shown under the viewer. */
    var saved by mutableStateOf<String?>(null)

    /** Last error text, shown under the viewer. */
    var failure by mutableStateOf<String?>(null)

    /** True while a conversion is running. */
    var working by mutableStateOf(false)

    val recent = mutableStateListOf<Recent>()

    init {
        recent.addAll(loadRecent())
    }

    fun open(uri: Uri) {
        val app = getApplication<Application>()
        val name = displayName(uri)
        val kind = detectKind(name, app.contentResolver.getType(uri))
        // Keep read access after the app restarts, where the file provider allows it.
        try {
            app.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (e: SecurityException) {
            // Not every provider allows this; the file still opens for this session.
        }
        recent.removeAll { it.uri == uri.toString() }
        recent.add(0, Recent(name, uri.toString(), kind, System.currentTimeMillis()))
        while (recent.size > 50) recent.removeAt(recent.size - 1)
        saveRecent()
        openFile(Opened(uri, name, kind))
    }

    fun openFile(opened: Opened) {
        saved = null
        failure = null
        current = opened
    }

    fun openRecent(r: Recent) = openFile(Opened(Uri.parse(r.uri), r.name, r.kind))

    fun close() {
        current = null
        saved = null
        failure = null
    }

    fun removeRecent(r: Recent) {
        recent.remove(r)
        saveRecent()
    }

    fun clearRecent() {
        recent.clear()
        saveRecent()
    }

    /** Writes a new copy into Downloads/Openit. The original file is never changed. */
    fun saveCopy(baseName: String, ext: String, mime: String, writer: (OutputStream) -> Unit) {
        viewModelScope.launch {
            failure = null
            val name = baseName + "_edited_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(Date()) + "." + ext
            try {
                val app = getApplication<Application>()
                saved = withContext(Dispatchers.IO) { Storage.write(app, name, mime, writer) }
            } catch (e: Exception) {
                failure = e.message ?: e.javaClass.simpleName
            }
        }
    }

    /** Converts the file as it was opened, writing the new file(s) into Downloads/Openit. */
    fun convert(opened: Opened, target: String) {
        if (working) return
        viewModelScope.launch {
            failure = null
            saved = null
            working = true
            try {
                val app = getApplication<Application>()
                val names = withContext(Dispatchers.IO) { Converter.run(app, opened, target) }
                saved = if (names.size == 1) names[0] else names[0] + " (+" + (names.size - 1) + ")"
            } catch (e: Exception) {
                failure = e.message ?: e.javaClass.simpleName
            } finally {
                working = false
            }
        }
    }

    fun reportFailure(message: String) {
        failure = message
    }

    fun displayName(uri: Uri): String {
        val app = getApplication<Application>()
        app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) return c.getString(0) ?: "file"
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "file"
    }

    private fun loadRecent(): List<Recent> = try {
        val arr = JSONArray(prefs.getString("recent", "[]") ?: "[]")
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            Recent(
                o.getString("name"),
                o.getString("uri"),
                DocKind.valueOf(o.getString("kind")),
                o.getLong("date"),
            )
        }
    } catch (e: JSONException) {
        emptyList()
    } catch (e: IllegalArgumentException) {
        emptyList()
    }

    private fun saveRecent() {
        val arr = JSONArray()
        recent.forEach { r ->
            arr.put(
                JSONObject()
                    .put("name", r.name)
                    .put("uri", r.uri)
                    .put("kind", r.kind.name)
                    .put("date", r.date),
            )
        }
        prefs.edit().putString("recent", arr.toString()).apply()
    }

    fun setAppLanguage(code: String) {
        prefs.edit().putString("lang", code).apply()
    }
}
