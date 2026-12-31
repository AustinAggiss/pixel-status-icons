package app.baricons.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.baricons.BuildConfig
import app.baricons.Choices
import app.baricons.Icon
import app.baricons.shell.Shell

class HomeActions(
    val allowShizuku: () -> Unit,
    val openShizuku: () -> Unit,
    val startPairing: () -> Unit,
    val pairManually: (port: Int, code: String) -> Unit,
    val reconnectAdb: () -> Unit,
    val enableLockScreenOverlay: () -> Unit,
    val setHidden: (Icon, Boolean) -> Unit,
    val setClockSeconds: (Boolean) -> Unit,
    val setHideClock: (Boolean) -> Unit,
    val setHideNotificationIcons: (Boolean) -> Unit,
    val setNudge: (Float, Float) -> Unit,
    val allowRowPermissions: () -> Unit,
    val reset: () -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    choices: Choices,
    shell: Shell.State,
    canWrite: Boolean,
    isPaired: Boolean,
    lockScreenReady: Boolean,
    connectingAdb: Boolean,
    pairError: String?,
    rowPermissionsMissing: Boolean,
    actions: HomeActions,
) {
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val connected = shell is Shell.State.Ready
    var showManualPair by remember { mutableStateOf(false) }

    if (showManualPair) {
        ManualPairDialog(
            error = pairError,
            onDismiss = { showManualPair = false },
            onPair = { port, code ->
                actions.pairManually(port, code)
                showManualPair = false
            },
        )
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = { LargeTopAppBar(title = { Text("Pixel Status Icons") }, scrollBehavior = scroll) },
    ) { insets ->
        LazyColumn(
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp,
                top = insets.calculateTopPadding(), bottom = insets.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (!connected) item { AccessCard(shell, canWrite, isPaired, connectingAdb, actions) }
            if (choices.needsRow && connected && !lockScreenReady) {
                item {
                    Notice(
                        "Enable lock screen & Settings support",
                        "Turns on Pixel Status Icons' overlay service so your customised icons also appear on the lock screen and in Settings.",
                        "Enable", actions.enableLockScreenOverlay,
                    )
                }
            }
            if (choices.needsRow && connected && rowPermissionsMissing) {
                item {
                    Notice(
                        "Mobile signal and Bluetooth need permission",
                        "The replacement row can't show them until you allow it.",
                        "Allow", actions.allowRowPermissions,
                    )
                }
            }

            section("Icons", "Switch an icon off to hide it. These persist natively across reboots.")
            val direct = Icon.entries.filter { it.direct }
            items(direct.size) { i ->
                val icon = direct[i]
                Toggle(icon.label, icon !in choices.hidden, canWrite, i, direct.size) { actions.setHidden(icon, !it) }
            }

            section(
                "More icons",
                "Android 17 has no persistent setting for these. Changing one swaps the whole group for a matching " +
                    "row drawn by this app — including on the lock screen and in Settings.",
            )
            val replaced = Icon.entries.filter { !it.direct }
            items(replaced.size) { i ->
                val icon = replaced[i]
                Toggle(
                    icon.label, icon !in choices.hidden, connected, i, replaced.size,
                    note = if (icon.stockHidden) "Off on a stock Pixel" else null,
                ) { actions.setHidden(icon, !it) }
            }

            if (choices.needsRow) {
                section("Row position", "Fine-tune where the replacement row sits.")
                item { Nudge("Left and right", choices.nudgeX, 0, 2) { actions.setNudge(-it, choices.nudgeY) } }
                item { Nudge("Up and down", choices.nudgeY, 1, 2) { actions.setNudge(choices.nudgeX, it) } }
            }

            section("Clock and notifications", null)
            item { Toggle("Show seconds", choices.clockSeconds, canWrite, 0, 3, onChange = actions.setClockSeconds) }
            item { Toggle("Clock", !choices.hideClock, connected, 1, 3) { actions.setHideClock(!it) } }
            item {
                Toggle("Notification icons", !choices.hideNotificationIcons, connected, 2, 3) {
                    actions.setHideNotificationIcons(!it)
                }
            }

            section(
                "Auto-start after reboot",
                "Pair once with Wireless Debugging so Pixel Status Icons reconnects automatically after every reboot on " +
                    "trusted Wi-Fi — no need to manually start Shizuku.",
            )
            item {
                AutoStartCard(
                    isPaired = isPaired,
                    connected = connected,
                    connecting = connectingAdb,
                    pairError = pairError,
                    onPairNotification = actions.startPairing,
                    onPairManual = { showManualPair = true },
                    onReconnect = actions.reconnectAdb,
                )
            }

            item {
                TextButton(onClick = actions.reset, modifier = Modifier.padding(top = 16.dp)) {
                    Text("Reset everything to stock")
                }
            }
        }
    }
}

