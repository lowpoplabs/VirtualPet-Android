package com.lowpoplabs.baandwidthfarms.towertest

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.telephony.CellIdentityGsm
import android.telephony.CellIdentityLte
import android.telephony.CellIdentityNr
import android.telephony.CellIdentityTdscdma
import android.telephony.CellIdentityWcdma
import android.telephony.CellInfo
import android.telephony.CellSignalStrengthGsm
import android.telephony.CellSignalStrengthLte
import android.telephony.CellSignalStrengthNr
import android.telephony.CellSignalStrengthTdscdma
import android.telephony.CellSignalStrengthWcdma
import android.telephony.TelephonyManager
import java.io.File
import java.io.FileWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/*
 * The tower test, in test builds only. Every half minute it asks the phone
 * which mobile phone towers it can hear, and writes down what kind of thing
 * came back: the kind of tower, its band and channel, how strong, which
 * fields the phone filled in, and whether the same towers were there last
 * time. That is what tower food will be designed from.
 *
 * It listens only, as the pet does: the phone's modem hears these towers
 * anyway, and this asks it what it heard.
 *
 * A tower's identifiers are treated as addresses are. They are held in
 * memory while the test runs, only to tell one tower from another, and are
 * never written or logged. In the log a tower is "number 7 of this run", a
 * number that means nothing once the test stops. No position is read.
 */
class TowerTestService : Service() {

    companion object {
        const val LOG = "towerlog.csv"
        private const val CHANNEL = "towertest"
        private const val EVERY_MS = 30 * 1000L

        /* For the screen. */
        @Volatile var running = false; private set
        @Volatile var scans = 0; private set
        @Volatile var problem = ""; private set
        @Volatile var lastAt = 0L; private set
        @Volatile var last = ""; private set

        fun allowed(c: Context) =
            c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    }

    /* One tower as the phone described it. The two keys never leave memory. */
    private class Tower(val kind: String) {
        var near: String? = null        // channel and the short local number: every tower has these
        var whole: String? = null       // the full identity: usually only the tower in use
        var operator: String? = null
        val has = ArrayList<String>()
        val facts = ArrayList<String>()

        fun fact(name: String, value: Int) {
            if (value != CellInfo.UNAVAILABLE) {
                facts.add("$name=$value")
            }
        }

