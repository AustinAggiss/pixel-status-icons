package app.baricons.shell

import android.os.Binder
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Parcel
import android.os.SystemClock
import android.util.Log

/**
 * Reports while SystemUI shows its event chip: the wide camera, microphone or location indicator before it shrinks to
 * a dot, and the charging and connected display ones. The chip sits below our row, so the row has to make way as the
 * stock icons do.
 *
 * SystemUI's animation scheduler is the source of truth. It can't be observed, only dumped, so this reads it when a
 * sensor goes into use (the chip starts to appear about 0.2 s later) or when told that the bar changed ([check]), and
 * then closely until the chip is gone. It has its own thread because the other dumps are too slow to share one with.
 *
 * The charging chip gets no early cue, so the two overlap for about 0.1 s. ACTION_POWER_CONNECTED comes no sooner.
 */
class ChipWatcher(private val dump: () -> String, private val onChange: (Boolean) -> Unit) {
    private val thread = HandlerThread("chip").apply { start() }
    private val handler = Handler(thread.looper)
    private var watching = false
    /** What was last reported. Null makes the next read report whatever it finds. */
    private var shown: Boolean? = null
    private var lookUntil = 0L

    /** Set while nothing of the bar can be seen, when following every sensor would only cost battery. */
    @Volatile var idle = false

    private val sensorCallback = object : Binder() {
        /** `oneway IAppOpsActiveCallback.opActiveChanged`, its only method. */
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code != IBinder.FIRST_CALL_TRANSACTION) return super.onTransact(code, data, reply, flags)
            data.enforceInterface(ACTIVE_CALLBACK)
            data.readInt() // op
            data.readInt() // uid
            data.readString() // package
            data.readString() // attribution tag
            data.readInt() // virtual device
            if (data.readBoolean() && !idle) handler.post(::lookOut)
            return true
        }
    }

    fun start() {
        handler.post {
            // The row was just placed, and may be a new one that hasn't been told.
            shown = null
            if (!watching) {
                watching = true
                setWatchingSensors(true)
            }
            read()
        }
    }

    fun stop() {
        handler.post {
            if (!watching) return@post
            watching = false
            setWatchingSensors(false)
            handler.removeCallbacks(next)
        }
    }

    /** Something in the bar changed on screen. */
    fun check() {
        handler.removeCallbacks(next)
        handler.post(next)
    }

    private fun lookOut() {
        lookUntil = SystemClock.uptimeMillis() + LOOK_MS
        read()
    }

    private val next = Runnable(::read)

    private fun read() {
        handler.removeCallbacks(next)
        if (!watching) return
        val state = Dumps.chipState(dump())
        val now = state?.covers == true
        if (now != shown) {
            shown = now
            onChange(now)
        }
        // Only the dot is left, and SystemUI goes straight to it from there.
        if (state == Dumps.ChipState.DOT) lookUntil = 0
        if (now || SystemClock.uptimeMillis() < lookUntil) handler.postDelayed(next, INTERVAL_MS)
    }

    private fun setWatchingSensors(on: Boolean) {
        try {
            val binder = Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java)
                .invoke(null, "appops") as IBinder
            val service = Class.forName("com.android.internal.app.IAppOpsService\$Stub")
                .getMethod("asInterface", IBinder::class.java).invoke(null, binder)
            val callback = Class.forName("$ACTIVE_CALLBACK\$Stub")
                .getMethod("asInterface", IBinder::class.java).invoke(null, sensorCallback)
            val type = Class.forName("com.android.internal.app.IAppOpsService")
            val callbackType = Class.forName(ACTIVE_CALLBACK)
            if (on) {
                type.getMethod("startWatchingActive", IntArray::class.java, callbackType).invoke(service, SENSOR_OPS, callback)
            } else {
                type.getMethod("stopWatchingActive", callbackType).invoke(service, callback)
            }
        } catch (e: Exception) {
            // check() still catches the chip, a little later.
            Log.w("BarIconsShell", "can't watch for sensor use", e)
        }
    }

    private companion object {
        const val ACTIVE_CALLBACK = "com.android.internal.app.IAppOpsActiveCallback"
        const val INTERVAL_MS = 40L
        const val LOOK_MS = 1_500L

        /** Fine location, camera, record audio, phone call microphone, phone call camera (`AppOpsManager.OP_*`). */
        val SENSOR_OPS = intArrayOf(1, 26, 27, 100, 101)
    }
}
