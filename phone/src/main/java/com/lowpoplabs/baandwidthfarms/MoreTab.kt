package com.lowpoplabs.baandwidthfarms

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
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
import com.lowpoplabs.baandwidthfarms.pet.Pet

/*
 * The More tab: the way to the pet's card, the pet's own settings, and the
 * phone's. The card is a second page of this tab: the pet's name, its facts,
 * its favourite food, and the two farewells (retiring and starting over).
 *
 * As on the Pet tab, the words and values come from the shared code (Pet.more
 * and Pet.card) and what is done goes back to it. The explaining paragraphs
 * and the farewell wording are copied from the watch's pages (build_settings,
 * build_info, build_reset and build_retire in the shared pet_pages.c), changed
 * only where they spoke of the watch's swipes.
 */
class MoreTab(
    private val activity: Activity,
    private val version: String,
    private val showPet: () -> Unit,
) : Pet.Watcher {

    private val density = activity.resources.displayMetrics.density
    private fun dp(n: Int) = (n * density).toInt()
    private val wrap = LinearLayout.LayoutParams.WRAP_CONTENT
    private val match = LinearLayout.LayoutParams.MATCH_PARENT

    private var onCard = false

    /* ---- The More page ------------------------------------------------------ */

    private val petName = text(18f, Look.ACCENT).apply { typeface = Typeface.DEFAULT_BOLD }
    private val petLine = text(14f, Look.DIM)
    private val settings = panel()
    private val values = HashMap<Int, TextView>()
    private var listed = emptyList<Int>()
    private val aboutSpeed = para()
    private val aboutLog = para()
    private val status = text(15f, Look.TEXT)

    private val morePage = scroll(column().apply {
        addView(text(22f, Look.BRIGHT).apply {
            text = "More"
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(4), dp(12), dp(4), dp(4))
        })

        addView(LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = round(Look.PANEL)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(match, wrap).apply { topMargin = dp(8) }
            addView(LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                addView(petName)
                addView(petLine)
            }, LinearLayout.LayoutParams(0, wrap, 1f))
            addView(text(22f, Look.DIM).apply { text = "›" })
            setOnClickListener { show(true) }
        })

        addView(heading("The pet"))
        addView(settings)
        addView(para().apply {
            text = "Pet: pause it when the device sits on a shelf; its time stands still and it stops scanning."
        })
        addView(aboutSpeed)
        addView(aboutLog)

        addView(heading("The phone"))
        addView(panel().apply {
            addView(status)
            addView(button("Phone settings") {
                activity.startActivity(Intent(activity, SettingsActivity::class.java))
            }, LinearLayout.LayoutParams(match, wrap).apply { topMargin = dp(10) })
        })

        addView(para().apply {
            gravity = Gravity.CENTER
            text = "Baandwidth Farms $version\nShared pet code ${Pet.sharedVersion}"
            setPadding(0, dp(20), 0, dp(8))
        })
    })

    private fun readMore() = Pet.more { m ->
        petName.text = m.name.ifEmpty { "(no name yet)" }
        petName.setTextColor(if (m.name.isEmpty()) Look.DIM else Look.ACCENT)
        petLine.text = "${m.stage}, generation ${m.generation}"

        // The rows are built once and then only their values change, so a finger on a button is not lost.
        val ids = m.settings.map { it.id }
        if (ids != listed) {
            listed = ids
            values.clear()
            settings.removeAllViews()
            for (s in m.settings) {
                settings.addView(settingRow(s))
            }
        }
        for (s in m.settings) {
            values[s.id]?.text = s.value
        }

        aboutSpeed.text = if (m.speedFixed) {
            "Life speed: set by growth_speed in tuning.txt on the card. Take that line out to choose it here."
        } else {
            "Life speed: a whole life takes about 12 weeks on \"slow\", 6 on \"medium\" and 3 on \"fast\". " +
                "Changing it keeps the pet's age."
        }
        aboutLog.text = m.devLogAbout
    }

    /* A setting can only be stepped, as on the watch: each step is applied and makes its sound. */
    private fun settingRow(s: Pet.Setting) = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(4), 0, dp(4))
        addView(text(16f, Look.TEXT).apply { text = s.label }, LinearLayout.LayoutParams(0, wrap, 1f))
        val value = text(16f, Look.ACCENT).apply { setPadding(dp(8), 0, dp(12), 0) }
        values[s.id] = value
        addView(value)
        addView(step("−", "${s.label}: back") { Pet.stepSetting(s.id, -1) })
        addView(step("+", "${s.label}: on") { Pet.stepSetting(s.id, 1) }, LinearLayout.LayoutParams(dp(44), dp(40)).apply { leftMargin = dp(8) })
    }

    private fun step(sign: String, says: String, tap: () -> Unit) = TextView(activity).apply {
        text = sign
        contentDescription = says
        textSize = 20f
        gravity = Gravity.CENTER
        setTextColor(Look.BRIGHT)
        background = round(Look.PRESS)
        layoutParams = LinearLayout.LayoutParams(dp(44), dp(40))
        setOnClickListener { tap() }
    }

    /* ---- The pet's card ------------------------------------------------------ */

    private val cardName = text(24f, Look.ACCENT).apply { typeface = Typeface.DEFAULT_BOLD }
    private val cardBell = text(15f, Look.WARN)
    private val facts = panel()
    private val favourite = button("") { chooseFavourite() }
    private val favouriteWhy = para().apply {
        text = "Tap to choose. Its favourite food counts for more in what it grows into, " +
            "which helps where there is mostly Wi-Fi or mostly Bluetooth about."
    }
    private val underfed = text(15f, Look.WARN).apply {
        text = "Underfed: it needs a good few meals to recover."
        setPadding(dp(4), dp(10), dp(4), 0)
    }
    private val retire = button("") { askRetire() }
    private val retireWhy = para()
    private var card: Pet.Card? = null

    private val cardPage = scroll(column().apply {
        addView(text(16f, Look.DIM).apply {
            text = "‹  More"
            setPadding(dp(4), dp(14), dp(24), dp(10))
            setOnClickListener { show(false) }
        }, LinearLayout.LayoutParams(wrap, wrap))

        addView(LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), 0, 0, 0)
            addView(cardName, LinearLayout.LayoutParams(0, wrap, 1f))
            addView(button("Rename") { askName() }, LinearLayout.LayoutParams(wrap, wrap))
        })
        addView(cardBell.apply { setPadding(dp(4), dp(6), dp(4), 0) })

        addView(facts.apply { layoutParams = LinearLayout.LayoutParams(match, wrap).apply { topMargin = dp(12) } })

        addView(favourite, LinearLayout.LayoutParams(match, wrap).apply { topMargin = dp(12) })
        addView(favouriteWhy)
        addView(underfed)

        addView(heading("Farewells"))
        addView(retire, LinearLayout.LayoutParams(match, wrap))
        addView(retireWhy)
        addView(button("Start over...") { askStartOver() }, LinearLayout.LayoutParams(match, wrap).apply { topMargin = dp(8) })
    })

    private fun readCard() = Pet.card { c ->
        card = c
        cardName.text = c.name.ifEmpty { "(no name yet)" }
        cardName.setTextColor(if (c.name.isEmpty()) Look.DIM else Look.ACCENT)
        cardBell.text = c.bell
        cardBell.visibility = if (c.bell.isEmpty()) View.GONE else View.VISIBLE

        facts.removeAllViews()
        fact("stage", c.stage)
        fact("generation", c.generation)
        fact("age", c.age)
        fact("traits", c.traits)
        fact("meals", c.meals)
        fact("eats mostly", c.eatsMostly)
        fact("badges", c.badges)

        // The watch offers the choice only while the pet's form is still to be decided.
        val choosing = if (c.canChooseFavourite) View.VISIBLE else View.GONE
        favourite.text = c.favouriteLine
        favourite.visibility = choosing
        favouriteWhy.visibility = choosing
        underfed.visibility = if (c.underfed) View.VISIBLE else View.GONE

        // The retiring line is the watch's button when the pet can retire, and otherwise says why not yet.
        retire.text = c.retiringLine
        retire.visibility = if (c.canRetire) View.VISIBLE else View.GONE
        retireWhy.text = c.retiringLine
        retireWhy.visibility = if (c.canRetire) View.GONE else View.VISIBLE
    }

    private fun fact(what: String, value: String) {
        facts.addView(LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(4), 0, dp(4))
            addView(text(15f, Look.DIM).apply { text = what }, LinearLayout.LayoutParams(dp(110), wrap))
            addView(text(15f, Look.TEXT).apply { text = value }, LinearLayout.LayoutParams(0, wrap, 1f))
        })
    }

    private fun askName() {
        val box = EditText(activity).apply {
            setText(card?.name ?: "")
            setSelection(text.length)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            // The pet keeps twelve letters; the shared code cuts anything longer.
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

    private fun chooseFavourite() {
        val c = card ?: return
        AlertDialog.Builder(activity)
            .setTitle("Favourite food")
            .setSingleChoiceItems(c.favourites.toTypedArray(), c.favourite) { dialog, which ->
                Pet.setFavourite(which)
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun askRetire() {
        val who = card?.name?.ifEmpty { null } ?: "This pet"
        hold(
            "$who has lived a full life.", Look.ACCENT,
            "It moves to the farm and leaves an egg that takes after it. Your badges, places " +
                "and settings stay; the egg starts its own diet and food-dex.",
            "Hold to retire", "Wait a while longer"
        ) {
            Pet.retire()
            leave()
        }
    }

    private fun askStartOver() {
        val who = card?.name?.ifEmpty { null } ?: "this pet"
        hold(
            "This says goodbye to $who for good.", Look.WARN,
            "Its journal, badges, places, food-dex and diet history go with it, and so does " +
                "the farm. A new egg takes its place. Your settings stay as they are.",
            "Hold to start over", "Keep the pet"
        ) {
            Pet.startOver()
            leave()
        }
    }

    /* After a farewell, to the pet's own tab: that is where the goodbye and the new egg are seen. */
    private fun leave() {
        show(false)
        showPet()
    }

    /*
     * The watch's way of making sure: the button must be held until it fills
     * (two seconds). Letting go early empties it and nothing happens.
     */
    @SuppressLint("ClickableViewAccessibility")
    private fun hold(first: String, firstColor: Int, rest: String, label: String, cancel: String, done: () -> Unit) {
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

    /* ---- The tab -------------------------------------------------------------- */

    val view: View = FrameLayout(activity).apply {
        addView(morePage)
        addView(cardPage)
    }

    init {
        show(false)
    }

    private fun show(card: Boolean) {
        onCard = card
        morePage.visibility = if (card) View.GONE else View.VISIBLE
        cardPage.visibility = if (card) View.VISIBLE else View.GONE
        (if (card) cardPage else morePage).scrollTo(0, 0)
        changed()
    }

    /** The tab came into sight: read everything, and watch for changes. */
    fun start() {
        Pet.watch(this)
        changed()
        listening()
    }

    fun stop() = Pet.watch(null)

    /** The back gesture: from the card to More. False when there is nothing of this tab's to close. */
    fun back(): Boolean {
        if (!onCard) {
            return false
        }
        show(false)
        return true
    }

    override fun changed() {
        if (onCard) readCard() else readMore()
    }

    /* The line about what was just eaten belongs to the Pet tab. */
    override fun line(text: String?, find: Boolean) = Unit

    /** Whether the pet is listening, in a line. Asked for every couple of seconds while in sight. */
    fun listening() {
        val on = ListenService.running
        status.text = when {
            ListenService.problem.isNotEmpty() -> ListenService.problem
            !on -> "Not listening, so the pet has nothing to eat."
            ListenService.wifiOn -> "Listening for Bluetooth and Wi-Fi."
            ListenService.wifiHeldBack -> "Listening for Bluetooth only, since the phone restarted."
            else -> "Listening for Bluetooth only."
        }
    }

    /* ---- Pieces ----------------------------------------------------------------- */

    private fun text(size: Float, color: Int) = TextView(activity).apply {
        textSize = size
        setTextColor(color)
    }

    private fun para() = text(13f, Look.DIM).apply { setPadding(dp(4), dp(8), dp(4), 0) }

    private fun heading(title: String) = text(14f, Look.DIM).apply {
        text = title
        setPadding(dp(4), dp(22), dp(4), dp(6))
    }

    private fun round(color: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(12).toFloat()
    }

    private fun column() = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(4), dp(16), dp(16))
    }

    private fun panel() = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        background = round(Look.PANEL)
        setPadding(dp(14), dp(10), dp(14), dp(10))
    }

    private fun scroll(inside: View) = ScrollView(activity).apply { addView(inside) }

    private fun button(label: String, tap: () -> Unit) = TextView(activity).apply {
        text = label
        textSize = 16f
        gravity = Gravity.CENTER
        setTextColor(Look.BRIGHT)
        background = round(Look.PRESS)
        setPadding(dp(18), dp(12), dp(18), dp(12))
        setOnClickListener { tap() }
    }
}
