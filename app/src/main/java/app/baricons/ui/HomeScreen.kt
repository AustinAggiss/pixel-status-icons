package app.baricons.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.baricons.BuildConfig
import app.baricons.Choices
import app.baricons.Icon
import app.baricons.shell.Shell

class HomeActions(
    val allowShizuku: () -> Unit,
    val openShizuku: () -> Unit,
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
    rowPermissionsMissing: Boolean,
    actions: HomeActions,
) {
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val connected = shell is Shell.State.Ready
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = { LargeTopAppBar(title = { Text("Bar Icons") }, scrollBehavior = scroll) },
    ) { insets ->
        LazyColumn(
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp,
                top = insets.calculateTopPadding(), bottom = insets.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (!connected) item { AccessCard(shell, canWrite, actions) }
            if (choices.needsRow && connected && rowPermissionsMissing) {
                item {
                    Notice(
                        "Mobile signal and Bluetooth need permission",
                        "The replacement row can't show them until you allow it.",
                        "Allow", actions.allowRowPermissions,
                    )
                }
            }

            section("Icons", "Switch an icon off to hide it.")
            val direct = Icon.entries.filter { it.direct }
            items(direct.size) { i ->
                val icon = direct[i]
                Toggle(icon.label, icon !in choices.hidden, canWrite, i, direct.size) { actions.setHidden(icon, !it) }
            }

            section(
                "More icons",
                "Android 17 has no setting for these. Changing one swaps the whole group for a matching row drawn by " +
                    "this app, so Shizuku has to be running. The lock screen keeps the stock icons.",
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

            item {
                TextButton(onClick = actions.reset, modifier = Modifier.padding(top = 16.dp)) {
                    Text("Reset everything to stock")
                }
            }
        }
    }
}

@Composable
private fun AccessCard(shell: Shell.State, canWrite: Boolean, actions: HomeActions) = when (shell) {
    Shell.State.NeedsPermission -> Notice(
        "Allow Shizuku access", "Bar Icons uses it to change the status bar.", "Allow", actions.allowShizuku,
    )
    Shell.State.Connecting -> Notice("Connecting to Shizuku", null, null) {}
    else -> Notice(
        "Shizuku isn't running",
        if (canWrite) {
            "Wi-Fi, mobile, aeroplane, vibrate, mute and seconds still work. Start Shizuku for the rest."
        } else {
            "Start it, then come back here. Without Shizuku you can unlock the first group over adb:\n" +
                "adb shell pm grant ${BuildConfig.APPLICATION_ID} android.permission.WRITE_SECURE_SETTINGS"
        },
        "Open Shizuku", actions.openShizuku,
    )
}

@Composable
private fun Notice(title: String, body: String?, button: String?, onClick: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        shape = RoundedCornerShape(24.dp),
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            body?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            button?.let { Button(onClick = onClick) { Text(it) } }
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
