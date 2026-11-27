package com.lowpoplabs.baandwidthfarms

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import com.lowpoplabs.baandwidthfarms.pet.Pet
import com.lowpoplabs.baandwidthfarms.pet.PetView

/*
 * The Pet tab: the pet in its square, drawn by the shared code, and around
 * it in the phone's own text what the watch spreads over its home screen and
 * the first lines of three pages. Every word and number here is read from
 * the shared code (Pet.home); this only lays them out.
 *
 * Holding the pet opens its card (PetCard), as on the watch. So does tapping
 * its name, for anyone who does not think to hold. From the card, "Move or
 * visit" opens the page for moving a pet between devices (MovePage).
 *
 * When the pet has moved to another device the pasture is empty: the shared
 * code draws an empty field, and the lines about the pet are put away.
 */
class PetTab(private val activity: Activity) : Pet.Watcher {

    private val ui = Ui(activity)
    private fun dp(n: Int) = ui.dp(n)

    private val name = ui.text(22f, Look.BRIGHT).apply { typeface = Typeface.DEFAULT_BOLD }
    private val stage = ui.text(14f, Look.DIM)
    private val line = ui.text(16f, Look.FIND).apply {
        gravity = Gravity.CENTER
        minLines = 2
        maxLines = 2
    }
    private val stomach = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
        progressTintList = ColorStateList.valueOf(Look.ACCENT)
        progressBackgroundTintList = ColorStateList.valueOf(Look.PANEL)
    }
    private val mood = ui.text(16f, Look.TEXT)
    private val stomachRow = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(4), 0, dp(4), 0)
        addView(ui.text(13f, Look.DIM).apply { text = "Stomach" })
        addView(stomach, LinearLayout.LayoutParams(0, dp(10), 1f).apply {
            leftMargin = dp(10)
            rightMargin = dp(12)
        })
        addView(mood)
    }
    // What the pet wants, or that it is ready to retire. A tap opens the card, as the watch's bell does.
    private val bell = ui.text(15f, Look.WARN).apply { setOnClickListener { show(CARD) } }
    private val counts = ui.text(15f, Look.TEXT)
    private val here = ui.text(15f, Look.TEXT)
    private val journal = ui.text(15f, Look.TEXT)
    private val journalCard = ui.card("Journal", journal)
    private val status = ui.text(13f, Look.DIM)
    private val listen = Button(activity).apply {
        textSize = 16f
        text = "Let the pet listen"
        setOnClickListener {
            activity.startActivity(Intent(activity, SettingsActivity::class.java).putExtra(SettingsActivity.ASK, true))
        }
    }

    private val home: View = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL

        addView(LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(12), dp(16), dp(4))
            addView(LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                addView(name)
                addView(stage)
            }, LinearLayout.LayoutParams(0, ui.wrap, 1f))
            addView(ui.text(24f, Look.DIM).apply { text = "›" })
            contentDescription = "The pet's card"
            setOnClickListener { show(CARD) }
        }, ui.wide())

        addView(PetView(activity).apply { onHold = { show(CARD) } }, LinearLayout.LayoutParams(ui.wrap, ui.wrap))
        addView(line.apply { setPadding(dp(20), dp(2), dp(20), dp(2)) }, ui.wide())

        val below = ui.column().apply {
            addView(stomachRow, ui.wide())
            addView(bell.apply { setPadding(dp(4), dp(8), dp(4), 0) }, ui.wide())

            addView(ui.card("Today", counts, here))
            addView(journalCard)

            addView(status.apply {
                gravity = Gravity.CENTER
                setPadding(dp(4), dp(14), dp(4), dp(4))
            }, ui.wide())
            addView(listen, LinearLayout.LayoutParams(ui.wrap, ui.wrap).apply { gravity = Gravity.CENTER_HORIZONTAL })
        }
        addView(ui.scroll(below), LinearLayout.LayoutParams(ui.match, 0, 1f))
    }

    private val card = PetCard(ui, close = { show(HOME) }, openMove = { show(MOVE) })
    private val move = MovePage(ui, close = { show(CARD) }, showPet = { show(HOME) })
    private var showing = HOME

    val view: View = FrameLayout(activity).apply {
        addView(home)
        addView(card.view)
        addView(move.view)
    }

    init {
        show(HOME)
    }

    private fun show(what: Int) {
        showing = what
        // Hidden, not removed, so the pet's picture is there at once on return.
        home.visibility = if (what == HOME) View.VISIBLE else View.INVISIBLE
        card.view.visibility = if (what == CARD) View.VISIBLE else View.GONE
        move.view.visibility = if (what == MOVE) View.VISIBLE else View.GONE
        if (what == CARD) {
            card.view.scrollTo(0, 0)
        }
        if (what == MOVE) {
            move.view.scrollTo(0, 0)
        }
        if (what != HOME) {
            line(null, false)
        }
        changed()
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

    /** The back gesture: from the move page to the card, from the card to the pet. False when there is nothing of this tab's to close. */
    fun back(): Boolean {
        if (showing == HOME) {
            return false
        }
        show(if (showing == MOVE) CARD else HOME)
        return true
    }

    /** A file the owner picked for the move page (MovePage's request numbers); null if they picked none. */
    fun fileChosen(request: Int, file: Uri?) = move.fileChosen(request, file)

    /** Android has asked the owner about a permission the move page wanted. */
    fun permissionsAnswered(request: Int) = move.permissionsAnswered(request)

    override fun changed() {
        if (showing == CARD) {
            card.read()
            return
        }
        if (showing == MOVE) {
            move.read()
            return
        }
        Pet.home { h ->
            // With no pet here the shared code's lines about it mean nothing: put them away.
            val pet = if (h.empty) View.GONE else View.VISIBLE
            stomachRow.visibility = pet
            journalCard.visibility = pet
            if (h.empty) {
                name.text = "Empty pasture"
                name.setTextColor(Look.DIM)
                stage.text = "Tap here to bring a pet"
                bell.visibility = View.GONE
            } else {
                name.text = h.name.ifEmpty { "(no name yet)" }     // the watch's card says the same
                name.setTextColor(if (h.name.isEmpty()) Look.DIM else Look.BRIGHT)
                stage.text = if (h.growth.isEmpty()) h.stage else "${h.stage}, ${h.growth}"
                stomach.max = (h.stomachFull * 10).toInt().coerceAtLeast(1)
                stomach.progress = (h.stomach * 10).toInt()
                mood.text = h.mood
                mood.setTextColor(if (h.moodNoticed) Look.WARN else Look.ACCENT)
                bell.text = if (h.bell.isEmpty()) "" else "🔔  ${h.bell}"
                bell.visibility = if (h.bell.isEmpty()) View.GONE else View.VISIBLE
                journal.text = h.journal
            }
            counts.text = h.counts
            counts.visibility = if (h.counts.isEmpty() || h.empty) View.GONE else View.VISIBLE
            here.text = h.here
            here.setTextColor(if (h.hereNoticed) Look.WARN else Look.TEXT)
        }
    }

    /*
     * During the preview of every form the shared code says which one is
     * showing ("preview 3 of 11: ..."), and takes the line away after its
     * usual few seconds though the form is still there. So that line is kept
     * until the next one, "preview over", or a minute, when the preview ends
     * by itself without a word.
     */
    private var previewing = false
    private val previewOver = Runnable {
        previewing = false
        line.text = ""
    }

    override fun line(text: String?, find: Boolean) {
        if (text == null && previewing && showing == HOME) {
            return
        }
        line.removeCallbacks(previewOver)
        previewing = text != null && !find && text.startsWith("preview ") && text != "preview over"
        if (previewing) {
            line.postDelayed(previewOver, 61_000)
        }
        // Only beside the pet: the line may hold a name, and the other pages have no place for it.
        line.text = if (showing != HOME) "" else text ?: ""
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

    private companion object {
        const val HOME = 0
        const val CARD = 1
        const val MOVE = 2
    }
}
