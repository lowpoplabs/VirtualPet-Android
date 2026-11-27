package com.lowpoplabs.baandwidthfarms

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.window.OnBackInvokedDispatcher
import com.lowpoplabs.baandwidthfarms.pet.Pet

/*
 * The app's one screen: five tabs along the bottom. The pet is drawn by the
 * watch project's shared code; everything around it is the phone's own, laid
 * out for a phone, with every word and number read from that same code.
 *
 * Pet (PetTab, with the pet's card), Diet (DietTab, with the recent finds),
 * Journal (JournalTab), Finds (FindsTab: food-dex, badges, places, farm) and
 * More (MoreTab: the pet's settings and the phone's).
 */
class MainActivity : Activity() {

    /* One tab: its page, and how it starts and stops reading the pet. */
    private class Tab(val title: String, val icon: Int, val view: View, val start: () -> Unit, val stop: () -> Unit)

    private lateinit var petTab: PetTab
    private lateinit var moreTab: MoreTab
    private lateinit var tabs: List<Tab>
    private val labels = ArrayList<TextView>()
    private var current = PET
    private var inSight = false

    private val handler = Handler(Looper.getMainLooper())
    private val refresh = object : Runnable {
        override fun run() {
            petTab.listening()
            moreTab.listening()
            handler.postDelayed(this, 2000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val version = packageManager.getPackageInfo(packageName, 0).versionName ?: ""
        Pet.start(this, version, false)
        val dp = resources.displayMetrics.density

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            // Keep clear of the status bar and the gesture bar.
            setOnApplyWindowInsetsListener { v, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
        }

        petTab = PetTab(this)
        val diet = DietTab(this)
        val journal = JournalTab(this)
        val finds = FindsTab(this) { open(PET) }
        moreTab = MoreTab(this, version) { open(PET) }
        tabs = listOf(
            Tab("Pet", R.drawable.tab_pet, petTab.view, petTab::start, petTab::stop),
            Tab("Diet", R.drawable.tab_diet, diet.view, diet::start, diet::stop),
            Tab("Journal", R.drawable.tab_journal, journal.view, journal::start, journal::stop),
            Tab("Finds", R.drawable.tab_finds, finds.view, finds::start, finds::stop),
            Tab("More", R.drawable.tab_more, moreTab.view, moreTab::start, moreTab::stop),
        )
        val pages = FrameLayout(this)
        for (tab in tabs) {
            pages.addView(tab.view)
        }
        root.addView(pages, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Look.PANEL)
        }
        for ((i, tab) in tabs.withIndex()) {
            val label = TextView(this).apply {
                text = tab.title
                textSize = 12f
                gravity = Gravity.CENTER
                setPadding(0, (10 * dp).toInt(), 0, (10 * dp).toInt())
                val side = (24 * dp).toInt()
                setCompoundDrawables(null, getDrawable(tab.icon)?.mutate()?.apply { setBounds(0, 0, side, side) }, null, null)
                compoundDrawablePadding = (3 * dp).toInt()
                setOnClickListener { open(i) }
            }
            labels.add(label)
            bar.addView(label, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        root.addView(bar)
        setContentView(root)
        open(PET)

        // Back goes to the pet first, and leaves the app only from there.
        if (Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) { goBack() }
        }
    }

    private fun open(tab: Int) {
        current = tab
        for ((i, label) in labels.withIndex()) {
            val color = if (i == tab) Look.ACCENT else Look.DIM
            label.setTextColor(color)
            label.compoundDrawableTintList = ColorStateList.valueOf(color)
            label.typeface = if (i == tab) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }
        for ((i, t) in tabs.withIndex()) {
            // The pet's tab is hidden, not removed, so its picture is there at once on return.
            t.view.visibility = if (i == tab) View.VISIBLE else if (i == PET) View.INVISIBLE else View.GONE
        }
        watch()
    }

    /* A tab reads the pet only while it is the one in sight. One watches at a time: stop the others first. */
    private fun watch() {
        for ((i, t) in tabs.withIndex()) {
            if (!(inSight && i == current)) {
                t.stop()
            }
        }
        if (inSight) {
            tabs[current].start()
        }
    }

    private fun goBack() {
        when {
            current == PET && petTab.back() -> Unit
            current != PET -> open(PET)
            else -> moveTaskToBack(true)
        }
    }

    private companion object {
        const val PET = 0
    }

    /* The file picker's answer, for the page that asked (MovePage, on the Pet tab). */
    @Deprecated("The plain Activity's way of getting an answer back")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        petTab.fileChosen(requestCode, if (resultCode == RESULT_OK) data?.data else null)
    }

    /* The answer to a permission the move page asked for. */
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, results: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, results)
        petTab.permissionsAnswered(requestCode)
    }

    @Deprecated("Android 12 only; later versions use the callback registered in onCreate")
    override fun onBackPressed() = goBack()

    override fun onStart() {
        super.onStart()
        inSight = true
        Pet.shown(true)
        ListenService.resume(this)
        watch()
        handler.post(refresh)
    }

    override fun onStop() {
        handler.removeCallbacks(refresh)
        inSight = false
        watch()
        Pet.shown(false)
        super.onStop()
    }
}
