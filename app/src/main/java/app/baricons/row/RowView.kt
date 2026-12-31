package app.baricons.row

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.View
import android.view.animation.LinearInterpolator
import app.baricons.Choices
import app.baricons.Icon
import app.baricons.R
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Draws the status icons the way Android 17's SystemUI does. Sizes, spacing, colours and artwork come from its
 * source (SystemStatusIcons.kt, MobileIcon.kt, UnifiedBattery.kt in android17-qpr2-release).
 */
class RowView(context: Context) : View(context) {
    private val art = PhoneArt(context)
    private var parts: List<Part> = emptyList()
    private var state = BarState()
    private var choices = Choices()
    private var dark = false
    var barShown = true
        private set
    private var chipShown = false
    private var chipFade: ValueAnimator? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clear = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
        style = Paint.Style.FILL_AND_STROKE
        strokeWidth = 2f
    }
    private val tint get() = if (dark) Color.BLACK else Color.WHITE

    private val main = Handler(Looper.getMainLooper())
    private var wantVisible = false
    private val showNow = Runnable {
        if (wantVisible) {
            alpha = 1f
            invalidate()
        }
    }

    init {
        // Starts invisible, until the stock icons are out of the way.
        alpha = 0f
    }

    /** Shows the row after SystemUI's own fade takes the stock icons out. */
    fun fadeIn(immediate: Boolean = false) {
        wantVisible = true
        main.removeCallbacks(showNow)
        if (immediate) {
            alpha = 1f
            invalidate()
        } else if (alpha < 1f) {
            main.postDelayed(showNow, 150)
        }
    }

    fun fadeOut() {
        wantVisible = false
        main.removeCallbacks(showNow)
        alpha = 0f
    }

    fun show(state: BarState, choices: Choices) {
        if (state == this.state && choices == this.choices && parts.isNotEmpty()) return
        this.state = state
        this.choices = choices
        parts = visibleIcons(state, choices.hidden).flatMap(::partsFor)
        requestLayout()
        invalidate()
    }

    /** False while an app hides the status bar. */
    fun setBarShown(shown: Boolean) {
        if (shown == barShown) return
        barShown = shown
        invalidate()
    }

    /**
     * Makes way for SystemUI's camera, microphone, location or charging chip, with the timing of its own icons
     * (StatusBarSystemEventAnimator). Separate from [alpha], which [fadeIn] and [fadeOut] own.
     */
    fun setChipShown(shown: Boolean) {
        if (shown == chipShown) return
        chipShown = shown
        chipFade?.cancel()
        chipFade = ValueAnimator.ofFloat(transitionAlpha, if (shown) 0f else 1f).apply {
            startDelay = if (shown) 0 else frames(11)
            duration = if (shown) frames(8) else frames(5)
            interpolator = LinearInterpolator()
            addUpdateListener { transitionAlpha = it.animatedValue as Float }
            start()
        }
    }

    fun setDarkIcons(dark: Boolean) {
        if (dark == this.dark) return
        this.dark = dark
        invalidate()
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        setMeasuredDimension(ceil(contentWidth()).toInt(), getDefaultSize(0, heightSpec))
    }

    private fun contentWidth() =
        parts.sumOf { it.width.toDouble() }.toFloat() + sp(6f) * (parts.size - 1).coerceAtLeast(0)

    override fun onDraw(canvas: Canvas) {
        if (!barShown) return
        var x = width - contentWidth()
        for (part in parts) {
            canvas.save()
            canvas.translate(x, (height - part.height) / 2f)
            part.draw(canvas)
            canvas.restore()
            x += part.width + sp(6f)
        }
    }

    private fun partsFor(icon: Icon): List<Part> = when (icon) {
        Icon.ALARM -> image(R.drawable.stat_sys_alarm)
        Icon.HEADSET -> image(R.drawable.stat_sys_headset)
        Icon.DATA_SAVER -> image(R.drawable.stat_sys_data_saver)
        Icon.VPN -> image(R.drawable.stat_sys_vpn_ic, 8f)
        Icon.BLUETOOTH -> image(R.drawable.stat_sys_data_bluetooth_connected)
        Icon.MUTE -> image(R.drawable.stat_sys_ringer_silent)
        Icon.VIBRATE -> image(R.drawable.stat_sys_ringer_vibrate)
        Icon.DND -> image(R.drawable.dnd, 15f)
        Icon.HOTSPOT -> image(R.drawable.stat_sys_hotspot)
        Icon.AIRPLANE -> image(R.drawable.stat_sys_airplane_mode)
        Icon.WIFI -> state.wifi?.let { image(wifiArt(it), 12f) }.orEmpty()
        Icon.MOBILE -> state.sims.flatMap { sim ->
            val label = sim.type.takeIf { state.onMobileData && sim.id == state.dataSim }
            label?.let { image(typeArt(it), 12f) }.orEmpty() + SignalPart(sim.level)
        }
        Icon.BATTERY -> listOf(BatteryPart(state.battery, choices.batteryPercent))
    }

    private fun image(res: Int, heightSp: Float = 13f): List<Part> =
        listOf(ImagePart(art.load(res), sp(heightSp)))

    private fun sp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics)

    private abstract class Part(exactWidth: Float, val height: Float) {
        /** Compose lays out in whole pixels, so do the same. */
        val width: Float = exactWidth.roundToInt().toFloat()

        abstract fun draw(canvas: Canvas)
    }

    private inner class ImagePart(private val d: Drawable, h: Float) : Part(h * d.intrinsicWidth / d.intrinsicHeight, h) {
        override fun draw(canvas: Canvas) {
            d.setTint(tint)
            // Scale the canvas, not the bounds: some of these are InsetDrawables with fixed insets.
            val s = height / d.intrinsicHeight
            canvas.scale(s, s)
            d.setBounds(0, 0, d.intrinsicWidth, d.intrinsicHeight)
            d.draw(canvas)
        }
    }

    private inner class SignalPart(private val level: Int) : Part(sp(16f), sp(12f)) {
        override fun draw(canvas: Canvas) {
            val gap = sp(2f)
            val bar = (width - 3 * gap) / 4
            BAR_HEIGHTS.forEachIndexed { i, h ->
                paint.color = if (level > i) tint else withAlpha(tint, 0.3f)
                val left = i * (bar + gap)
                canvas.drawRoundRect(left, height - sp(h), left + bar, height, bar / 2, bar / 2, paint)
            }
        }
    }

    private inner class BatteryPart(private val b: Battery, private val percent: Boolean) : Part(batteryWidth(b), sp(15f)) {
        override fun draw(canvas: Canvas) {
            val s = height / FRAME_HEIGHT
            val colored = b.saver || b.protecting || b.charging || b.level <= CRITICAL
            val fill = when {
                b.saver -> 0xFFFFC917.toInt()
                b.protecting || b.charging -> 0xFF18CC47.toInt()
                b.level <= CRITICAL -> 0xFFFF0E01.toInt()
                else -> tint
            }
            val glyphs = if (percent) b.level.toString().map { BatteryGlyphs.digits[it - '0'] } else emptyList()
            val background = when {
                dark && (colored || glyphs.isEmpty()) -> withAlpha(Color.BLACK, 0.20f)
                dark || glyphs.isNotEmpty() -> withAlpha(tint, 0.55f)
                else -> withAlpha(Color.WHITE, 0.45f)
            }
            val full = b.level >= 100

            // A layer, so the outline around the bolt can be punched out of the body.
            canvas.saveLayer(0f, 0f, width, height, null)
            canvas.scale(s, s)

            paint.color = if (full) fill else background
            canvas.drawRoundRect(1f, 1f, 1f + BODY_WIDTH, 1f + BODY_HEIGHT, 4f, 4f, paint)
            if (!full && b.level > 0) {
                canvas.save()
                canvas.clipRect(1f, 1f, 1f + ceil(b.level / 100f * BODY_WIDTH), 1f + BODY_HEIGHT)
                paint.color = fill
                canvas.drawRoundRect(1f, 1f, 1f + BODY_WIDTH, 1f + BODY_HEIGHT, 4f, 4f, paint)
                canvas.restore()
            }

            paint.color = if (dark && !colored) withAlpha(Color.WHITE, 0.9f) else withAlpha(Color.BLACK, 0.75f)
            var x = 1f + (BODY_WIDTH - glyphs.sumOf { it.width.toDouble() }.toFloat() - 0.8f * (glyphs.size - 1)) / 2
            for (g in glyphs) {
                canvas.save()
                canvas.translate(x, 1f + (BODY_HEIGHT - g.height) / 2)
                canvas.drawPath(g.path, paint)
                canvas.restore()
                x += g.width + 0.8f
            }

            val badge = badge(b)
            if (badge != null) {
                canvas.translate(FRAME_WIDTH - 0.2f * badge.width - 1f, (FRAME_HEIGHT - badge.height) / 2)
                canvas.drawPath(badge.path, clear)
                paint.color = tint
                canvas.drawPath(badge.path, paint)
            } else {
                canvas.translate(FRAME_WIDTH, (FRAME_HEIGHT - BatteryGlyphs.cap.height) / 2)
                paint.color = if (full) fill else background
                canvas.drawPath(BatteryGlyphs.cap.path, paint)
            }
            canvas.restore()
        }
    }

    private fun batteryWidth(b: Battery): Float {
        val s = sp(15f) / FRAME_HEIGHT
        return s * (FRAME_WIDTH - 1f + (badge(b)?.let { it.width * 0.8f } ?: (BatteryGlyphs.cap.width + 1f)))
    }

    private fun badge(b: Battery): Glyph? = when {
        b.saver -> BatteryGlyphs.plus
        b.protecting -> BatteryGlyphs.shield
        b.charging -> BatteryGlyphs.bolt
        else -> null
    }

    companion object {
        private const val BODY_WIDTH = 24f
        private const val BODY_HEIGHT = 13f
        private const val FRAME_WIDTH = BODY_WIDTH + 2
        private const val FRAME_HEIGHT = BODY_HEIGHT + 2
        private const val CRITICAL = 20
        private val BAR_HEIGHTS = listOf(5f, 7.5f, 10f, 12f)

        /** SystemUI times its animations in frames at 60 a second. */
        private fun frames(n: Int) = n * 1000L / 60

        private fun withAlpha(color: Int, alpha: Float) = (color and 0xFFFFFF) or ((alpha * 255).roundToInt() shl 24)

        /** The icons to draw, left to right. */
        fun visibleIcons(s: BarState, hidden: Set<Icon>): List<Icon> = Icon.entries.filter { icon ->
            icon !in hidden && when (icon) {
                Icon.ALARM -> s.alarm
                Icon.HEADSET -> s.headset
                Icon.DATA_SAVER -> s.dataSaver
                Icon.VPN -> s.vpn
                Icon.BLUETOOTH -> s.bluetooth
                Icon.MUTE -> s.mute
                Icon.VIBRATE -> s.vibrate
                Icon.DND -> s.dnd
                Icon.HOTSPOT -> s.hotspot
                Icon.MOBILE -> !s.airplane && s.sims.isNotEmpty()
                Icon.WIFI -> s.wifi != null
                Icon.AIRPLANE -> s.airplane
                Icon.BATTERY -> true
            }
        }

        // SystemUI has five levels but four drawings; levels 2 and 3 share one.
        private fun wifiArt(w: Wifi): Int = when (w.level) {
            0 -> if (w.hasInternet) R.drawable.ic_wifi_0 else R.drawable.ic_wifi_0_error
            1 -> if (w.hasInternet) R.drawable.ic_wifi_1 else R.drawable.ic_wifi_1_error
            2, 3 -> if (w.hasInternet) R.drawable.ic_wifi_2 else R.drawable.ic_wifi_2_error
            else -> if (w.hasInternet) R.drawable.ic_wifi_3 else R.drawable.ic_wifi_3_error
        }

        private fun typeArt(t: NetworkType): Int = when (t) {
            NetworkType.G3 -> R.drawable.ic_3g_mobiledata_updated
            NetworkType.LTE -> R.drawable.ic_lte_mobiledata_updated
            NetworkType.LTE_PLUS -> R.drawable.ic_lte_plus_mobiledata_updated
            NetworkType.G4 -> R.drawable.ic_4g_mobiledata_updated
            NetworkType.G4_PLUS -> R.drawable.ic_4g_plus_mobiledata_updated
            NetworkType.G5 -> R.drawable.ic_5g_mobiledata_updated
            NetworkType.G5_PLUS -> R.drawable.ic_5g_plus_mobiledata_updated
        }
    }
}
