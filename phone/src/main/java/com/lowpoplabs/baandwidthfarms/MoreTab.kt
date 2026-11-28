package com.lowpoplabs.baandwidthfarms

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.lowpoplabs.baandwidthfarms.pet.Pet

/*
 * The More tab: the pet's own settings, with "Start over" at their foot as
 * on the watch, and the way to the phone's settings.
 *
 * The rows and their values come from the shared code (Pet.more), which
 * decides which settings this phone has, and each step goes back to it. The
 * explaining paragraphs and the start-over wording are copied from the
 * watch's pages (build_settings and build_reset in the shared pet_pages.c),
 * changed only where they spoke of the watch's swipes.
 */
class MoreTab(
    private val activity: Activity,
    private val version: String,
    private val showPet: () -> Unit,
) : Pet.Watcher {

    private val ui = Ui(activity)
    private fun dp(n: Int) = ui.dp(n)

    private val settings = ui.panel()
    private val values = HashMap<Int, TextView>()
    private var listed = emptyList<Int>()
    private val aboutSpeed = ui.para()
    private val aboutLog = ui.para()
    // Only while Dev log is on, as the watch only answers a hold on its Settings title then.
    private val preview = ui.button("Preview every form") {
        // To the pet first, so that its tab is watching when the first form is announced.
        showPet()
        Pet.preview()
    }
    private val aboutPreview = ui.para().apply {
        text = "Shows each stage and form in the pet's square. Tap the pet to move on. " +
            "Only the picture changes; the pet itself is untouched."
    }
    private val status = ui.text(15f, Look.TEXT)
    private var petName = ""

    val view: View = ui.scroll(ui.column().apply {
        addView(ui.text(22f, Look.BRIGHT).apply {
            text = "More"
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(4), dp(12), dp(4), dp(4))
        })

        addView(ui.heading("The pet's settings"))
        addView(settings)
        addView(ui.para().apply {
            text = "Pet: pause it when the device sits on a shelf; its time stands still and it stops scanning."
        })
        addView(aboutSpeed)
        addView(aboutLog)
        addView(preview, ui.wide().apply { topMargin = dp(12) })
        addView(aboutPreview)
        addView(ui.button("Start over...") { askStartOver() }, ui.wide().apply { topMargin = dp(16) })

        addView(ui.heading("The phone"))
        addView(ui.panel().apply {
            addView(status)
            addView(ui.button("Phone settings") {
                activity.startActivity(Intent(activity, SettingsActivity::class.java))
            }, ui.wide().apply { topMargin = dp(10) })
        })

        addView(ui.para().apply {
            gravity = Gravity.CENTER
            text = "Baandwidth Farms $version\nShared pet code ${Pet.sharedVersion}"
            setPadding(0, dp(20), 0, dp(8))
        })
    })

    override fun changed() = Pet.more { m ->
        petName = m.name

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
        preview.visibility = if (m.devLogOn) View.VISIBLE else View.GONE
        aboutPreview.visibility = preview.visibility
    }

    /* A setting can only be stepped, as on the watch: each step is applied and makes its sound. */
    private fun settingRow(s: Pet.Setting) = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(4), 0, dp(4))
        addView(ui.text(16f, Look.TEXT).apply { text = s.label }, LinearLayout.LayoutParams(0, ui.wrap, 1f))
        val value = ui.text(16f, Look.ACCENT).apply { setPadding(dp(8), 0, dp(12), 0) }
        values[s.id] = value
        addView(value)
        addView(step("−", "${s.label}: back") { Pet.stepSetting(s.id, -1) }, LinearLayout.LayoutParams(dp(44), dp(40)))
        addView(step("+", "${s.label}: on") { Pet.stepSetting(s.id, 1) }, LinearLayout.LayoutParams(dp(44), dp(40)).apply { leftMargin = dp(8) })
    }

    private fun step(sign: String, says: String, tap: () -> Unit) = TextView(activity).apply {
        text = sign
        contentDescription = says
        textSize = 20f
        gravity = Gravity.CENTER
        setTextColor(Look.BRIGHT)
        background = ui.round(Look.PRESS)
        setOnClickListener { tap() }
    }

    private fun askStartOver() {
        val who = petName.ifEmpty { "this pet" }
        ui.hold(
            "This says goodbye to $who for good.", Look.WARN,
            "Its journal, badges, places, food-dex and diet history go with it, and so does " +
                "the farm. A new egg takes its place. Your settings stay as they are.",
            "Hold to start over", "Keep the pet"
        ) {
            Pet.startOver()
            // To the pet's own tab: that is where the new egg is seen.
            showPet()
        }
    }

    /** The tab came into sight: read everything, and watch for changes. */
    fun start() {
        Pet.watch(this)
        changed()
        listening()
    }

    fun stop() = Pet.watch(null)

    /* The line about what was just eaten belongs to the Pet tab. */
    override fun line(text: String?, find: Boolean) = Unit

    /** Whether the pet is listening, in a line. Asked for every couple of seconds while in sight. */
    fun listening() {
        val on = ListenService.running
        status.text = when {
            ListenService.problem.isNotEmpty() -> ListenService.problem
            !on -> "Not listening, so the pet has nothing to eat."
            ListenService.towersOn -> "Listening for Bluetooth, Wi-Fi and phone towers."
            ListenService.wifiOn -> "Listening for Bluetooth and Wi-Fi."
            ListenService.wifiHeldBack -> "Listening for Bluetooth only, since the phone restarted."
            else -> "Listening for Bluetooth only."
        }
    }
}
