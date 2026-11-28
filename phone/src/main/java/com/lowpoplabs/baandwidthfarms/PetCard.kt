package com.lowpoplabs.baandwidthfarms

import android.app.AlertDialog
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import com.lowpoplabs.baandwidthfarms.pet.Pet

/*
 * The pet's card, as on the watch (build_info in the shared pet_pages.c):
 * its name and the way to change it, its facts, its favourite food, and the
 * way to move it to another device. It opens from the Pet tab by holding the
 * pet, as on the watch, or by tapping its name.
 * Retiring is on the farm, on the Finds tab, as on the watch.
 *
 * The words and values come from the shared code (Pet.card); the paragraphs
 * are copied from the watch's page. With no pet here it says so, as the
 * watch's does, and offers to bring one.
 */
class PetCard(private val ui: Ui, private val close: () -> Unit, private val openMove: () -> Unit) {

    private val name = ui.text(24f, Look.ACCENT).apply { typeface = Typeface.DEFAULT_BOLD }
    private val rename = ui.button("Rename") { askName() }
    private val bell = ui.text(15f, Look.WARN)
    private val facts = ui.panel()
    private val favourite = ui.button("") { chooseFavourite() }
    private val favouriteWhy = ui.para().apply {
        text = "Tap to choose. Its favourite food counts for more in what it grows into, " +
            "which helps where there is mostly Wi-Fi or mostly Bluetooth about."
    }
    private val underfed = ui.text(15f, Look.WARN).apply {
        text = "Underfed: it needs a good few meals to recover."
        setPadding(ui.dp(4), ui.dp(10), ui.dp(4), 0)
    }
    private var card: Pet.Card? = null

    /* Everything about the pet, shown while one lives here. */
    private val pet = LinearLayout(ui.activity).apply {
        orientation = LinearLayout.VERTICAL
        addView(LinearLayout(ui.activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ui.dp(4), 0, 0, 0)
            addView(name, LinearLayout.LayoutParams(0, ui.wrap, 1f))
            addView(rename, LinearLayout.LayoutParams(ui.wrap, ui.wrap))
        })
        addView(bell.apply { setPadding(ui.dp(4), ui.dp(6), ui.dp(4), 0) })

        addView(facts.apply { layoutParams = ui.wide().apply { topMargin = ui.dp(12) } })

        addView(favourite, ui.wide().apply { topMargin = ui.dp(12) })
        addView(favouriteWhy)
        addView(underfed)

        addView(ui.button("Move or visit") { openMove() }, ui.wide().apply { topMargin = ui.dp(20) })
        addView(ui.para().apply {
            text = "A pet lives on one device at a time. Move it to another of your devices, or " +
                "visit to share the farm and badges."
        })
    }

    /* An empty pasture: no pet to describe, only how one comes to be here. */
    private val empty = LinearLayout(ui.activity).apply {
        orientation = LinearLayout.VERTICAL
        addView(ui.text(18f, Look.ACCENT).apply {
            text = "The pasture is empty."
            setPadding(ui.dp(4), ui.dp(4), ui.dp(4), 0)
        })
        addView(ui.text(15f, Look.TEXT).apply {
            text = "Its pet has moved to another device. The farm, your badges and your places " +
                "are still here, and place badges still count."
            setPadding(ui.dp(4), ui.dp(8), ui.dp(4), 0)
        })
        addView(ui.button("Bring a pet here") { openMove() }, ui.wide().apply { topMargin = ui.dp(16) })
    }

    val view: View = ui.scroll(ui.column().apply {
        addView(ui.text(16f, Look.DIM).apply {
            text = "‹  Pet"
            setPadding(ui.dp(4), ui.dp(14), ui.dp(24), ui.dp(10))
            setOnClickListener { close() }
        }, LinearLayout.LayoutParams(ui.wrap, ui.wrap))
        addView(pet)
        addView(empty)
    })

    /** Reads the card again from the shared code. */
    fun read() = Pet.card { c ->
        card = c
        pet.visibility = if (c.empty) View.GONE else View.VISIBLE
        empty.visibility = if (c.empty) View.VISIBLE else View.GONE
        if (c.empty) {
            return@card
        }
        name.text = c.name.ifEmpty { "(no name yet)" }
        name.setTextColor(if (c.name.isEmpty()) Look.DIM else Look.ACCENT)
        rename.text = if (c.name.isEmpty()) "Name it" else "Rename"
        bell.text = c.bell
        bell.visibility = if (c.bell.isEmpty()) View.GONE else View.VISIBLE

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
    }

    private fun fact(what: String, value: String) {
        facts.addView(LinearLayout(ui.activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, ui.dp(4), 0, ui.dp(4))
            addView(ui.text(15f, Look.DIM).apply { text = what }, LinearLayout.LayoutParams(ui.dp(110), ui.wrap))
            addView(ui.text(15f, Look.TEXT).apply { text = value }, LinearLayout.LayoutParams(0, ui.wrap, 1f))
        })
    }

    private fun askName() = ui.askName("Name your pet", card?.name ?: "") { Pet.rename(it) }

    private fun chooseFavourite() {
        val c = card ?: return
        val choices = c.favourites
        AlertDialog.Builder(ui.activity)
            .setTitle("Favourite food")
            .setSingleChoiceItems(
                choices.map { it.second }.toTypedArray(), choices.indexOfFirst { it.first == c.favourite }
            ) { dialog, which ->
                Pet.setFavourite(choices[which].first)
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
}
