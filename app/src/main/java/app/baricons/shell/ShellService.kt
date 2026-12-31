package app.baricons.shell

import android.graphics.Rect
import android.os.Binder
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.util.Log
import android.view.CompositionSamplingListener
import app.baricons.BuildConfig
import app.baricons.row.BarOverlayService
import java.util.concurrent.Executor
import kotlin.system.exitProcess

/**
 * Runs in its own process as the shell user (started either by [ShellMain] via local Wireless ADB
 * or by Shizuku), where hidden framework classes are reachable and the STATUS_BAR permission is held.
 *
 * The disable flags are tied to [token]. This process exits when the app goes away (see [attach]),
 * the token dies with it, and the system restores the stock icons by itself.
 */
class ShellService : IShell.Stub() {
    private val token = Binder()
    private val worker = HandlerThread("appearance").apply { start() }
    private val handler = Handler(worker.looper)

    /** Held because a collected proxy takes its death link with it. Kept from R8 via proguard & alive check. */
    @Volatile private var client: IBinder? = null
    @Volatile var isAttached: Boolean = false
        private set

    private var callback: IAppearanceCallback? = null
    private var area = Rect()
    private var listener: CompositionSamplingListener? = null
    private var last: Appearance? = null
    private var lastRead = 0L
    private val chip = ChipWatcher(dump = { systemUi("SystemStatusAnimationSchedulerImpl") }) { shown ->
        handler.post { report { it.onChip(shown) } }
    }

    private data class Appearance(
        val dark: Boolean,
        val blocked: Boolean,
        val hideRow: Boolean,
        val shadeExpanded: Boolean,
        val statusBarVisible: Boolean,
    )

    override fun destroy() {
        exitProcess(0)
    }

    /** Ties our lifetime directly to the app process so the icons always return if the app dies. */
    override fun attach(client: IBinder) {
        this.client = client
        isAttached = true
        try {
            client.linkToDeath({ exitProcess(0) }, 0)
        } catch (_: android.os.RemoteException) {
            exitProcess(0)
        }
    }

    override fun grantPermissions(): String? {
        val pkg = BuildConfig.APPLICATION_ID
        val out = buildString {
            append(run("pm", "grant", pkg, android.Manifest.permission.WRITE_SECURE_SETTINGS))
            append(run("pm", "grant", pkg, android.Manifest.permission.POST_NOTIFICATIONS))
            append(run("pm", "grant", pkg, "android.permission.ACCESS_LOCAL_NETWORK"))
            append(run("appops", "set", pkg, "SYSTEM_ALERT_WINDOW", "allow"))
        }
        enableAccessibilityOverlay(pkg)
        return out.trim().ifEmpty { null }
    }

    private fun enableAccessibilityOverlay(pkg: String) {
        val target = "$pkg/${BarOverlayService::class.java.name}"
        val shortTarget = "$pkg/.row.BarOverlayService"
        val existing = getSetting("secure", "enabled_accessibility_services").orEmpty()
        val list = existing.split(':').filter { it.isNotBlank() && it != target && it != shortTarget }.toMutableList()
        list.add(target)
        run("settings", "put", "secure", "enabled_accessibility_services", list.joinToString(":"))
        run("settings", "put", "secure", "accessibility_enabled", "1")
    }

