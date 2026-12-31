package app.baricons.shell;

oneway interface IAppearanceCallback {
    /**
     * darkIcons: the app or lock screen wallpaper wants dark status bar icons.
     * rowBlocked: Android is hiding TYPE_APPLICATION_OVERLAY (Settings does this; unused for accessibility overlay).
     * hideRow: the notification shade, Quick Settings, PIN bouncer, AOD or dream is covering/hiding the bar.
     * shadeExpanded: the notification shade or Quick Settings is open (release DISABLE_SYSTEM_INFO so its header draws).
     * statusBarVisible: false when a full-screen/immersive app has hidden the status bar.
     */
    void onAppearance(boolean darkIcons, boolean rowBlocked, boolean hideRow, boolean shadeExpanded, boolean statusBarVisible);

    /** shown: SystemUI is showing its camera, microphone, location or charging chip where the row is. */
    void onChip(boolean shown);
}
