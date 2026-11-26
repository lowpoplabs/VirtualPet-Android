package com.lowpoplabs.baandwidthfarms

import android.bluetooth.le.ScanResult
import com.lowpoplabs.baandwidthfarms.pet.Pet

/*
 * Turns what Android reports into what the pet's classifiers ask for (the
 * same fields the watch gathers in firmware/main/sensing.c). Nothing here
 * keeps or logs anything: each result is read, handed on and forgotten.
 */
object Senses {
    private const val BASE_UUID_END = "-0000-1000-8000-00805f9b34fb"
    private const val EDDYSTONE = 0xFEAA

    /* "aa:bb:cc:dd:ee:ff" as six bytes, or null if it is not an address. */
    private fun address(text: String?): ByteArray? {
        val parts = text?.split(':') ?: return null
        if (parts.size != 6) {
            return null
        }
        return try {
            ByteArray(6) { parts[it].toInt(16).toByte() }
        } catch (e: NumberFormatException) {
            null
        }
    }

    @Suppress("DEPRECATION")
    fun network(n: android.net.wifi.ScanResult): Pet.Network? {
        val address = address(n.BSSID) ?: return null
        val caps = n.capabilities ?: ""
        // As the watch sorts them: WPA3 alone or mixed with WPA2 is WPA3; "enhanced open" has no password, so it is open.
        val security = when {
            caps.contains("SAE") || caps.contains("SUITE_B_192") -> 2
            caps.contains("PSK") || caps.contains("EAP") || caps.contains("WEP") -> 1
            else -> 0
        }
        return Pet.Network(address, n.SSID ?: "", security, n.level, n.frequency)
    }

    /* The sixteen bits of a short (registered) service number, or -1 for a long one. */
    private fun short(uuid: java.util.UUID): Int {
        val text = uuid.toString()
        return if (text.startsWith("0000") && text.endsWith(BASE_UUID_END)) text.substring(4, 8).toInt(16) else -1
    }

    fun device(r: ScanResult): Pet.Device? {
        val address = address(r.device?.address) ?: return null
        val record = r.scanRecord

        var company = -1
        var payload: ByteArray? = null
        val makers = record?.manufacturerSpecificData
        if (makers != null && makers.size() > 0) {
            company = makers.keyAt(0)
            payload = makers.valueAt(0)?.copyOf(minOf(4, makers.valueAt(0).size))
        }

        // Services it lists, then services it sent data for, without repeats.
        val services = LinkedHashSet<Int>()
        record?.serviceUuids?.forEach { short(it.uuid).let { s -> if (s >= 0) services.add(s) } }
        var dataService = -1
        var dataByte = 0
        record?.serviceData?.forEach { (key, data) ->
            val s = short(key.uuid)
            if (s >= 0) {
                services.add(s)
                // Only the byte that says what kind of beacon it is; nothing that says which one.
                if (data != null && data.isNotEmpty() && (dataService < 0 || s == EDDYSTONE)) {
                    dataService = s
                    dataByte = data[0].toInt() and 0xFF
                }
            }
        }

        return Pet.Device(
            address, record?.deviceName ?: "", company, payload, appearance(record?.bytes),
            services.take(8).toIntArray(), dataService, dataByte, r.rssi
        )
    }

    /* The "appearance" field (type 0x19) of a raw advertisement, or -1. Android has no reader for it before version 13. */
    private fun appearance(raw: ByteArray?): Int {
        if (raw == null) {
            return -1
        }
        var i = 0
        while (i + 1 < raw.size) {
            val len = raw[i].toInt() and 0xFF
            if (len == 0 || i + len >= raw.size) {
                break
            }
            if ((raw[i + 1].toInt() and 0xFF) == 0x19 && len >= 3) {
                return (raw[i + 2].toInt() and 0xFF) or ((raw[i + 3].toInt() and 0xFF) shl 8)
            }
            i += len + 1
        }
        return -1
    }
}
