package com.lowpoplabs.baandwidthfarms

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.BluetoothLeAdvertiser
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
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import android.os.SystemClock
import com.lowpoplabs.baandwidthfarms.pet.Pet
import java.util.UUID

/*
 * The one time Baandwidth Farms connects to anything: while the owner has
 * "Move or visit" open on two of their own devices, the two connect to each
 * other over Bluetooth to move a pet and bring the farm level. Nothing else
 * is ever connected to, and the listening (ListenService) never connects.
 *
 * One device waits and the other calls. The watch always waits. A phone can
 * do either: it calls a watch or a waiting phone, or waits for a phone.
 *
 * This only carries bytes. What they say is the shared code's business
 * (Pet.Link, pet_link.h in the watch project): the same exchange the watch
 * and its simulator run, which never lets a pet be lost if the link drops.
 *
 * Who may call, and who may be called. The link must be paired with a
 * six-digit code before a byte of the exchange passes, in either direction:
 * the watch shows the code and Android asks for it here; between two phones
 * Android shows the same number on both and asks each to agree. The code is
 * what proves the device at the other end is the one in the owner's hand.
 *
 * - The waiting side refuses the exchange until that is done: Android only
 *   lets a write through on a link paired with a code.
 * - The calling side says nothing either until it has seen a pairing with a
 *   code go through, on this connection. Anything nearby can announce the
 *   exchange's service and take a connection without pairing, or pair with
 *   a bare "Pair?" and no code; to such a device the pet, and the farm, are
 *   never sent, and nothing it says is listened to.
 *
 * The pairing is for this one link, and is forgotten when it ends. A
 * pairing left over from before proves nothing about this connection, so a
 * device this phone still remembers is not called until it is forgotten.
 *
 * A waiting phone says only that it is waiting: the service, with no name,
 * under the changing address Android gives every advertisement.
 */
