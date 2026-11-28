package com.lowpoplabs.baandwidthfarms.wear

import android.app.Activity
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
 * The watch's one screen so far: the pet in the middle of a round face, its
 * name above it and how it is below. The pet is drawn by the watch project's
 * shared code, as on the phone; the words are read from that same code.
 *
 * A skeleton: nothing listens yet, so this pet hears no food. A tap pats it.
 */
class WearActivity : Activity(), Pet.Watcher {

    private lateinit var name: TextView
    private lateinit var under: TextView
    private lateinit var petView: View
    private var mood = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val version = packageManager.getPackageInfo(packageName, 0).versionName ?: ""
        val m = resources.displayMetrics
        val face = minOf(m.widthPixels, m.heightPixels)
        // A little over half the face: on a round screen the words above and below it must fit inside the curve.
        Pet.start(this, version, false, face * 11 / 20)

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
        Pet.watch(this)
        changed()
    }

    override fun onStop() {
        Pet.watch(null)
        Pet.shown(false)
        super.onStop()
    }

    override fun changed() {
        Pet.home { h ->
            if (h.empty) {
                // The pet has moved to another device. The shared code's lines about it mean nothing here.
                name.text = "Empty pasture"
                mood = ""
                petView.visibility = View.INVISIBLE
            } else {
                name.text = h.name.ifEmpty { h.stage }
                mood = h.mood
                petView.visibility = View.VISIBLE
            }
            under.text = mood
        }
    }

    override fun line(text: String?, find: Boolean) {
        // What it just ate, or news of it, for its few seconds. It may hold a name: shown, and kept nowhere.
        under.text = text ?: mood
    }
}
