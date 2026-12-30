package app.baricons.shell

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Bundle

/**
 * Receives the [IShell] binder from [ShellMain] running as UID 2000 `shell`.
 * Protected in the manifest by `android.permission.STATUS_BAR` so only `shell`/`system` can call it.
 */
class ShellBridgeProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (method == METHOD_ATTACH) {
            val binder = extras?.getBinder(EXTRA_SHELL) ?: return null
            Shell.onDirectShell(binder)
            return Bundle.EMPTY
        }
        return null
    }

    override fun query(u: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    companion object {
        const val METHOD_ATTACH = "attach"
        const val EXTRA_SHELL = "shell"
    }
}