@SuppressLint("MissingPermission")     // asked for by MovePage before one of these is made
class PetExchange(
    private val context: Context,
    private val give: Boolean,
    private val tell: (Step, String, Boolean) -> Unit,
) {
    enum class Step { LOOKING, WAITING, PAIRING, MOVING, ENDED }

    companion object {
        private const val WAIT_MS = 3 * 60 * 1000L       // for the other device to turn up, as the watch waits
        private const val PAIR_MS = 2 * 60 * 1000L       // for the code to be typed
        private const val RETRY_MS = 700L
        private const val EARLY_MAX = 8192               // a parcel and its wrapping, with room to spare
        private val NOTIFY_SWITCH = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

        /*
         * How Android says a pairing is being done (BluetoothDevice's
         * EXTRA_PAIRING_VARIANT; only two of the numbers have public names).
         * Only the kinds the exchange is meant to use are accepted: the
         * owner types here the code the other device shows (0 and 1, as
         * with the watch), or both show the same number and the owner
         * agrees on both (2, as between two phones). Every other kind is
         * refused, known or not: a bare yes or no with no code, a code
         * shown here for the other side to type, anything out of band.
         */
        private const val NOT_SEEN = -1
        private val WITH_A_CODE = setOf(
            BluetoothDevice.PAIRING_VARIANT_PIN,                    // 0
            1,                                                      // a passkey typed here
            BluetoothDevice.PAIRING_VARIANT_PASSKEY_CONFIRMATION,   // 2
        )

        /** What must be allowed before calling: finding the other device, and connecting to it. */
        fun toCall() = arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)

        /** What must be allowed before waiting: saying that it is waiting, and being connected to. */
        fun toWait() = arrayOf(Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.BLUETOOTH_CONNECT)

        fun allowed(c: Context, wanted: Array<String>) =
            wanted.all { c.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
    }

    private val main = Handler(Looper.getMainLooper())
    private val bluetooth = context.getSystemService(BluetoothManager::class.java)
    private lateinit var service: UUID
    private lateinit var toWaiter: UUID
    private lateinit var fromWaiter: UUID

    private var caller = false
    @Volatile private var over = false       // told ENDED, or about to be
    @Volatile private var started = false    // the shared code's exchange has begun
    private var mtu = 23
    private var deadline = 0L
    private var sending = false
    private var piece: ByteArray? = null
    private var moving = false
    private var finishing = false
    private var nothing = "Nothing has changed."

    // What the proven other side said before this one had begun. Touched on the pet's thread only.
    private val early = ArrayList<ByteArray>()
    private var earlyBytes = 0

    // Calling
    private var scanner: BluetoothLeScanner? = null
    private var gatt: BluetoothGatt? = null
    private var write: BluetoothGattCharacteristic? = null
    private var watchingPairing = false
    private var pairedHow = NOT_SEEN         // how Android said this connection was being paired
    @Volatile private var proven = false               // paired with a code, on this connection
    private var listening = false            // the other side's half can be heard
    private var beginning = false

    // Waiting
    private var advertiser: BluetoothLeAdvertiser? = null
    private var server: BluetoothGattServer? = null
    private var notify: BluetoothGattCharacteristic? = null
    private var peer: BluetoothDevice? = null

    /** Looks for a device that is waiting (a watch, or a phone) and calls it. */
    fun call() {
        caller = true
        begin {
            val s = bluetooth?.adapter?.bluetoothLeScanner
            if (s == null) {
                finish("Bluetooth is switched off. Nothing has changed.")
                return@begin
            }
            scanner = s
            val only = listOf(ScanFilter.Builder().setServiceUuid(ParcelUuid(service)).build())
            val quick = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
            try {
                s.startScan(only, quick, found)
            } catch (e: Exception) {
                finish("Bluetooth would not look for the other device. Nothing has changed.")
                return@begin
            }
            nothing = "No waiting device was found. Nothing has changed."
            main.postDelayed(gaveUp, WAIT_MS)
            tell(Step.LOOKING, "Looking for the other device.\n\nOn the watch: hold the pet for its card, then " +
                "\"Move or visit\", and tap its button: \"Visit\", \"Visit or receive a pet\", \"Wait for a pet\", " +
                "or \"Hold to send\" with the pet's name.\n\nOn a phone: \"Move or visit\", then " +
                "\"Wait for a call from a phone\".", false)
        }
    }

    /** Waits for a phone to call this one. */
    fun waitForCall() {
        caller = false
        begin {
            val a = bluetooth?.adapter?.bluetoothLeAdvertiser
            val s = try {
                bluetooth?.openGattServer(context, asked)
            } catch (e: Exception) {
                null
            }
            if (a == null || s == null) {
                finish("Bluetooth is switched off, or this phone cannot wait for a call. Nothing has changed.")
                return@begin
            }
            advertiser = a
            server = s
            // The caller's bytes arrive as writes, refused until the link is paired with the code.
            val incoming = BluetoothGattCharacteristic(
                toWaiter, BluetoothGattCharacteristic.PROPERTY_WRITE,
                BluetoothGattCharacteristic.PERMISSION_WRITE_ENCRYPTED_MITM
            )
            // This phone's bytes go out as notifications, once the caller asks to hear them.
            val outgoing = BluetoothGattCharacteristic(fromWaiter, BluetoothGattCharacteristic.PROPERTY_NOTIFY, 0)
            outgoing.addDescriptor(
                BluetoothGattDescriptor(
                    NOTIFY_SWITCH, BluetoothGattDescriptor.PERMISSION_READ or BluetoothGattDescriptor.PERMISSION_WRITE
                )
            )
            notify = outgoing
            val offered = BluetoothGattService(service, BluetoothGattService.SERVICE_TYPE_PRIMARY)
            offered.addCharacteristic(incoming)
            offered.addCharacteristic(outgoing)
            if (!s.addService(offered)) {
                finish("This phone cannot wait for a call. Nothing has changed.")
                return@begin
            }
            nothing = "The other device did not call in three minutes. Nothing has changed."
            main.postDelayed(gaveUp, WAIT_MS)
        }
    }

    /** The owner gave up, or left the page. If the exchange was under way, nothing is lost: see pet_link.h. */
    fun stop() = main.post {
        if (!over) {
            if (!started) {
                nothing = "Stopped. Nothing has changed."
            }
            finish(null)
        }
    }

    private fun begin(then: () -> Unit) {
        Pet.link { l ->
            val ids = l.uuids()
            main.post {
                if (ids.size != 3) {
                    finish("The pet has not woken up yet. Nothing has changed.")
                    return@post
                }
                service = UUID.fromString(ids[0])
                toWaiter = UUID.fromString(ids[1])
                fromWaiter = UUID.fromString(ids[2])
                then()
            }
        }
    }

    private val gaveUp = Runnable {
        if (!over && peer == null && gatt == null) {
            finish(null)
        }
    }

    /* ---- Calling ------------------------------------------------------------------ */

    private val found = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            main.post {
                if (over || gatt != null) {
                    return@post
                }
                stopLooking()
                main.removeCallbacks(gaveUp)
                if (result.device.bondState != BluetoothDevice.BOND_NONE) {
                    // An old pairing proves nothing about this connection, and no code would be asked for.
                    forget(result.device)
                    finish("This phone still remembers a pairing with that device from an earlier move or visit. " +
                        "Remove it under the phone's Bluetooth settings, then try again. Nothing has changed.")
                    return@post
                }
                nothing = "The link dropped before anything was sent. Nothing has changed."
                deadline = SystemClock.elapsedRealtime() + PAIR_MS
                peer = result.device
                watchPairing()
                main.postDelayed(pairedTooLate, PAIR_MS)
                gatt = result.device.connectGatt(context, false, answers, BluetoothDevice.TRANSPORT_LE)
                pairing()
            }
        }

        override fun onScanFailed(errorCode: Int) {
            main.post { finish("Bluetooth would not look for the other device (code $errorCode). Nothing has changed.") }
        }
    }

    private fun stopLooking() {
        try {
            scanner?.stopScan(found)
        } catch (e: Exception) {
            // Bluetooth was switched off under us
        }
        scanner = null
    }

    /*
     * Android tells of a pairing in two messages: that one is being asked
     * for, and how; and that it has gone through, or not. Only a pairing
     * seen here, on this connection and with a code, lets the exchange begin.
     */
    private val pairingNews = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            val device: BluetoothDevice? = if (Build.VERSION.SDK_INT >= 33) {
                intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
            }
            val action = intent.action
            val how = intent.getIntExtra(BluetoothDevice.EXTRA_PAIRING_VARIANT, NOT_SEEN)
            val state = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.BOND_NONE)
            val before = intent.getIntExtra(BluetoothDevice.EXTRA_PREVIOUS_BOND_STATE, BluetoothDevice.BOND_NONE)
            main.post {
                val called = peer
                if (over || called == null || proven) {
                    return@post
                }
                if (action == BluetoothDevice.ACTION_PAIRING_REQUEST) {
                    if (device == called) {
                        pairedHow = how
                    }
                } else if (state == BluetoothDevice.BOND_BONDED) {
                    // Android may name the device differently once it knows it: ask about the one that was called.
                    if (called.bondState != BluetoothDevice.BOND_BONDED) {
                        return@post
                    }
                    if (pairedHow !in WITH_A_CODE) {
                        finish("The other device did not pair with a code, so it was not trusted and nothing " +
                            "was sent to it. Nothing has changed.")
                    } else {
                        proven = true
                        maybeBegin()
                    }
                } else if (state == BluetoothDevice.BOND_NONE && before == BluetoothDevice.BOND_BONDING &&
                    device == called
                ) {
                    finish("The pairing did not go through. Nothing has changed.")
                }
            }
        }
    }

    private fun watchPairing() {
        val news = IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
        news.addAction(BluetoothDevice.ACTION_PAIRING_REQUEST)
        // Above the phone's own pairing window, so the kind of pairing is noted before it is answered.
        news.priority = IntentFilter.SYSTEM_HIGH_PRIORITY - 1
        if (Build.VERSION.SDK_INT >= 33) {
            context.registerReceiver(pairingNews, news, Context.RECEIVER_EXPORTED)
        } else {
            context.registerReceiver(pairingNews, news)
        }
        watchingPairing = true
    }

    /* The calling side begins only once the other device is proven and its half can be heard. */
    private fun maybeBegin() {
        if (!proven || !listening || beginning || over) {
            return
        }
        beginning = true
        Pet.link { l ->
            val ok = !over && l.start(give, true)
            started = ok
            // Anything said after the pairing was proven and before this began is heard now, in its order.
            for (b in early) {
                if (ok) {
                    l.bytesIn(b)
                }
                b.fill(0)
            }
            early.clear()
            earlyBytes = 0
            main.post {
                main.removeCallbacks(pairedTooLate)
                if (!ok) {
                    finish("The pet is busy just now. Try again in a moment. Nothing has changed.")
                } else {
                    pump()
                }
            }
        }
    }

    private fun pairing() {
        tell(Step.PAIRING, "Connected. Android will now ask you to pair.\n\nWith the watch: type the six-digit " +
            "code it shows.\nWith a phone: check that both show the same number, and agree on both.\n\n" +
            "If nothing appears, look in the notifications.", false)
    }

    private val answers = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            main.post {
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    // Ask for the pairing. The watch asks for it itself; a second asking is refused and harmless.
                    try {
                        g.device.createBond()
                    } catch (e: Exception) {
                        // the pairing news, or its absence, will tell
                    }
                    /*
                     * Keep the two in step often, for the minute this lasts. Left to itself Android
                     * settles on a slow rhythm, and the watch, which dozes between beats on an
                     * imprecise clock, was seen to fall off such a link within seconds.
                     */
                    g.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)
                    // Room for bigger pieces; the watch takes up to 247.
                    if (!g.requestMtu(247)) {
                        g.discoverServices()
                    }
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    finish(null)
                }
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, size: Int, status: Int) {
            main.post {
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    mtu = size
                }
                g.discoverServices()
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            main.post {
                val offered = g.getService(service)
                val hear = offered?.getCharacteristic(fromWaiter)
                val switch = hear?.getDescriptor(NOTIFY_SWITCH)
                write = offered?.getCharacteristic(toWaiter)
                if (over) {
                    return@post
                }
                if (hear == null || switch == null || write == null) {
                    finish("That device is not waiting for a Baandwidth Farms move or visit. Nothing has changed.")
                    return@post
                }
                // Ask to hear the other side's half. The watch begins once this is on and the code was right.
                g.setCharacteristicNotification(hear, true)
                val on = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                val listening = if (Build.VERSION.SDK_INT >= 33) {
                    g.writeDescriptor(switch, on) == BluetoothStatusCodes.SUCCESS
                } else {
                    @Suppress("DEPRECATION")
                    switch.setValue(on) && g.writeDescriptor(switch)
                }
                if (!listening) {
                    finish(null)
                }
            }
        }

        override fun onDescriptorWrite(g: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            main.post {
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    finish(null)
                } else {
                    // The other side's half can be heard. Nothing is said until it is also proven.
                    listening = true
                    maybeBegin()
                }
            }
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            main.post { sent(status == BluetoothGatt.GATT_SUCCESS) }
        }

        @Deprecated("Android 12 hands the bytes over this way")
        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            heard(c.value?.clone() ?: return)
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            heard(value.clone())
        }
    }

    /* ---- Waiting ------------------------------------------------------------------ */

    private val saying = object : AdvertiseCallback() {
        override fun onStartFailure(errorCode: Int) {
            main.post { finish("This phone could not say it is waiting (code $errorCode). Nothing has changed.") }
        }
    }

    private val asked = object : BluetoothGattServerCallback() {
        override fun onServiceAdded(status: Int, added: BluetoothGattService) {
            main.post {
                if (over) {
                    return@post
                }
                // Only that it is waiting: the service, no name. Android gives it a changing address.
                val how = AdvertiseSettings.Builder()
                    .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
                    .setConnectable(true)
                    .setTimeout(WAIT_MS.toInt())
                    .build()
                val what = AdvertiseData.Builder()
                    .setIncludeDeviceName(false)
                    .addServiceUuid(ParcelUuid(service))
                    .build()
                try {
                    advertiser?.startAdvertising(how, what, saying)
                } catch (e: Exception) {
                    finish("This phone could not say it is waiting. Nothing has changed.")
                    return@post
                }
                tell(Step.WAITING, "Waiting for the other phone to call, for up to three minutes.\n\nOn it: " +
                    "\"Move or visit\", then \"Call the other device\".", false)
            }
        }

        override fun onConnectionStateChange(device: BluetoothDevice, status: Int, newState: Int) {
            main.post {
                if (newState == BluetoothProfile.STATE_CONNECTED && peer == null && !over) {
                    peer = device
                    stopSaying()
                    main.removeCallbacks(gaveUp)
                    nothing = "The link dropped before anything was sent. Nothing has changed."
                    deadline = SystemClock.elapsedRealtime() + PAIR_MS
                    main.postDelayed(pairedTooLate, PAIR_MS)
                    pairing()
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED && device == peer) {
                    finish(null)
                }
            }
        }

        override fun onMtuChanged(device: BluetoothDevice, size: Int) {
            main.post { mtu = size }
        }

        override fun onDescriptorWriteRequest(
            device: BluetoothDevice, requestId: Int, descriptor: BluetoothGattDescriptor,
            preparedWrite: Boolean, responseNeeded: Boolean, offset: Int, value: ByteArray?
        ) {
            if (responseNeeded) {
                server?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, 0, null)
            }
        }

        /*
         * Android lets a write through only on a link paired with the code
         * (PERMISSION_WRITE_ENCRYPTED_MITM), so the first one to arrive is
         * the proof, and this side begins then.
         */
        override fun onCharacteristicWriteRequest(
            device: BluetoothDevice, requestId: Int, c: BluetoothGattCharacteristic,
            preparedWrite: Boolean, responseNeeded: Boolean, offset: Int, value: ByteArray?
        ) {
            val good = device == peer && c.uuid == toWaiter && !preparedWrite && offset == 0 && value != null
            if (responseNeeded) {
                server?.sendResponse(
                    device, requestId,
                    if (good) BluetoothGatt.GATT_SUCCESS else BluetoothGatt.GATT_WRITE_NOT_PERMITTED, 0, null
                )
            }
            if (!good) {
                return
            }
            val bytes = value!!.clone()
            Pet.link { l ->
                if (!started && !over) {
                    started = l.start(give, false)
                }
                if (started) {
                    l.bytesIn(bytes)
                }
                bytes.fill(0)
                main.post {
                    main.removeCallbacks(pairedTooLate)
                    if (!started) {
                        finish("The pet is busy just now. Try again in a moment. Nothing has changed.")
                    } else {
                        nowMoving()
                        pump()
                    }
                }
            }
        }

        override fun onNotificationSent(device: BluetoothDevice, status: Int) {
            main.post { sent(status == BluetoothGatt.GATT_SUCCESS) }
        }
    }

    private val pairedTooLate = Runnable {
        if (!started) {
            finish(null)
        }
    }

    private fun stopSaying() {
        try {
            advertiser?.stopAdvertising(saying)
        } catch (e: Exception) {
            // Bluetooth was switched off under us
        }
        advertiser = null
    }

    /* ---- Both: carrying the bytes ---------------------------------------------------- */

    private fun heard(bytes: ByteArray) {
        // Asked as the bytes arrive: only a link already paired with a code is believed.
        val trusted = proven
        Pet.link { l ->
            // Nothing reaches the shared code before the exchange has begun, which waits for the pairing
            // with a code. Bytes from before the pairing was proven are dropped: anything could have sent
            // them. Bytes from the proven link that arrive in the moment before this side begins are kept,
            // a parcel's worth at most, so that the stream has no hole in it.
            if (over) {
                bytes.fill(0)
            } else if (started) {
                l.bytesIn(bytes)
                bytes.fill(0)
            } else if (trusted && earlyBytes + bytes.size <= EARLY_MAX) {
                early.add(bytes)
                earlyBytes += bytes.size
            } else {
                bytes.fill(0)
            }
            main.post { pump() }
        }
    }

    private fun nowMoving() {
        if (!moving && !over) {
            moving = true
            tell(Step.MOVING, "Under way. Keep the two close together.", false)
        }
    }

    /* Sends what the shared code has to say, a piece at a time, each only when the last has gone. */
    private fun pump() {
        if (sending || over || !started) {
            return
        }
        sending = true
        val room = (mtu - 3).coerceIn(20, 244)
        Pet.link { l ->
            val next = piece ?: l.bytesOut(room)
            val running = l.running()
            main.post {
                if (over) {
                    return@post
                }
                if (next == null) {
                    sending = false
                    if (!running) {
                        hangUpSoon()
                    }
                    return@post
                }
                piece = next
                if (!transmit(next)) {
                    again()
                }
            }
        }
    }

    private fun transmit(bytes: ByteArray): Boolean = try {
        if (caller) {
            val g = gatt
            val c = write
            if (g == null || c == null) {
                false
            } else if (Build.VERSION.SDK_INT >= 33) {
                g.writeCharacteristic(c, bytes, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) == BluetoothStatusCodes.SUCCESS
            } else {
                @Suppress("DEPRECATION")
                c.setValue(bytes) && g.writeCharacteristic(c)
            }
        } else {
            val s = server
            val c = notify
            val to = peer
            if (s == null || c == null || to == null) {
                false
            } else if (Build.VERSION.SDK_INT >= 33) {
                s.notifyCharacteristicChanged(to, c, false, bytes) == BluetoothStatusCodes.SUCCESS
            } else {
                @Suppress("DEPRECATION")
                c.setValue(bytes) && s.notifyCharacteristicChanged(to, c, false)
            }
        }
    } catch (e: Exception) {
        false
    }

    private fun sent(ok: Boolean) {
        if (over) {
            return
        }
        if (ok) {
            piece?.fill(0)
            piece = null
            sending = false
            nowMoving()
            pump()
        } else {
            again()
        }
    }

    /*
     * A piece did not go. Until the code has been typed the other side
     * refuses every write, so the same piece is offered again, for as long
     * as the owner has to type it.
     */
    private fun again() {
        sending = false
        if (!moving && SystemClock.elapsedRealtime() > deadline) {
            finish(null)
        } else {
            main.postDelayed({ pump() }, RETRY_MS)
        }
    }

    /* Over, and everything said: a moment for the last piece to cross, then hang up. */
    private fun hangUpSoon() {
        if (finishing) {
            return
        }
        finishing = true
        main.postDelayed({ finish(null) }, 700)
    }

    /* Ends it, once: hangs up, forgets the pairing, and says how the exchange went. */
    private fun finish(why: String?) {
        if (over) {
            return
        }
        over = true
        main.removeCallbacks(gaveUp)
        main.removeCallbacks(pairedTooLate)
        stopLooking()
        stopSaying()
        if (watchingPairing) {
            watchingPairing = false
            try {
                context.unregisterReceiver(pairingNews)
            } catch (e: Exception) {
                // never registered
            }
        }
        val other = peer
        try {
            gatt?.disconnect()
            gatt?.close()
        } catch (e: Exception) {
            // already gone
        }
        gatt = null
        try {
            if (other != null) {
                server?.cancelConnection(other)
            }
            server?.close()
        } catch (e: Exception) {
            // already gone
        }
        server = null
        piece?.fill(0)
        piece = null
        if (other != null) {
            forget(other)
        }
        Pet.link { l ->
            var words = why ?: nothing
            var movedPet = false
            // Read here, on the pet's thread: a start that was already on its way has happened by now.
            if (started) {
                if (l.running()) {
                    l.lost()
                }
                val end = l.end()
                words = end.first
                movedPet = end.second
            }
            main.post { tell(Step.ENDED, words, movedPet) }
        }
    }

    /*
     * The pairing was for this one link. Android keeps a pairing unless
     * told to drop it, and the call that drops it is not one it offers to
     * apps, so this may be refused: the owner can then remove the device
     * from the phone's Bluetooth settings by hand.
     */
    private fun forget(device: BluetoothDevice) {
        main.postDelayed({
            try {
                if (device.bondState != BluetoothDevice.BOND_NONE) {
                    device.javaClass.getMethod("removeBond").invoke(device)
                }
            } catch (e: Exception) {
                // refused: see above
            }
        }, 1000)
    }
}
