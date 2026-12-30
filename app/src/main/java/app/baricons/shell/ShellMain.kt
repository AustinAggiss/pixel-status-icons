package app.baricons.shell

import android.content.AttributionSource
import android.os.Binder
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import android.util.Log
import app.baricons.BuildConfig
import kotlin.system.exitProcess

/**
 * Standalone entry point launched as the `shell` user (UID 2000) via `app_process` when started
 * directly by our built-in Wireless ADB client (no Shizuku server needed).
 *
 * Delivers an [IShell] binder directly to [ShellBridgeProvider]. If the app never attaches or dies
 * later, this process exits so Android automatically restores the stock status bar icons.
 */
object ShellMain {
    private const val TAG = "BarIconsShellMain"

    @JvmStatic
    fun main(args: Array<String>) {
        Looper.prepareMainLooper()
        val service = ShellService()

        // Fail-safe: exit if the app never calls attach() within 15 seconds.
        Handler(Looper.getMainLooper()).postDelayed({
            if (!service.isAttached) {
                Log.w(TAG, "App never attached; exiting")
                exitProcess(0)
            }
        }, 15_000)

        if (!deliverBinder(service)) {
            Log.e(TAG, "Failed to deliver IShell binder to app")
            exitProcess(1)
        }
        Looper.loop()
    }

    private fun deliverBinder(service: ShellService): Boolean = try {
        val authority = "${BuildConfig.APPLICATION_ID}.shell.bridge"
        val token = Binder()
        val amClass = Class.forName("android.app.ActivityManager")
        val am = amClass.getMethod("getService").invoke(null)
        val iamClass = Class.forName("android.app.IActivityManager")
        val holder = iamClass.getMethod(
            "getContentProviderExternal",
            String::class.java, Int::class.javaPrimitiveType, IBinder::class.java, String::class.java,
        ).invoke(am, authority, 0, token, "baricons-shell") ?: return false

        val provider = holder.javaClass.getField("provider").get(holder) ?: return false
        try {
            val extras = Bundle().apply { putBinder(ShellBridgeProvider.EXTRA_SHELL, service) }
            val attr = AttributionSource.Builder(Process.myUid()).setPackageName("com.android.shell").build()
            val call = provider.javaClass.getMethod(
                "call",
                AttributionSource::class.java,
                String::class.java,
                String::class.java,
                String::class.java,
                Bundle::class.java,
            )
            call.invoke(provider, attr, authority, ShellBridgeProvider.METHOD_ATTACH, null, extras)
            true
        } finally {
            runCatching {
                iamClass.getMethod(
                    "removeContentProviderExternalAsUser",
                    String::class.java, IBinder::class.java, Int::class.javaPrimitiveType,
                ).invoke(am, authority, token, 0)
            }
        }
    } catch (e: Exception) {
        Log.e(TAG, "deliverBinder error", e)
        false
    }
}
