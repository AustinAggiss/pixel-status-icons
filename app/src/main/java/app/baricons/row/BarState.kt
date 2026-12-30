package app.baricons.row

/** What the phone is doing right now, as far as status icons care. Null means "no such icon". */
data class BarState(
    val alarm: Boolean = false,
    val headset: Boolean = false,
    val dataSaver: Boolean = false,
    val vpn: Boolean = false,
    val bluetooth: Boolean = false,
    val mute: Boolean = false,
    val vibrate: Boolean = false,
    val dnd: Boolean = false,
    val hotspot: Boolean = false,
    val airplane: Boolean = false,
    val wifi: Wifi? = null,
    /** True when mobile data is what the phone is using, which is when the 5G/LTE label shows. */
    val onMobileData: Boolean = false,
    val sims: List<Sim> = emptyList(),
    /** Id of the SIM used for data. It gets the label. */
    val dataSim: Int = -1,
    val battery: Battery = Battery(),
)

/** [level] is 0..4. */
data class Wifi(val level: Int, val hasInternet: Boolean)

enum class NetworkType { G3, LTE, LTE_PLUS, G4, G4_PLUS, G5, G5_PLUS }

/** [level] is 0..4. */
data class Sim(val id: Int, val level: Int = 0, val type: NetworkType? = null)

data class Battery(
    val level: Int = 100,
    val charging: Boolean = false,
    val saver: Boolean = false,
    /** Charging held at a limit to protect the battery. */
    val protecting: Boolean = false,
)
