package com.lowpoplabs.baandwidthfarms.wear

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.lowpoplabs.baandwidthfarms.ListenService
import com.lowpoplabs.baandwidthfarms.pet.Pet
import com.lowpoplabs.baandwidthfarms.pet.PetView

/*
 * The watch's one screen so far: the pet in the middle of a round face, its
 * name above it and how it is below. The pet is drawn by the watch project's
 * shared code, as on the phone; the words are read from that same code.
 *
 * It listens with the same service as the phone (the listen module). Until
 * the owner has switched that on, the line under the pet offers it; holding
 * the pet opens the way to switch it off again. A tap pats the pet.
 */
class WearActivity : Activity(), Pet.Watcher {

    private lateinit var name: TextView
    private lateinit var under: TextView
    private lateinit var petView: PetView
    private var mood = ""
    private var line: String? = null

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
        val m = resources.displayMetrics
        val face = minOf(m.widthPixels, m.heightPixels)
        // A little over half the face: on a round screen the words above and below it must fit inside the curve.
        Pet.start(this, version, false, face * 11 / 20)

        name = words(16f, true)
        under = words(13f, false).apply {
            setOnClickListener {
                if (!ListenService.running) {
                    askThenListen()
                }
            }
        }
        petView = PetView(this).apply { onHold = { menu() } }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(name, LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            addView(petView, LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            addView(under, face * 7 / 10, LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        setContentView(FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(
                column,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER
                )
            )
        })
    }

    private fun words(size: Float, bold: Boolean) = TextView(this).apply {
        textSize = size
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        maxLines = 2
        if (bold) {
            typeface = Typeface.DEFAULT_BOLD
        }
    }

    override fun onStart() {
        super.onStart()
        Pet.shown(true)
        Pet.watch(this)
        // If the owner had it listening and Android has stopped it, start it again now the app is in sight.
        ListenService.resume(this)
        changed()
        handler.post(refresh)
    }

    override fun onStop() {
        handler.removeCallbacks(refresh)
        Pet.watch(null)
        Pet.shown(false)
        super.onStop()
    }

    override fun changed() {
        Pet.home { h ->
            if (h.empty) {
                // The pet has moved to another device. The shared code's lines about it mean nothing here.
                name.text = "Empty pasture"
                mood = ""
                petView.visibility = View.INVISIBLE
            } else {
                name.text = h.name.ifEmpty { h.stage }
                mood = h.mood
                petView.visibility = View.VISIBLE
            }
            show()
        }
    }

    override fun line(text: String?, find: Boolean) {
        // What it just ate, or news of it, for its few seconds. It may hold a name: shown, and kept nowhere.
        line = text
        show()
    }

    /* The line under the pet: its news, else why it is not listening, else how it is. */
    private fun show() {
        under.text = line ?: when {
            ListenService.problem.isNotEmpty() -> ListenService.problem
            !ListenService.running -> "Not listening. Tap here to start."
            else -> mood
        }
    }

    /* Holding the pet. The pet's card and the other pages will open from here; so far, only its ears. */
    private fun menu() {
        val on = ListenService.running
        AlertDialog.Builder(this)
            .setTitle(if (on) "Listening" else "Not listening")
            .setItems(arrayOf(if (on) "Stop listening" else "Start listening")) { _, _ ->
                if (on) {
                    ListenService.setWanted(this, false)
                    stopService(Intent(this, ListenService::class.java))
                    handler.postDelayed({ show() }, 500)
                } else {
                    askThenListen()
                }
            }
            .show()
    }

    /* The owner allows each permission on the watch. Bluetooth is enough; without Location it hears no Wi-Fi. */
    private fun askThenListen() {
        val wanted = arrayOf(
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.POST_NOTIFICATIONS,
        )
        val missing = wanted.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) {
            startListening()
        } else {
            requestPermissions(missing.toTypedArray(), 1)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, results: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, results)
        if (ListenService.canHearBluetooth(this)) {
            startListening()
        } else {
            line = "It cannot listen without the Nearby devices permission."
            show()
            handler.postDelayed({ line = null; show() }, 6000)
        }
    }

    private fun startListening() {
        ListenService.setWanted(this, true)
        startForegroundService(Intent(this, ListenService::class.java))
        handler.postDelayed({ show() }, 500)
    }
}
