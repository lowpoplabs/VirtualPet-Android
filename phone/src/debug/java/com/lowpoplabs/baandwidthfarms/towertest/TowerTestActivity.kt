package com.lowpoplabs.baandwidthfarms.towertest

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
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/* The tower test's one screen: start and stop it, see the last scan, and get the log out. */
class TowerTestActivity : Activity() {

    private lateinit var toggle: Button
    private lateinit var status: TextView
    private lateinit var scan: TextView
    private lateinit var save: Button
    private lateinit var delete: Button
    private val handler = Handler(Looper.getMainLooper())
    private val refresh = object : Runnable {
        override fun run() {
            show()
            handler.postDelayed(this, 2000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (16 * resources.displayMetrics.density).toInt()
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }

        column.addView(text(22f, 0xFFE6EAF0.toInt()).apply { text = "Tower test" })
        column.addView(text(14f, 0xFFB8C0CC.toInt()).apply {
            text = "Every half minute this notes what kinds of mobile phone towers the phone hears: " +
                "the kind, the band, how strong, and which fields the phone fills in. It is for " +
                "working out what tower food there could be.\n\n" +
                "It only listens. A tower's identifiers are held in memory while the test runs, to " +
                "tell one tower from another, and are never written down; nor is the operator, nor " +
                "any position. Android asks for the Location permission before it reports towers.\n\n" +
                "While it runs it keeps the phone's processor awake, so it uses more battery than the pet."
        })

        toggle = Button(this).apply {
            textSize = 16f
            setOnClickListener { if (TowerTestService.running) stop() else askThenStart() }
        }
        column.addView(toggle)
        status = text(14f, 0xFFB8C0CC.toInt())
        column.addView(status)

        save = Button(this).apply {
            textSize = 16f
            text = "Save the tower log to Downloads"
            setOnClickListener { saveLog() }
        }
        column.addView(save)
        delete = Button(this).apply {
            textSize = 16f
            text = "Delete the tower log"
            setOnClickListener {
                if (TowerTestService.running) {
                    Toast.makeText(this@TowerTestActivity, "Stop the test first.", Toast.LENGTH_SHORT).show()
                } else {
                    File(filesDir, TowerTestService.LOG).delete()
                    show()
                }
            }
        }
        column.addView(delete)

        column.addView(text(16f, 0xFFE6EAF0.toInt()).apply { text = "The last scan" })
        scan = text(14f, 0xFFB8C0CC.toInt())
        column.addView(scan)

        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(column)
            setOnApplyWindowInsetsListener { v, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
        })
    }

    private fun text(size: Float, colour: Int) = TextView(this).apply {
        textSize = size
        setTextColor(colour)
        val pad = (8 * resources.displayMetrics.density).toInt()
        setPadding(0, pad, 0, pad)
    }

    override fun onStart() {
        super.onStart()
        handler.post(refresh)
    }

    override fun onStop() {
        handler.removeCallbacks(refresh)
        super.onStop()
    }

    private fun show() {
        val on = TowerTestService.running
        toggle.text = if (on) "Stop the tower test" else "Start the tower test"
        val log = File(filesDir, TowerTestService.LOG)
        status.text = buildString {
            if (on) {
                append("Running: ").append(TowerTestService.scans).append(" scans so far")
                if (TowerTestService.lastAt != 0L) {
                    append(", the last at ")
                    append(SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(TowerTestService.lastAt)))
                }
                append(".\n")
            } else {
                append("Not running.\n")
            }
            if (TowerTestService.problem.isNotEmpty()) {
                append(TowerTestService.problem).append('\n')
            }
            if (log.exists()) {
                append("The log is ").append(log.length() / 1024).append(" KB.")
            }
        }.trim()
        val there = if (log.exists()) View.VISIBLE else View.GONE
        save.visibility = there
        delete.visibility = there
        scan.text = TowerTestService.last.ifEmpty { "None yet." }
    }

    private fun askThenStart() {
        val wanted = ArrayList<String>()
        wanted.add(Manifest.permission.ACCESS_FINE_LOCATION)
        if (Build.VERSION.SDK_INT >= 33) {
            wanted.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        val missing = wanted.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) {
            start()
        } else {
            requestPermissions(missing.toTypedArray(), 1)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, results: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, results)
        if (TowerTestService.allowed(this)) {
            start()
        } else {
            status.text = "Android will not report towers without the Location permission."
        }
    }

    private fun start() {
        startForegroundService(Intent(this, TowerTestService::class.java))
        handler.postDelayed({ show() }, 500)
    }

    private fun stop() {
        stopService(Intent(this, TowerTestService::class.java))
        handler.postDelayed({ show() }, 500)
    }

    /* Copies the log into the phone's Downloads folder, where a file manager or a USB cable can reach it. */
    private fun saveLog() {
        val log = File(filesDir, TowerTestService.LOG)
        if (!log.exists()) {
            return
        }
        val name = "towerlog-" + SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date()) + ".csv"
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
}
