package com.lowpoplabs.baandwidthfarms

import android.app.AlertDialog
import android.content.DialogInterface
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
 * Two ways for two devices to meet:
 *
 * - Over Bluetooth (PetExchange). One waits and the other calls; the watch
 *   always waits, a phone does either. This is the one time the app
 *   connects to anything, and only while this page has been asked to.
 * - By a file, a parcel the shared code makes: send it here, get the file to
 *   the other phone however you like, and receive it there.
 *
 * Either way what passes is the farm, the badges and, when a pet is sent,
 * the pet; never a habitat, and nothing of what was heard.
 *
 * Over Bluetooth a pet leaves only when the other device has said it holds
 * it, saved. By a file it leaves only once the file is written, closed and
 * read back whole, and from then until another device has received it, the
 * file is the pet.
 */
class MovePage(private val ui: Ui, private val close: () -> Unit, private val showPet: () -> Unit) {

    companion object {
        /* Which file the owner was asked for (MainActivity hands the answer back). */
        const val SEND_PET = 41
        const val SEND_FARM = 42
        const val RECEIVE = 43
        /* Android was asked to allow the Bluetooth exchange. */
        const val ALLOW = 44
    }

    private fun dp(n: Int) = ui.dp(n)

    private val body = LinearLayout(ui.activity).apply { orientation = LinearLayout.VERTICAL }
    private var built: Triple<Boolean, String, Boolean>? = null
    private var exchange: PetExchange? = null
    private var waitingToStart: Pair<Boolean, Boolean>? = null     // call or wait, and give or not, while Android asks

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
        val now = Triple(h.empty, h.name, h.egg)
        if (now != built) {
            built = now
            build(h.empty, h.name, h.egg)
        }
    }

    private fun build(empty: Boolean, name: String, egg: Boolean) {
        body.removeAllViews()
        if (empty) {
            body.addView(ui.text(18f, Look.ACCENT).apply {
                text = "The pasture is empty."
                setPadding(dp(4), dp(8), dp(4), 0)
            })
            body.addView(words("To bring a pet here, send it from the other device. The farm and badges are " +
                "shared at the same time."))
        } else {
            body.addView(words("A pet lives on one device at a time. A visit shares the farm and badges, and " +
                "the pet stays."))
        }

        body.addView(ui.heading("Over Bluetooth"))
        body.addView(ui.para().apply {
            text = "With the watch: start on the watch, which waits, then tap \"Call the other device\" " +
                "here. That holds whichever way the pet is going. Between two phones, either can wait.\n\n" +
                "Each time, Android asks you to pair with a six-digit code, which proves both are in your " +
                "hands. Nothing else is ever connected to."
        })
        body.addView(ui.button("Call the other device") { choose(true, empty, name, egg) }, ui.wide().apply { topMargin = dp(12) })
        body.addView(ui.button("Wait for a call from a phone") { choose(false, empty, name, egg) }, ui.wide().apply { topMargin = dp(10) })
        body.addView(ui.para().apply {
            text = "A pet leaves only when the other device has it safe. If the link drops, nothing is lost: " +
                "try again."
        })

        body.addView(ui.heading("By a file"))
        body.addView(ui.para().apply {
            text = "Between two phones: send here, get the file to the other phone, and receive it there. " +
                "Nothing is connected to. The watch cannot take a file."
        })
        body.addView(ui.button("Receive from a file") { pick(RECEIVE, "") }, ui.wide().apply { topMargin = dp(12) })
        body.addView(ui.para().apply {
            text = "Joins the other device's farm and badges into this one. A pet in the file moves in, " +
                "if this pasture is empty or holds an unhatched egg."
        })
        body.addView(ui.button("Send the farm and badges to a file") { pick(SEND_FARM, "farm") },
            ui.wide().apply { topMargin = dp(12) })
        if (!empty) {
            val who = name.ifEmpty { "the pet" }
            body.addView(ui.button("Send $who to a file...") { askSendFile(name) }, ui.wide().apply { topMargin = dp(12) })
            body.addView(ui.para().apply {
                text = "It leaves when its file is written whole, and this pasture is then empty. Until " +
                    "another device has received the file, the file is the pet."
            })
        }

        if (empty) {
            body.addView(ui.heading("Or start afresh"))
            body.addView(words("An egg of the first generation, here."))
            body.addView(ui.button("A new egg...") { askEgg() }, ui.wide().apply { topMargin = dp(10) })
        }
    }

    private fun words(text: String) = ui.text(15f, Look.TEXT).apply {
        this.text = text
        setPadding(dp(4), dp(8), dp(4), 0)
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

    /* ---- Over Bluetooth -------------------------------------------------------------- */

    /*
     * Visit, or send the pet to the other device? A phone that holds only an
     * unhatched egg can also be sent a pet, and its first choice says so; a
     * hatched pet cannot be given a companion, so there it is a plain visit.
     */
    private fun choose(call: Boolean, empty: Boolean, name: String, egg: Boolean) {
        if (exchange != null) {
            return
        }
        if (empty) {
            allowThen(call, false)
            return
        }
        val who = name.ifEmpty { "the pet" }
        AlertDialog.Builder(ui.activity)
            // A question, so that it is not taken for the calling or the waiting having begun.
            .setTitle(if (call) "Choose one to start calling" else "Choose one to start waiting")
            .setItems(
                arrayOf(if (egg) "Visit, or receive a pet" else "Visit", "Send $who to the other device...")
            ) { _, which ->
                if (which == 0) {
                    allowThen(call, false)
                } else {
                    ui.hold(
                        "${name.ifEmpty { "This pet" }} leaves this phone.", Look.WARN,
                        "It goes to the other device, and this pasture is then empty. It leaves only when " +
                            "the other device has it safe.",
                        "Hold to send", "Keep it here"
                    ) { allowThen(call, true) }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun needs(call: Boolean) = if (call) PetExchange.toCall() else PetExchange.toWait()

    private fun allowThen(call: Boolean, give: Boolean) {
        if (PetExchange.allowed(ui.activity, needs(call))) {
            begin(call, give)
        } else {
            waitingToStart = Pair(call, give)
            ui.activity.requestPermissions(needs(call), ALLOW)
        }
    }

    /** Android has asked the owner about the permissions the exchange needs. */
    fun permissionsAnswered(request: Int) {
        val wanted = waitingToStart
        if (request != ALLOW || wanted == null) {
            return
        }
        waitingToStart = null
        if (PetExchange.allowed(ui.activity, needs(wanted.first))) {
            begin(wanted.first, wanted.second)
        } else {
            say("Android has not allowed this app to use Bluetooth for a move or visit (\"Nearby devices\"), " +
                "so it cannot. Nothing has changed.")
        }
    }

    private fun begin(call: Boolean, give: Boolean) {
        val words = ui.text(15f, Look.TEXT).apply {
            text = "Starting."
            setPadding(dp(24), dp(16), dp(24), dp(4))
        }
        val showing = AlertDialog.Builder(ui.activity)
            .setTitle(if (call) "Calling" else "Waiting for a call")
            .setView(words)
            .setCancelable(false)
            .setNegativeButton("Stop", null)
            .create()
        val x = PetExchange(ui.activity.applicationContext, give) { step, text, movedPet ->
            if (step == PetExchange.Step.ENDED) {
                exchange = null
                showing.dismiss()
                built = null
                if (movedPet) {
                    showPet()
                } else {
                    read()
                }
                say(text)
            } else {
                words.text = text
            }
        }
        exchange = x
        // "Stop" asks the exchange to end; the words stay up until it has, and says how.
        showing.setOnShowListener {
            showing.getButton(DialogInterface.BUTTON_NEGATIVE).setOnClickListener { x.stop() }
        }
        showing.show()
        if (call) {
            x.call()
        } else {
            x.waitForCall()
        }
    }

    /* ---- By a file ------------------------------------------------------------------- */

    private fun askSendFile(name: String) {
        val who = name.ifEmpty { "This pet" }
        ui.hold(
            "$who leaves this phone.", Look.WARN,
            "It goes into a file that you choose a place for, and this pasture is then empty. Until " +
                "another device has received that file, the file is the pet: keep it safe, and " +
                "receive it on one device only.",
            "Hold to send", "Keep it here"
        ) { pick(SEND_PET, name) }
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
                say(problem ?: ("The farm and badges are in the file. Receive it on the other device so that " +
                    "one has the same.\n\nFor this one to have what that one has, send its farm and " +
                    "badges back the same way."))
            }
            RECEIVE -> Pet.receive(file) { answer ->
                if (answer == Pet.Arrival.PET_ARRIVED) {
                    showPet()
                }
                say(when (answer) {
                    Pet.Arrival.PET_ARRIVED -> "The pet has arrived, with the farm and badges.\n\nDelete the " +
                        "file now: the pet lives here, and the file must not be received anywhere else."
                    Pet.Arrival.FARMS_LEVEL -> "The other device's farm and badges are joined into this one."
                    Pet.Arrival.DAMAGED -> "That is not a Baandwidth Farms parcel, or it did not arrive whole. " +
                        "Nothing changed."
                    Pet.Arrival.NEWER -> "That was made by a newer version. Update this phone first. Nothing changed."
                    Pet.Arrival.WRONG_REALM -> "That came from a test build and this is the real app, or the " +
                        "other way about. A test build and a real one never share. Nothing changed."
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
