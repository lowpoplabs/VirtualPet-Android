package com.lowpoplabs.baandwidthfarms

import android.Manifest
import android.app.Activity
import android.content.ContentValues
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.WindowInsets
import android.view.WindowManager
import android.window.OnBackInvokedDispatcher
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.lowpoplabs.baandwidthfarms.pet.Pet
import com.lowpoplabs.baandwidthfarms.pet.PetView

/*
 * One screen: the pet's picture at the top, as on the watch, and under it
 * the phone's own part: whether the pet is listening, and the button that
 * lets it.
 */
class MainActivity : Activity() {

    private lateinit var status: TextView
    private lateinit var listen: Button
    private lateinit var always: Button
    private lateinit var alwaysWhy: TextView
    private lateinit var logSave: Button
    private lateinit var logDelete: Button
    private lateinit var logWhy: TextView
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
        Pet.start(this, version, false)

        val pad = (16 * resources.displayMetrics.density).toInt()
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundColor(Color.BLACK)
            // Keep clear of the status bar and the gesture bar.
            setOnApplyWindowInsetsListener { v, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
        }
        column.addView(PetView(this))

        val below = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        listen = Button(this).apply {
            textSize = 16f
            setOnClickListener { if (ListenService.running) stopListening() else askThenListen() }
        }
        below.addView(listen)
        always = Button(this).apply {
            textSize = 16f
            text = "Keep hearing Wi-Fi after a restart"
            // Android shows its own page for this one, where the owner picks "Allow all the time".
            setOnClickListener { requestPermissions(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION), 2) }
        }
        below.addView(always)
        alwaysWhy = TextView(this).apply {
            textSize = 14f
            setTextColor(0xFFB8C0CC.toInt())
            text = "Optional. When the phone restarts, the pet starts listening again by itself, but " +
                "Android only lets it hear Wi-Fi then if Location is set to \"Allow all the time\". " +
                "Without that it hears Bluetooth alone until you open the app. No position is read either way."
        }
        below.addView(alwaysWhy)

        // The meal log, for tuning. These show only while there is one: see "Dev log" in the pet's Settings.
        logSave = Button(this).apply {
            textSize = 16f
            text = "Save the meal log to Downloads"
            setOnClickListener { saveMealLog() }
        }
        below.addView(logSave)
        logDelete = Button(this).apply {
            textSize = 16f
            text = "Delete the meal log"
            setOnClickListener { Pet.deleteMealLog { show() } }
        }
        below.addView(logDelete)
        logWhy = TextView(this).apply {
            textSize = 14f
            setTextColor(0xFFB8C0CC.toInt())
        }
        below.addView(logWhy)
        status = TextView(this).apply {
            textSize = 14f
            setTextColor(0xFFB8C0CC.toInt())
            setPadding(0, pad, 0, 0)
        }
        below.addView(status)
        below.addView(TextView(this).apply {
            textSize = 13f
            setTextColor(0xFF7A8290.toInt())
            setPadding(0, pad, 0, 0)
            text = "About and privacy\n\n" +
                "Your pet eats the Wi-Fi networks and Bluetooth devices this phone hears nearby. " +
                "It only listens: it never connects to, pairs with or answers anything.\n\n" +
                "It keeps what kind of food each thing was, its badges, and scrambled marks of the " +
                "places it has settled in, which cannot be turned back into anything. It keeps no " +
                "names and no addresses, and reads no position. Android asks for the Location " +
                "permission before it lets any app hear Wi-Fi.\n\n" +
                "The app has no permission to use the internet, so nothing can leave this phone, " +
                "and it is left out of Android's backups.\n\n" +
                "Tap the pet to pat it and hold it for its card. Swipe left for its diet, right " +
                "for its journal, up for the menu, down for recent finds.\n\n" +
                "Baandwidth Farms " + version + " by LowPopLabs. MIT licence. Drawn with LVGL."
        })
        column.addView(ScrollView(this).apply { addView(below) })
        setContentView(column)

        // Plugged in and in desk mode, the pet stays on show, as it does on the watch.
        Pet.onScreenWanted = { on ->
            if (on) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }

        // The back gesture closes the pet's open page first, and leaves the app only from the pet itself.
        if (Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) { goBack() }
        }
    }

    private fun goBack() {
        Pet.back { closed ->
            if (!closed) {
                moveTaskToBack(true)
            }
        }
    }

    @Deprecated("Android 12 only; later versions use the callback registered in onCreate")
    override fun onBackPressed() = goBack()

    override fun onDestroy() {
        Pet.onScreenWanted = null
        super.onDestroy()
    }

    override fun onStart() {
        super.onStart()
        Pet.shown(true)
        // It was listening when the app was last used: carry on.
        if (ListenService.wanted(this) && ListenService.canHearBluetooth(this)) {
            // Started by itself with Wi-Fi held back: now that the app is open, start it afresh, whole.
            if (ListenService.running && ListenService.wifiHeldBack) {
                stopService(Intent(this, ListenService::class.java))
            }
            if (!ListenService.running || ListenService.wifiHeldBack) {
                startForegroundService(Intent(this, ListenService::class.java))
            }
        }
        handler.post(refresh)
    }

    override fun onStop() {
        handler.removeCallbacks(refresh)
        Pet.shown(false)
        super.onStop()
    }

    private fun show() {
        val on = ListenService.running
        listen.text = if (on) "Stop listening" else "Let the pet listen"
        // Offered only once Wi-Fi is allowed at all, and until it is allowed all the time.
        val offer = ListenService.canHearWifi(this) && !ListenService.canHearWifiAlways(this)
        always.visibility = if (offer) android.view.View.VISIBLE else android.view.View.GONE
        alwaysWhy.visibility = always.visibility
        val log = File(filesDir, Pet.MEAL_LOG)
        val logThere = if (log.exists()) android.view.View.VISIBLE else android.view.View.GONE
        logSave.visibility = logThere
        logDelete.visibility = logThere
        logWhy.visibility = logThere
        if (log.exists()) {
            Pet.mealLogOn { logging ->
                logWhy.text = "Dev log is " + (if (logging) "on" else "off") + ". The meal log is " +
                    (log.length() / 1024) + " KB: the time, kind of food, value and signal strength of " +
                    "each meal, for tuning. No names and no addresses are in it. " +
                    (if (logging) "Turn it off under Dev log in the pet's Settings." else "")
            }
        }
        Pet.describe { about ->
            status.text = buildString {
                if (on) {
                    append("Listening for Bluetooth")
                    append(
                        when {
                            ListenService.wifiOn -> " and Wi-Fi.\n"
                            ListenService.wifiHeldBack -> " only, since the phone restarted.\n"
                            else -> " only. Wi-Fi needs the Location permission.\n"
                        }
                    )
                    val clock = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US)
                    if (ListenService.bluetoothAt != 0L) {
                        append("Bluetooth last heard at ").append(clock.format(java.util.Date(ListenService.bluetoothAt))).append(".\n")
                    }
                    if (ListenService.wifiNetworks >= 0) {
                        append("Wi-Fi last scanned at ").append(clock.format(java.util.Date(ListenService.wifiAt)))
                        append(": ").append(ListenService.wifiNetworks).append(" networks.\n")
                    } else if (ListenService.wifiOn) {
                        append("No Wi-Fi scan has come back yet.\n")
                    }
                } else {
                    append("Not listening, so the pet has nothing to eat.\n")
                }
                if (ListenService.problem.isNotEmpty()) {
                    append(ListenService.problem).append('\n')
                }
                append('\n').append(about)
                append("\n\nShared pet code ").append(Pet.sharedVersion)
            }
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
