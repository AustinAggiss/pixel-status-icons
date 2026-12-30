package app.baricons.shell;

import android.graphics.Rect;
import app.baricons.shell.IAppearanceCallback;

/** Runs as the shell user, started by Shizuku. */
interface IShell {
    /** Ties the helper's life to the app's: when client dies, the helper exits and the stock icons return. */
    void attach(IBinder client) = 6;

    /** Reserved transaction code Shizuku uses to stop the service. */
    void destroy() = 16777114;

    /** Grants this app WRITE_SECURE_SETTINGS and the overlay app-op. Returns an error message, or null. */
    String grantPermissions() = 1;

    /** StatusBarManager.DISABLE_* flags to hold. Released automatically if this app or service dies. */
    void setDisabled(int flags) = 2;

    /** SystemUI's dump of where status bar content may be placed. */
    String dumpInsets() = 3;

    /** Reports how the app on screen affects the row in the given area, now and on changes. Null stops. */
    void watchAppearance(in Rect area, IAppearanceCallback callback) = 4;

    /** Reads a setting ordinary apps may not. Null if unset. */
    String getSetting(String namespace, String key) = 5;
}
