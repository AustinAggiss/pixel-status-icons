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
import android.hardware.display.DisplayManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import android.view.Display
import android.view.Gravity
import android.view.WindowInsets
import android.view.WindowManager
import app.baricons.Choices
import app.baricons.MainActivity
import app.baricons.R
import app.baricons.adb.AdbClient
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
 * When [BarOverlayService] is connected, the row is hosted as a `TYPE_ACCESSIBILITY_OVERLAY` window
 * (layer 31, trusted overlay), so it draws on the lock screen and inside Settings at full opacity
 * while letting all touches pass through. If the accessibility service is disabled, it falls back to
 * `TYPE_APPLICATION_OVERLAY` (unlocked only, yielding to Settings).
 */
class RowService : Service() {
    private val scope: CoroutineScope = MainScope()
    private val locked = MutableStateFlow(true)
    private val screenOn = MutableStateFlow(true)
    private val configuration = MutableStateFlow(0)
    /** Fallback mode only: the app on screen hides TYPE_APPLICATION_OVERLAY. */
    private val blocked = MutableStateFlow(false)
    /** Shade, Quick Settings, PIN bouncer, AOD or dream is covering/hiding the status bar. */
    private val hideRow = MutableStateFlow(false)
    /** Shade or Quick Settings is open, so stock header icons should draw. */
    private val shadeExpanded = MutableStateFlow(false)
    private val wifiNetwork = MutableStateFlow<Network?>(null)
    private val manualRetry = MutableStateFlow(0)
    private var failedWifiNetwork: Network? = null

