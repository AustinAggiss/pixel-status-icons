package app.baricons

import android.app.Application
import app.baricons.row.RowService
import app.baricons.shell.Shell
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class App : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    lateinit var options: Options
        private set

    override fun onCreate() {
        super.onCreate()
        // Shizuku's provider and the shell helper share this package; only the main process has a UI and settings.
        options = Options(this, scope)
        Shell.start()
        scope.launch {
            // One Shizuku approval is enough: use it to give the app the permissions it needs.
            Shell.state.filterIsInstance<Shell.State.Ready>().distinctUntilChanged().collect { ready ->
                withContext(Dispatchers.IO) { runCatching { ready.shell.grantPermissions() } }
                options.pull()
                RowService.sync(this@App)
            }
        }
    }
}

val android.content.Context.app: App get() = applicationContext as App