@Composable
private fun AutoStartCard(
    isPaired: Boolean,
    connected: Boolean,
    connecting: Boolean,
    pairError: String?,
    onPairNotification: () -> Unit,
    onPairManual: () -> Unit,
    onReconnect: () -> Unit,
) {
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                if (isPaired) "Paired for auto-start" else "Not paired yet",
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                if (isPaired) {
                    "After a reboot, Pixel Status Icons briefly enables Wireless Debugging on trusted Wi-Fi, starts its " +
                        "helper, and turns Wireless Debugging back off."
                } else {
                    "Tap Pair, open Wireless debugging > Pair device with pairing code, and type the 6-digit code " +
                        "into the Pixel Status Icons notification."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            pairError?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (isPaired) {
                    if (!connected) {
                        Button(onClick = onReconnect, enabled = !connecting) {
                            Text(if (connecting) "Connecting…" else "Reconnect now")
                        }
                    }
                    OutlinedButton(onClick = onPairNotification) { Text("Re-pair") }
                } else {
                    Button(onClick = onPairNotification) { Text("Pair via notification") }
                    OutlinedButton(onClick = onPairManual) { Text("Enter code") }
                }
            }
        }
    }
}

@Composable
private fun ManualPairDialog(error: String?, onDismiss: () -> Unit, onPair: (Int, String) -> Unit) {
    var port by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Pair with Wireless Debugging") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("In Developer options > Wireless debugging > Pair device with pairing code, copy the port and 6-digit code.")
                OutlinedTextField(
                    value = port, onValueChange = { port = it.filter(Char::isDigit) },
                    label = { Text("Port (e.g. 37123)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                )
                OutlinedTextField(
                    value = code, onValueChange = { code = it.filter(Char::isDigit).take(6) },
                    label = { Text("6-digit pairing code") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                )
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            val p = port.toIntOrNull()
            Button(
                enabled = p != null && p in 1..65535 && code.length == 6,
                onClick = { onPair(p!!, code) },
            ) { Text("Pair") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun AccessCard(
    shell: Shell.State,
    canWrite: Boolean,
    isPaired: Boolean,
    connectingAdb: Boolean,
    actions: HomeActions,
) = when {
    connectingAdb || shell == Shell.State.Connecting -> Notice("Connecting…", null, null) {}
    shell == Shell.State.NeedsPermission -> Notice(
        "Allow Shizuku access", "Pixel Status Icons uses it to change the status bar.", "Allow", actions.allowShizuku,
    )
    isPaired -> Notice(
        "Waiting to reconnect",
        "Connect to a trusted Wi-Fi network to auto-start, tap Reconnect below, or start Shizuku.",
        "Reconnect now", actions.reconnectAdb,
    )
    else -> Notice(
        "Not connected",
        if (canWrite) {
            "Wi-Fi, mobile, aeroplane, vibrate, mute and seconds still work. Pair Wireless Debugging below for " +
                "auto-start after reboot, or start Shizuku."
        } else {
            "Pair with Wireless Debugging below (one-time setup, auto-starts after reboot) or start Shizuku. " +
                "For the first group alone over adb:\n" +
                "adb shell pm grant ${BuildConfig.APPLICATION_ID} android.permission.WRITE_SECURE_SETTINGS"
        },
        "Pair Wireless Debugging", actions.startPairing,
        secondaryButton = "Open Shizuku", onSecondaryClick = actions.openShizuku,
    )
}

@Composable
private fun Notice(
    title: String,
    body: String?,
    button: String?,
    onClick: () -> Unit = {},
    secondaryButton: String? = null,
    onSecondaryClick: (() -> Unit)? = null,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        shape = RoundedCornerShape(24.dp),
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            body?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            if (button != null || secondaryButton != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    button?.let { Button(onClick = onClick) { Text(it) } }
                    if (secondaryButton != null && onSecondaryClick != null) {
                        OutlinedButton(onClick = onSecondaryClick) { Text(secondaryButton) }
                    }
                }
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.section(title: String, body: String?) = item {
    Column(Modifier.padding(start = 4.dp, end = 4.dp, top = 20.dp, bottom = 8.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        body?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Rounds the outer corners of a run of rows so they read as one group. */
private fun groupShape(index: Int, count: Int): RoundedCornerShape {
    val top = if (index == 0) 20.dp else 4.dp
    val bottom = if (index == count - 1) 20.dp else 4.dp
    return RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
}

@Composable
private fun Toggle(
    label: String, on: Boolean, enabled: Boolean, index: Int, count: Int, note: String? = null, onChange: (Boolean) -> Unit,
) {
    Surface(shape = groupShape(index, count), color = MaterialTheme.colorScheme.surfaceContainer) {
        ListItem(
            headlineContent = { Text(label) },
            supportingContent = note?.let { { Text(it) } },
            trailingContent = { Switch(checked = on, onCheckedChange = null, enabled = enabled) },
            colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
            modifier = Modifier.toggleable(value = on, enabled = enabled, role = Role.Switch, onValueChange = onChange),
        )
    }
}

@Composable
private fun Nudge(label: String, value: Float, index: Int, count: Int, onChange: (Float) -> Unit) {
    Surface(shape = groupShape(index, count), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            // The horizontal value is stored as a distance from the right edge, so it's flipped to match the finger.
            val shown = if (index == 0) -value else value
            Slider(value = shown, onValueChange = onChange, valueRange = -12f..12f, steps = 47)
        }
    }
}
