package com.lowpoplabs.baandwidthfarms.pet

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.net.Uri
import android.os.BatteryManager
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import java.io.ByteArrayOutputStream
import java.io.InputStream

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

    /**
     * The side of the pet's square, in the phone's pixels. The shared code
     * draws the pet at exactly this size, so it is chosen once, from the
     * screen, before the pet starts: as wide as the screen, but no more than
     * two fifths of its height, which leaves room for the words under it.
     */
    @Volatile var size = 0
        private set

    /**
     * Wakes the saved pet, or starts a new egg. Safe to call again. demo feeds
     * it made-up food. side is the pet's square in pixels where the screen is
     * not a phone's (a watch chooses its own); 0 lets the rule above choose.
     */
    fun start(context: Context, version: String, demo: Boolean, side: Int = 0) {
        val c = context.applicationContext
        if (size == 0 && side > 0) {
            size = side
        }
        if (size == 0) {
            val m = c.resources.displayMetrics
            val wide = minOf(m.widthPixels, m.heightPixels)
            val tall = maxOf(m.widthPixels, m.heightPixels)
            size = minOf(wide, tall * 2 / 5)
        }
        handler.post {
            if (started) {
                return@post
            }
            started = true
            app = c
            readPower()
            // A test build is its own app, and says so: its pet and farm never trade with a release's.
            // A device with a mobile phone radio can hear towers; a tablet without one is never asked for them.
            val towers = c.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_TELEPHONY)
            PetNative.start(c.filesDir.absolutePath, version, size, demo, c.packageName.endsWith(".test"), towers)
            // Until something is on screen, it is the watch with its screen dark.
            PetNative.shown(visible)
            loop.run()
        }
    }

    /**
     * How a pet looks at one moment: what a watch beside the phone needs to
     * draw the phone's pet and say a few words about it. It holds no name of
     * anything heard and no place, only the pet's own name.
     */
    class Look internal constructor(internal val numbers: IntArray, private val words: Array<String>) {
        /** No pet lives on the device that sent this. */
        val empty get() = numbers[0] != 0
        /** How full its stomach is, 0 to 100. */
        val stomach get() = numbers[6]
        val name get() = words[0]
        val stage get() = words[1]
        val mood get() = words[2]
        val bell get() = words[3]

        /** As bytes, to send. */
        fun bytes(): ByteArray {
            val out = ByteArrayOutputStream()
            out.write(LOOK_FORMAT)
            for (n in numbers) {
                out.write(n.coerceIn(0, 255))
            }
            for (w in words) {
                val text = w.toByteArray(Charsets.UTF_8).let { if (it.size > LOOK_WORD_MAX) ByteArray(0) else it }
                out.write(text.size)
                out.write(text)
            }
            return out.toByteArray()
        }

        companion object {
            private const val LOOK_FORMAT = 1
            private const val LOOK_WORD_MAX = 120
            internal const val NUMBERS = 9
            internal const val WORDS = 4

            /** The watch asks the phone how its pet looks, and the phone answers: the two messages' names. */
            const val ASK_PATH = "/baandwidthfarms/look/ask"
            const val ANSWER_PATH = "/baandwidthfarms/look/answer"

            /** Reads what bytes() wrote. null for anything else: these bytes came from another device. */
            fun from(bytes: ByteArray): Look? {
                if (bytes.size < 1 + NUMBERS + WORDS || bytes[0].toInt() != LOOK_FORMAT) {
                    return null
                }
                val numbers = IntArray(NUMBERS) { bytes[1 + it].toInt() and 0xff }
                var at = 1 + NUMBERS
                val words = Array(WORDS) { "" }
                for (i in 0 until WORDS) {
                    if (at >= bytes.size) {
                        return null
                    }
                    val length = bytes[at].toInt() and 0xff
                    at++
                    if (length > LOOK_WORD_MAX || at + length > bytes.size) {
                        return null
                    }
                    words[i] = String(bytes, at, length, Charsets.UTF_8)
                    at += length
                }
                return if (at == bytes.size) Look(numbers, words) else null
            }
        }
    }

    /** How the pet that lives here looks now, handed back on the main thread. Nothing if it has not started. */
    fun look(then: (Look) -> Unit) {
        handler.post {
            if (!started) {
                return@post
            }
            val numbers = IntArray(Look.NUMBERS)
            val words = PetNative.look(numbers) ?: return@post
            main.post { then(Look(numbers, words)) }
        }
    }

    private var mirroring = false

    /**
     * For a watch that shows a phone's pet: the pet's square, with no pet
     * living behind it. Nothing is loaded, nothing lives and nothing is
     * saved; the square stays empty until show(). Use this or start(), not
     * both. side is the square's side in pixels.
     */
    fun startMirror(side: Int) {
        if (size == 0) {
            size = side
        }
        handler.post {
            if (started || mirroring) {
                return@post
            }
            mirroring = true
            PetNative.mirrorStart(size)
            PetNative.shown(visible)
            loop.run()
        }
    }

    /**
     * Draws the pet as look says. then hears, on the main thread, whether it
     * could: not if the other device's app is older or newer than this one
     * and counts the pet's forms differently.
     */
    fun show(look: Look, then: (Boolean) -> Unit) {
        handler.post {
            val drawn = mirroring && PetNative.mirrorShow(look.numbers)
            main.post { then(drawn) }
        }
    }

    /**
     * A still picture of the mirrored pet as it is drawn now, handed back on
     * the main thread: size rows of size pixels, two bytes each (RGB 565).
     * null when there is no mirror.
     */
    fun picture(then: (ByteArray?) -> Unit) {
        handler.post {
            val bytes = if (mirroring) PetNative.mirrorPicture() else null
            main.post { then(bytes) }
        }
    }

    /** The app came into sight, or went out of it. */
    fun shown(now: Boolean) {
        visible = now
        handler.post {
            if (started || mirroring) {
                PetNative.shown(now)
            }
            // Out of sight the loop runs slowly; do not make a return wait for it.
            handler.removeCallbacks(loop)
            loop.run()
        }
    }

    /** What the phone's screens are told, on the main thread, while one of them is watching. */
    interface Watcher {
        /** Something the screens show has changed: read again. */
        fun changed()

        /**
         * The line under the pet: what it just ate, or news of it. null when
         * its few seconds are up. It may hold the name of what was eaten:
         * show it, and keep it nowhere.
         */
        fun line(text: String?, find: Boolean)
    }

    @Volatile private var watcher: Watcher? = null

    /** One screen at a time watches the pet; null when it stops. */
    fun watch(w: Watcher?) {
        watcher = w
    }

    private fun tellNotices() {
        val bits = PetNative.takeNotices()
        if (bits == 0) {
            return
        }
        val w = watcher ?: return
        if (bits and 2 != 0) {
            val line = PetNative.line()
            main.post { w.line(line?.substring(1), line?.startsWith("f") == true) }
        }
        if (bits and 1 != 0) {
            main.post { w.changed() }
        }
    }

    /** The Pet tab's words and numbers, as the shared code gives them. */
    class Home(private val words: Array<String>, private val numbers: FloatArray) {
        val name get() = words[0]
        val stage get() = words[1]
        val growth get() = words[2]
        val mood get() = words[3]
        val bell get() = words[4]
        val here get() = words[5]
        val journal get() = words[6]
        val counts get() = words[7]
        val stomach get() = numbers[0]
        val stomachFull get() = numbers[1]
        val moodNoticed get() = numbers[2] != 0f
        val hereNoticed get() = numbers[4] != 0f
        /** No pet lives here: it has moved to another device. The words about the pet then mean nothing. */
        val empty get() = numbers[5] != 0f
        /** An egg that has not hatched: a pet sent from another device takes its place. */
        val egg get() = numbers[6] != 0f
    }

    /** Reads the Pet tab, and hands it back on the main thread. Nothing if the pet has not started. */
    fun home(then: (Home) -> Unit) {
        handler.post {
            if (!started) {
                return@post
            }
            val numbers = FloatArray(7)
            val words = PetNative.home(numbers) ?: return@post
            main.post { then(Home(words, numbers)) }
        }
    }

    /** Saves the pet now. It also saves itself after meals and every few minutes. */
    fun save() {
        handler.post {
            if (started) {
                PetNative.saveNow()
            }
        }
    }

    /** One line about the pet, handed back on the main thread. */
    fun describe(then: (String) -> Unit) {
        handler.post {
            val text = if (started) PetNative.describe() else ""
            main.post { then(text) }
        }
    }

    /** One of the pet's settings, as the shared code lists it: its name and what it is set to. */
    class Setting(val id: Int, val label: String, val value: String)

    /** The More tab's words, as the shared code gives them. */
    class More(private val words: Array<String>) {
        val name get() = words[0]
        val stage get() = words[1]
        val generation get() = words[2]
        val speedFixed get() = words[3] == "1"
        val devLogAbout get() = words[4]
        val devLogOn get() = words[5] == "1"
        val settings: List<Setting> = (6 until words.size - 2 step 3)
            .filter { words[it].isNotEmpty() }
            .map { Setting(words[it].toInt(), words[it + 1], words[it + 2]) }
    }

    fun more(then: (More) -> Unit) = read({ PetNative.more() }) { w, _ -> then(More(w)) }

    /** The pet's card, as the shared code gives it. */
    class Card(private val words: Array<String>, val empty: Boolean) {
        val name get() = words[0]
        val bell get() = words[1]
        val stage get() = words[2]
        val generation get() = words[3]
        val age get() = words[4]
        val traits get() = words[5]
        val meals get() = words[6]
        val eatsMostly get() = words[7]
        val badges get() = words[8]
        val favouriteLine get() = words[9]
        val retiringLine get() = words[10]
        val canChooseFavourite get() = words[11] == "1"
        val underfed get() = words[12] == "1"
        val canRetire get() = words[13] == "1"
        val favourite get() = words[14].toInt()
        /** The favourites this pet may choose from: the number to hand to setFavourite, and its name. */
        val favourites: List<Pair<Int, String>> get() =
            words.drop(15).withIndex().filter { it.value.isNotEmpty() }.map { it.index to it.value }
    }

    fun card(then: (Card) -> Unit) = read({ PetNative.card() }) { w, empty -> then(Card(w, empty)) }

    /** One food of the food-dex. Until it has been eaten its name is the watch's "? ? ?". */
    class Food(val known: Boolean, val name: String, val times: String, val color: Int)

    /** The food-dex, as the shared code gives it. */
    class Dex(words: Array<String>, val empty: Boolean) {
        val tasted = words[0]
        val complete = words[1] == "1"
        private val all = (2 until words.size - 3 step 4).map {
            words[it] to Food(words[it + 2].isNotEmpty(), words[it + 1], words[it + 2], opaque(words[it + 3].toInt()))
        }
        val wifi = all.filter { it.first == "w" }.map { it.second }
        val bluetooth = all.filter { it.first == "b" }.map { it.second }
        /** Empty where the device hears no towers and the pet has eaten none elsewhere. */
        val towers = all.filter { it.first == "t" }.map { it.second }
    }

    fun dex(then: (Dex) -> Unit) = read({ PetNative.dex() }) { w, empty -> then(Dex(w, empty)) }

    /** One recent eating moment: when, what it was, and its value. No names are kept. */
    class Recent(val time: String, val what: String, val value: String, val newFood: Boolean)

    /** The Diet tab's words and numbers, as the shared code gives them. */
    class Diet(words: Array<String>, numbers: IntArray, groupCount: Int, val empty: Boolean) {
        /** The last seven days, today last: each day's points for each food group. */
        val week: List<List<Int>> = (0 until DAYS).map { d -> (0 until groupCount).map { g -> numbers[d * groupCount + g] } }
        private val at = DAYS * groupCount
        val daysDone = numbers[at]
        val daysNeeded = numbers[at + 1]
        val mealsDone = numbers[at + 2]
        val mealsNeeded = numbers[at + 3]
        val fullLife = numbers[at + 4] and 2 != 0
        val growing = numbers[at + 4] and 4 != 0
        val colors: List<Int> = (0 until groupCount).map { opaque(numbers[at + 5 + it]) }
        val letters: List<String> = words.take(DAYS)
        val groups: List<String> = words.drop(DAYS).take(groupCount)
        private val w = DAYS + groupCount
        val missing = words[w]
        val stage = words[w + 1]
        val growthDays = words[w + 2]
        val growthMeals = words[w + 3]
        val leaning = words[w + 4]
        val recent: List<Recent> = (w + 5 until words.size - 2 step 3).mapIndexedNotNull { i, it ->
            if (words[it].isEmpty()) null
            else Recent(words[it], words[it + 1], words[it + 2], numbers[at + 5 + groupCount + i] != 0)
        }

        private companion object {
            const val DAYS = 7
        }
    }

    fun diet(then: (Diet) -> Unit) {
        handler.post {
            if (!started) {
                return@post
            }
            val numbers = IntArray(PetNative.dietNumbers())
            val words = PetNative.diet(numbers) ?: return@post
            val groups = PetNative.foodGroups()
            val empty = PetNative.pastureEmpty()
            main.post { then(Diet(words, numbers, groups, empty)) }
        }
    }

    /** One day of the journal: which day, its entry in the pet's voice, and its counts ("" for none). */
    class Day(val heading: String, val entry: String, val counts: String)

    /** The journal: today first, then the days before it; and whether the pasture is empty. */
    fun journal(then: (List<Day>, Boolean) -> Unit) = read({ PetNative.journal() }) { words, empty ->
        then((0 until words.size - 2 step 3).filter { words[it].isNotEmpty() }
            .map { Day(words[it], words[it + 1], words[it + 2]) }, empty)
    }

    /* A colour from the shared code (red, green, blue) as Android wants it. */
    private fun opaque(rgb: Int) = rgb or 0xFF000000.toInt()

    /** One badge: whether it is earned, its name, and how it is earned. */
    class Badge(val earned: Boolean, val name: String, val how: String)

    /** One place badge. tier: 0 not earned, 1 bronze, 2 silver, 3 gold. */
    class PlaceBadge(val tier: Int, val name: String, val how: String)

    /**
     * The badges, as the shared code gives them: earned ones first, then the
     * place badges, then the two for distance travelled and the one for
     * towers eaten (tiers as a place badge's).
     */
    class Badges(words: Array<String>) {
        val earned = words[0]
        private val rows = (1 until words.size - 2 step 3).map { Triple(words[it], words[it + 1], words[it + 2]) }
        val badges = rows.filter { it.first == "0" || it.first == "1" }.map { Badge(it.first == "1", it.second, it.third) }
        val places = tiered("p")
        val travel = tiered("t")
        val towers = tiered("c")

        private fun tiered(mark: String) = rows.filter { it.first.startsWith(mark) }
            .map { PlaceBadge(it.first.drop(1).toIntOrNull() ?: 0, it.second, it.third) }
    }

    fun badges(then: (Badges) -> Unit) = read({ PetNative.badges() }) { w, _ -> then(Badges(w)) }

    /** One habitat. id is handed back to namePlace; name is what the owner called it, "" for nothing. */
    class Habitat(val id: Int, val label: String, val visits: String, val here: Boolean, val name: String)

    /** The places, as the shared code gives them: home first. hereKind: "a" at a habitat, "w" somewhere unknown, "d" otherwise. */
    class Places(words: Array<String>) {
        val here = words[0]
        val hereKind = words[1]
        val habitats = (2 until words.size - 4 step 5).filter { words[it].isNotEmpty() }
            .map { Habitat(words[it].toInt(), words[it + 1], words[it + 2], words[it + 3] == "1", words[it + 4]) }
    }

    fun places(then: (Places) -> Unit) = read({ PetNative.places() }) { w, _ -> then(Places(w)) }

    /** One piece of a small picture: a box with rounded corners, in a square of Farm.iconSize. */
    class IconPart(val x: Float, val y: Float, val w: Float, val h: Float, val radius: Float, val color: Int)

    /** A retired pet: its name, its form and generation, its life, and its picture, pieces to be drawn in order. */
    class Resident(val name: String, val form: String, val life: String, val picture: List<IconPart>)

    /** The farm, as the shared code gives it: the newest resident first. */
    class Farm(words: Array<String>, val empty: Boolean) {
        val retiring = words[0]
        val canRetire = words[1] == "1"
        val petName = words[2]
        val movedOn = words[3]
        val residents = (4 until words.size - 3 step 4).map {
            Resident(words[it], words[it + 1], words[it + 2], picture(words[it + 3]))
        }
        /** The side of the square the pictures' numbers are given in. */
        val iconSize = PetNative.iconSize()

        private fun picture(list: String) = list.split(';').mapNotNull { piece ->
            val n = piece.split(',').mapNotNull { it.toLongOrNull() }
            if (n.size != 6) null
            else IconPart(n[0].toFloat(), n[1].toFloat(), n[2].toFloat(), n[3].toFloat(), n[4].toFloat(), opaque(n[5].toInt()))
        }
    }

    fun farm(then: (Farm) -> Unit) = read({ PetNative.farm() }) { w, empty -> then(Farm(w, empty)) }

    /* Reads one screen's words, and with them whether the pasture is empty, when words about the pet mean nothing. */
    private fun read(get: () -> Array<String>?, then: (Array<String>, Boolean) -> Unit) {
        handler.post {
            if (!started) {
                return@post
            }
            val words = get() ?: return@post
            val empty = PetNative.pastureEmpty()
            main.post { then(words, empty) }
        }
    }

    /* Something the owner did. The shared code saves, and says to read again (Watcher.changed). */
    private fun act(what: () -> Unit) {
        handler.post {
            if (started) {
                what()
                handler.removeCallbacks(loop)
                loop.run()
            }
        }
    }

    /** The - (dir -1) or + (dir +1) of a setting. */
    fun stepSetting(id: Int, dir: Int) = act { PetNative.settingStep(id, dir) }

    /** Names the pet. "" takes its name away. */
    fun rename(name: String) = act { PetNative.rename(name) }

    /** Chooses its favourite food: a number from Card.favourites. */
    fun setFavourite(favourite: Int) = act { PetNative.setFavourite(favourite) }

    /**
     * Shows every stage and form in the pet's square, one at a tap. Only
     * while Dev log is on: the forms are meant to be a surprise.
     */
    fun preview() = act { PetNative.preview() }

    /** Names a habitat (Habitat.id). "" takes its name away. */
    fun namePlace(habitat: Int, name: String) = act { PetNative.namePlace(habitat, name) }

    /** Sends the pet to the farm, if it has lived a full life. Ask the owner first. */
    fun retire() = act { PetNative.retire() }

    /** A new egg in place of the pet and all it had. Ask the owner first. */
    fun startOver() = act { PetNative.startOver() }

    /* ---- Moving between devices ------------------------------------------------ */

    /**
     * Writes a parcel to a file the owner picked: the farm and badges, and
     * the pet too if withPet. The pet leaves only once the file is closed
     * and has been read back whole; until then nothing here has changed.
     * Hands back null on the main thread when it is done, or what went wrong.
     */
    fun send(file: Uri, withPet: Boolean, then: (String?) -> Unit) {
        handler.post {
            val c = app
            var problem: String? = null
            if (!started || c == null) {
                problem = "The pet has not woken up yet."
            } else {
                val parcel = PetNative.exportParcel(withPet)
                if (parcel == null) {
                    problem = if (withPet) "No pet lives here to send." else "The parcel could not be made."
                } else {
                    try {
                        val files = c.contentResolver
                        (files.openOutputStream(file, "wt") ?: throw IllegalStateException("no file")).use { it.write(parcel) }
                        val back = files.openInputStream(file)?.use { upTo(it, parcel.size + 1) }
                        if (back == null || !back.contentEquals(parcel)) {
                            problem = "The file did not come out whole, so nothing was sent."
                        } else if (withPet) {
                            PetNative.petLeft()
                        }
                        back?.fill(0)
                    } catch (e: Exception) {
                        problem = "The file could not be written (" + e.javaClass.simpleName + "), so nothing was sent."
                    }
                    parcel.fill(0)
                }
            }
            main.post { then(problem) }
            handler.removeCallbacks(loop)
            loop.run()
        }
    }

    /** How taking a parcel in went. Only the first two changed anything. */
    enum class Arrival { PET_ARRIVED, FARMS_LEVEL, DAMAGED, NEWER, WRONG_REALM, OCCUPIED, SAME_PET, UNREADABLE }

    /** Takes in a parcel from a file the owner picked, and says on the main thread how it went. */
    fun receive(file: Uri, then: (Arrival) -> Unit) {
        handler.post {
            val c = app
            var answer = Arrival.UNREADABLE
            if (started && c != null) {
                // A parcel is a few thousand bytes: anything much longer is not one, and is not read through.
                val data = try {
                    c.contentResolver.openInputStream(file)?.use { upTo(it, 64 * 1024) }
                } catch (e: Exception) {
                    null
                }
                if (data != null) {
                    val r = PetNative.importParcel(data)
                    data.fill(0)
                    val says = PetNative.importAnswers()
                    answer = when (r and 255) {
                        says[0] -> if (r and 256 != 0) Arrival.PET_ARRIVED else Arrival.FARMS_LEVEL
                        says[2] -> Arrival.NEWER
                        says[3] -> Arrival.WRONG_REALM
                        says[4] -> Arrival.OCCUPIED
                        says[5] -> Arrival.SAME_PET
                        else -> Arrival.DAMAGED
                    }
                }
            }
            main.post { then(answer) }
            handler.removeCallbacks(loop)
            loop.run()
        }
    }

    private fun upTo(from: InputStream, most: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val piece = ByteArray(4096)
        while (out.size() <= most) {
            val n = from.read(piece)
            if (n < 0) {
                break
            }
            out.write(piece, 0, n)
        }
        return out.toByteArray()
    }

    /** An egg of the first generation in an empty pasture. Ask the owner first. */
    fun newEgg() = act { PetNative.newEgg() }

    /**
     * The exchange with another device over a link: the shared code's half
     * of it. It makes and reads the bytes; whoever carries them (Bluetooth)
     * knows nothing of what they say. Use it only inside Pet.link { }.
     */
    object Link {
        /** The Bluetooth identifiers of the exchange: the service, to the waiting side, from the waiting side. */
        fun uuids(): Array<String> = PetNative.linkUuids() ?: emptyArray()

        /** Begins on a link that has just come up. give: send this phone's pet. caller: this phone made the call. */
        fun start(give: Boolean, caller: Boolean) = PetNative.linkStart(give, caller)

        /** Bytes that arrived, in order. */
        fun bytesIn(data: ByteArray) = PetNative.linkIn(data)

        /** The next bytes to send, at most cap; null when there are none for now. */
        fun bytesOut(cap: Int): ByteArray? = PetNative.linkOut(cap)

        /** False once the exchange is over: send what bytesOut still holds, then hang up. */
        fun running() = PetNative.linkRunning()

        /** The link dropped. */
        fun lost() = PetNative.linkLost()

        /** Ends it. The words say how it went; moved is true if a pet left here or arrived. */
        fun end(): Pair<String, Boolean> {
            val said = PetNative.linkEnd()
            return Pair(said.drop(1), said.startsWith("s") || said.startsWith("r"))
        }
    }

    /** Runs work on the pet's thread, where alone the exchange may be touched. Nothing if the pet has not started. */
    fun link(work: (Link) -> Unit) {
        handler.post {
            if (started) {
                work(Link)
                handler.removeCallbacks(loop)
                loop.run()
            }
        }
    }

    /** One network of a Wi-Fi scan. security: 0 open, 1 secured, 2 WPA3. */
    class Network(val address: ByteArray, val name: String, val security: Int, val rssi: Int, val mhz: Int)

    /**
     * One mobile phone tower. id is whatever tells it from other towers, used
     * as an address is: to count it once a day, in memory, and never kept.
     * kind is its generation, 2 to 5; band is 0 when the phone did not say.
     */
    class Tower(val id: ByteArray, val kind: Int, val rssi: Int, val inUse: Boolean, val band: Int)

    /** One Bluetooth device, as it describes itself. -1 for a number it did not send. */
    class Device(
        val address: ByteArray, val name: String, val company: Int, val payload: ByteArray?,
        val appearance: Int, val services: IntArray, val dataService: Int, val dataByte: Int, val rssi: Int
    )

    /** Whether the phone has a sensor that tells when it starts being carried. Without one the pet makes no guess. */
    fun motionSensor(present: Boolean) {
        handler.post {
            if (started) {
                PetNative.motionSensor(present)
            }
        }
    }

    /** The phone has started being walked or driven about. Counts until the next Wi-Fi scan. */
    fun moved() {
        handler.post {
            if (started) {
                PetNative.moved()
            }
        }
    }

    /** The meal log's name, in the app's private folder. It exists only once "Dev log" has been on. */
    const val MEAL_LOG = "foodlog.csv"

    /** Whether the pet's "Dev log" setting is on, handed back on the main thread. */
    fun mealLogOn(then: (Boolean) -> Unit) {
        handler.post {
            val on = started && PetNative.mealLogOn()
            main.post { then(on) }
        }
    }

    /** Deletes the meal log; then runs on the main thread. If "Dev log" is still on, a fresh log begins. */
    fun deleteMealLog(then: () -> Unit) {
        handler.post {
            if (started) {
                PetNative.mealLogDelete()
            }
            main.post { then() }
        }
    }

    /**
     * What one Wi-Fi scan heard. The pet eats what is new to it and takes note of where it is.
     * The list is used on the pet's thread and then dropped; nothing in it is kept.
     */
    fun heardWifi(networks: List<Network>) {
        handler.post {
            if (!started) {
                return@post
            }
            PetNative.wifiBegin()
            // Strongest first, so the networks that mark the place are the nearest ones.
            for (n in networks.sortedByDescending { it.rssi }) {
                PetNative.wifiNetwork(n.address, n.name, n.security, n.rssi, n.mhz)
            }
            PetNative.wifiEnd()
            nudge()
        }
    }

    /**
     * The towers the phone can hear just now, the one in use first. The pet eats those new to it today.
     * The list is used on the pet's thread and then dropped; nothing in it is kept.
     */
    fun heardTowers(towers: List<Tower>) {
        handler.post {
            if (!started) {
                return@post
            }
            for (t in towers) {
                PetNative.tower(t.id, t.kind, t.rssi, t.inUse, t.band)
            }
            nudge()
        }
    }

    /** A Bluetooth device was heard. The pet eats it unless it already has today. */
    fun heardBluetooth(d: Device) {
        handler.post {
            if (!started) {
                return@post
            }
            PetNative.bleDevice(d.address, d.name, d.company, d.payload, d.appearance, d.services, d.dataService, d.dataByte, d.rssi)
            nudge()
        }
    }

    /*
     * While the phone sleeps the loop's own timer does not fire, but what is
     * heard still arrives. Each arrival moves the pet's clock on, so it goes on
     * living (and saving) through the night.
     */
    private var lastNudge = 0L

    private fun nudge() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastNudge >= 250) {
            lastNudge = now
            handler.removeCallbacks(loop)
            loop.run()
        }
    }

    internal fun touch(x: Int, y: Int, down: Boolean) = PetNative.touch(x, y, down)

    internal fun setSurface(surface: android.view.Surface?) = PetNative.setSurface(surface)

    private val loop = object : Runnable {
        override fun run() {
            if (mirroring) {
                // A picture only: drawn while in sight, and not run at all out of it.
                if (visible) {
                    // No oftener than the mirror draws (25 times a second, set in pet_host.c).
                    handler.postDelayed(this, PetNative.tick().coerceIn(20, 40).toLong())
                }
                return
            }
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
            tellNotices()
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
