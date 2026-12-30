package app.baricons

import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.core.content.edit
import app.baricons.shell.Shell
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Everything the user has chosen. Icons with a system setting are stored there, the rest in app preferences. */
data class Choices(
    val hidden: Set<Icon> = Icon.entries.filter { it.stockHidden }.toSet(),
    val clockSeconds: Boolean = false,
    val hideClock: Boolean = false,
    val hideNotificationIcons: Boolean = false,
    /** Row nudges in dp, positive is left and down. */
    val nudgeX: Float = 0f,
    val nudgeY: Float = 0f,
    /** Mirrors Settings > Battery > Battery percentage. */
    val batteryPercent: Boolean = false,
) {
    val needsRow: Boolean get() = Icon.entries.any { !it.direct && (it in hidden) != it.stockHidden }

    /** StatusBarManager.DISABLE_* flags to hold while the phone is unlocked. */
    val disableFlags: Int
        get() = (if (needsRow) DISABLE_SYSTEM_INFO else 0) or
            (if (hideClock) DISABLE_CLOCK else 0) or
            (if (hideNotificationIcons) DISABLE_NOTIFICATION_ICONS else 0)

    val needsService: Boolean get() = disableFlags != 0

    companion object {
        // Hidden constants of StatusBarManager.
        const val DISABLE_NOTIFICATION_ICONS = 0x00020000
        const val DISABLE_SYSTEM_INFO = 0x00100000
        const val DISABLE_CLOCK = 0x00800000
    }
}

class Options(private val context: Context, private val scope: CoroutineScope) {
    private val prefs = context.getSharedPreferences("options", Context.MODE_PRIVATE)
    private val resolver = context.contentResolver

    private val _choices = MutableStateFlow(read())
    val choices: StateFlow<Choices> = _choices

    init {
        // Keeps up with changes made elsewhere, such as Settings > System > Status bar.
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) = refresh()
        }
        for (key in listOf(HIDE_LIST, CLOCK_SECONDS)) {
            resolver.registerContentObserver(Settings.Secure.getUriFor(key), false, observer)
        }
        val shellObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                scope.launch { pull() }
            }
        }
        for (uri in listOf(
            Settings.Secure.getUriFor(SHOW_VIBRATE), Settings.Secure.getUriFor(SHOW_MUTE), Settings.System.getUriFor(PERCENT),
        )) resolver.registerContentObserver(uri, false, shellObserver)
    }

    fun canWriteSettings(): Boolean =
        context.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    /**
     * Reads the settings Android lets apps write but not read. They're remembered, so the switches are right even
     * when Shizuku isn't running.
     */
    suspend fun pull() {
        val shell = (Shell.state.value as? Shell.State.Ready)?.shell ?: return
        val values = withContext(Dispatchers.IO) {
            runCatching {
                mapOf(
                    SHOW_VIBRATE to shell.getSetting("secure", SHOW_VIBRATE),
                    SHOW_MUTE to shell.getSetting("secure", SHOW_MUTE),
                    PERCENT to shell.getSetting("system", PERCENT),
                )
            }.getOrNull()
        } ?: return
        edit { values.forEach { (key, value) -> putString(key, value) } }
    }

    fun refresh() {
        _choices.value = read()
    }

    fun setHidden(icon: Icon, hidden: Boolean) {
        when (icon) {
            Icon.WIFI, Icon.MOBILE, Icon.AIRPLANE ->
                put(HIDE_LIST, HideList.with(get(HIDE_LIST), slots.getValue(icon), hidden))
            Icon.VIBRATE -> putRemembered(SHOW_VIBRATE, if (hidden) "0" else "1")
            Icon.MUTE -> putRemembered(SHOW_MUTE, if (hidden) "0" else "1")
            else -> prefs.edit {
                val now = prefs.getStringSet(ROW_CHANGED, emptySet()).orEmpty()
                putStringSet(ROW_CHANGED, if (hidden != icon.stockHidden) now + icon.name else now - icon.name)
            }
        }
        refresh()
    }

    fun setClockSeconds(on: Boolean) {
        put(CLOCK_SECONDS, if (on) "1" else null)
        refresh()
    }

    fun setHideClock(on: Boolean) = edit { putBoolean(HIDE_CLOCK, on) }
    fun setHideNotificationIcons(on: Boolean) = edit { putBoolean(HIDE_NOTIFICATIONS, on) }
    fun setNudge(x: Float, y: Float) = edit { putFloat(NUDGE_X, x).putFloat(NUDGE_Y, y) }

    /** Puts everything this app can change back to how Android ships it. */
    fun reset() {
        val percent = prefs.getString(PERCENT, null)
        prefs.edit { clear().putString(PERCENT, percent) }
        if (canWriteSettings()) {
            var list = get(HIDE_LIST)
            slots.values.forEach { list = HideList.with(list, it, false) }
            put(HIDE_LIST, list)
            put(SHOW_VIBRATE, null)
            put(SHOW_MUTE, null)
            put(CLOCK_SECONDS, null)
            app.baricons.row.BarOverlayService.setEnabled(context, false)
        }
        refresh()
    }

    private fun edit(block: android.content.SharedPreferences.Editor.() -> Unit) {
        prefs.edit(action = block)
        refresh()
    }

    private fun read(): Choices {
        val hideList = HideList.parse(get(HIDE_LIST))
        val hidden = buildSet {
            slots.forEach { (icon, slot) -> if (slot in hideList) add(icon) }
            if (prefs.getString(SHOW_VIBRATE, null) != "1") add(Icon.VIBRATE) // Android hides it by default.
            if (prefs.getString(SHOW_MUTE, null) == "0") add(Icon.MUTE)
            val changed = prefs.getStringSet(ROW_CHANGED, emptySet()).orEmpty()
            Icon.entries.filter { !it.direct && it.stockHidden != (it.name in changed) }.forEach(::add)
        }
        return Choices(
            hidden = hidden,
            clockSeconds = get(CLOCK_SECONDS) == "1",
            hideClock = prefs.getBoolean(HIDE_CLOCK, false),
            hideNotificationIcons = prefs.getBoolean(HIDE_NOTIFICATIONS, false),
            nudgeX = prefs.getFloat(NUDGE_X, 0f),
            nudgeY = prefs.getFloat(NUDGE_Y, 0f),
            batteryPercent = prefs.getString(PERCENT, null) == "1",
        )
    }

    private fun get(key: String): String? = Settings.Secure.getString(resolver, key)

    private fun put(key: String, value: String?) {
        Settings.Secure.putString(resolver, key, value)
    }

    private fun putRemembered(key: String, value: String?) {
        put(key, value)
        prefs.edit { putString(key, value) }
    }

    private companion object {
        const val HIDE_LIST = "icon_blacklist"
        const val SHOW_VIBRATE = "status_bar_show_vibrate_icon"
        const val SHOW_MUTE = "status_bar_show_mute_icon"
        const val CLOCK_SECONDS = "clock_seconds"
        const val PERCENT = "status_bar_show_battery_percent"

        /** Names of row icons set differently from stock. */
        const val ROW_CHANGED = "row_changed"
        const val HIDE_CLOCK = "hide_clock"
        const val HIDE_NOTIFICATIONS = "hide_notification_icons"
        const val NUDGE_X = "nudge_x"
        const val NUDGE_Y = "nudge_y"

        val slots = mapOf(Icon.WIFI to "wifi", Icon.MOBILE to "mobile", Icon.AIRPLANE to "airplane")
    }
}
