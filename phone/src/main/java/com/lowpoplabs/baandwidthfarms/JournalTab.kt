package com.lowpoplabs.baandwidthfarms

import android.app.Activity
import android.graphics.Typeface
import android.view.View
import android.widget.LinearLayout
import com.lowpoplabs.baandwidthfarms.pet.Pet

/*
 * The Journal tab: today, then the week before it, a card a day. Each day
 * has its entry in the pet's voice and its counts, both from the shared code
 * (Pet.journal), as on the watch's journal page.
 */
class JournalTab(private val activity: Activity) : Pet.Watcher {

    private val ui = Ui(activity)
    private fun dp(n: Int) = ui.dp(n)

    private val days = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }

    val view: View = ui.scroll(ui.column().apply {
        addView(ui.text(22f, Look.BRIGHT).apply {
            text = "Journal"
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(4), dp(12), dp(4), dp(4))
        })
        addView(days)
        addView(ui.para().apply { text = "Kinds of food only. Names are shown once and never kept." })
    })

    /** The tab came into sight: read everything, and watch for changes. */
    fun start() {
        Pet.watch(this)
        changed()
    }

    fun stop() = Pet.watch(null)

    override fun changed() = Pet.journal { j, empty ->
        days.removeAllViews()
        if (empty) {
            days.addView(ui.noPet())
            return@journal
        }
        for ((i, day) in j.withIndex()) {
            days.addView(ui.panel().apply {
                layoutParams = ui.wide().apply { topMargin = dp(10) }
                addView(ui.text(17f, if (i == 0) Look.ACCENT else Look.TEXT).apply {
                    text = day.heading
                    typeface = Typeface.DEFAULT_BOLD
                })
                addView(ui.text(15f, Look.TEXT).apply {
                    text = day.entry
                    setPadding(0, dp(4), 0, 0)
                })
                if (day.counts.isNotEmpty()) {
                    addView(ui.text(13f, Look.DIM).apply {
                        text = day.counts
                        setPadding(0, dp(6), 0, 0)
                    })
                }
            })
        }
    }

    /* The line about what was just eaten belongs to the Pet tab. */
    override fun line(text: String?, find: Boolean) = Unit
}
