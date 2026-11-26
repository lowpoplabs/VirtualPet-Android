package com.lowpoplabs.baandwidthfarms

import android.app.AlertDialog
import android.graphics.Typeface
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.lowpoplabs.baandwidthfarms.pet.Pet

/*
 * The pet's card, as on the watch (build_info in the shared pet_pages.c):
 * its name and the way to change it, its facts, and its favourite food. It
 * opens from the Pet tab by holding the pet, as on the watch, or by tapping
 * its name.
 *
 * Retiring is here only until the farm is built on the Finds tab, which is
 * where the watch has it.
 *
 * The words and values come from the shared code (Pet.card); the paragraph
 * under the favourite and the retiring wording are copied from the watch's
 * pages.
 */
class PetCard(private val ui: Ui, private val close: () -> Unit, private val retired: () -> Unit) {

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
    private val retire = ui.button("") { askRetire() }
    private val retireWhy = ui.para()
    private var card: Pet.Card? = null

    val view: View = ui.scroll(ui.column().apply {
        addView(ui.text(16f, Look.DIM).apply {
            text = "‹  Pet"
            setPadding(ui.dp(4), ui.dp(14), ui.dp(24), ui.dp(10))
            setOnClickListener { close() }
        }, LinearLayout.LayoutParams(ui.wrap, ui.wrap))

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

        addView(retire, ui.wide().apply { topMargin = ui.dp(20) })
        addView(retireWhy.apply { setPadding(ui.dp(4), ui.dp(20), ui.dp(4), 0) })
    })

    /** Reads the card again from the shared code. */
    fun read() = Pet.card { c ->
        card = c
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

        // The retiring line is the watch's button when the pet can retire, and otherwise says why not yet.
        retire.text = c.retiringLine
        retire.visibility = if (c.canRetire) View.VISIBLE else View.GONE
        retireWhy.text = c.retiringLine
        retireWhy.visibility = if (c.canRetire) View.GONE else View.VISIBLE
    }

    private fun fact(what: String, value: String) {
        facts.addView(LinearLayout(ui.activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, ui.dp(4), 0, ui.dp(4))
            addView(ui.text(15f, Look.DIM).apply { text = what }, LinearLayout.LayoutParams(ui.dp(110), ui.wrap))
            addView(ui.text(15f, Look.TEXT).apply { text = value }, LinearLayout.LayoutParams(0, ui.wrap, 1f))
        })
    }

    /* Naming the pet. It keeps twelve letters; the shared code cuts anything longer, saves, and says to read again. */
    private fun askName() {
        val box = EditText(ui.activity).apply {
            setText(card?.name ?: "")
            setSelection(text.length)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            filters = arrayOf(InputFilter.LengthFilter(12))
            hint = "Up to 12 letters"
        }
        val holder = FrameLayout(ui.activity).apply {
            setPadding(ui.dp(20), ui.dp(8), ui.dp(20), 0)
            addView(box)
        }
        AlertDialog.Builder(ui.activity)
            .setTitle("Name your pet")
            .setView(holder)
            .setPositiveButton("Save") { _, _ -> Pet.rename(box.text.toString().trim()) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun chooseFavourite() {
        val c = card ?: return
        AlertDialog.Builder(ui.activity)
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
        ui.hold(
            "$who has lived a full life.", Look.ACCENT,
            "It moves to the farm and leaves an egg that takes after it. Your badges, places " +
                "and settings stay; the egg starts its own diet and food-dex.",
            "Hold to retire", "Wait a while longer"
        ) {
            Pet.retire()
            retired()
        }
    }
}
