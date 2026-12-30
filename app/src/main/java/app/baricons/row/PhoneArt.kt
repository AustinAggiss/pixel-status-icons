package app.baricons.row

import android.content.Context
import android.graphics.drawable.Drawable

/**
 * Loads icons from the phone's own SystemUI so they match its clock-side neighbours exactly. Pixel's artwork differs
 * from AOSP's. The bundled AOSP copy of the same name is the fallback.
 */
class PhoneArt(private val context: Context) {
    private val systemUi: Context? = runCatching { context.createPackageContext(SYSTEM_UI, 0) }.getOrNull()

    fun load(bundled: Int): Drawable {
        val name = context.resources.getResourceEntryName(bundled)
        val theirs = systemUi?.let { ui ->
            runCatching {
                val id = ui.resources.getIdentifier(name, "drawable", SYSTEM_UI)
                if (id != 0) ui.getDrawable(id) else null
            }.getOrNull()
        }?.takeIf { it.intrinsicWidth > 0 && it.intrinsicHeight > 0 }
        return (theirs ?: context.getDrawable(bundled)!!).mutate()
    }

    private companion object {
        const val SYSTEM_UI = "com.android.systemui"
    }
}
