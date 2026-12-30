package app.baricons

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.baricons.row.RowService

/** Brings the row back after a reboot or an app update. It then waits for Shizuku to start. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            RowService.sync(context)
        }
    }
}
