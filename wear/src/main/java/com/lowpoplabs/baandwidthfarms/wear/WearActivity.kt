package com.lowpoplabs.baandwidthfarms.wear

import android.app.Activity
import android.content.pm.ApplicationInfo
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.lowpoplabs.baandwidthfarms.pet.Pet
import com.lowpoplabs.baandwidthfarms.pet.PetView

/*
 * The watch's one screen: the phone's pet in the middle of a round face, its
 * name above it and how it is below. The watch is a window onto the phone's
 * pet and nothing more: the phone listens, feeds the pet and keeps it. No
 * pet lives here, nothing is saved here, and nothing runs once this screen
 * is closed, because a watch's battery is small.
 *
 * The pet is drawn by the watch project's shared code, as on the phone, from
 * what the phone says of how it looks (Pet.Look). A tap makes it hop here;
 * the pat does not reach the pet on the phone.
 *
 * How the phone's word reaches the watch is not built yet: until it is, the
 * screen says the phone has not been heard from.
 */
class WearActivity : Activity() {

    private lateinit var name: TextView
    private lateinit var under: TextView
    private lateinit var petView: View

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val m = resources.displayMetrics
        val face = minOf(m.widthPixels, m.heightPixels)
        // A little over half the face: on a round screen the words above and below it must fit inside the curve.
        Pet.startMirror(face * 11 / 20)

        name = words(16f, true)
        under = words(13f, false)
        petView = PetView(this)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(name, LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            addView(petView, LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            addView(under, face * 7 / 10, LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        setContentView(FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(
                column,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER
                )
            )
        })
        show(testLook())
    }

    private fun words(size: Float, bold: Boolean) = TextView(this).apply {
        textSize = size
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        maxLines = 2
        if (bold) {
            typeface = Typeface.DEFAULT_BOLD
        }
    }

    override fun onStart() {
        super.onStart()
        Pet.shown(true)
    }

    override fun onStop() {
        Pet.shown(false)
        super.onStop()
    }

    /** What the phone last said of its pet; null when it has not been heard from. */
    private fun show(look: Pet.Look?) {
        if (look == null) {
            name.text = ""
            under.text = "Phone not reached"
            petView.visibility = View.INVISIBLE
            return
        }
        Pet.show(look) { drawn ->
            when {
                !drawn -> {
                    // The two apps count the pet's forms differently: one of them is older than the other.
                    name.text = look.name
                    under.text = "Update the app on the phone and the watch"
                    petView.visibility = View.INVISIBLE
                }
                look.empty -> {
                    name.text = "Empty pasture"
                    under.text = "No pet lives on the phone"
                    petView.visibility = View.INVISIBLE
                }
                else -> {
                    name.text = look.name.ifEmpty { look.stage }
                    under.text = look.bell.ifEmpty { look.mood }
                    petView.visibility = View.VISIBLE
                }
            }
        }
    }

    /**
     * For trying the screen before the phone can speak to it, in a test build
     * only: a look given as hex with the start command,
     * `am start -n <app>/<this class> --es look 0100...`.
     */
    private fun testLook(): Pet.Look? {
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0) {
            return null
        }
        val hex = intent.getStringExtra("look") ?: return null
        if (hex.length % 2 != 0 || hex.length > 1024 || !hex.all { it in "0123456789abcdefABCDEF" }) {
            return null
        }
        return Pet.Look.from(ByteArray(hex.length / 2) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() })
    }
}
