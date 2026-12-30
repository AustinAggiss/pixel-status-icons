package app.baricons

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.baricons.row.RowService
import app.baricons.shell.Shell
import app.baricons.ui.BarIconsTheme
import app.baricons.ui.HomeActions
import app.baricons.ui.HomeScreen

class MainActivity : ComponentActivity() {
    private var canWrite by mutableStateOf(false)
    private var missing by mutableStateOf(emptyList<String>())

    private val askPermissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        refresh()
        RowService.sync(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val actions = HomeActions(
            allowShizuku = Shell::requestPermission,
            openShizuku = {
                packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")?.let(::startActivity)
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
            BarIconsTheme {
                HomeScreen(
                    choices = choices,
                    shell = shell,
                    // Shizuku grants this moments after connecting, so look again when that changes.
                    canWrite = canWrite || (shell is Shell.State.Ready && app.options.canWriteSettings()),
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
        val hidden = app.options.choices.value.hidden
        // Only ask for what the row will actually draw.
        missing = buildList {
            if (Icon.MOBILE !in hidden) add(Manifest.permission.READ_PHONE_STATE)
            if (Icon.BLUETOOTH !in hidden) add(Manifest.permission.BLUETOOTH_CONNECT)
        }.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
    }
}
