package com.lowpoplabs.baandwidthfarms

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ProgressBar
import com.lowpoplabs.baandwidthfarms.pet.Pet

/*
 * The Diet tab: what the watch shows on its diet page, and under it the
 * recent finds, which the watch keeps on a page of their own.
 *
 * The week's chart is one stacked column a day, today on the right, a colour
 * for each food group; then the key, what has gone missing this week, and how
 * far the pet has grown. All of it is read from the shared code (Pet.diet);
 * the chart is only drawn here, by the same rule as the watch's (build_diet()
 * in the shared pet_pages.c). The line under the recent finds is copied from
 * the watch's page.
 */
class DietTab(private val activity: Activity) : Pet.Watcher {

    private val ui = Ui(activity)
    private fun dp(n: Int) = ui.dp(n)

    private val chart = WeekChart(activity)
    private val key = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    private val missing = ui.text(15f, Look.WARN)
    private val stage = ui.text(18f, Look.TEXT).apply { typeface = Typeface.DEFAULT_BOLD }
    private val daysLine = ui.text(14f, Look.DIM)
    private val daysBar = bar()
    private val mealsLine = ui.text(14f, Look.DIM)
    private val mealsBar = bar()
    private val leaning = ui.text(15f, Look.ACCENT)
    private val recent = ui.panel()
    private val none = ui.noPet()
    private val content = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }

    val view: View = ui.scroll(ui.column().apply {
        addView(ui.text(22f, Look.BRIGHT).apply {
            text = "Diet"
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(4), dp(12), dp(4), dp(4))
        })

        addView(none)
        addView(content.apply {
            addView(ui.heading("This week"))
            addView(ui.panel().apply {
                addView(chart, LinearLayout.LayoutParams(ui.match, dp(190)))
                addView(key.apply { setPadding(0, dp(8), 0, 0) })
                addView(missing.apply { setPadding(0, dp(8), 0, 0) })
            })

            addView(ui.heading("Growing up"))
            addView(ui.panel().apply {
                addView(stage)
                addView(daysLine.apply { setPadding(0, dp(8), 0, dp(4)) })
                addView(daysBar, LinearLayout.LayoutParams(ui.match, dp(8)))
                addView(mealsLine.apply { setPadding(0, dp(10), 0, dp(4)) })
                addView(mealsBar, LinearLayout.LayoutParams(ui.match, dp(8)))
                addView(leaning.apply { setPadding(0, dp(10), 0, 0) })
            })

            addView(ui.heading("Recent finds"))
            addView(recent)
            addView(ui.para().apply { text = "Kinds of food only. Names are shown once and never kept." })
        })
    })

    private fun bar() = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
        progressTintList = ColorStateList.valueOf(Look.ACCENT)
        progressBackgroundTintList = ColorStateList.valueOf(Look.PRESS)
    }

    /** The tab came into sight: read everything, and watch for changes. */
    fun start() {
        Pet.watch(this)
        changed()
    }

    fun stop() = Pet.watch(null)

    override fun changed() = Pet.diet { d ->
        none.visibility = if (d.empty) View.VISIBLE else View.GONE
        content.visibility = if (d.empty) View.GONE else View.VISIBLE
        if (d.empty) {
            return@diet
        }
        chart.show(d)

        // Two to a line: a dot in the group's colour and its name.
        key.removeAllViews()
        // A group with no name is one to leave out: towers, on a device that hears none.
        for (pair in d.groups.indices.filter { d.groups[it].isNotEmpty() }.chunked(2)) {
            key.addView(LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                for (g in pair) {
                    addView(LinearLayout(activity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(0, dp(3), 0, dp(3))
                        addView(View(activity).apply {
                            background = GradientDrawable().apply {
                                shape = GradientDrawable.OVAL
                                setColor(d.colors[g])
                            }
                        }, LinearLayout.LayoutParams(dp(10), dp(10)))
                        addView(ui.text(14f, Look.TEXT).apply {
                            text = d.groups[g]
                            setPadding(dp(8), 0, 0, 0)
                        })
                    }, LinearLayout.LayoutParams(0, ui.wrap, 1f))
                }
            })
        }
        missing.text = d.missing
        missing.visibility = if (d.missing.isEmpty()) View.GONE else View.VISIBLE

        // As the watch lays it out: a finished life has one line; otherwise days (if there are any to count) and meals.
        stage.text = d.stage
        val showDays = d.fullLife || d.daysNeeded > 0
        daysLine.text = d.growthDays
        daysLine.setTextColor(if (d.fullLife) Look.ACCENT else Look.DIM)
        daysLine.visibility = if (showDays) View.VISIBLE else View.GONE
        daysBar.visibility = if (showDays && !d.fullLife) View.VISIBLE else View.GONE
        daysBar.max = d.daysNeeded.coerceAtLeast(1)
        daysBar.progress = d.daysDone.coerceAtMost(d.daysNeeded)
        val showMeals = if (d.fullLife) View.GONE else View.VISIBLE
        mealsLine.text = d.growthMeals
        mealsLine.visibility = showMeals
        mealsBar.visibility = showMeals
        mealsBar.max = d.mealsNeeded.coerceAtLeast(1)
        mealsBar.progress = d.mealsDone.coerceAtMost(d.mealsNeeded)
        leaning.text = d.leaning
        leaning.visibility = if (d.growing && d.leaning.isNotEmpty()) View.VISIBLE else View.GONE

        recent.removeAllViews()
        if (d.recent.isEmpty()) {
            recent.addView(ui.text(15f, Look.DIM).apply { text = "Nothing eaten since waking up." })
        }
        for (r in d.recent) {
            recent.addView(LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(4), 0, dp(4))
                addView(ui.text(14f, Look.DIM).apply { text = r.time }, LinearLayout.LayoutParams(dp(56), ui.wrap))
                addView(ui.text(15f, if (r.newFood) Look.ACCENT else Look.TEXT).apply { text = r.what },
                    LinearLayout.LayoutParams(0, ui.wrap, 1f))
                addView(ui.text(14f, Look.DIM).apply { text = r.value })
            })
        }
    }

    /* The line about what was just eaten belongs to the Pet tab. */
    override fun line(text: String?, find: Boolean) = Unit

    /*
     * The week: a stacked column for each day, today on the right. Each
     * column's height is its day's points against the best day of the week;
     * a day with nothing gets a thin mark, and a group that scored anything
     * is never thinner than a sliver.
     */
    private class WeekChart(context: Context) : View(context) {
        private var diet: Pet.Diet? = null
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val density = resources.displayMetrics.density

        fun show(d: Pet.Diet) {
            diet = d
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            val d = diet ?: return
            val days = d.week.size
            if (days == 0) {
                return
            }
            val letters = 26 * density
            val top = 4 * density
            val tall = height - letters - top
            val column = width.toFloat() / days
            val bar = minOf(column * 0.6f, 40 * density)
            val round = 3 * density
            val sliver = 3 * density
            val biggest = d.week.maxOf { it.sum() }.coerceAtLeast(1)

            paint.textAlign = Paint.Align.CENTER
            paint.textSize = 13 * density
            for ((i, day) in d.week.withIndex()) {
                val left = column * i + (column - bar) / 2
                var y = top + tall
                if (day.sum() == 0) {
                    paint.color = Look.PRESS
                    canvas.drawRect(left, y - 2 * density, left + bar, y, paint)
                }
                for ((g, points) in day.withIndex()) {
                    if (points == 0) {
                        continue
                    }
                    val h = maxOf(points * tall / biggest, sliver)
                    y -= h
                    paint.color = d.colors[g]
                    canvas.drawRoundRect(left, maxOf(y, top), left + bar, y + h - density, round, round, paint)
                }
                paint.color = if (i == days - 1) Look.ACCENT else Look.DIM
                canvas.drawText(d.letters[i], left + bar / 2, height - 7 * density, paint)
            }
        }
    }
}
