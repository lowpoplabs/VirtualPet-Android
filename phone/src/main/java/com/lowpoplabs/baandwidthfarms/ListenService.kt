package com.lowpoplabs.baandwidthfarms

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorManager
import android.hardware.TriggerEvent
import android.hardware.TriggerEventListener
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelUuid
import android.os.SystemClock
import android.telephony.CellInfo
import android.telephony.TelephonyManager
import com.lowpoplabs.baandwidthfarms.pet.Pet

/*
 * The pet's ears. It listens, and nothing else: it never connects to, pairs
 * with or answers anything it hears, and it writes nothing down. What it
 * hears goes straight to the pet (Pet.heardWifi, Pet.heardBluetooth,
 * Pet.heardTowers), which keeps only the kind of food each thing was.
 *
 * How to listen with the screen off was worked out with Pet Listener, the
 * test app in VirtualPet/android/listener, on a Galaxy S22+:
 *
 * - Bluetooth must be scanned with filters. A scan that asks for everything
 *   is paused whenever the screen is off. The filters name common makers
 *   and services, plus a pair that between them match any device listing a
 *   service at all (one wants a certain bit set, the other clear; a single
 *   filter masked to nothing stops with the screen off).
 * - Wi-Fi is heard whenever the phone finishes a scan for its own reasons,
 *   and by asking for one every 31 seconds: Android allows four asks in two
 *   minutes, and a second over the half minute keeps a fifth from landing
 *   inside the two.
 * - A timer does not fire while the phone sleeps, but filtered Bluetooth
 *   results still arrive, so the jobs that must go on hang from those.
 * - Mobile phone towers are not scanned for at all: the phone's own radio
 *   hears them anyway, and is asked what it hears each time Wi-Fi is asked
 *   for. Android answers only with the Location permission and with
 *   Location switched on, as for Wi-Fi; no position is read. A phone with
 *   no SIM still reports towers.
 */
class ListenService : Service() {

    companion object {
        private const val CHANNEL = "listening"
        private const val WIFI_ASK_EVERY_MS = 31 * 1000L
        /* Android quietly weakens a scan left running for 30 minutes. */
        private const val BLE_RESTART_EVERY_MS = 25 * 60 * 1000L

        /*
         * Bluetooth company numbers of makers whose devices are everywhere.
         * Each was checked against the Bluetooth SIG's published list
         * (assigned_numbers/company_identifiers) on 2026-11-25.
         */
        private val MAKERS = intArrayOf(
            0x004C,     // Apple
            0x0075,     // Samsung
            0x0006,     // Microsoft
            0x00E0,     // Google
            0x0087,     // Garmin
            0x009E,     // Bose
            0x012D,     // Sony
        )

        /*
         * Sixteen-bit services that common devices announce. Whose each is
         * was checked against the Bluetooth SIG's published lists
         * (assigned_numbers/uuids) on 2026-11-25; what each is used for is
         * from the listening tests.
         */
        private val SERVICES = intArrayOf(
            0xFE2C,     // Google: Fast Pair, sent by earbuds and headphones
            0xFD5A,     // Samsung: trackers
            0xFEED,     // Tile: trackers
            0xFD6F,     // Apple: exposure notification, still sent by some phones
            0xFEAA,     // Google: Eddystone beacons
            0xFEF3,     // Google: Android phones nearby, which the pet eats as phones
            0xFCF1,     // Google: also sent by Android things, crumbs to the pet
            0x180F,     // battery service
            0x180D,     // heart rate: watches and straps
            0x1812,     // human interface device: keyboards, mice, remotes
        )

        /* For the screen. */
        @Volatile var running = false; private set
        @Volatile var wifiOn = false; private set
        @Volatile var problem = ""; private set
        /* Android would not let a start with no screen open hear Wi-Fi; opening the app puts it right. */
        @Volatile var wifiHeldBack = false; private set
        @Volatile var wifiNetworks = -1; private set       // in the last scan; -1 = none yet
        @Volatile var wifiAt = 0L; private set             // when, by the wall clock
        @Volatile var bluetoothAt = 0L; private set
        @Volatile var towersOn = false; private set        // this phone has a radio to ask
        @Volatile var towers = -1; private set             // in the last report; -1 = none yet
        @Volatile var towersAt = 0L; private set

        private const val PREFS = "app"
        private const val WANTED = "listening"

        /** Whether the owner has asked the pet to listen. Remembered, so it can start again by itself. */
        fun wanted(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(WANTED, false)

        fun setWanted(c: Context, on: Boolean) =
            c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(WANTED, on).apply()

        fun canHearBluetooth(c: Context) =
            c.checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED

        /**
         * Called when a screen of the app opens. If the owner has listening
         * switched on and it is not running, or it started by itself with
         * Wi-Fi held back, it is started afresh, whole, now that the app is
         * in sight and Android allows it.
         */
        fun resume(c: Context) {
            if (!wanted(c) || !canHearBluetooth(c)) {
                return
            }
            if (running && wifiHeldBack) {
                c.stopService(Intent(c, ListenService::class.java))
            }
            if (!running || wifiHeldBack) {
                c.startForegroundService(Intent(c, ListenService::class.java))
            }
        }

        /** "Allow all the time": lets a listener started with no screen open hear Wi-Fi too. */
        fun canHearWifiAlways(c: Context) =
            c.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED

        fun canHearWifi(c: Context) =
            c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    }

    private var scanner: BluetoothLeScanner? = null
    private var wifi: WifiManager? = null
    private var phone: TelephonyManager? = null
    private var lastWifiAsk = 0L
    private var bleStarted = 0L
    private var started = false
    private val handler = Handler(Looper.getMainLooper())

    private val heard = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            Senses.device(result)?.let { Pet.heardBluetooth(it) }
            bluetoothAt = System.currentTimeMillis()
            heartbeat()
        }

