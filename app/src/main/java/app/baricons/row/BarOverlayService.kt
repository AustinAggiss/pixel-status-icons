package app.baricons.row

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Minimal AccessibilityService that reads no screen content or events.
 *
 * Its sole purpose is to supply a [android.view.WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY]
 * window context, which Android places above the lock screen (layer 31 > TYPE_NOTIFICATION_SHADE),
 * exempts from Settings' overlay hiding, and marks as a trusted overlay (so FLAG_NOT_TOUCHABLE does
 * not fade it to 80%).
 */
class BarOverlayService : AccessibilityService() {
    override fun onServiceConnected() {
        super.onServiceConnected()
        _instance.value = this
        // Android binds AccessibilityServices automatically after reboot with no FGS restrictions.
        RowService.sync(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        if (_instance.value === this) _instance.value = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (_instance.value === this) _instance.value = null
        super.onDestroy()
    }

    companion object {
        private val _instance = MutableStateFlow<BarOverlayService?>(null)
        val instance: StateFlow<BarOverlayService?> = _instance

        fun componentName(context: Context): String =
            ComponentName(context.packageName, BarOverlayService::class.java.name).flattenToString()

        /** Adds [BarOverlayService] to enabled_accessibility_services without disturbing existing services. */
        fun setEnabled(context: Context, enabled: Boolean): Boolean = runCatching {
            val resolver = context.contentResolver
            val target = componentName(context)
            val shortTarget = ComponentName(context.packageName, BarOverlayService::class.java.name).flattenToShortString()
            val current = Settings.Secure.getString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
                .orEmpty()
                .split(':')
                .filter { it.isNotBlank() && it != target && it != shortTarget }
                .toMutableList()
            if (enabled) current.add(target)
            Settings.Secure.putString(
                resolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                current.joinToString(":"),
            )
            if (enabled) {
                Settings.Secure.putInt(resolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
            }
            true
        }.getOrDefault(false)
    }
}
