package app.baricons.shell

/** Parsers for the system dumps the replacement row depends on. Pure, so they are unit-tested. */
object Dumps {
    private val region = Regex("""AppearanceRegion\{(.*?)bounds=\[(-?\d+),(-?\d+)]\[(-?\d+),(-?\d+)]""")
    private val darkIntensity = Regex("""mDarkIntensity:\s*([0-9.]+)""")
    private val statusBarInset = Regex("""InsetsSource\s+[^\n]*type=statusBars\b[^\n]*\bvisible=(true|false)""")

    /** Whether the status bar inset source is currently visible (false in full-screen/immersive apps). */
    fun statusBarVisible(displaysDump: String): Boolean? =
        statusBarInset.find(displaysDump)?.groupValues?.get(1)?.toBooleanStrictOrNull()

    /**
     * Whether the status bar shows dark icons at [x], from `dumpsys window displays`. This is the value SystemUI
     * itself uses. Null if the dump doesn't have it (for example while the lock screen is showing).
     */
    fun darkIconsAt(windowDump: String, x: Int): Boolean? {
        val lines = windowDump.lineSequence().dropWhile { "mLastStatusBarAppearanceRegions=" !in it }.drop(1)
            .takeWhile { "AppearanceRegion{" in it }
            .mapNotNull { region.find(it) }.toList()
        if (lines.isEmpty()) return null
        val hit = lines.firstOrNull { x in it.groupValues[2].toInt() until it.groupValues[4].toInt() } ?: lines.last()
        return "LIGHT_STATUS_BARS" in hit.groupValues[1]
    }

    /** Whether SystemUI's DarkIconDispatcher is currently tinting icons dark (used on the lock screen). */
    fun darkIconsFromDispatcher(dump: String): Boolean? {
        val intensity = darkIntensity.find(dump)?.groupValues?.get(1)?.toFloatOrNull() ?: return null
        return intensity > 0.5f
    }

    /** Whether the system is keeping the overlay titled [title] off screen, from `dumpsys window windows`. */
    fun overlayBlocked(windowsDump: String, title: String): Boolean {
        val lines = windowsDump.lineSequence().dropWhile { !("Window #" in it && " $title}:" in it) }.drop(1)
            .takeWhile { "Window #" !in it }
        // The line is only printed when some rule hides the window.
        return lines.any { "mPolicyVisibility=false" in it }
    }

    data class ShadeState(
        val keyguardShowing: Boolean,
        val shadeOrQsExpanded: Boolean,
        val bouncerShowing: Boolean,
        val dozing: Boolean,
        val dreaming: Boolean,
        val scrimOpaque: Boolean = false,
    ) {
        /** True whenever our overlay should not be drawn over SystemUI. */
        val hideRow: Boolean get() = shadeOrQsExpanded || bouncerShowing || dozing || dreaming || scrimOpaque
    }

    /**
     * Parses `NotificationShadeWindowState(...)` from SystemUI's NotificationShadeWindowControllerImpl dump.
     * Null if the line isn't present.
     */
    fun shadeState(dump: String): ShadeState? {
        val line = dump.lineSequence().firstOrNull { "NotificationShadeWindowState(" in it } ?: return null
        fun flag(name: String) = "$name=true" in line
        return ShadeState(
            keyguardShowing = flag("keyguardShowing"),
            shadeOrQsExpanded = flag("shadeOrQsExpanded") || flag("qsExpanded"),
            bouncerShowing = flag("bouncerShowing"),
            dozing = flag("dozing"),
            dreaming = flag("dreaming"),
            scrimOpaque = flag("isAnimatingGoneToAod"),
        )
    }

    /** SystemUI's `SystemEventAnimationState`, as far as the row cares. */
    enum class ChipState(
        /** The chip is over the status icons, or on its way there. */
        val covers: Boolean,
    ) { NONE(false), COVERING(true), LEAVING(false), DOT(false) }

    private val animationState = Regex("""Animation state: (\w+)""")

    private val scheduledEvent = Regex("""Scheduled event: (.*)""")

    /**
     * From SystemUI's SystemStatusAnimationSchedulerImpl dump. Null if it doesn't have it.
     *
     * A chip waits in the queue for 0.1 s before it animates. That counts as covering, or the row would leave too late,
     * unless SystemUI is going to skip the chip and show just the dot.
     */
    fun chipState(dump: String): ChipState? = when (animationState.find(dump)?.groupValues?.get(1)) {
        null -> null
        "AnimationQueued" -> {
            val event = scheduledEvent.find(dump)?.groupValues?.get(1)?.trim() ?: "null"
            if (event == "null" || "showAnimation=false" in event) ChipState.NONE else ChipState.COVERING
        }
        "AnimatingIn", "RunningChipAnim" -> ChipState.COVERING
        "AnimatingOut" -> ChipState.LEAVING
        "ShowingPersistentDot" -> ChipState.DOT
        else -> ChipState.NONE
    }

    private val cacheKey = Regex(
        """CacheKey\(rotation=(\d), displaySize=Rect\((-?\d+), (-?\d+) - (-?\d+), (-?\d+)\), displayCutout=(.*)\) -> """ +
            """Rect\((-?\d+), (-?\d+) - (-?\d+), (-?\d+)\)""",
    )

    data class BarArea(val endInset: Int, val height: Int)

    /**
     * Gap between the screen's right edge and the end of the status bar content, and the bar's height, from
     * SystemUI's StatusBarInsetsProvider dump.
     */
    fun barArea(insetsDump: String, rotation: Int, displayWidth: Int, hasCutout: Boolean): BarArea? {
        val rows = insetsDump.lineSequence().mapNotNull { cacheKey.find(it)?.groupValues }
            .filter { it[1].toInt() == rotation }.toList()
        val row = rows.lastOrNull { (it[6] != "null") == hasCutout } ?: rows.lastOrNull() ?: return null
        val inset = displayWidth - row[9].toInt()
        val height = row[10].toInt() - row[8].toInt()
        return if (inset in 0..displayWidth / 3 && height > 0) BarArea(inset, height) else null
    }
}
