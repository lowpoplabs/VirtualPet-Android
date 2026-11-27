package com.lowpoplabs.baandwidthfarms

import android.app.AlertDialog
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.view.View
import android.widget.LinearLayout
import com.lowpoplabs.baandwidthfarms.pet.Pet
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/*
 * "Move or visit", as on the watch's card (build_move in the shared
 * pet_pages.c): a pet lives on one device at a time and can be moved to
 * another, and the farm and badges are brought level whenever two devices
 * meet. It opens from the pet's card.
 *
 * On this phone the meeting is by a file, a parcel the shared code makes:
 * send it here, get the file to the other device however you like, and
 * receive it there. Nothing is connected to. A parcel holds the farm, the
 * badges and, when a pet is sent, the pet; never a habitat, and nothing of
 * what was heard.
 *
 * A pet leaves only once its file is written, closed and read back whole.
 * From then until another device has received it, the file is the pet.
 */
class MovePage(private val ui: Ui, private val close: () -> Unit, private val showPet: () -> Unit) {

    companion object {
        /* Which file the owner was asked for (MainActivity hands the answer back). */
        const val SEND_PET = 41
        const val SEND_FARM = 42
        const val RECEIVE = 43
    }

    private fun dp(n: Int) = ui.dp(n)

    private val body = LinearLayout(ui.activity).apply { orientation = LinearLayout.VERTICAL }
    private var built: Pair<Boolean, String>? = null

