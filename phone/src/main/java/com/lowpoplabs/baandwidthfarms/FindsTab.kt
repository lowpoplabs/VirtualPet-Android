package com.lowpoplabs.baandwidthfarms

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.lowpoplabs.baandwidthfarms.pet.Pet

/*
 * The Finds tab: what the pet and its owner have collected. Four pages
 * behind four buttons at the top: the food-dex, the badges, the places, and
 * the farm, where pets that have lived a full life retire (and where the
 * living one is sent, as on the watch).
 *
 * The rows come from the shared code, already in the watch's order and
 * words (Pet.dex, Pet.badges, Pet.places, Pet.farm). The explaining
 * paragraphs are copied from the watch's pages (build_badges, build_places,
 * build_farm and build_retire in the shared pet_pages.c).
 *
 * Each retired pet has the watch's small picture of it, drawn here from the
 * shared code's own list of pieces.
 */
class FindsTab(private val activity: Activity, private val showPet: () -> Unit) : Pet.Watcher {

    private val ui = Ui(activity)
    private fun dp(n: Int) = ui.dp(n)

    private val pages = listOf("Food-dex", "Badges", "Places", "Farm")
    private val icons = listOf(
        R.drawable.finds_dex, R.drawable.finds_badges, R.drawable.finds_places, R.drawable.finds_farm
    )
    private val chips = ArrayList<TextView>()
    private var page = 0
    private val body = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    private val scroller = ui.scroll(ui.column().apply { addView(body) })

