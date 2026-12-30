package app.baricons

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.util.Log
import android.view.View
import android.view.WindowInsets

/** A blank immersive screen. Tapping it toggles the status bar and logs, which shows the row isn't eating touches. */
class FullScreenActivity : Activity() {
    private var hidden = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(View(this).apply {
            setBackgroundColor(Color.rgb(20, 60, 90))
            setOnClickListener {
                hidden = !hidden
                Log.d("FullScreen", "tap, hidden=$hidden")
                apply()
            }
        })
    }

    override fun onResume() {
        super.onResume()
        apply()
    }

    private fun apply() = window.insetsController!!.run {
        if (hidden) hide(WindowInsets.Type.statusBars()) else show(WindowInsets.Type.statusBars())
    }
}
