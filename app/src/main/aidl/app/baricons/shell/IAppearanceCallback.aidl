package app.baricons.shell;

oneway interface IAppearanceCallback {
    /**
     * darkIcons: the app on screen wants dark status bar icons.
     * rowBlocked: it also hides all app overlays, the replacement row included (Settings does this).
     */
    void onAppearance(boolean darkIcons, boolean rowBlocked);
}
