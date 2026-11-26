package com.lowpoplabs.baandwidthfarms

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import com.lowpoplabs.baandwidthfarms.pet.Pet
import com.lowpoplabs.baandwidthfarms.pet.PetView

/* The watch's own colours (pet_app.c and pet_pages.c in the shared code), so the phone looks like the same pet's home. */
object Look {
    const val TEXT = 0xFFB8C0CC.toInt()
    const val DIM = 0xFF7A8290.toInt()      // the watch's is darker; this one reads on a phone held at arm's length
    const val ACCENT = 0xFF8CF2B0.toInt()
    const val WARN = 0xFFFFB454.toInt()
    const val FIND = 0xFFFFE27A.toInt()
    const val PANEL = 0xFF1A1F27.toInt()
    const val PRESS = 0xFF2C3440.toInt()
    const val BRIGHT = 0xFFE8ECF2.toInt()
}

/*
 * The Pet tab: the pet in its square, drawn by the shared code, and around
 * it in the phone's own text what the watch spreads over its home screen and
 * the first lines of three pages. Every word and number here is read from
 * the shared code (Pet.home); this only lays them out.
 */
class PetTab(private val activity: Activity) : Pet.Watcher {

    private val dp = activity.resources.displayMetrics.density
    private fun dp(n: Int) = (n * dp).toInt()

    private val name = text(22f, Look.BRIGHT).apply { typeface = Typeface.DEFAULT_BOLD }
    private val rename = text(14f, Look.TEXT).apply {
        background = GradientDrawable().apply {
            setColor(Look.PRESS)
            cornerRadius = dp(10).toFloat()
        }
        setPadding(dp(14), dp(7), dp(14), dp(7))
        setOnClickListener { askName() }
    }
    private var named = ""
    private val stage = text(14f, Look.DIM)
    private val line = text(16f, Look.FIND).apply {
        gravity = Gravity.CENTER
        minLines = 2
        maxLines = 2
    }
    private val stomach = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
        progressTintList = ColorStateList.valueOf(Look.ACCENT)
        progressBackgroundTintList = ColorStateList.valueOf(Look.PANEL)
    }
    private val mood = text(16f, Look.TEXT)
    private val bell = text(15f, Look.WARN)
    private val counts = text(15f, Look.TEXT)
    private val here = text(15f, Look.TEXT)
    private val journal = text(15f, Look.TEXT)
    private val status = text(13f, Look.DIM)
    private val listen = Button(activity).apply {
        textSize = 16f
        text = "Let the pet listen"
        setOnClickListener {
            activity.startActivity(Intent(activity, SettingsActivity::class.java).putExtra(SettingsActivity.ASK, true))
        }
    }

    val view: View = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL

        addView(LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(16), dp(4))
            addView(LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(name, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                addView(rename)
            })
            addView(stage)
        }, wide())

        addView(PetView(activity), wrap())
        addView(line.apply { setPadding(dp(20), dp(2), dp(20), dp(2)) }, wide())

        val below = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(4), dp(16), dp(16))

            addView(LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(4), 0, dp(4), 0)
                addView(text(13f, Look.DIM).apply { text = "Stomach" })
                addView(stomach, LinearLayout.LayoutParams(0, dp(10), 1f).apply {
                    leftMargin = dp(10)
                    rightMargin = dp(12)
                })
                addView(mood)
            }, wide())
            addView(bell.apply { setPadding(dp(4), dp(8), dp(4), 0) }, wide())

            addView(card("Today", counts, here))
            addView(card("Journal", journal))

            addView(status.apply {
                gravity = Gravity.CENTER
                setPadding(dp(4), dp(14), dp(4), dp(4))
            }, wide())
            addView(listen, wrap().apply { gravity = Gravity.CENTER_HORIZONTAL })
        }
        addView(ScrollView(activity).apply { addView(below) }, LinearLayout.LayoutParams(wide().width, 0, 1f))
    }

    private fun text(size: Float, color: Int) = TextView(activity).apply {
        textSize = size
        setTextColor(color)
    }

    private fun wide() = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
    private fun wrap() = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)

    private fun card(title: String, vararg lines: TextView) = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        background = GradientDrawable().apply {
            setColor(Look.PANEL)
            cornerRadius = dp(12).toFloat()
        }
        setPadding(dp(14), dp(10), dp(14), dp(12))
        layoutParams = wide().apply { topMargin = dp(12) }
        addView(text(13f, Look.DIM).apply { text = title })
        for (l in lines) {
            addView(l.apply { setPadding(0, dp(3), 0, 0) })
        }
    }

    /** The tab came into sight: read everything, and watch for changes. */
    fun start() {
        Pet.watch(this)
        line(null, false)
        changed()
        listening()
    }

    /** The tab went out of sight. The line under the pet goes with it: it may hold a name. */
    fun stop() {
        Pet.watch(null)
        line(null, false)
    }

    override fun changed() = Pet.home { h ->
        named = h.name
        name.text = h.name.ifEmpty { "(no name yet)" }     // the watch's card says the same
        name.setTextColor(if (h.name.isEmpty()) Look.DIM else Look.BRIGHT)
        rename.text = if (h.name.isEmpty()) "Name it" else "Rename"
        stage.text = if (h.growth.isEmpty()) h.stage else "${h.stage}, ${h.growth}"
        stomach.max = (h.stomachFull * 10).toInt().coerceAtLeast(1)
        stomach.progress = (h.stomach * 10).toInt()
        mood.text = h.mood
        mood.setTextColor(if (h.moodNoticed) Look.WARN else Look.ACCENT)
        bell.text = h.bell
        bell.visibility = if (h.bell.isEmpty()) View.GONE else View.VISIBLE
        counts.text = h.counts
        counts.visibility = if (h.counts.isEmpty()) View.GONE else View.VISIBLE
        here.text = h.here
        here.setTextColor(if (h.hereNoticed) Look.WARN else Look.TEXT)
        journal.text = h.journal
    }

    /* Naming the pet. It keeps twelve letters; the shared code cuts anything longer, saves, and says to read again. */
    private fun askName() {
        val box = EditText(activity).apply {
            setText(named)
            setSelection(text.length)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            filters = arrayOf(InputFilter.LengthFilter(12))
            hint = "Up to 12 letters"
        }
        val holder = FrameLayout(activity).apply {
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(box)
        }
        AlertDialog.Builder(activity)
            .setTitle("Name your pet")
            .setView(holder)
            .setPositiveButton("Save") { _, _ -> Pet.rename(box.text.toString().trim()) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    override fun line(text: String?, find: Boolean) {
        line.text = text ?: ""
        line.setTextColor(if (find) Look.FIND else Look.ACCENT)
    }

    /** One line: all is well, or the one thing that is not. Asked for every couple of seconds while in sight. */
    fun listening() {
        val on = ListenService.running
        listen.visibility = if (on || ListenService.wanted(activity)) View.GONE else View.VISIBLE
        status.text = when {
            ListenService.problem.isNotEmpty() -> ListenService.problem
            !on && ListenService.wanted(activity) -> "Not listening: open Phone settings, under More."
            !on -> "Not listening yet, so the pet has nothing to eat."
            ListenService.wifiOn -> "Listening"
            ListenService.wifiHeldBack -> "Listening for Bluetooth only, since the phone restarted"
            else -> "Listening for Bluetooth only"
        }
    }
}
