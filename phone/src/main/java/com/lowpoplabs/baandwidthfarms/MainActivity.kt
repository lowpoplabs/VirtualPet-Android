package com.lowpoplabs.baandwidthfarms

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.WindowInsets
import android.widget.LinearLayout
import android.widget.TextView
import com.lowpoplabs.baandwidthfarms.pet.Pet
import com.lowpoplabs.baandwidthfarms.pet.PetView

/*
 * One screen: the pet's picture at the top, as on the watch, and under it a
 * few plain lines about how it is doing.
 */
class MainActivity : Activity() {

    companion object {
        /* The phone does not listen yet, so the pet is fed made-up food. Goes when listening arrives. */
        private const val DEMO = true
    }

    private lateinit var status: TextView
    private val handler = Handler(Looper.getMainLooper())
    private val refresh = object : Runnable {
        override fun run() {
            Pet.describe { about ->
                status.text = (if (DEMO) "Not listening yet: this food is made up.\n\n" else "") + about +
                    "\n\nShared pet code " + Pet.sharedVersion
            }
            handler.postDelayed(this, 2000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val version = packageManager.getPackageInfo(packageName, 0).versionName ?: ""
        Pet.start(this, version, DEMO)

        val pad = (16 * resources.displayMetrics.density).toInt()
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundColor(Color.BLACK)
            // Keep clear of the status bar and the gesture bar.
            setOnApplyWindowInsetsListener { v, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
        }
        column.addView(PetView(this))
        status = TextView(this).apply {
            textSize = 14f
            setTextColor(0xFFB8C0CC.toInt())
            setPadding(pad, pad, pad, pad)
        }
        column.addView(status)
        setContentView(column)
    }

    override fun onStart() {
        super.onStart()
        Pet.shown(true)
        handler.post(refresh)
    }

    override fun onStop() {
        handler.removeCallbacks(refresh)
        Pet.shown(false)
        super.onStop()
    }
}