    private lateinit var source: StateSource
    private lateinit var appWindows: WindowManager
    private lateinit var displayManager: DisplayManager
    private lateinit var connectivity: ConnectivityManager
    private var row: RowView? = null
    private var rowWindows: WindowManager? = null
    private var rowIsA11y = false
    private var drawJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        source = StateSource(this)
        appWindows = getSystemService(WindowManager::class.java)
        displayManager = getSystemService(DisplayManager::class.java)
        connectivity = getSystemService(ConnectivityManager::class.java)
        startForeground(1, notification(Shell.state.value))
        updateDeviceState()
        registerReceiver(
            lockReceiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_USER_PRESENT)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
            },
            Context.RECEIVER_EXPORTED,
        )
        displayManager.registerDisplayListener(displayListener, Handler(Looper.getMainLooper()))
        connectivity.registerNetworkCallback(
            NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(),
            wifiCallback,
        )
        scope.launch {
            Shell.state.collect {
                if (it is Shell.State.Ready) failedWifiNetwork = null
                getSystemService(NotificationManager::class.java).notify(1, notification(it))
            }
        }
        scope.launch {
            // After a reboot, Shizuku may be started later by the user.
            Shell.state.collectLatest {
                while (it == Shell.State.NotRunning) {
                    if (getSystemService(PowerManager::class.java).isInteractive) Shell.ask(this@RowService)
                    delay(20_000)
                }
            }
        }
        scope.launch {
            // Auto-start via local Wireless Debugging as soon as we're on a trusted Wi-Fi network.
            combine(Shell.state, wifiNetwork, manualRetry) { shell, wifi, _ -> shell to wifi }
                .collectLatest { (shell, wifi) ->
                    if (shell != Shell.State.NotRunning) return@collectLatest
                    if (wifi == null || !AdbClient.isPaired(this@RowService)) return@collectLatest
                    if (wifi == failedWifiNetwork) return@collectLatest
                    val ok = AdbClient.startShellHelper(this@RowService)
                    if (!ok && Shell.state.value == Shell.State.NotRunning) {
                        failedWifiNetwork = wifi
                    }
                }
        }
        scope.launch {
            combine(
                app.options.choices,
                Shell.state,
                BarOverlayService.instance,
                combine(locked, screenOn, configuration, ::DeviceState),
                combine(blocked, hideRow, shadeExpanded, ::VisualState),
                ::Wanted,
            ).distinctUntilChanged()
                .collectLatest { apply(it) }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        source.restart()
        if (intent?.action == ACTION_RECONNECT) {
            failedWifiNetwork = null
            manualRetry.value++
        }
        return START_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        configuration.value++
    }

    override fun onDestroy() {
        scope.cancel()
        unregisterReceiver(lockReceiver)
        displayManager.unregisterDisplayListener(displayListener)
        runCatching { connectivity.unregisterNetworkCallback(wifiCallback) }
        (Shell.state.value as? Shell.State.Ready)?.let { ready ->
            runCatching { ready.shell.setDisabled(0) }
            runCatching { ready.shell.watchAppearance(null, null) }
        }
        removeRow()
        super.onDestroy()
    }

    private data class DeviceState(val locked: Boolean, val screenOn: Boolean, val configuration: Int)
    private data class VisualState(val blocked: Boolean, val hideRow: Boolean, val shadeExpanded: Boolean)
    private data class Wanted(
        val choices: Choices,
        val shell: Shell.State,
        val a11y: BarOverlayService?,
        val device: DeviceState,
        val visual: VisualState,
    )

    private suspend fun apply(w: Wanted) {
        val shell = (w.shell as? Shell.State.Ready)?.shell
        if (shell == null) {
            // Our hold on the stock icons went with the shell process, so they're back.
            removeRow()
            return
        }

        val useA11y = w.a11y != null
        val canDraw = useA11y || Settings.canDrawOverlays(this)

        // If switching window host type (accessibility <-> app overlay), tear down the old window first.
        if (row != null && rowIsA11y != useA11y) removeRow()

        if (useA11y) {
            val hostWindows = w.a11y.getSystemService(WindowManager::class.java)
            val needsRow = w.choices.needsRow
            val visibleNow = needsRow && w.device.screenOn && !w.visual.hideRow
            val flags = when {
                w.visual.shadeExpanded -> w.choices.disableFlags and Choices.DISABLE_SYSTEM_INFO.inv()
                else -> w.choices.disableFlags
            }
            try {
                if (needsRow) {
                    val wasAttached = row != null
                    if (!visibleNow) row?.fadeOut()
                    placeRow(shell, w.choices, hostWindows, isA11y = true)
                    withContext(Dispatchers.IO) { shell.setDisabled(flags) }
                    if (visibleNow) row?.fadeIn(immediate = wasAttached)
                } else {
                    withContext(Dispatchers.IO) { shell.setDisabled(flags) }
                    removeRow()
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                Log.w(TAG, "could not update the status bar", e)
                removeRow()
            }
            return
        }

        // Fallback mode (TYPE_APPLICATION_OVERLAY): unlocked only, yields to Settings.
        val showRow = w.choices.needsRow && !w.device.locked && w.device.screenOn && canDraw && !w.visual.hideRow
        val flags = when {
            w.device.locked -> 0
            showRow && !w.visual.blocked -> w.choices.disableFlags
            else -> w.choices.disableFlags and Choices.DISABLE_SYSTEM_INFO.inv()
        }
        try {
            if (showRow) {
                if (w.visual.blocked) row?.fadeOut()
                placeRow(shell, w.choices, appWindows, isA11y = false)
                withContext(Dispatchers.IO) { shell.setDisabled(flags) }
                if (!w.visual.blocked) row?.fadeIn()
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

    private suspend fun placeRow(shell: IShell, choices: Choices, wm: WindowManager, isA11y: Boolean) {
        val metrics = wm.maximumWindowMetrics
        val bounds = metrics.bounds
        val cutout = metrics.windowInsets.displayCutout
        val statusBar = metrics.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top
        val area = withContext(Dispatchers.IO) {
            runCatching { Dumps.barArea(shell.dumpInsets(), display().rotation, bounds.width(), cutout != null) }.getOrNull()
        } ?: Dumps.BarArea(endInset = px(20f), height = statusBar)

        val baseFlags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            if (isA11y) WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE else 0

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            area.height,
            if (isA11y) {
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
            } else {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            },
            baseFlags,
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
            if (!isA11y) params.flags = touchFlags(params.flags, existing.barShown)
            wm.updateViewLayout(existing, params)
        } else {
            val view = RowView(this)
            if (!isA11y) {
                // Only TYPE_APPLICATION_OVERLAY (below TYPE_STATUS_BAR) receives status bar insets.
                // For TYPE_ACCESSIBILITY_OVERLAY (above TYPE_STATUS_BAR), statusBarVisible comes via IAppearanceCallback.
                view.setOnApplyWindowInsetsListener { _, insets ->
                    setBarShown(insets.isVisible(WindowInsets.Type.statusBars()))
                    insets
                }
            }
            source.start()
            // Sticky broadcasts and network callbacks report the current state within a moment.
            delay(100)
            view.show(source.state.value, choices)
            wm.addView(view, params)
            row = view
            rowWindows = wm
            rowIsA11y = isA11y
        }
        drawJob?.cancel()
        drawJob = scope.launch { source.state.collect { row?.show(it, choices) } }

        val right = bounds.width() - params.x
        val sampled = Rect((right - px(120f)).coerceAtLeast(0), 0, right, area.height)
        withContext(Dispatchers.IO) { shell.watchAppearance(sampled, appearance) }
    }

    /**
     * Follows the status bar out of the way when an app goes full screen. The row's own window stays visible, because
     * Android stops telling hidden windows about the bar.
     */
    private fun setBarShown(shown: Boolean) {
        val view = row ?: return
        view.setBarShown(shown)
        if (rowIsA11y) return
        val wm = rowWindows ?: return
        val params = view.layoutParams as WindowManager.LayoutParams
        val flags = touchFlags(params.flags, shown)
        if (flags != params.flags) {
            params.flags = flags
            wm.updateViewLayout(view, params)
        }
    }

    /** For TYPE_APPLICATION_OVERLAY, FLAG_NOT_TOUCHABLE fades to 80%, so it's only set while nothing is drawn. */
    private fun touchFlags(flags: Int, barShown: Boolean): Int {
        val notTouchable = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        return if (barShown) flags and notTouchable.inv() else flags or notTouchable
    }

    private val appearance = object : IAppearanceCallback.Stub() {
        override fun onAppearance(
            darkIcons: Boolean,
            rowBlocked: Boolean,
            hide: Boolean,
            shade: Boolean,
            statusBarVisible: Boolean,
        ) {
            scope.launch {
                row?.setDarkIcons(darkIcons)
                if (rowIsA11y) row?.setBarShown(statusBarVisible)
                blocked.value = rowBlocked
                hideRow.value = hide
                shadeExpanded.value = shade
            }
        }

        override fun onChip(shown: Boolean) {
            scope.launch { row?.setChipShown(shown) }
        }
    }

    private fun removeRow() {
        drawJob?.cancel()
        source.stop()
        blocked.value = false
        hideRow.value = false
        shadeExpanded.value = false
        val view = row
        val wm = rowWindows
        if (view != null && wm != null) runCatching { wm.removeView(view) }
        row = null
        rowWindows = null
        rowIsA11y = false
    }

    private val lockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = updateDeviceState()
    }

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) {
            if (displayId == Display.DEFAULT_DISPLAY) updateDeviceState()
        }
    }

    private val wifiCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            wifiNetwork.value = network
        }

        override fun onLost(network: Network) {
            if (wifiNetwork.value == network) wifiNetwork.value = null
        }
    }

    private fun updateDeviceState() {
        locked.value = getSystemService(KeyguardManager::class.java).isKeyguardLocked
        val interactive = getSystemService(PowerManager::class.java).isInteractive
        val on = display().state == Display.STATE_ON
        screenOn.value = interactive && on
    }

    private fun display() = displayManager.getDisplay(Display.DEFAULT_DISPLAY)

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
        private const val ACTION_RECONNECT = "app.baricons.RECONNECT"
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

        /** Asks [RowService] to retry Wireless ADB auto-start right away. */
        fun reconnectNow(context: Context) {
            if (!context.app.options.choices.value.needsService) return
            val intent = Intent(context, RowService::class.java).setAction(ACTION_RECONNECT)
            runCatching { context.startForegroundService(intent) }
        }
    }
}