        fun field(name: String, there: Boolean) {
            if (there) {
                has.add(name)
            }
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private var phone: TelephonyManager? = null
    private var awake: PowerManager.WakeLock? = null
    private var out: FileWriter? = null
    private var started = false
    private var lastScan = 0L

    /* Held in memory only, and gone when the test stops. */
    private val nearNumbers = HashMap<String, Int>()
    private val wholeNumbers = HashMap<String, Int>()
    private val operators = HashMap<String, Int>()
    private var before: Set<String> = emptySet()

    private val timer = object : Runnable {
        override fun run() {
            ask()
            handler.postDelayed(this, EVERY_MS)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (started) {
            return START_NOT_STICKY
        }
        problem = ""
        if (!allowed(this)) {
            problem = "Android will not report towers without the Location permission."
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            startForeground(2, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        } catch (e: Exception) {
            problem = "Could not start (" + e.javaClass.simpleName + ")."
            stopSelf()
            return START_NOT_STICKY
        }
        phone = getSystemService(TelephonyManager::class.java)
        if (phone == null || !packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)) {
            problem = "This device has no mobile phone radio."
            stopSelf()
            return START_NOT_STICKY
        }

        val file = File(filesDir, LOG)
        val fresh = !file.exists()
        out = FileWriter(file, true)
        if (fresh) {
            out?.write("time,uptime_s,kind,detail\n")
        }
        row("start", "sdk=" + Build.VERSION.SDK_INT + " every_s=" + EVERY_MS / 1000)

        // A timer does not fire while the phone sleeps, and a day with holes in it would tell little.
        awake = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "baandwidthfarms:towertest")
            .apply { acquire() }

        started = true
        running = true
        scans = 0
        last = ""
        handler.post(timer)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        if (started) {
            handler.removeCallbacks(timer)
            row("stop", "scans=$scans")
            try {
                out?.close()
            } catch (e: Exception) {
                // nothing to be done about it now
            }
            out = null
            awake?.let { if (it.isHeld) it.release() }
            running = false
        }
        super.onDestroy()
    }

    @SuppressLint("MissingPermission")
    private fun ask() {
        try {
            phone?.requestCellInfoUpdate(mainExecutor, object : TelephonyManager.CellInfoCallback() {
                override fun onCellInfo(cells: MutableList<CellInfo>) {
                    if (running) {
                        record(cells)
                    }
                }

                override fun onError(errorCode: Int, detail: Throwable?) {
                    if (running) {
                        problem = "The phone would not report towers (code $errorCode)."
                        row("error", "code=$errorCode")
                        flush()
                    }
                }
            })
        } catch (e: SecurityException) {
            problem = "Towers cannot be heard: Location is switched off or not allowed."
            row("error", "code=security")
            flush()
        }
    }

    private fun record(cells: List<CellInfo>) {
        val now = SystemClock.elapsedRealtime()
        val kinds = LinkedHashMap<String, Int>()
        val keys = HashSet<String>()
        val lines = ArrayList<String>()
        val shown = StringBuilder()
        var inUse = 0
        var fresh = 0
        var oldest = 0L

        for (cell in cells) {
            val t = describe(cell)
            kinds[t.kind] = (kinds[t.kind] ?: 0) + 1

            // Number 7 of this run: the same tower gets the same number until the test stops.
            val key = t.near ?: t.whole
            var n = 0
            if (key != null) {
                keys.add(key)
                val known = nearNumbers[key]
                if (known == null) {
                    fresh++
                    nearNumbers[key] = nearNumbers.size + 1
                }
                n = nearNumbers[key] ?: 0
            }
            val id = t.whole?.let { wholeNumbers.getOrPut(it) { wholeNumbers.size + 1 } } ?: 0
            val op = t.operator?.let { operators.getOrPut(it) { operators.size + 1 } } ?: 0

            val use = when (cell.cellConnectionStatus) {
                CellInfo.CONNECTION_PRIMARY_SERVING -> "primary"
                CellInfo.CONNECTION_SECONDARY_SERVING -> "secondary"
                CellInfo.CONNECTION_NONE -> "none"
                else -> "unknown"
            }
            if (cell.isRegistered) {
                inUse++
            }
            val age = now - cell.timestampMillis
            if (age > oldest) {
                oldest = age
            }
            val strength = cell.cellSignalStrength

            val line = StringBuilder()
            line.append("type=").append(t.kind)
            line.append(" n=").append(n)
            line.append(" id=").append(id)
            line.append(" op=").append(op)
            line.append(" reg=").append(if (cell.isRegistered) 1 else 0)
            line.append(" use=").append(use)
            line.append(" dbm=").append(strength.dbm)
            line.append(" level=").append(strength.level)
            for (f in t.facts) {
                line.append(' ').append(f)
            }
            line.append(" has=").append(if (t.has.isEmpty()) "none" else t.has.joinToString("+"))
            line.append(" age_ms=").append(age)
            lines.add(line.toString())

            shown.append(t.kind.uppercase(Locale.US))
            shown.append(if (cell.isRegistered) ", in use" else ", neighbour")
            shown.append(", ").append(strength.dbm).append(" dBm")
            t.facts.firstOrNull { it.startsWith("band=") }?.let { shown.append(", ").append(it.replace('=', ' ')) }
            shown.append(". Fields: ").append(if (t.has.isEmpty()) "none" else t.has.joinToString(" "))
            shown.append('\n')
        }

        val same = keys.count { it in before }
        val scan = StringBuilder()
        scan.append("cells=").append(cells.size)
        scan.append(" reg=").append(inUse)
        for ((kind, count) in kinds) {
            scan.append(' ').append(kind).append('=').append(count)
        }
        scan.append(" known=").append(keys.size)
        scan.append(" same=").append(same)
        scan.append(" new=").append(fresh)
        scan.append(" age_ms=").append(oldest)
        scan.append(" since_s=").append(if (lastScan == 0L) -1 else (now - lastScan) / 1000)
        row("scan", scan.toString())
        for (line in lines) {
            row("cell", line)
        }
        flush()

        before = keys
        lastScan = now
        scans++
        lastAt = System.currentTimeMillis()
        problem = if (cells.isEmpty()) "The phone reported no towers. Is Location switched on, and is there a signal?" else ""
        last = cells.size.toString() + " towers, " + same + " of them also in the scan before, " + fresh +
            " not met before in this run.\n\n" + shown
    }

    /* Reads what the phone says of one tower. Only what kind of thing each field is goes any further. */
    private fun describe(cell: CellInfo): Tower {
        val identity = cell.cellIdentity
        val strength = cell.cellSignalStrength
        val there = { v: Int -> v != CellInfo.UNAVAILABLE }
        val t: Tower

        if (identity is CellIdentityLte) {
            t = Tower("lte")
            if (there(identity.earfcn) && there(identity.pci)) {
                t.near = "lte|" + identity.earfcn + "|" + identity.pci
            }
            if (there(identity.ci)) {
                t.whole = "lte|" + identity.mccString + "|" + identity.mncString + "|" + identity.ci
            }
            t.field("ci", there(identity.ci))
            t.field("pci", there(identity.pci))
            t.field("tac", there(identity.tac))
            t.field("csg", identity.closedSubscriberGroupInfo != null)
            t.field("plmns", identity.additionalPlmns.isNotEmpty())
            if (identity.bands.isNotEmpty()) {
                t.facts.add("band=" + identity.bands.joinToString("+"))
            }
            t.fact("chan", identity.earfcn)
            t.fact("bw_khz", identity.bandwidth)
            if (strength is CellSignalStrengthLte) {
                t.fact("rsrp", strength.rsrp)
                t.fact("rsrq", strength.rsrq)
                t.fact("rssi", strength.rssi)
                t.fact("sinr", strength.rssnr)
                t.fact("cqi", strength.cqi)
                t.fact("ta", strength.timingAdvance)
            }
        } else if (identity is CellIdentityNr) {
            t = Tower("nr")
            if (there(identity.nrarfcn) && there(identity.pci)) {
                t.near = "nr|" + identity.nrarfcn + "|" + identity.pci
            }
            if (identity.nci != CellInfo.UNAVAILABLE_LONG) {
                t.whole = "nr|" + identity.mccString + "|" + identity.mncString + "|" + identity.nci
            }
            t.field("nci", identity.nci != CellInfo.UNAVAILABLE_LONG)
            t.field("pci", there(identity.pci))
            t.field("tac", there(identity.tac))
            t.field("plmns", identity.additionalPlmns.isNotEmpty())
            if (identity.bands.isNotEmpty()) {
                t.facts.add("band=" + identity.bands.joinToString("+"))
            }
            t.fact("chan", identity.nrarfcn)
            if (strength is CellSignalStrengthNr) {
                t.fact("ssrsrp", strength.ssRsrp)
                t.fact("ssrsrq", strength.ssRsrq)
                t.fact("sssinr", strength.ssSinr)
                t.fact("csirsrp", strength.csiRsrp)
                t.fact("csirsrq", strength.csiRsrq)
                t.fact("csisinr", strength.csiSinr)
                if (Build.VERSION.SDK_INT >= 34) {
                    t.fact("ta_us", strength.timingAdvanceMicros)
                }
            }
        } else if (identity is CellIdentityGsm) {
            t = Tower("gsm")
            if (there(identity.arfcn) && there(identity.bsic)) {
                t.near = "gsm|" + identity.arfcn + "|" + identity.bsic
            }
            if (there(identity.cid)) {
                t.whole = "gsm|" + identity.mccString + "|" + identity.mncString + "|" + identity.lac + "|" + identity.cid
            }
            t.field("cid", there(identity.cid))
            t.field("lac", there(identity.lac))
            t.field("bsic", there(identity.bsic))
            t.field("plmns", identity.additionalPlmns.isNotEmpty())
            t.fact("chan", identity.arfcn)
            if (strength is CellSignalStrengthGsm) {
                t.fact("rssi", strength.rssi)
                t.fact("ber", strength.bitErrorRate)
                t.fact("ta", strength.timingAdvance)
            }
        } else if (identity is CellIdentityWcdma) {
            t = Tower("wcdma")
            if (there(identity.uarfcn) && there(identity.psc)) {
                t.near = "wcdma|" + identity.uarfcn + "|" + identity.psc
            }
            if (there(identity.cid)) {
                t.whole = "wcdma|" + identity.mccString + "|" + identity.mncString + "|" + identity.lac + "|" + identity.cid
            }
            t.field("cid", there(identity.cid))
            t.field("lac", there(identity.lac))
            t.field("psc", there(identity.psc))
            t.field("csg", identity.closedSubscriberGroupInfo != null)
            t.field("plmns", identity.additionalPlmns.isNotEmpty())
            t.fact("chan", identity.uarfcn)
            if (strength is CellSignalStrengthWcdma) {
                t.fact("ecno", strength.ecNo)
            }
        } else if (identity is CellIdentityTdscdma) {
            t = Tower("tdscdma")
            if (there(identity.uarfcn) && there(identity.cpid)) {
                t.near = "tdscdma|" + identity.uarfcn + "|" + identity.cpid
            }
            if (there(identity.cid)) {
                t.whole = "tdscdma|" + identity.mccString + "|" + identity.mncString + "|" + identity.lac + "|" + identity.cid
            }
            t.field("cid", there(identity.cid))
            t.field("lac", there(identity.lac))
            t.field("cpid", there(identity.cpid))
            t.field("csg", identity.closedSubscriberGroupInfo != null)
            t.field("plmns", identity.additionalPlmns.isNotEmpty())
            t.fact("chan", identity.uarfcn)
            if (strength is CellSignalStrengthTdscdma) {
                t.fact("rscp", strength.rscp)
            }
        } else {
            t = Tower("other")
        }

        // Whose tower it is, as "operator 2 of this run": never the operator's own numbers or name.
        val mcc = when (identity) {
            is CellIdentityLte -> identity.mccString
            is CellIdentityNr -> identity.mccString
            is CellIdentityGsm -> identity.mccString
            is CellIdentityWcdma -> identity.mccString
            is CellIdentityTdscdma -> identity.mccString
            else -> null
        }
        val mnc = when (identity) {
            is CellIdentityLte -> identity.mncString
            is CellIdentityNr -> identity.mncString
            is CellIdentityGsm -> identity.mncString
            is CellIdentityWcdma -> identity.mncString
            is CellIdentityTdscdma -> identity.mncString
            else -> null
        }
        if (mcc != null && mnc != null) {
            t.operator = "$mcc|$mnc"
            t.has.add("op")
        }
        return t
    }

    private fun row(kind: String, detail: String) {
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        try {
            out?.write(time + "," + SystemClock.elapsedRealtime() / 1000 + "," + kind + "," + detail + "\n")
        } catch (e: Exception) {
            problem = "Could not write the log (" + e.javaClass.simpleName + ")."
        }
    }

    private fun flush() {
        try {
            out?.flush()
        } catch (e: Exception) {
            problem = "Could not write the log (" + e.javaClass.simpleName + ")."
        }
    }

    private fun notification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Tower test", NotificationManager.IMPORTANCE_LOW)
        )
        val tap = PendingIntent.getActivity(
            this, 0, Intent(this, TowerTestActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, CHANNEL)
            .setContentTitle("Tower test is running")
            .setContentText("Noting what kinds of towers this phone hears. Tap to stop it.")
            .setSmallIcon(android.R.drawable.stat_sys_phone_call)
            .setContentIntent(tap)
            .setOngoing(true)
            .build()
    }
}
