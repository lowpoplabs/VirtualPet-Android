package com.lowpoplabs.baandwidthfarms

import android.Manifest
import android.app.Activity
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.lowpoplabs.baandwidthfarms.pet.Pet
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/*
 * The phone's own settings, apart from the pet's (which are on the More
 * tab): whether it listens, hearing Wi-Fi after a restart, the meal log, and
 * what the app keeps.
 */
class SettingsActivity : Activity() {

    companion object {
        /** Start with this to go straight to asking for the permissions, as the first-run button does. */
        const val ASK = "ask"
    }

    private lateinit var listen: Button
    private lateinit var status: TextView
    private lateinit var always: Button
    private lateinit var alwaysWhy: TextView
    private lateinit var logTitle: TextView
    private lateinit var logSave: Button
    private lateinit var logDelete: Button
    private lateinit var logWhy: TextView
    private lateinit var about: TextView
    private val handler = Handler(Looper.getMainLooper())
    private val refresh = object : Runnable {
        override fun run() {
            show()
            handler.postDelayed(this, 2000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val version = packageManager.getPackageInfo(packageName, 0).versionName ?: ""
        val pad = (16 * resources.displayMetrics.density).toInt()
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }

        column.addView(heading("Phone settings", 22f))

        column.addView(heading("Listening", 16f))
        listen = Button(this).apply {
            textSize = 16f
            setOnClickListener { if (ListenService.running) stopListening() else askThenListen() }
        }
        column.addView(listen)
        status = body()
        column.addView(status)

        always = Button(this).apply {
            textSize = 16f
            text = "Keep hearing Wi-Fi after a restart"
            // Android shows its own page for this one, where the owner picks "Allow all the time".
            setOnClickListener { requestPermissions(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION), 2) }
        }
        column.addView(always)
        alwaysWhy = body().apply {
            text = "Optional. When the phone restarts, the pet starts listening again by itself, but " +
                "Android only lets it hear Wi-Fi then if Location is set to \"Allow all the time\". " +
                "Without that it hears Bluetooth alone until you open the app. No position is read either way."
        }
        column.addView(alwaysWhy)

        // The meal log, for tuning. Shown only while there is one: see "Dev log" among the pet's settings, on the More tab.
        logTitle = heading("Meal log", 16f)
        column.addView(logTitle)
        logSave = Button(this).apply {
            textSize = 16f
            text = "Save the meal log to Downloads"
            setOnClickListener { saveMealLog() }
        }
        column.addView(logSave)
        logDelete = Button(this).apply {
            textSize = 16f
            text = "Delete the meal log"
            setOnClickListener { Pet.deleteMealLog { show() } }
        }
        column.addView(logDelete)
        logWhy = body()
        column.addView(logWhy)

        column.addView(heading("About and privacy", 16f))
        column.addView(body().apply {
            text = "Your pet eats the Wi-Fi networks, Bluetooth devices and mobile phone towers this phone " +
                "hears nearby.\n\n" +
                "Baandwidth Farms only listens, with one exception: while you have \"Move or visit\" open on two " +
                "of your own devices, they connect to each other over Bluetooth to move a pet and share your " +
                "farm and badges. It connects to nothing else, ever, and the listening itself never connects " +
                "or pairs.\n\n" +
                "It keeps what kind of food each thing was, its badges, and scrambled marks of the " +
                "places it has settled in, which cannot be turned back into anything. It keeps no " +
                "names and no addresses, nor which towers it heard, and reads no position. Android asks " +
                "for the Location permission before it lets any app hear Wi-Fi or towers.\n\n" +
                "The app has no permission to use the internet, so nothing can leave this phone, " +
                "and it is left out of Android's backups.\n\n" +
                "Tap the pet to pat it. Hold it for its card. Its settings are on the More tab."
        })
        about = body().apply { setTextColor(0xFF7A8290.toInt()) }
        column.addView(about)
        about.tag = "Baandwidth Farms $version by LowPopLabs. MIT licence. Drawn with LVGL.\n" +
            "Shared pet code " + Pet.sharedVersion + "."

        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(column)
            // Keep clear of the status bar and the gesture bar.
            setOnApplyWindowInsetsListener { v, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
        })

