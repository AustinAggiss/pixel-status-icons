package app.baricons.adb

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.app.Service
import android.content.Intent
import android.os.IBinder
import android.util.Log
import app.baricons.MainActivity
import app.baricons.R
import io.github.muntashirakon.adb.android.AdbMdns
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Watches for Android's Wireless Debugging pairing broadcast (`_adb-tls-pairing._tcp`) and shows
 * a notification with an inline 6-digit code box so the user can pair right from Developer Options.
 */
class PairingService : Service() {
    private val scope: CoroutineScope = MainScope()
    private var mdns: AdbMdns? = null
    @Volatile private var discoveredHost: String? = null
    @Volatile private var discoveredPort: Int = -1

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
        startForeground(NOTIF_ID, searchingNotification())
        _status.value = Status.Searching
        startMdns()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                _status.value = Status.Idle
                stopSelf()
            }
            ACTION_REPLY -> {
                val code = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(KEY_CODE)?.toString()?.trim()
                val port = intent.getIntExtra(EXTRA_PORT, discoveredPort)
                val host = intent.getStringExtra(EXTRA_HOST) ?: discoveredHost ?: "127.0.0.1"
                if (!code.isNullOrEmpty() && port > 0) {
                    pairNow(host, port, code)
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        mdns?.stop()
        mdns = null
        scope.cancel()
        super.onDestroy()
    }

    private fun startMdns() {
        mdns?.stop()
        mdns = AdbMdns(this, AdbMdns.SERVICE_TYPE_TLS_PAIRING) { hostAddress, port ->
            if (port > 0) {
                discoveredHost = hostAddress?.hostAddress ?: "127.0.0.1"
                discoveredPort = port
                Log.i(TAG, "Found Wireless Debugging pairing service on $discoveredHost:$port")
                _status.value = Status.Found(discoveredHost!!, port)
                notify(replyNotification(discoveredHost!!, port))
            }
        }.also { it.start() }
    }

    private fun pairNow(host: String, port: Int, code: String) {
        _status.value = Status.Pairing
        notify(simpleNotification("Pairing with Wireless Debugging…"))
        scope.launch(Dispatchers.IO) {
            val res = AdbClient.pair(this@PairingService, host, port, code)
            if (res.isSuccess) {
                notify(simpleNotification("Paired! Connecting…"))
                AdbClient.startShellHelper(this@PairingService, enableWifiAdbIfNeeded = false)
                _status.value = Status.Paired
                stopForeground(STOP_FOREGROUND_DETACH)
                notify(simpleNotification("Auto-start after reboot is ready"))
                stopSelf()
            } else {
                val msg = res.exceptionOrNull()?.message ?: "Wrong code or port expired"
                Log.w(TAG, "Pairing failed: $msg")
                _status.value = Status.Failed(msg)
                notify(replyNotification(host, port, "Pairing failed ($msg). Try again:"))
            }
        }
    }

    private fun ensureChannel() {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Wireless Debugging pairing", NotificationManager.IMPORTANCE_HIGH),
        )
    }

    private fun notify(n: Notification) {
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID, n)
    }

    private fun searchingNotification(): Notification {
        val stop = PendingIntent.getService(
            this, 1, Intent(this, PairingService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Waiting for pairing code")
            .setContentText("Open Wireless debugging and tap \"Pair device with pairing code\".")
            .addAction(Notification.Action.Builder(null, "Cancel", stop).build())
            .setOngoing(true)
            .build()
    }

    private fun replyNotification(host: String, port: Int, prompt: String = "Enter the 6-digit pairing code"): Notification {
        val replyIntent = Intent(this, PairingService::class.java).apply {
            action = ACTION_REPLY
            putExtra(EXTRA_HOST, host)
            putExtra(EXTRA_PORT, port)
        }
        val replyPi = PendingIntent.getService(
            this, 2, replyIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        )
        val input = RemoteInput.Builder(KEY_CODE).setLabel("6-digit pairing code").build()
        val action = Notification.Action.Builder(null, "Enter pairing code", replyPi)
            .addRemoteInput(input)
            .build()
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Pairing service found")
            .setContentText(prompt)
            .addAction(action)
            .setOngoing(true)
            .build()
    }

    private fun simpleNotification(text: String): Notification =
        Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Pixel Status Icons")
            .setContentText(text)
            .setContentIntent(
                PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE),
            )
            .build()

    sealed interface Status {
        data object Idle : Status
        data object Searching : Status
        data class Found(val host: String, val port: Int) : Status
        data object Pairing : Status
        data object Paired : Status
        data class Failed(val reason: String) : Status
    }

    companion object {
        private const val TAG = "BarIconsPair"
        private const val CHANNEL = "pairing"
        private const val NOTIF_ID = 2
        private const val ACTION_REPLY = "app.baricons.PAIR_REPLY"
        private const val ACTION_STOP = "app.baricons.PAIR_STOP"
        private const val KEY_CODE = "code"
        private const val EXTRA_HOST = "host"
        private const val EXTRA_PORT = "port"

        private val _status = MutableStateFlow<Status>(Status.Idle)
        val status: StateFlow<Status> = _status
    }
}