    val view: View = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        addView(ui.text(22f, Look.BRIGHT).apply {
            text = "Finds"
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(20), dp(16), dp(20), dp(8))
        })
        addView(LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(12), 0, dp(12), dp(4))
            for ((i, title) in pages.withIndex()) {
                val chip = ui.text(13f, Look.TEXT).apply {
                    text = title
                    gravity = Gravity.CENTER
                    setPadding(0, dp(8), 0, dp(8))
                    val side = dp(22)
                    setCompoundDrawables(
                        null, activity.getDrawable(icons[i])?.mutate()?.apply { setBounds(0, 0, side, side) }, null, null
                    )
                    compoundDrawablePadding = dp(3)
                    setOnClickListener { open(i) }
                }
                chips.add(chip)
                addView(chip, LinearLayout.LayoutParams(0, ui.wrap, 1f).apply {
                    leftMargin = dp(4)
                    rightMargin = dp(4)
                })
            }
        })
        addView(scroller, LinearLayout.LayoutParams(ui.match, 0, 1f))
    }

    init {
        open(0)
    }

    private fun open(which: Int) {
        page = which
        for ((i, chip) in chips.withIndex()) {
            chip.background = ui.round(if (i == which) Look.PRESS else Look.PANEL)
            val color = if (i == which) Look.ACCENT else Look.DIM
            chip.setTextColor(color)
            chip.compoundDrawableTintList = ColorStateList.valueOf(color)
        }
        body.removeAllViews()
        scroller.scrollTo(0, 0)
        changed()
    }

    /** The tab came into sight: read the open page, and watch for changes. */
    fun start() {
        Pet.watch(this)
        changed()
    }

    fun stop() = Pet.watch(null)

    override fun changed() {
        val asked = page
        when (page) {
            0 -> Pet.dex { if (page == asked) showDex(it) }
            1 -> Pet.badges { if (page == asked) showBadges(it) }
            2 -> Pet.places { if (page == asked) showPlaces(it) }
            else -> Pet.farm { if (page == asked) showFarm(it) }
        }
    }

    /* The line about what was just eaten belongs to the Pet tab. */
    override fun line(text: String?, find: Boolean) = Unit

    /* ---- Food-dex --------------------------------------------------------------- */

    private fun showDex(d: Pet.Dex) {
        body.removeAllViews()
        if (d.empty) {
            // The food-dex is the pet's own, and went with it.
            body.addView(ui.noPet())
            return
        }
        body.addView(summary(d.tasted, if (d.complete) Look.ACCENT else Look.DIM))
        for ((title, foods) in listOf("Wi-Fi" to d.wifi, "Bluetooth" to d.bluetooth, "Towers" to d.towers)) {
            if (foods.isEmpty()) {
                continue    // no towers on this device, and none eaten anywhere else
            }
            body.addView(ui.heading(title))
            body.addView(ui.panel().apply {
                for (f in foods) {
                    addView(LinearLayout(activity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(0, dp(5), 0, dp(5))
                        // Not yet eaten: a shadow where the food will go, as on the watch.
                        addView(dot(if (f.known) f.color else Look.PRESS, 12), LinearLayout.LayoutParams(dp(12), dp(12)))
                        addView(ui.text(16f, if (f.known) Look.TEXT else Look.DIM).apply {
                            text = f.name
                            setPadding(dp(12), 0, 0, 0)
                        }, LinearLayout.LayoutParams(0, ui.wrap, 1f))
                        addView(ui.text(14f, Look.DIM).apply { text = f.times })
                    })
                }
            })
        }
    }

    /* ---- Badges ----------------------------------------------------------------- */

    private fun showBadges(b: Pet.Badges) {
        body.removeAllViews()
        body.addView(summary(b.earned, Look.DIM))
        body.addView(ui.panel().apply {
            layoutParams = ui.wide().apply { topMargin = dp(8) }
            for (r in b.badges) {
                addView(badgeRow(if (r.earned) Look.ACCENT else Look.PRESS, r.earned, r.name, r.how))
            }
        })
        body.addView(ui.heading("Places"))
        body.addView(ui.panel().apply {
            for (r in b.places) {
                addView(badgeRow(TIER[r.tier.coerceIn(0, 3)], r.tier > 0, r.name, r.how))
            }
        })
        body.addView(ui.para().apply {
            text = "Silver at 3, gold at 10. Only the kind of place is kept, never its name."
        })
        body.addView(ui.heading("Travel"))
        body.addView(ui.panel().apply {
            for (r in b.travel) {
                addView(badgeRow(TIER[r.tier.coerceIn(0, 3)], r.tier > 0, r.name, r.how))
            }
        })
        body.addView(ui.para().apply {
            text = "On foot: 10, 50 and 200 miles. Riding: 100, 1,000 and 5,000. All your pets count " +
                "together. Only the distance is kept, never where. This phone does not measure " +
                "distance yet."
        })
        body.addView(ui.heading("Towers"))
        body.addView(ui.panel().apply {
            for (r in b.towers) {
                addView(badgeRow(TIER[r.tier.coerceIn(0, 3)], r.tier > 0, r.name, r.how))
            }
        })
        body.addView(ui.para().apply {
            text = "Silver at 1,000, gold at 5,000. All your pets count together. Only the count is " +
                "kept, never which towers."
        })
    }

    private fun badgeRow(mark: Int, earned: Boolean, name: String, how: String) = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(6), 0, dp(6))
        addView(ui.text(14f, 0xFF10141A.toInt()).apply {
            text = if (earned) "✓" else ""
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            background = circle(mark)
        }, LinearLayout.LayoutParams(dp(28), dp(28)))
        addView(LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, 0, 0)
            addView(ui.text(16f, if (earned) Look.TEXT else Look.DIM).apply { text = name })
            addView(ui.text(13f, Look.DIM).apply { text = how })
        }, LinearLayout.LayoutParams(0, ui.wrap, 1f))
    }

    /* ---- Places ----------------------------------------------------------------- */

    private fun showPlaces(p: Pet.Places) {
        body.removeAllViews()
        body.addView(summary(p.here, when (p.hereKind) {
            "a" -> Look.ACCENT
            "w" -> Look.WARN
            else -> Look.DIM
        }))
        if (p.habitats.isEmpty()) {
            body.addView(ui.text(15f, Look.TEXT).apply {
                text = "No places yet. Ten minutes in one spot and the pet makes it a habitat."
                setPadding(dp(4), dp(14), dp(4), 0)
            })
        } else {
            body.addView(ui.panel().apply {
                layoutParams = ui.wide().apply { topMargin = dp(8) }
                for (h in p.habitats) {
                    addView(LinearLayout(activity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(0, dp(6), 0, dp(6))
                        addView(LinearLayout(activity).apply {
                            orientation = LinearLayout.VERTICAL
                            addView(ui.text(16f, if (h.here) Look.ACCENT else Look.TEXT).apply { text = h.label })
                            addView(ui.text(13f, Look.DIM).apply { text = h.visits })
                        }, LinearLayout.LayoutParams(0, ui.wrap, 1f))
                        addView(ui.text(14f, Look.TEXT).apply {
                            text = if (h.name.isEmpty()) "Name it" else "Rename"
                            background = ui.round(Look.PRESS)
                            setPadding(dp(14), dp(8), dp(14), dp(8))
                            setOnClickListener {
                                ui.askName("Name this place", h.name) { Pet.namePlace(h.id, it) }
                            }
                        })
                    })
                }
            })
        }
        body.addView(ui.para().apply {
            text = "A place is known by scrambled prints of the networks around it. " +
                "No network names or addresses are kept."
        })
    }

    /* ---- The farm ---------------------------------------------------------------- */

    private fun showFarm(f: Pet.Farm) {
        body.removeAllViews()
        if (f.residents.isEmpty()) {
            body.addView(ui.text(16f, Look.TEXT).apply {
                text = "The farm is empty."
                gravity = Gravity.CENTER
                setPadding(0, dp(40), 0, 0)
            })
            body.addView(ui.para().apply {
                text = "Pets that have lived a full life retire here."
                gravity = Gravity.CENTER
                setPadding(0, dp(6), 0, dp(30))
            })
        } else {
            for (r in f.residents) {
                body.addView(ui.panel().apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    layoutParams = ui.wide().apply { topMargin = dp(10) }
                    addView(FarmPicture(activity, r.picture, f.iconSize), LinearLayout.LayoutParams(dp(64), dp(64)))
                    addView(LinearLayout(activity).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(dp(14), 0, 0, 0)
                        addView(ui.text(17f, Look.ACCENT).apply {
                            text = r.name
                            typeface = Typeface.DEFAULT_BOLD
                        })
                        addView(ui.text(15f, Look.TEXT).apply {
                            text = r.form
                            setPadding(0, dp(2), 0, 0)
                        })
                        addView(ui.text(13f, Look.DIM).apply {
                            text = r.life
                            setPadding(0, dp(2), 0, 0)
                        })
                    }, LinearLayout.LayoutParams(0, ui.wrap, 1f))
                })
            }
            if (f.movedOn.isNotEmpty()) {
                body.addView(ui.para().apply { text = f.movedOn })
            }
        }

        // The retiring line is the watch's button when the pet can retire, and otherwise says why not yet.
        if (f.empty) {
            // No pet lives here to retire.
        } else if (f.canRetire) {
            body.addView(ui.button(f.retiring) { askRetire(f.petName) }, ui.wide().apply { topMargin = dp(20) })
        } else {
            body.addView(ui.para().apply {
                text = f.retiring
                gravity = Gravity.CENTER
                setPadding(dp(4), dp(20), dp(4), 0)
            })
        }
    }

    private fun askRetire(name: String) {
        ui.hold(
            "${name.ifEmpty { "This pet" }} has lived a full life.", Look.ACCENT,
            "It moves to the farm and leaves an egg that takes after it. Your badges, places " +
                "and settings stay; the egg starts its own diet and food-dex.",
            "Hold to retire", "Wait a while longer"
        ) {
            Pet.retire()
            // To the pet's own tab: that is where the goodbye and the new egg are seen.
            showPet()
        }
    }

    /* ---- Pieces -------------------------------------------------------------------- */

    private fun summary(words: String, color: Int) = ui.text(15f, color).apply {
        text = words
        setPadding(dp(4), dp(8), dp(4), 0)
    }

    private fun circle(color: Int) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(color)
    }

    private fun dot(color: Int, size: Int) = View(activity).apply {
        background = circle(color)
        minimumWidth = dp(size)
        minimumHeight = dp(size)
    }

    /*
     * A retired pet's small picture, as the watch's farm shows it: the shared
     * code's list of rounded boxes (pet_farm_icon), drawn in order at this
     * view's size on the watch's field colour, and cut off at its square,
     * since a tail or a mane may run a little past the edge.
     */
    private class FarmPicture(context: Context, private val parts: List<Pet.IconPart>, private val square: Int) :
        View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val edge = Path()

        override fun onDraw(canvas: Canvas) {
            val k = width.toFloat() / square.coerceAtLeast(1)
            edge.reset()
            edge.addRoundRect(0f, 0f, width.toFloat(), height.toFloat(), 6 * k, 6 * k, Path.Direction.CW)
            canvas.clipPath(edge)
            canvas.drawColor(FIELD)
            for (p in parts) {
                paint.color = p.color
                canvas.drawRoundRect(p.x * k, p.y * k, (p.x + p.w) * k, (p.y + p.h) * k, p.radius * k, p.radius * k, paint)
            }
        }
    }

    private companion object {
        /* The farm's field, behind each picture (FARM_FIELD in the shared pet_pages.c). */
        const val FIELD = 0xFF14241A.toInt()

        /* A place badge's mark: none, bronze, silver, gold (TIER_COLOR in the shared pet_pages.c). */
        val TIER = intArrayOf(Look.PRESS, 0xFFCD7F32.toInt(), 0xFFC8CCD4.toInt(), 0xFFFFD54A.toInt())
    }
}
