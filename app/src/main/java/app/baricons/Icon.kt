package app.baricons

/**
 * Every status icon the app can hide, in the order Android 17 draws them (left to right).
 *
 * [direct] icons still have a setting SystemUI reads. For the others nothing short of root reaches SystemUI's own
 * icon, so changing one switches on the replacement row (see row/RowService).
 */
enum class Icon(
    val label: String,
    val direct: Boolean = false,
    /** Pixel never shows this one on the home screen or in apps, only in the shade. */
    val stockHidden: Boolean = false,
) {
    ALARM("Alarm", stockHidden = true),
    HEADSET("Wired headset"),
    DATA_SAVER("Data Saver"),
    VPN("VPN"),
    BLUETOOTH("Bluetooth"),
    MUTE("Mute", direct = true),
    VIBRATE("Vibrate", direct = true),
    DND("Do Not Disturb"),
    HOTSPOT("Hotspot"),
    MOBILE("Mobile signal", direct = true),
    WIFI("Wi-Fi", direct = true),
    AIRPLANE("Aeroplane mode", direct = true),
    BATTERY("Battery"),
}
