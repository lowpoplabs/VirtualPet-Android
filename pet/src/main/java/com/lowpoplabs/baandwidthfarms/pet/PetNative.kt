package com.lowpoplabs.baandwidthfarms.pet

import android.view.Surface

/*
 * The shared pet code, written in C for the watch and built here unchanged,
 * and its Android host (pet_host.c). Use Pet, not this: all but touch and
 * setSurface must be called from the pet's one thread.
 */
internal object PetNative {
    init {
        System.loadLibrary("pet")
    }

    external fun sharedVersion(): String
    external fun start(dir: String, version: String, size: Int, demo: Boolean, test: Boolean, towers: Boolean)
    external fun tick(): Int
    external fun setPower(percent: Int, charging: Boolean)
    external fun shown(visible: Boolean)
    external fun look(numbers: IntArray): Array<String>?
    external fun mirrorStart(size: Int)
    external fun mirrorShow(numbers: IntArray): Boolean
    external fun mirrorPicture(): ByteArray?
    external fun saveNow()
    external fun describe(): String
    external fun takeSound(): ShortArray?
    external fun touch(x: Int, y: Int, down: Boolean)
    external fun setSurface(surface: Surface?)
    external fun wifiBegin()
    external fun wifiNetwork(bssid: ByteArray, ssid: String, sec: Int, rssi: Int, mhz: Int)
    external fun motionSensor(present: Boolean)
    external fun moved()
    external fun mealLogDelete()
    external fun mealLogOn(): Boolean
    external fun wifiEnd()
    external fun tower(id: ByteArray, kind: Int, rssi: Int, inUse: Boolean, band: Int)
    external fun bleDevice(
        address: ByteArray, name: String, company: Int, payload: ByteArray?, appearance: Int,
        uuids: IntArray, svcUuid: Int, svcByte: Int, rssi: Int
    )
    external fun size(): Int
    external fun takeNotices(): Int
    external fun line(): String?
    external fun home(numbers: FloatArray): Array<String>?
    external fun more(): Array<String>?
    external fun card(): Array<String>?
    external fun dex(): Array<String>?
    external fun diet(numbers: IntArray): Array<String>?
    external fun dietNumbers(): Int
    external fun foodGroups(): Int
    external fun journal(): Array<String>?
    external fun badges(): Array<String>?
    external fun places(): Array<String>?
    external fun farm(): Array<String>?
    external fun iconSize(): Int
    external fun preview(): Boolean
    external fun namePlace(habitat: Int, name: String): Boolean
    external fun settingStep(id: Int, dir: Int)
    external fun rename(name: String)
    external fun setFavourite(favourite: Int): Boolean
    external fun retire(): Boolean
    external fun startOver()
    external fun pastureEmpty(): Boolean
    external fun exportParcel(withPet: Boolean): ByteArray?
    external fun petLeft()
    external fun importParcel(data: ByteArray): Int
    external fun importAnswers(): IntArray
    external fun newEgg(): Boolean
    external fun linkUuids(): Array<String>?
    external fun linkStart(give: Boolean, caller: Boolean): Boolean
    external fun linkIn(data: ByteArray)
    external fun linkOut(cap: Int): ByteArray?
    external fun linkRunning(): Boolean
    external fun linkLost()
    external fun linkEnd(): String
}