        if (intent.getBooleanExtra(ASK, false) && savedInstanceState == null && !ListenService.running) {
            askThenListen()
        }
    }

    private fun heading(text: String, size: Float) = TextView(this).apply {
        this.text = text
        textSize = size
        setTextColor(0xFFE6EAF0.toInt())
        val pad = (16 * resources.displayMetrics.density).toInt()
        setPadding(0, pad, 0, pad / 2)
    }

    private fun body() = TextView(this).apply {
        textSize = 14f
        setTextColor(0xFFB8C0CC.toInt())
        val pad = (8 * resources.displayMetrics.density).toInt()
        setPadding(0, pad, 0, pad)
    }

    override fun onStart() {
        super.onStart()
        ListenService.resume(this)
        handler.post(refresh)
    }

    override fun onStop() {
        handler.removeCallbacks(refresh)
        super.onStop()
    }

    private fun show() {
        val on = ListenService.running
        listen.text = if (on) "Stop listening" else "Let the pet listen"
        val clock = SimpleDateFormat("HH:mm", Locale.US)
        status.text = buildString {
            if (on) {
                append("Listening for Bluetooth")
                append(
                    when {
                        ListenService.towersOn -> ", Wi-Fi and phone towers.\n"
                        ListenService.wifiOn -> " and Wi-Fi.\n"
                        ListenService.wifiHeldBack -> " only, since the phone restarted.\n"
                        else -> " only. Wi-Fi and phone towers need the Location permission.\n"
                    }
                )
                if (ListenService.bluetoothAt != 0L) {
                    append("Bluetooth last heard at ").append(clock.format(Date(ListenService.bluetoothAt))).append(".\n")
                }
                if (ListenService.wifiNetworks >= 0) {
                    append("Wi-Fi last scanned at ").append(clock.format(Date(ListenService.wifiAt)))
                    append(": ").append(ListenService.wifiNetworks).append(" networks.\n")
                } else if (ListenService.wifiOn) {
                    append("No Wi-Fi scan has come back yet.\n")
                }
                if (ListenService.towers > 0) {
                    append("Towers last heard at ").append(clock.format(Date(ListenService.towersAt)))
                    append(": ").append(ListenService.towers).append(".\n")
                } else if (ListenService.towers == 0) {
                    // Android reports none, and no error, when the phone's Location switch is off.
                    append("No towers heard. Is Location switched on in the phone's settings?\n")
                }
            } else {
                append("Not listening, so the pet has nothing to eat.\n")
            }
            if (ListenService.problem.isNotEmpty()) {
                append(ListenService.problem).append('\n')
            }
        }.trim()

        // Offered only once Wi-Fi is allowed at all, and until it is allowed all the time.
        val offer = ListenService.canHearWifi(this) && !ListenService.canHearWifiAlways(this)
        always.visibility = if (offer) View.VISIBLE else View.GONE
        alwaysWhy.visibility = always.visibility

        val log = File(filesDir, Pet.MEAL_LOG)
        val logThere = if (log.exists()) View.VISIBLE else View.GONE
        logTitle.visibility = logThere
        logSave.visibility = logThere
        logDelete.visibility = logThere
        logWhy.visibility = logThere
        if (log.exists()) {
            Pet.mealLogOn { logging ->
                logWhy.text = "Dev log is " + (if (logging) "on" else "off") + ". The meal log is " +
                    (log.length() / 1024) + " KB: the time, kind of food, value and signal strength of " +
                    "each meal, for tuning. No names and no addresses are in it. " +
                    (if (logging) "Turn it off under Dev log, on the More tab." else "")
            }
        }

        Pet.describe { line ->
            about.text = (about.tag as String) + (if (line.isNotEmpty()) "\n\nThe pet: $line" else "")
        }
    }

    /* Copies the meal log into the phone's Downloads folder, where a file manager or a USB cable can reach it. */
    private fun saveMealLog() {
        val log = File(filesDir, Pet.MEAL_LOG)
        if (!log.exists()) {
            return
        }
        val name = "foodlog-phone-" + SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date()) + ".csv"
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, "text/csv")
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
        }
        try {
            val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("no place to save")
            contentResolver.openOutputStream(uri).use { out ->
                log.inputStream().use { it.copyTo(out!!) }
            }
            Toast.makeText(this, "Saved to Downloads as $name", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Could not save: " + e.message, Toast.LENGTH_LONG).show()
        }
    }

    private fun askThenListen() {
        val wanted = ArrayList<String>()
        wanted.add(Manifest.permission.BLUETOOTH_SCAN)
        wanted.add(Manifest.permission.ACCESS_FINE_LOCATION)
        if (Build.VERSION.SDK_INT >= 33) {
            wanted.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        val missing = wanted.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) {
            startListening()
        } else {
            requestPermissions(missing.toTypedArray(), 1)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, results: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, results)
        if (requestCode == 2) {
            show()
            return
        }
        // Bluetooth is enough to start; without Location it simply hears no Wi-Fi.
        if (ListenService.canHearBluetooth(this)) {
            startListening()
        } else {
            status.text = "The pet cannot listen without the Nearby devices permission."
        }
    }

    private fun startListening() {
        ListenService.setWanted(this, true)
        startForegroundService(Intent(this, ListenService::class.java))
        handler.postDelayed({ show() }, 500)
    }

    private fun stopListening() {
        ListenService.setWanted(this, false)
        stopService(Intent(this, ListenService::class.java))
        handler.postDelayed({ show() }, 500)
    }
}
