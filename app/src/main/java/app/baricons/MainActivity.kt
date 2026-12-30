package app.baricons

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import app.baricons.adb.AdbClient
import app.baricons.adb.PairingService
import app.baricons.row.BarOverlayService
import app.baricons.row.RowService
import app.baricons.shell.Shell
import app.baricons.ui.BarIconsTheme
import app.baricons.ui.HomeActions
import app.baricons.ui.HomeScreen
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private var canWrite by mutableStateOf(false)
    private var isPaired by mutableStateOf(false)
    private var missing by mutableStateOf(emptyList<String>())
    private var pairError by mutableStateOf<String?>(null)
    private var connectingAdb by mutableStateOf(false)

    private val askPermissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        refresh()
        RowService.sync(this)
    }

    private var pendingStartPairing = false
    private val askPairingPermissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (pendingStartPairing) {
            pendingStartPairing = false
            launchPairing()
        }
    }

    private fun launchPairing() {
        pairError = null
        startForegroundService(Intent(this, PairingService::class.java))
        runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val actions = HomeActions(
            allowShizuku = Shell::requestPermission,
            openShizuku = {
                packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")?.let(::startActivity)
            },
            startPairing = {
                val needed = listOf(
                    Manifest.permission.POST_NOTIFICATIONS,
                    "android.permission.ACCESS_LOCAL_NETWORK",
                ).filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
                if (needed.isNotEmpty()) {
                    pendingStartPairing = true
                    askPairingPermissions.launch(needed.toTypedArray())
                } else {
                    launchPairing()
                }
            },
            pairManually = { port, code ->
                pairError = null
                lifecycleScope.launch {
                    val res = AdbClient.pair(this@MainActivity, "127.0.0.1", port, code)
                    if (res.isSuccess) {
                        isPaired = true
                        connectingAdb = true
                        AdbClient.startShellHelper(this@MainActivity, enableWifiAdbIfNeeded = true)
                        connectingAdb = false
                        refresh()
                    } else {
                        pairError = res.exceptionOrNull()?.message ?: "Pairing failed"
                    }
                }
            },
            reconnectAdb = {
                lifecycleScope.launch {
                    connectingAdb = true
                    AdbClient.startShellHelper(this@MainActivity, enableWifiAdbIfNeeded = true)
                    RowService.reconnectNow(this@MainActivity)
                    connectingAdb = false
                    refresh()
                }
            },
            enableLockScreenOverlay = {
                if (app.options.canWriteSettings()) {
                    BarOverlayService.setEnabled(this, true)
                } else {
                    runCatching { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                }
            },
            setHidden = { icon, hidden -> change { setHidden(icon, hidden) } },
            setClockSeconds = { change { setClockSeconds(it) } },
            setHideClock = { change { setHideClock(it) } },
            setHideNotificationIcons = { change { setHideNotificationIcons(it) } },
            setNudge = { x, y -> change { setNudge(x, y) } },
            allowRowPermissions = { askPermissions.launch(missing.toTypedArray()) },
            reset = { change { reset() } },
        )
        setContent {
            val choices by app.options.choices.collectAsStateWithLifecycle()
            val shell by Shell.state.collectAsStateWithLifecycle()
            val a11y by BarOverlayService.instance.collectAsStateWithLifecycle()
            val pairStatus by PairingService.status.collectAsStateWithLifecycle()
            BarIconsTheme {
                HomeScreen(
                    choices = choices,
                    shell = shell,
                    canWrite = canWrite || (shell is Shell.State.Ready && app.options.canWriteSettings()),
                    isPaired = isPaired || pairStatus is PairingService.Status.Paired,
                    lockScreenReady = a11y != null,
                    connectingAdb = connectingAdb,
                    pairError = pairError,
                    rowPermissionsMissing = missing.isNotEmpty(),
                    actions = actions,
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
        RowService.sync(this)
    }

    private fun change(block: Options.() -> Unit) {
        val hadRow = app.options.choices.value.needsRow
        app.options.block()
        if (app.options.choices.value.needsRow && app.options.canWriteSettings() && BarOverlayService.instance.value == null) {
            BarOverlayService.setEnabled(this, true)
        }
        RowService.sync(this)
        refresh()
        // Ask right away: without these, turning the row on would drop the signal and Bluetooth icons too.
        if (!hadRow && app.options.choices.value.needsRow && missing.isNotEmpty()) {
            askPermissions.launch(missing.toTypedArray())
        }
    }

    private fun refresh() {
        app.options.refresh()
        canWrite = app.options.canWriteSettings()
        isPaired = AdbClient.isPaired(this)
        val hidden = app.options.choices.value.hidden
        // Only ask for what the row will actually draw.
        missing = buildList {
            if (Icon.MOBILE !in hidden) add(Manifest.permission.READ_PHONE_STATE)
            if (Icon.BLUETOOTH !in hidden) add(Manifest.permission.BLUETOOTH_CONNECT)
        }.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
    }
}
