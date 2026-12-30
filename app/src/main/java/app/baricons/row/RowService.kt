package app.baricons.row

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.IBinder
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import app.baricons.Choices
import app.baricons.MainActivity
import app.baricons.R
import app.baricons.app
import app.baricons.shell.Dumps
import app.baricons.shell.IAppearanceCallback
import app.baricons.shell.IShell
import app.baricons.shell.Shell
import app.baricons.shell.ShellService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Holds the status bar's disable flags and shows the replacement row.
 *
 * The row is an ordinary app overlay, which sits just below the status bar window. With the stock icons gone, that
 * part of the bar is transparent and the row shows through. The notification shade still covers it, and touches
 * still go to the status bar. Overlays can't show on the lock screen, so the stock icons return while it's locked.
 */
class RowService : Service() {
    private val scope: CoroutineScope = MainScope()
    private val locked = MutableStateFlow(true)
    private val configuration = MutableStateFlow(0)
    /** The app on screen hides overlays, so the stock icons stand in for the row. */
    private val blocked = MutableStateFlow(false)
    private lateinit var source: StateSource
    private lateinit var windows: WindowManager
    private var row: RowView? = null
    private var drawJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        source = StateSource(this)
        windows = getSystemService(WindowManager::class.java)
        startForeground(1, notification(Shell.state.value))
        updateLocked()
        registerReceiver(
            lockReceiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_USER_PRESENT)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
            },
            Context.RECEIVER_EXPORTED,
        )
        scope.launch {
            Shell.state.collect {
                getSystemService(NotificationManager::class.java).notify(1, notification(it))
            }
        }
        scope.launch {
            // After a reboot the service is up before Shizuku is.
            Shell.state.collectLatest {
                while (it == Shell.State.NotRunning) {
                    if (getSystemService(PowerManager::class.java).isInteractive) Shell.ask(this@RowService)
                    delay(20_000)
                }
            }
        }
        scope.launch {
            combine(app.options.choices, Shell.state, locked, configuration, blocked, ::Wanted)
                .distinctUntilChanged()
                .collectLatest { apply(it) }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        source.restart()
        return START_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        configuration.value++
    }

    override fun onDestroy() {
        scope.cancel()
        unregisterReceiver(lockReceiver)
        (Shell.state.value as? Shell.State.Ready)?.let { ready ->
            runCatching { ready.shell.setDisabled(0) }
            runCatching { ready.shell.watchAppearance(null, null) }
        }
        removeRow()
        super.onDestroy()
    }

    private data class Wanted(
        val choices: Choices, val shell: Shell.State, val locked: Boolean, val configuration: Int,
        val blocked: Boolean,
    )

    private suspend fun apply(w: Wanted) {
        val shell = (w.shell as? Shell.State.Ready)?.shell
        if (shell == null) {
            // Our hold on the stock icons went with the shell process, so they're back.
            removeRow()
            return
        }
        // Never hide the stock icons without a row to replace them.
        val canDraw = Settings.canDrawOverlays(this)
        val showRow = w.choices.needsRow && !w.locked && canDraw
        val flags = when {
            w.locked -> 0
            showRow && !w.blocked -> w.choices.disableFlags
            else -> w.choices.disableFlags and Choices.DISABLE_SYSTEM_INFO.inv()
        }
        try {
            if (showRow) {
                if (w.blocked) row?.fadeOut()
                placeRow(shell, w.choices)
                withContext(Dispatchers.IO) { shell.setDisabled(flags) }
                if (!w.blocked) row?.fadeIn()
            } else {
                withContext(Dispatchers.IO) { shell.setDisabled(flags) }
                removeRow()
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            Log.w(TAG, "could not update the status bar", e)
            removeRow()
        }
    }

    private suspend fun placeRow(shell: IShell, choices: Choices) {
        val metrics = windows.maximumWindowMetrics
        val bounds = metrics.bounds
        val cutout = metrics.windowInsets.displayCutout
        val statusBar = metrics.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top
        val area = withContext(Dispatchers.IO) {
            runCatching { Dumps.barArea(shell.dumpInsets(), display().rotation, bounds.width(), cutout != null) }.getOrNull()
        } ?: Dumps.BarArea(endInset = px(20f), height = statusBar)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            area.height,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            // Touchable, but the status bar window above gets the touches. See touchFlags.
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            title = ShellService.ROW_TITLE
            gravity = Gravity.TOP or Gravity.RIGHT
            x = area.endInset + px(END_PADDING + choices.nudgeX)
            y = px(choices.nudgeY)
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            fitInsetsTypes = 0
        }
        val existing = row
        if (existing != null) {
            params.flags = touchFlags(params.flags, existing.barShown)
            windows.updateViewLayout(existing, params)
        } else {
            val view = RowView(this)
            view.setOnApplyWindowInsetsListener { _, insets ->
                setBarShown(insets.isVisible(WindowInsets.Type.statusBars()))
                insets
            }
            source.start()
            // Sticky broadcasts and network callbacks report the current state within a moment. Waiting for them
            // means the row appears complete.
            delay(100)
            view.show(source.state.value, choices)
            windows.addView(view, params)
            row = view
        }
        drawJob?.cancel()
        drawJob = scope.launch { source.state.collect { row?.show(it, choices) } }

        val right = bounds.width() - params.x
        val sampled = Rect((right - px(120f)).coerceAtLeast(0), 0, right, area.height)
        withContext(Dispatchers.IO) { shell.watchAppearance(sampled, appearance) }
    }

    /**
     * Follows the status bar out of the way when an app goes full screen. The row's own window stays visible, because
     * Android stops telling hidden windows about the bar. It lets touches through instead.
     */
    private fun setBarShown(shown: Boolean) {
        val view = row ?: return
        view.setBarShown(shown)
        val params = view.layoutParams as WindowManager.LayoutParams
        val flags = touchFlags(params.flags, shown)
        if (flags != params.flags) {
            params.flags = flags
            windows.updateViewLayout(view, params)
        }
    }

    /** FLAG_NOT_TOUCHABLE makes Android fade the row to 80%, so it's only for when nothing is drawn. */
    private fun touchFlags(flags: Int, barShown: Boolean): Int {
        val notTouchable = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        return if (barShown) flags and notTouchable.inv() else flags or notTouchable
    }

    private val appearance = object : IAppearanceCallback.Stub() {
        override fun onAppearance(darkIcons: Boolean, rowBlocked: Boolean) {
            scope.launch {
                row?.setDarkIcons(darkIcons)
                blocked.value = rowBlocked
            }
        }
    }

    private fun removeRow() {
        drawJob?.cancel()
        source.stop()
        blocked.value = false
        row?.let(windows::removeView)
        row = null
    }

    private val lockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = updateLocked()
    }

    private fun updateLocked() {
        locked.value = getSystemService(KeyguardManager::class.java).isKeyguardLocked
    }

    private fun display() = getSystemService(android.hardware.display.DisplayManager::class.java)
        .getDisplay(android.view.Display.DEFAULT_DISPLAY)

    private fun px(dp: Float) = Math.round(dp * resources.displayMetrics.density)

    private fun notification(shell: Shell.State): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.channel_name), NotificationManager.IMPORTANCE_MIN),
        )
        val text = if (shell is Shell.State.Ready) R.string.notification_on else R.string.notification_waiting
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(text))
            .setContentIntent(
                PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE),
            )
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val TAG = "BarIcons"
        private const val CHANNEL = "row"
        /** SystemUI's status_bar_padding_end, in dp. */
        private const val END_PADDING = 4f

        /** Starts or stops the service to match the user's choices. */
        fun sync(context: Context) {
            val intent = Intent(context, RowService::class.java)
            if (context.app.options.choices.value.needsService) {
                // Refused only when started from the background without a boot event; the next app open retries.
                runCatching { context.startForegroundService(intent) }.onFailure { Log.w(TAG, "service not started", it) }
            } else {
                context.stopService(intent)
            }
        }
    }
}