    override fun setDisabled(flags: Int) {
        val binder = Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java)
            .invoke(null, "statusbar") as IBinder
        val service = Class.forName("com.android.internal.statusbar.IStatusBarService\$Stub")
            .getMethod("asInterface", IBinder::class.java).invoke(null, binder)
        Class.forName("com.android.internal.statusbar.IStatusBarService")
            .getMethod("disable", Int::class.java, IBinder::class.java, String::class.java)
            .invoke(service, flags, token, "com.android.shell")
    }

    override fun getSetting(namespace: String, key: String): String? =
        run("settings", "get", namespace, key).trim().takeUnless { it == "null" }

    override fun dumpInsets(): String =
        systemUi("StatusBarInsetsProvider")

    override fun watchAppearance(area: Rect?, callback: IAppearanceCallback?) {
        handler.post {
            listener?.destroy()
            listener = null
            handler.removeCallbacksAndMessages(null)
            this.callback = callback
            last = null
            if (area == null || callback == null) {
                chip.stop()
                return@post
            }
            chip.start()
            this.area = area
            listener = startSampling(area)
            read.run()
        }
    }

    /**
     * SurfaceFlinger tells us when the pixels behind the bar change. That's only the cue: the answer comes from the
     * window manager and SystemUI, so the row always agrees with the system's own status bar.
     */
    private fun startSampling(area: Rect): CompositionSamplingListener? = try {
        val l = object : CompositionSamplingListener(Executor { handler.post(it) }) {
            override fun onSampleCollected(medianLuma: Float) {
                chip.check()
                scheduleReads()
            }
        }
        CompositionSamplingListener::class.java.getMethod(
            "register", CompositionSamplingListener::class.java, Int::class.java,
            Class.forName("android.view.SurfaceControl"), Rect::class.java,
        ).invoke(null, l, 0, null, area)
        l
    } catch (e: Exception) {
        Log.w(TAG, "no sampling, polling instead", e)
        null
    }

    private fun scheduleReads() {
        handler.removeCallbacks(read)
        // At most ten reads a second while something animates, and one more once it settles.
        val sinceLast = System.nanoTime() / 1_000_000 - lastRead
        handler.postDelayed(read, (100 - sinceLast).coerceIn(0, 100))
        handler.removeCallbacks(settle)
        handler.postDelayed(settle, 500)
    }

    private val read = object : Runnable {
        override fun run() {
            readNow()
            // While an app blocks the row or the shade/bouncer hides it, check periodically so we notice it leaving.
            val cur = last
            if (callback != null && (listener == null || cur?.blocked == true || cur?.hideRow == true || cur?.statusBarVisible == false)) {
                handler.postDelayed(this, 600)
            }
        }
    }

    private val settle = Runnable { read.run() }

    private fun readNow() {
        val c = client
        if (c != null && !c.isBinderAlive) exitProcess(0)
        if (callback == null) return
        lastRead = System.nanoTime() / 1_000_000

        val shade = Dumps.shadeState(
            systemUi("NotificationShadeWindowControllerImpl"),
        )
        val displaysDump = run("dumpsys", "window", "displays")
        val dark = if (shade?.keyguardShowing == true) {
            Dumps.darkIconsFromDispatcher(systemUi("DarkIconDispatcherImpl")) ?: last?.dark ?: false
        } else {
            Dumps.darkIconsAt(displaysDump, area.centerX())
                ?: Dumps.darkIconsFromDispatcher(systemUi("DarkIconDispatcherImpl"))
                ?: last?.dark
                ?: false
        }
        val statusBarVisible = if (shade?.keyguardShowing == true) {
            true
        } else {
            Dumps.statusBarVisible(displaysDump) ?: true
        }
        val blocked = Dumps.overlayBlocked(run("dumpsys", "window", "windows"), ROW_TITLE)
        val now = Appearance(
            dark = dark,
            blocked = blocked,
            hideRow = shade?.hideRow == true,
            shadeExpanded = shade?.shadeOrQsExpanded == true,
            statusBarVisible = statusBarVisible,
        )
        if (now == last) return
        last = now
        chip.idle = now.hideRow
        report { it.onAppearance(now.dark, now.blocked, now.hideRow, now.shadeExpanded, now.statusBarVisible) }
    }

    private fun report(what: (IAppearanceCallback) -> Unit) {
        try {
            what(callback ?: return)
        } catch (_: android.os.RemoteException) {
            exitProcess(0)
        }
    }

    /**
     * What `dumpsys activity service com.android.systemui/.SystemUIService [dumpable]` prints. Asked for directly, as
     * starting that command takes far longer than the answer does, and [ChipWatcher] is in a hurry.
     */
    private fun systemUi(dumpable: String): String {
        val (read, write) = ParcelFileDescriptor.createPipe()
        return ParcelFileDescriptor.AutoCloseInputStream(read).use { out ->
            // Returns at once. The other side has its own copy of the pipe, and closes it when it's done.
            write.use {
                activityManager.dumpAsync(
                    it.fileDescriptor, arrayOf("service", "com.android.systemui/.SystemUIService", dumpable),
                )
            }
            out.bufferedReader().readText()
        }
    }

    private val activityManager by lazy {
        Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java)
            .invoke(null, "activity") as IBinder
    }

    private fun run(vararg cmd: String): String {
        val p = ProcessBuilder(*cmd).redirectErrorStream(true).start()
        return p.inputStream.bufferedReader().use { it.readText() }.also { p.waitFor() }
    }

    companion object {
        private const val TAG = "BarIconsShell"
        const val ROW_TITLE = "Bar Icons row"
    }
}
