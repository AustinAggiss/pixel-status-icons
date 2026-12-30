package app.baricons.adb

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.util.Log
import app.baricons.shell.Shell
import app.baricons.shell.ShellMain
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.security.PrivateKey
import java.security.cert.Certificate

/**
 * Local Wireless Debugging client (ADB over TLS) that can pair once with a 6-digit code and
 * automatically start [ShellMain] as the `shell` user (UID 2000) after every reboot.
 */
object AdbClient {
    private const val TAG = "BarIconsAdb"
    private const val ADB_WIFI_ENABLED = "adb_wifi_enabled"

    private val mutex = Mutex()
    @Volatile private var manager: Manager? = null
    @Volatile private var keyStore: AdbKeyStore? = null

    private fun store(context: Context): AdbKeyStore =
        keyStore ?: synchronized(this) {
            keyStore ?: AdbKeyStore(context.applicationContext).also { keyStore = it }
        }

    private fun mgr(context: Context): Manager =
        manager ?: synchronized(this) {
            manager ?: Manager(store(context)).also { manager = it }
        }

    fun isPaired(context: Context): Boolean = store(context).isPaired

    /** Pairs this app's persistent RSA key with Android's Wireless Debugging daemon. */
    suspend fun pair(context: Context, host: String, port: Int, code: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                runCatching {
                    val m = mgr(context)
                    val ok = m.pair(host, port, code.trim())
                    if (!ok) error("Pairing rejected by Wireless Debugging")
                    store(context).isPaired = true
                }
            }
        }

    /**
     * Connects to local Wireless Debugging over TLS (temporarily enabling `adb_wifi_enabled` if
     * WRITE_SECURE_SETTINGS is held) and spawns [ShellMain] detached as UID 2000 `shell`.
     *
     * Returns true once [Shell.state] reaches [Shell.State.Ready].
     */
    suspend fun startShellHelper(context: Context, enableWifiAdbIfNeeded: Boolean = true): Boolean =
        withContext(Dispatchers.IO) {
            if (Shell.state.value is Shell.State.Ready) return@withContext true
            if (!isPaired(context)) return@withContext false

            mutex.withLock {
                if (Shell.state.value is Shell.State.Ready) return@withLock true
                val appCtx = context.applicationContext
                val canWrite = appCtx.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) ==
                    PackageManager.PERMISSION_GRANTED
                val wasEnabled = Settings.Global.getInt(appCtx.contentResolver, ADB_WIFI_ENABLED, 0) != 0
                var weEnabled = false
                val m = mgr(appCtx)
                try {
                    if (!wasEnabled && enableWifiAdbIfNeeded && canWrite) {
                        Log.i(TAG, "Enabling Wireless Debugging briefly to start shell helper")
                        Settings.Global.putInt(appCtx.contentResolver, ADB_WIFI_ENABLED, 1)
                        weEnabled = true
                        // Give AdbDebuggingManager a moment to start the TLS listener and publish mDNS.
                        delay(800)
                    }
                    m.setHostAddress("127.0.0.1")
                    val connected = runCatching { m.connectTls(appCtx, 12_000L) }.getOrElse {
                        Log.w(TAG, "connectTls failed: ${it.message}")
                        false
                    }
                    if (!connected) return@withLock false

                    val apk = appCtx.applicationInfo.sourceDir
                    val mainClass = ShellMain::class.java.name
                    val cmd = "CLASSPATH=$apk nohup setsid app_process /system/bin $mainClass </dev/null >/dev/null 2>&1 & " +
                        "sleep 0.5; echo STARTED"
                    m.openStream("shell:$cmd").use { stream ->
                        val reader = stream.openInputStream().bufferedReader()
                        val deadline = System.currentTimeMillis() + 5_000L
                        while (System.currentTimeMillis() < deadline) {
                            val line = reader.readLine() ?: break
                            if (line.contains("STARTED")) break
                        }
                    }
                    runCatching { m.disconnect() }

                    // Wait for ShellMain to deliver its IShell binder via ShellBridgeProvider.
                    repeat(40) {
                        if (Shell.state.value is Shell.State.Ready) return@withLock true
                        delay(100)
                    }
                    Shell.state.value is Shell.State.Ready
                } catch (e: Exception) {
                    Log.w(TAG, "startShellHelper failed", e)
                    false
                } finally {
                    runCatching { m.disconnect() }
                    if (weEnabled) {
                        // ShellMain was spawned with setsid, so it survives disabling Wireless Debugging.
                        runCatching { Settings.Global.putInt(appCtx.contentResolver, ADB_WIFI_ENABLED, 0) }
                    }
                }
            }
        }

    private class Manager(store: AdbKeyStore) : AbsAdbConnectionManager() {
        private val pair = store.loadOrCreate()

        init {
            setApi(Build.VERSION.SDK_INT)
            setHostAddress("127.0.0.1")
        }

        override fun getPrivateKey(): PrivateKey = pair.first
        override fun getCertificate(): Certificate = pair.second
        override fun getDeviceName(): String = "BarIcons"
    }
}
