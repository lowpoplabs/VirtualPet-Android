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
import android.widget.Button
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
 * Built so far: the Pet tab (PetTab). Diet, Journal and Finds say so, and
 * More holds only the way into the phone's settings.
 */
class MainActivity : Activity() {

    private val tabs = listOf("Pet", "Diet", "Journal", "Finds", "More")
    private val icons = listOf(
        R.drawable.tab_pet, R.drawable.tab_diet, R.drawable.tab_journal, R.drawable.tab_finds, R.drawable.tab_more
    )
    private lateinit var petTab: PetTab
    private lateinit var later: LinearLayout
    private lateinit var laterText: TextView
    private lateinit var phoneSettings: Button
    private val labels = ArrayList<TextView>()
    private var current = 0
    private var inSight = false

    private val handler = Handler(Looper.getMainLooper())
    private val refresh = object : Runnable {
        override fun run() {
            petTab.listening()
            handler.postDelayed(this, 2000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Pet.start(this, packageManager.getPackageInfo(packageName, 0).versionName ?: "", false)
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
        laterText = TextView(this).apply {
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(Look.DIM)
            setPadding((32 * dp).toInt(), 0, (32 * dp).toInt(), (16 * dp).toInt())
        }
        phoneSettings = Button(this).apply {
            textSize = 16f
            text = "Phone settings"
            setOnClickListener { startActivity(Intent(this@MainActivity, SettingsActivity::class.java)) }
        }
        later = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            addView(laterText)
            addView(phoneSettings, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        val pages = FrameLayout(this).apply {
            addView(petTab.view)
            addView(later)
        }
        root.addView(pages, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Look.PANEL)
        }
        for ((i, title) in tabs.withIndex()) {
            val label = TextView(this).apply {
                text = title
                textSize = 12f
                gravity = Gravity.CENTER
                setPadding(0, (10 * dp).toInt(), 0, (10 * dp).toInt())
                val side = (24 * dp).toInt()
                setCompoundDrawables(null, getDrawable(icons[i])?.mutate()?.apply { setBounds(0, 0, side, side) }, null, null)
                compoundDrawablePadding = (3 * dp).toInt()
                setOnClickListener { open(i) }
            }
            labels.add(label)
            bar.addView(label, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        root.addView(bar)
        setContentView(root)
        open(0)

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
        // The pet's tab is hidden, not removed, so its picture is there at once on return.
        petTab.view.visibility = if (tab == 0) View.VISIBLE else View.INVISIBLE
        later.visibility = if (tab == 0) View.GONE else View.VISIBLE
        laterText.text = when (tab) {
            4 -> "The pet's card and its settings are not built yet. The phone's own settings are here."
            else -> "The ${tabs[tab]} tab is not built yet."
        }
        phoneSettings.visibility = if (tab == 4) View.VISIBLE else View.GONE
        watch()
    }

    /* The Pet tab reads the pet only while it is the one in sight. */
    private fun watch() {
        if (inSight && current == 0) petTab.start() else petTab.stop()
    }

    private fun goBack() {
        if (current != 0) open(0) else moveTaskToBack(true)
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
