package com.lowpoplabs.baandwidthfarms.pet

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.BatteryManager
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock

/*
 * The pet, alive. It has one thread of its own, and everything that touches
 * the shared C code runs there, because that code (and LVGL under it) must
 * not be called from two threads at once.
 */
object Pet {
    private const val AUDIO_RATE = 22050
    private const val POWER_EVERY_MS = 30_000L

    private val thread = HandlerThread("pet").apply { start() }
    private val handler = Handler(thread.looper)
    private val main = Handler(Looper.getMainLooper())
    private var app: Context? = null
    private var started = false
    @Volatile private var visible = false
    private var lastPower = 0L
    private var track: AudioTrack? = null

    /** The version of the watch project's shared code this was built with, such as "0.4.8". */
    val sharedVersion: String get() = PetNative.sharedVersion()

    /** The picture's size in its own points: the watch's screen. */
    val screenWidth: Int get() = PetNative.screenWidth()
    val screenHeight: Int get() = PetNative.screenHeight()

    /** Wakes the saved pet, or starts a new egg. Safe to call again. demo feeds it made-up food. */
    fun start(context: Context, version: String, demo: Boolean) {
        val c = context.applicationContext
        handler.post {
            if (started) {
                return@post
            }
            started = true
            app = c
            readPower()
            PetNative.start(c.filesDir.absolutePath, version, demo)
            // Until something is on screen, it is the watch with its screen dark.
            PetNative.shown(visible)
            loop.run()
        }
    }

    /** The app came into sight, or went out of it. */
    fun shown(now: Boolean) {
        visible = now
        handler.post {
            if (started) {
                PetNative.shown(now)
            }
            // Out of sight the loop runs slowly; do not make a return wait for it.
            handler.removeCallbacks(loop)
            loop.run()
        }
    }

    /** One line about the pet, handed back on the main thread. */
    fun describe(then: (String) -> Unit) {
        handler.post {
            val text = if (started) PetNative.describe() else ""
            main.post { then(text) }
        }
    }

    internal fun touch(x: Int, y: Int, down: Boolean) = PetNative.touch(x, y, down)

    internal fun setSurface(surface: android.view.Surface?) = PetNative.setSurface(surface)

    private val loop = object : Runnable {
        override fun run() {
            if (!started) {
                return
            }
            if (SystemClock.elapsedRealtime() - lastPower >= POWER_EVERY_MS) {
                readPower()
            }
            val wait = PetNative.tick()
            while (true) {
                play(PetNative.takeSound() ?: break)
            }
            // In sight, as smooth as the screen. Out of sight nothing is drawn and the pet only needs its clock moved on.
            handler.postDelayed(this, if (visible) wait.coerceIn(5, 16).toLong() else 500L)
        }
    }

    private fun readPower() {
        lastPower = SystemClock.elapsedRealtime()
        val c = app ?: return
        val battery = c.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return
        val level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        val plugged = battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        PetNative.setPower(if (level >= 0 && scale > 0) level * 100 / scale else -1, plugged)
    }

    /* The pet makes no sound while the phone is on silent or vibrate. */
    private fun play(samples: ShortArray) {
        val c = app ?: return
        val audio = c.getSystemService(AudioManager::class.java)
        if (audio == null || audio.ringerMode != AudioManager.RINGER_MODE_NORMAL) {
            return
        }
        try {
            val t = track ?: AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(AUDIO_RATE)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(AUDIO_RATE * 2 * 4)   // four seconds, so a write never waits
                .build()
                .also { track = it }
            t.play()
            t.write(samples, 0, samples.size, AudioTrack.WRITE_NON_BLOCKING)
        } catch (e: Exception) {
            // No sound is no reason to stop the pet.
        }
    }
}
