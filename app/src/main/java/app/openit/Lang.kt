package app.openit

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

/** The app language. Defaults to the phone's language when it is English, French or Arabic. */
object Lang {
    const val PREFS = "openit"

    val OPTIONS = listOf("en" to "English", "fr" to "Français", "ar" to "العربية")

    fun code(ctx: Context): String {
        val saved = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("lang", null)
        if (saved != null) return saved
        val system = Locale.getDefault().language
        return if (system in listOf("en", "fr", "ar")) system else "en"
    }

    /** A context whose resources use the chosen language (sets right-to-left for Arabic). */
    fun wrap(base: Context): Context {
        val config = Configuration(base.resources.configuration)
        config.setLocale(Locale.forLanguageTag(code(base)))
        return base.createConfigurationContext(config)
    }
}
