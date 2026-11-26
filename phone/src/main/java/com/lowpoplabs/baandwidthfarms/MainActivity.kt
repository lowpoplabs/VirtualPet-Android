package com.lowpoplabs.baandwidthfarms

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.window.OnBackInvokedDispatcher
import com.lowpoplabs.baandwidthfarms.pet.Pet
import com.lowpoplabs.baandwidthfarms.pet.PetView

/*
 * The pet's screen: its picture, as on the watch, and under it one quiet
 * line saying whether it is listening, with the way into the phone's own
 * settings. Everything to do with setting up is on that page
 * (SettingsActivity), so that day to day there is only the pet to look at.
 */
class MainActivity : Activity() {

    private lateinit var status: TextView
    private lateinit var listen: Button
    private val handler = Handler(Looper.getMainLooper())
    private val refresh = object : Runnable {
        override fun run() {
            show()
            handler.postDelayed(this, 2000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Pet.start(this, packageManager.getPackageInfo(packageName, 0).versionName ?: "", false)

        val pad = (16 * resources.displayMetrics.density).toInt()
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.BLACK)
            // Keep clear of the status bar and the gesture bar.
            setOnApplyWindowInsetsListener { v, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
        }
        column.addView(
            PetView(this),
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        )

        status = TextView(this).apply {
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(0xFF7A8290.toInt())
            setPadding(pad, pad, pad, pad / 2)
        }
        column.addView(status)

        // Only until the pet has been let listen; after that it is a switch on the settings page.
        listen = Button(this).apply {
            textSize = 16f
            text = "Let the pet listen"
            setOnClickListener { startActivity(Intent(this@MainActivity, SettingsActivity::class.java).putExtra(SettingsActivity.ASK, true)) }
        }
        column.addView(listen, wrap())

        column.addView(Button(this).apply {
            textSize = 14f
            text = "Phone settings"
            setTextColor(0xFFB8C0CC.toInt())
            setBackgroundColor(Color.TRANSPARENT)
            setOnClickListener { startActivity(Intent(this@MainActivity, SettingsActivity::class.java)) }
        }, wrap())
        setContentView(column)

        // The back gesture closes the pet's open page first, and leaves the app only from the pet itself.
        if (Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) { goBack() }
        }
    }

    private fun wrap() =
        LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)

    private fun goBack() {
        Pet.back { closed ->
            if (!closed) {
                moveTaskToBack(true)
            }
        }
    }

    @Deprecated("Android 12 only; later versions use the callback registered in onCreate")
    override fun onBackPressed() = goBack()

    override fun onStart() {
        super.onStart()
        Pet.shown(true)
        ListenService.resume(this)
        handler.post(refresh)
    }

    override fun onStop() {
        handler.removeCallbacks(refresh)
        Pet.shown(false)
        super.onStop()
    }

    /* One line: all is well, or the one thing that is not. */
    private fun show() {
        val on = ListenService.running
        listen.visibility = if (on || ListenService.wanted(this)) View.GONE else View.VISIBLE
        status.text = when {
            ListenService.problem.isNotEmpty() -> ListenService.problem
            !on && ListenService.wanted(this) -> "Not listening: open Phone settings."
            !on -> "Not listening yet, so the pet has nothing to eat."
            ListenService.wifiOn -> "Listening"
            ListenService.wifiHeldBack -> "Listening for Bluetooth only, since the phone restarted"
            else -> "Listening for Bluetooth only"
        }
    }
}
