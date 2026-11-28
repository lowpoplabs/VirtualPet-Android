package com.lowpoplabs.baandwidthfarms.wear

import android.app.Activity
import android.content.pm.ApplicationInfo
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextClock
import android.widget.TextView
import com.google.android.gms.wearable.MessageClient
import com.google.android.gms.wearable.Wearable
import com.lowpoplabs.baandwidthfarms.pet.Pet
import com.lowpoplabs.baandwidthfarms.pet.PetView

/*
 * The watch's one screen: the phone's pet in the middle of a round face, the
 * time and its name above it and how it is below. The watch is a window onto the phone's
 * pet and nothing more: the phone listens, feeds the pet and keeps it. No
 * pet lives here, nothing is saved here, and nothing runs once this screen
 * is closed, because a watch's battery is small.
 *
 * The pet is drawn by the watch project's shared code, as on the phone, from
 * what the phone says of how it looks (Pet.Look). A tap makes it hop here;
 * the pat does not reach the pet on the phone.
 *
 * The time is there because the owner keeps this screen up in place of the
 * watch face. Android's own clock view keeps it: it changes with the minute,
 * follows the watch's 12 or 24 hour setting, and stops when out of sight.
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

        val time = TextClock(this).apply {
            format12Hour = "h:mm"
            format24Hour = "H:mm"
            textSize = 18f
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            includeFontPadding = false
        }
        name = words(15f, false)
        under = words(13f, false)
        petView = PetView(this)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(time, LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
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
        val test = testLook()
        shownTest = test != null
        show(test)
    }

    private var shownTest = false   // a test build was handed a look to show: the phone is not asked

    private companion object {
        const val ASK_EVERY_MS = 10_000L
        const val NO_ANSWER_MS = 6_000L
    }

    private fun words(size: Float, bold: Boolean) = TextView(this).apply {
        textSize = size
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        maxLines = 2
        includeFontPadding = false   // four rows on a round face: every pixel of height counts
        if (bold) {
            typeface = Typeface.DEFAULT_BOLD
        }
    }

    /*
     * The link to the phone is Android's own, between a watch and the phone
     * it is paired with. The watch asks, and asks again every few seconds
     * for as long as this screen is in sight; the phone only ever answers.
     * Out of sight nothing is asked and nothing is listened for.
     */
    private val asking = Handler(Looper.getMainLooper())
    private var heard = false       // the phone has answered since this screen came into sight
    private val answers = MessageClient.OnMessageReceivedListener { event ->
        if (event.path == Pet.Look.ANSWER_PATH) {
            val look = Pet.Look.from(event.data)
            if (look != null) {
                heard = true
                show(look)
            }
        }
    }
    private val ask = object : Runnable {
        override fun run() {
            val messages = Wearable.getMessageClient(this@WearActivity)
            Wearable.getNodeClient(this@WearActivity).connectedNodes
                .addOnSuccessListener { nodes ->
                    if (nodes.isEmpty()) {
                        unreached("Phone not reached")
                    }
                    for (node in nodes) {
                        messages.sendMessage(node.id, Pet.Look.ASK_PATH, null)
                    }
                }
                .addOnFailureListener { unreached("Phone not reached") }
            asking.postDelayed(this, ASK_EVERY_MS)
        }
    }
    private val noAnswer = Runnable {
        if (!heard) {
            unreached("No answer from the app on the phone")
        }
    }

    /** Says why there is no pet to see, unless the phone has already been heard from this time. */
    private fun unreached(why: String) {
        if (!heard && !isDestroyed) {
            name.text = ""
            under.text = why
            petView.visibility = View.INVISIBLE
        }
    }

    override fun onStart() {
        super.onStart()
        Pet.shown(true)
        if (shownTest) {
            return
        }
        heard = false
        Wearable.getMessageClient(this).addListener(answers)
        ask.run()
        asking.postDelayed(noAnswer, NO_ANSWER_MS)
    }

    override fun onStop() {
        asking.removeCallbacksAndMessages(null)
        Wearable.getMessageClient(this).removeListener(answers)
        Pet.shown(false)
        super.onStop()
    }

    /** What the phone last said of its pet; null when it has not been heard from. */
    private fun show(look: Pet.Look?) {
        if (look == null) {
            name.text = ""
            under.text = "Looking for the phone"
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