        override fun onBatchScanResults(results: List<ScanResult>) {
            for (r in results) {
                Senses.device(r)?.let { Pet.heardBluetooth(it) }
            }
            bluetoothAt = System.currentTimeMillis()
            heartbeat()
        }

        override fun onScanFailed(errorCode: Int) {
            problem = "Bluetooth would not scan (code $errorCode)."
        }
    }

    private val wifiResults = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            // Old results handed out again are not a new scan.
            if (!intent.getBooleanExtra(WifiManager.EXTRA_RESULTS_UPDATED, false)) {
                return
            }
            try {
                @SuppressLint("MissingPermission")
                val results = wifi?.scanResults ?: emptyList()
                val networks = results.mapNotNull { Senses.network(it) }
                wifiNetworks = networks.size
                wifiAt = System.currentTimeMillis()
                Pet.heardWifi(networks)
            } catch (e: SecurityException) {
                problem = "Wi-Fi cannot be heard: Location is switched off or not allowed."
            }
        }
    }

    private val towerReport = object : TelephonyManager.CellInfoCallback() {
        override fun onCellInfo(cells: MutableList<CellInfo>) {
            if (!running) {
                return
            }
            val heard = Senses.towers(cells)
            towers = heard.size
            towersAt = System.currentTimeMillis()
            Pet.heardTowers(heard)
        }

        override fun onError(errorCode: Int, detail: Throwable?) {
            // The radio was busy or off: the next ask may fare better, and nothing is eaten meanwhile.
        }
    }

    /*
     * Carried or still. "Significant motion" is a sensor that fires once when
     * the phone starts being walked or driven about, waking it if need be,
     * and then switches itself off; so it is asked for again each time. It
     * needs no permission and says nothing of where the phone is.
     */
    private var sensors: SensorManager? = null
    private var motion: Sensor? = null
    private val onMotion = object : TriggerEventListener() {
        override fun onTrigger(event: TriggerEvent?) {
            Pet.moved()
            motion?.let { sensors?.requestTriggerSensor(this, it) }
        }
    }

    private fun startMotion() {
        sensors = getSystemService(SensorManager::class.java)
        motion = sensors?.getDefaultSensor(Sensor.TYPE_SIGNIFICANT_MOTION)
        val armed = motion?.let { sensors?.requestTriggerSensor(onMotion, it) } ?: false
        Pet.motionSensor(armed)
    }

    private fun stopMotion() {
        motion?.let { sensors?.cancelTriggerSensor(onMotion, it) }
        Pet.motionSensor(false)
    }

    private val shutdown = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            Pet.save()
        }
    }

    /* Asks for Wi-Fi even where no Bluetooth device is about to keep the heartbeat going. */
    private val wifiTimer = object : Runnable {
        override fun run() {
            heartbeat()
            handler.postDelayed(this, WIFI_ASK_EVERY_MS)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (started) {
            return START_STICKY
        }
        if (!canHearBluetooth(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        wifiOn = canHearWifi(this)

        // Android 14 wants the kind of service stated, and the matching permission already granted.
        var type = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        if (wifiOn) {
            type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        }
        problem = ""
        wifiHeldBack = false
        try {
            startForeground(1, notification(), type)
        } catch (e: Exception) {
            /*
             * Started with no screen open (after a restart), Android may refuse
             * the part that needs Location. Bluetooth alone is still worth
             * having, and opening the app starts the service afresh with Wi-Fi.
             */
            try {
                startForeground(1, notification(wifiOn), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
                wifiHeldBack = wifiOn
                wifiOn = false
            } catch (e2: Exception) {
                problem = "Could not start listening (" + e2.javaClass.simpleName + ")."
                stopSelf()
                return START_NOT_STICKY
            }
        }

        started = true
        running = true
        wifiNetworks = -1
        towers = -1
        towersOn = false
        // Saved before the phone switches off, whatever the pet's own timing.
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(shutdown, IntentFilter(Intent.ACTION_SHUTDOWN), Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(shutdown, IntentFilter(Intent.ACTION_SHUTDOWN))
        }
        // The pet may not be awake yet: the service can be started with no screen open.
        Pet.start(this, packageManager.getPackageInfo(packageName, 0).versionName ?: "", false)
        startBluetooth()
        startMotion()
        if (wifiOn) {
            wifi = applicationContext.getSystemService(WifiManager::class.java)
            val filter = IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION)
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(wifiResults, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                registerReceiver(wifiResults, filter)
            }
            // Towers need what Wi-Fi needs, so they come and go with it.
            if (packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)) {
                phone = getSystemService(TelephonyManager::class.java)
                towersOn = phone != null
            }
            handler.post(wifiTimer)
        }
        return START_STICKY
    }

    override fun onDestroy() {
        if (started) {
            handler.removeCallbacks(wifiTimer)
            stopBluetooth()
            stopMotion()
            if (wifiOn) {
                try {
                    unregisterReceiver(wifiResults)
                } catch (e: IllegalArgumentException) {
                    // never registered
                }
            }
            try {
                unregisterReceiver(shutdown)
            } catch (e: IllegalArgumentException) {
                // never registered
            }
            Pet.save()
            running = false
            wifiOn = false
            towersOn = false
        }
        super.onDestroy()
    }

    @SuppressLint("MissingPermission")
    private fun startBluetooth() {
        val adapter = getSystemService(BluetoothManager::class.java)?.adapter
        val s = adapter?.bluetoothLeScanner
        if (adapter == null || !adapter.isEnabled || s == null) {
            problem = "Bluetooth is switched off."
            return
        }
        scanner = s
        val gentle = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_POWER).build()
        try {
            s.startScan(filters(), gentle, heard)
            bleStarted = SystemClock.elapsedRealtime()
        } catch (e: Exception) {
            problem = "Bluetooth would not scan (" + e.javaClass.simpleName + ")."
        }
    }

    private fun filters(): List<ScanFilter> {
        val filters = ArrayList<ScanFilter>()
        // Any service at all, as two filters on one bit of it.
        val bit = ParcelUuid.fromString("00000001-0000-0000-0000-000000000000")
        val clear = ParcelUuid.fromString("00000000-0000-0000-0000-000000000000")
        filters.add(ScanFilter.Builder().setServiceUuid(bit, bit).build())
        filters.add(ScanFilter.Builder().setServiceUuid(clear, bit).build())
        for (maker in MAKERS) {
            filters.add(ScanFilter.Builder().setManufacturerData(maker, ByteArray(0)).build())
        }
        for (service in SERVICES) {
            val uuid = ParcelUuid.fromString(String.format("0000%04x-0000-1000-8000-00805f9b34fb", service))
            filters.add(ScanFilter.Builder().setServiceUuid(uuid).build())
            filters.add(ScanFilter.Builder().setServiceData(uuid, ByteArray(0)).build())
        }
        return filters
    }

    @SuppressLint("MissingPermission")
    private fun stopBluetooth() {
        try {
            scanner?.stopScan(heard)
        } catch (e: Exception) {
            // Bluetooth was switched off under us
        }
    }

    /* Runs on every Bluetooth result, which arrive even while the phone sleeps, and on a timer while it is awake. */
    @SuppressLint("MissingPermission")
    private fun heartbeat() {
        val now = SystemClock.elapsedRealtime()
        if (wifiOn && now - lastWifiAsk >= WIFI_ASK_EVERY_MS) {
            lastWifiAsk = now
            try {
                @Suppress("DEPRECATION")
                wifi?.startScan()
            } catch (e: SecurityException) {
                // Location was switched off; the next results will say so.
            }
            if (towersOn) {
                try {
                    phone?.requestCellInfoUpdate(mainExecutor, towerReport)
                } catch (e: Exception) {
                    // Location was switched off, or the radio is: no towers this time.
                }
            }
        }
        if (scanner != null && now - bleStarted >= BLE_RESTART_EVERY_MS) {
            stopBluetooth()
            startBluetooth()
        }
    }

    private fun notification(heldBack: Boolean = false): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Listening", NotificationManager.IMPORTANCE_LOW)
        )
        val tap = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, CHANNEL)
            .setContentTitle("Your pet is listening")
            .setContentText(
                if (heldBack) "For Bluetooth only since the phone restarted. Tap to let it hear Wi-Fi again."
                else "For nearby Wi-Fi, Bluetooth and phone towers, to eat. Nothing is connected to."
            )
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentIntent(tap)
            .setOngoing(true)
            .build()
    }
}