    val view: View = ui.scroll(ui.column().apply {
        addView(ui.text(16f, Look.DIM).apply {
            text = "‹  Card"
            setPadding(dp(4), dp(14), dp(24), dp(10))
            setOnClickListener { close() }
        }, LinearLayout.LayoutParams(ui.wrap, ui.wrap))
        addView(ui.text(22f, Look.BRIGHT).apply {
            text = "Move or visit"
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(4), 0, dp(4), dp(4))
        })
        addView(body)
    })

    /** Reads again whether a pet lives here, and lays the page out for that. */
    fun read() = Pet.home { h ->
        // Built only when what it says would change, so a finger on a button is not lost.
        val now = Pair(h.empty, h.name)
        if (now != built) {
            built = now
            build(h.empty, h.name)
        }
    }

    private fun build(empty: Boolean, name: String) {
        body.removeAllViews()
        if (empty) {
            body.addView(ui.text(18f, Look.ACCENT).apply {
                text = "The pasture is empty."
                setPadding(dp(4), dp(8), dp(4), 0)
            })
            body.addView(words("To bring a pet here, send it to a file on the other device and receive that " +
                "file here. The same meeting brings the two farms level."))
        } else {
            body.addView(words("A pet lives on one device at a time. The farm and badges are the same on all " +
                "of them once they have met."))
        }
        body.addView(ui.para().apply {
            text = "This phone meets another device by a file: send here, get the file to the other " +
                "device, and receive it there. Nothing is connected to. The watch cannot take a file; " +
                "moving a pet to or from the watch, over Bluetooth, is not built into the phone yet."
        })

        body.addView(ui.button("Receive from a file") { pick(RECEIVE, "") }, ui.wide().apply { topMargin = dp(16) })
        body.addView(ui.para().apply {
            text = "Joins the other device's farm and badges into this one. A pet in the file moves in, " +
                "if this pasture is empty or holds an unhatched egg."
        })

        body.addView(ui.button("Visit: send the farm to a file") { pick(SEND_FARM, "farm") },
            ui.wide().apply { topMargin = dp(16) })
        body.addView(ui.para().apply {
            text = (if (empty) "" else "The pet stays here. ") +
                "Receiving that file on another device brings its farm and badges level with this one."
        })

        if (empty) {
            body.addView(words("Or start afresh here with an egg of the first generation.").apply {
                setPadding(dp(4), dp(24), dp(4), 0)
            })
            body.addView(ui.button("A new egg...") { askEgg() }, ui.wide().apply { topMargin = dp(10) })
        } else {
            val who = name.ifEmpty { "the pet" }
            body.addView(ui.button("Send $who to a file...") { askSend(name) }, ui.wide().apply { topMargin = dp(24) })
            body.addView(ui.para().apply {
                text = "It leaves when its file is written whole, and this pasture is then empty. Until " +
                    "another device has received the file, the file is the pet."
            })
        }
    }

    private fun words(text: String) = ui.text(15f, Look.TEXT).apply {
        this.text = text
        setPadding(dp(4), dp(8), dp(4), 0)
    }

    private fun askSend(name: String) {
        val who = name.ifEmpty { "This pet" }
        ui.hold(
            "$who leaves this phone.", Look.WARN,
            "It goes into a file that you choose a place for, and this pasture is then empty. Until " +
                "another device has received that file, the file is the pet: keep it safe, and " +
                "receive it on one device only.",
            "Hold to send", "Keep it here"
        ) { pick(SEND_PET, name) }
    }

    private fun askEgg() {
        ui.hold(
            "A new egg for this pasture.", Look.ACCENT,
            "An egg of the first generation starts here. The pet that left is not affected, but it " +
                "cannot come back while another has hatched here.",
            "Hold for a new egg", "Leave it empty"
        ) {
            Pet.newEgg()
            showPet()
        }
    }

    /* Asks Android's own file picker for somewhere to write, or something to read. */
    @Suppress("DEPRECATION")
    private fun pick(request: Int, what: String) {
        val ask = if (request == RECEIVE) {
            Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
        } else {
            val plain = what.filter { it.isLetterOrDigit() }.ifEmpty { "pet" }.lowercase(Locale.US)
            val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
            Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/octet-stream")
                .putExtra(Intent.EXTRA_TITLE, "baandwidth-farms-$plain-$stamp.bfpet")
        }
        try {
            ui.activity.startActivityForResult(ask, request)
        } catch (e: Exception) {
            say("This phone has nothing to pick a file with.")
        }
    }

    /** The owner picked a file (or, with null, did not). */
    fun fileChosen(request: Int, file: Uri?) {
        if (file == null) {
            return
        }
        when (request) {
            SEND_PET -> Pet.send(file, true) { problem ->
                if (problem == null) {
                    showPet()
                    say("It has moved into the file, and this pasture is empty.\n\nThe file is the pet now: " +
                        "keep it safe, receive it on the other device, and then delete it.")
                } else {
                    say("$problem The pet is still here. If a file was left behind, delete it.")
                }
            }
            SEND_FARM -> Pet.send(file, false) { problem ->
                say(problem ?: ("The farm and badges are in the file. Receive it on the other device to bring " +
                    "that one level with this.\n\nTo bring this one level with that one, send its " +
                    "farm back the same way."))
            }
            RECEIVE -> Pet.receive(file) { answer ->
                if (answer == Pet.Arrival.PET_ARRIVED) {
                    showPet()
                }
                say(when (answer) {
                    Pet.Arrival.PET_ARRIVED -> "The pet has arrived, and the farms are joined.\n\nDelete the " +
                        "file now: the pet lives here, and the file must not be received anywhere else."
                    Pet.Arrival.FARMS_LEVEL -> "The other device's farm and badges are joined into this one."
                    Pet.Arrival.DAMAGED -> "That is not a Baandwidth Farms parcel, or it did not arrive whole. " +
                        "Nothing changed."
                    Pet.Arrival.NEWER -> "That was made by a newer version. Update this phone first. Nothing changed."
                    Pet.Arrival.WRONG_REALM -> "That came from a test build and this is the real app, or the " +
                        "other way about. The two never trade. Nothing changed."
                    Pet.Arrival.OCCUPIED -> "A hatched pet lives here. Move or retire it first. Nothing changed."
                    Pet.Arrival.SAME_PET -> "That pet already lives here. Nothing changed."
                    Pet.Arrival.UNREADABLE -> "The file could not be read. Nothing changed."
                })
            }
        }
    }

    private fun say(text: String) {
        AlertDialog.Builder(ui.activity).setMessage(text).setPositiveButton("OK", null).show()
    }
}
