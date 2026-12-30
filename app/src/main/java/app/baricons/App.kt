package app.baricons

import android.app.Application
import app.baricons.row.BarOverlayService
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
        options = Options(this, scope)
        Shell.start()
        scope.launch {
            // One shell connection is enough: grant permissions and enable the lock-screen overlay service.
            Shell.state.filterIsInstance<Shell.State.Ready>().distinctUntilChanged().collect { ready ->
                withContext(Dispatchers.IO) { runCatching { ready.shell.grantPermissions() } }
                options.pull()
                if (options.choices.value.needsRow && options.canWriteSettings()) {
                    BarOverlayService.setEnabled(this@App, true)
                }
                RowService.sync(this@App)
            }
        }
    }
}

val android.content.Context.app: App get() = applicationContext as App
