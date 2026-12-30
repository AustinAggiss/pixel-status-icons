package app.baricons.shell

/** Parsers for the two system dumps the replacement row depends on. Pure, so they are unit-tested. */
object Dumps {
    private val region = Regex("""AppearanceRegion\{(.*?)bounds=\[(-?\d+),(-?\d+)]\[(-?\d+),(-?\d+)]""")

    /**
     * Whether the status bar shows dark icons at [x], from `dumpsys window displays`. This is the value SystemUI
     * itself uses. Null if the dump doesn't have it.
     */
    fun darkIconsAt(windowDump: String, x: Int): Boolean? {
        val lines = windowDump.lineSequence().dropWhile { "mLastStatusBarAppearanceRegions=" !in it }.drop(1)
            .takeWhile { "AppearanceRegion{" in it }
            .mapNotNull { region.find(it) }.toList()
        if (lines.isEmpty()) return null
        val hit = lines.firstOrNull { x in it.groupValues[2].toInt() until it.groupValues[4].toInt() } ?: lines.last()
        return "LIGHT_STATUS_BARS" in hit.groupValues[1]
    }

    /** Whether the system is keeping the overlay titled [title] off screen, from `dumpsys window windows`. */
    fun overlayBlocked(windowsDump: String, title: String): Boolean {
        val lines = windowsDump.lineSequence().dropWhile { !("Window #" in it && " $title}:" in it) }.drop(1)
            .takeWhile { "Window #" !in it }
        // The line is only printed when some rule hides the window.
        return lines.any { "mPolicyVisibility=false" in it }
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
