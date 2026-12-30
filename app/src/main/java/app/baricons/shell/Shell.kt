package app.baricons.shell

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Binder
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.os.RemoteException
import android.util.Log
import app.baricons.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import rikka.shizuku.Shizuku

/**
 * This app's connection to [ShellService], started either directly via our built-in Wireless ADB
 * client ([ShellMain]) or through Shizuku.
 */
object Shell {
    sealed interface State {
        /** Neither our Wireless ADB helper nor Shizuku is running yet. */
        data object NotRunning : State
        data object NeedsPermission : State
        data object Connecting : State
        data class Ready(val shell: IShell) : State
    }

    private val _state = MutableStateFlow<State>(State.NotRunning)
    val state: StateFlow<State> = _state

    private val args = Shizuku.UserServiceArgs(ComponentName(BuildConfig.APPLICATION_ID, ShellService::class.java.name))
        .daemon(false)
        .processNameSuffix("shell")
        .debuggable(BuildConfig.DEBUG)
        .version(BuildConfig.VERSION_CODE)

    private val client = Binder()

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            attachBinder(binder, fromShizuku = true)
        }

        override fun onServiceDisconnected(name: ComponentName) {
            // Only our helper died; Shizuku itself may be fine.
            _state.value = State.NotRunning
            if (Shizuku.pingBinder()) connect()
        }
    }

    /** Called by [ShellBridgeProvider] when [ShellMain] delivers its binder directly. */
    fun onDirectShell(binder: IBinder) {
        attachBinder(binder, fromShizuku = false)
    }

    @Synchronized
    private fun attachBinder(binder: IBinder, fromShizuku: Boolean) {
        val current = _state.value as? State.Ready
        if (current != null && current.shell.asBinder().pingBinder()) {
            // Already connected to a live helper; let the duplicate exit cleanly.
            runCatching { IShell.Stub.asInterface(binder).destroy() }
            return
        }
        val shell = IShell.Stub.asInterface(binder)
        try {
            shell.attach(client)
            if (!fromShizuku) {
                binder.linkToDeath(
                    {
                        if ((_state.value as? State.Ready)?.shell?.asBinder() === binder) {
                            _state.value = State.NotRunning
                        }
                    },
                    0,
                )
            }
            _state.value = State.Ready(shell)
        } catch (e: RemoteException) {
            Log.w("BarIcons", "helper died while connecting", e)
            _state.value = State.NotRunning
        }
    }

    /** Call once per process. */
    fun start() {
        Shizuku.addBinderReceivedListenerSticky { connect() }
        // The helper outlives Shizuku's server and works without it. onServiceDisconnected reports its own death.
        Shizuku.addBinderDeadListener { if (_state.value !is State.Ready) _state.value = State.NotRunning }
        Shizuku.addRequestPermissionResultListener { _, _ -> connect() }
    }

    /**
     * Asks Shizuku for its connection. Shizuku 13.6 should offer it to every app when it starts, but on Android 17 only
     * apps coming to the foreground get it. This is the request its own rish tool makes.
     */
    @SuppressLint("RestrictedApi")
    fun ask(context: Context) {
        val packageName = context.packageName
        val reply = object : Binder() {
            override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
                if (code != 1) return super.onTransact(code, data, reply, flags)
                val shizuku = data.readStrongBinder() ?: return true
                Handler(Looper.getMainLooper()).post {
                    if (!Shizuku.pingBinder()) Shizuku.onBinderReceived(shizuku, packageName)
                }
                return true
            }
        }
        context.sendBroadcast(
            Intent("rikka.shizuku.intent.action.REQUEST_BINDER")
                .setPackage("moe.shizuku.privileged.api")
                .putExtra("data", Bundle().apply { putBinder("binder", reply) }),
        )
    }

    fun requestPermission() {
        if (Shizuku.pingBinder()) Shizuku.requestPermission(0)
    }

    private fun connect() {
        if (_state.value is State.Ready || _state.value == State.Connecting) return
        try {
            if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                _state.value = State.NeedsPermission
                return
            }
            _state.value = State.Connecting
            Shizuku.bindUserService(args, connection)
        } catch (e: Exception) {
            Log.w("BarIcons", "Shizuku connection failed", e)
            _state.value = State.NotRunning
        }
    }
}
