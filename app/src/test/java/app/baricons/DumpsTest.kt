package app.baricons

import app.baricons.shell.Dumps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Samples are copied from an Android 17 QPR2 image (CE4A.260930.018). */
class DumpsTest {
    private fun window(vararg regions: String) =
        "    mSomething=1\n    mLastStatusBarAppearanceRegions=\n" + regions.joinToString("") { "      $it\n" } +
            "    mLastLetterboxDetails=\n    mStatusBarBackgroundWindows=\n"

    @Test fun `light app wants dark icons`() =
        assertEquals(true, Dumps.darkIconsAt(window("AppearanceRegion{LIGHT_STATUS_BARS bounds=[0,0][1344,2992]}"), 1200))

    @Test fun `launcher wants light icons`() =
        assertEquals(false, Dumps.darkIconsAt(window("AppearanceRegion{ bounds=[0,0][1344,2992]}"), 1200))

    @Test fun `split screen uses the app under the row`() {
        val dump = window(
            "AppearanceRegion{LIGHT_STATUS_BARS bounds=[0,0][1400,1344]}",
            "AppearanceRegion{ bounds=[1420,0][2992,1344]}",
        )
        assertEquals(true, Dumps.darkIconsAt(dump, 100))
        assertEquals(false, Dumps.darkIconsAt(dump, 2800))
    }

    @Test fun `unknown dump gives no answer`() = assertNull(Dumps.darkIconsAt("nothing here", 0))

    private fun windows(extra: String) = """
        |  Window #6 Window{6a0fe6 u0 Bar Icons row}:
        |    mAttrs={(72,0)(wrapx159) ty=APPLICATION_OVERLAY fmt=TRANSLUCENT
        |$extra    isVisible=true
        |  Window #7 Window{78d583a u0 ShellDropTarget}:
        |    mPolicyVisibility=false mAppOpVisibility=true
    """.trimMargin()

    @Test fun `row is blocked only by its own entry`() {
        assertEquals(false, Dumps.overlayBlocked(windows(""), "Bar Icons row"))
        assertEquals(
            true,
            Dumps.overlayBlocked(
                windows("    mPolicyVisibility=false mIsForceHiddenNonSystemOverlayWindow=true\n"), "Bar Icons row",
            ),
        )
        assertEquals(false, Dumps.overlayBlocked("", "Bar Icons row"))
    }

    private val insets = """
        |    CacheKey(rotation=0, displaySize=Rect(0, 0 - 1344, 2992), displayCutout=null) -> Rect(0, 0 - 1284, 156)
        |    CacheKey(rotation=1, displaySize=Rect(0, 0 - 1344, 2992), displayCutout=null) -> Rect(0, 0 - 2932, 156)
        |    CacheKey(rotation=0, displaySize=Rect(0, 0 - 1344, 2992), displayCutout=DisplayCutout{insets=Rect(0, 159 - 0, 0) boundingRect={Bounds=[Rect(0, 0 - 0, 0), Rect(615, 0 - 730, 159)]} sideOverrides={}}) -> Rect(0, 0 - 1284, 159)
    """.trimMargin()

    @Test fun `portrait with a cutout`() =
        assertEquals(Dumps.BarArea(60, 159), Dumps.barArea(insets, 0, 1344, hasCutout = true))

    @Test fun `landscape falls back to the entry it has`() =
        assertEquals(Dumps.BarArea(60, 156), Dumps.barArea(insets, 1, 2992, hasCutout = true))

    @Test fun `missing rotation gives nothing`() = assertNull(Dumps.barArea(insets, 2, 1344, true))

    @Test fun `parses NotificationShadeWindowState for lock screen, shade, bouncer, and doze`() {
        val lock = "NotificationShadeWindowState(keyguardShowing=true, shadeOrQsExpanded=false, bouncerShowing=false, qsExpanded=false, dozing=false, dreaming=false)"
        assertEquals(Dumps.ShadeState(true, false, false, false, false), Dumps.shadeState(lock))
        assertEquals(false, Dumps.shadeState(lock)!!.hideRow)

        val shade = "NotificationShadeWindowState(keyguardShowing=false, shadeOrQsExpanded=true, bouncerShowing=false, qsExpanded=false, dozing=false, dreaming=false)"
        assertEquals(true, Dumps.shadeState(shade)!!.shadeOrQsExpanded)
        assertEquals(true, Dumps.shadeState(shade)!!.hideRow)

        val bouncer = "NotificationShadeWindowState(keyguardShowing=true, shadeOrQsExpanded=false, bouncerShowing=true, qsExpanded=false, dozing=false, dreaming=false)"
        assertEquals(true, Dumps.shadeState(bouncer)!!.hideRow)
        assertEquals(false, Dumps.shadeState(bouncer)!!.shadeOrQsExpanded)

        val aodAnim = "NotificationShadeWindowState(keyguardShowing=true, shadeOrQsExpanded=false, bouncerShowing=false, isAnimatingGoneToAod=true, dozing=false, dreaming=false)"
        assertEquals(true, Dumps.shadeState(aodAnim)!!.hideRow)
    }

    @Test fun `the row makes way only while the chip is wide`() {
        fun covers(state: String) =
            Dumps.chipState("Scheduled event: null\nHas persistent privacy dot: true\nAnimation state: $state\nListeners:")?.covers
        assertEquals(
            listOf(false, false, true, true, false, false),
            listOf("Idle", "AnimationQueued", "AnimatingIn", "RunningChipAnim", "AnimatingOut", "ShowingPersistentDot")
                .map(::covers),
        )
        assertNull(Dumps.chipState("nothing"))
    }

    @Test fun `the row leaves as soon as a chip is queued, but stays for a dot on its own`() {
        fun covers(event: String) = Dumps.chipState("Scheduled event: $event\nAnimation state: AnimationQueued\n")!!.covers
        assertEquals(true, covers("PrivacyEvent(forceVisible=true, privacyItems=[], showAnimation=true)"))
        assertEquals(true, covers("BatteryEvent"))
        assertEquals(false, covers("PrivacyEvent(forceVisible=true, privacyItems=[], showAnimation=false)"))
        assertEquals(false, covers("null"))
    }

    @Test fun `parses DarkIconDispatcher intensity`() {
        assertEquals(false, Dumps.darkIconsFromDispatcher("  mDarkIntensity: 0.0f\n"))
        assertEquals(true, Dumps.darkIconsFromDispatcher("  mDarkIntensity: 1.0f\n"))
        assertNull(Dumps.darkIconsFromDispatcher("nothing"))
    }

    @Test fun `parses statusBars inset visibility`() {
        assertEquals(
            true,
            Dumps.statusBarVisible("  InsetsSource id=71680000 type=statusBars frame=[0,0][1344,159] visible=true flags= sideHint=TOP"),
        )
        assertEquals(
            false,
            Dumps.statusBarVisible("  InsetsSource id=71680000 type=statusBars frame=[0,0][1344,159] visible=false flags= sideHint=TOP"),
        )
        assertNull(Dumps.statusBarVisible("nothing"))
    }
}
