package com.lowpoplabs.baandwidthfarms

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView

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

/* The few pieces every tab is made of. */
class Ui(val activity: Activity) {
    private val density = activity.resources.displayMetrics.density
    fun dp(n: Int) = (n * density).toInt()

    val wrap = LinearLayout.LayoutParams.WRAP_CONTENT
    val match = LinearLayout.LayoutParams.MATCH_PARENT
    fun wide() = LinearLayout.LayoutParams(match, wrap)

    fun text(size: Float, color: Int) = TextView(activity).apply {
        textSize = size
        setTextColor(color)
    }

    /** A dim explaining paragraph. */
    fun para() = text(13f, Look.DIM).apply { setPadding(dp(4), dp(8), dp(4), 0) }

    fun heading(title: String) = text(14f, Look.DIM).apply {
        text = title
        setPadding(dp(4), dp(22), dp(4), dp(6))
    }

    fun round(color: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(12).toFloat()
    }

    fun column() = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(4), dp(16), dp(16))
    }

    fun panel() = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        background = round(Look.PANEL)
        setPadding(dp(14), dp(10), dp(14), dp(10))
    }

    /** A panel with a small title and lines under it. */
    fun card(title: String, vararg lines: TextView) = panel().apply {
        layoutParams = wide().apply { topMargin = dp(12) }
        addView(text(13f, Look.DIM).apply { text = title })
        for (l in lines) {
            addView(l.apply { setPadding(0, dp(3), 0, 0) })
        }
    }

    fun scroll(inside: View) = ScrollView(activity).apply { addView(inside) }

    /** What a page that is all about the pet says while the pasture is empty (build_empty in the shared pet_pages.c). */
    fun noPet() = text(15f, Look.TEXT).apply {
        text = "No pet lives here just now, so there is nothing to show on this page.\n\n" +
            "On the Pet tab, tap \"Empty pasture\" to bring one here."
        setPadding(dp(4), dp(16), dp(4), 0)
    }

    fun button(label: String, tap: () -> Unit) = TextView(activity).apply {
        text = label
        textSize = 16f
        gravity = Gravity.CENTER
        setTextColor(Look.BRIGHT)
        background = round(Look.PRESS)
        setPadding(dp(18), dp(12), dp(18), dp(12))
        setOnClickListener { tap() }
    }

    /* Asks for a name, of the pet or of a place. Each keeps twelve letters; the shared code cuts anything longer. */
    fun askName(title: String, now: String, save: (String) -> Unit) {
        val box = EditText(activity).apply {
            setText(now)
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
            .setTitle(title)
            .setView(holder)
            .setPositiveButton("Save") { _, _ -> save(box.text.toString().trim()) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /*
     * The watch's way of making sure, for the two farewells: a button that
     * must be held until it fills (two seconds). Letting go early empties it
     * and nothing happens.
     */
    @SuppressLint("ClickableViewAccessibility")
    fun hold(first: String, firstColor: Int, rest: String, label: String, cancel: String, done: () -> Unit) {
        val fill = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000
            progressTintList = ColorStateList.valueOf(firstColor)
            progressBackgroundTintList = ColorStateList.valueOf(Look.PRESS)
            scaleY = 6f
        }
        val button = FrameLayout(activity).apply {
            background = round(Look.PRESS)
            addView(fill, FrameLayout.LayoutParams(match, wrap, Gravity.CENTER).apply {
                leftMargin = dp(10)
                rightMargin = dp(10)
            })
            addView(text(17f, Look.BRIGHT).apply {
                text = label
                gravity = Gravity.CENTER
                typeface = Typeface.DEFAULT_BOLD
            }, FrameLayout.LayoutParams(match, dp(56)))
        }
        val body = column().apply {
            setPadding(dp(22), dp(20), dp(22), dp(4))
            addView(text(17f, firstColor).apply { text = first })
            addView(text(15f, Look.TEXT).apply {
                text = rest
                setPadding(0, dp(8), 0, dp(16))
            })
            addView(button)
            addView(para().apply { text = "Keep your finger on the button until it fills." })
        }
        val dialog = AlertDialog.Builder(activity).setView(body).setNegativeButton(cancel, null).create()

        var filling: ValueAnimator? = null
        button.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    filling = ValueAnimator.ofInt(0, 1000).apply {
                        duration = 2000
                        interpolator = LinearInterpolator()
                        addUpdateListener {
                            fill.progress = it.animatedValue as Int
                            if (fill.progress >= 1000 && dialog.isShowing) {
                                dialog.dismiss()
                                done()
                            }
                        }
                        start()
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    filling?.cancel()
                    filling = null
                    fill.progress = 0
                }
            }
            true
        }
        dialog.setOnDismissListener { filling?.cancel() }
        dialog.show()
    }
}
