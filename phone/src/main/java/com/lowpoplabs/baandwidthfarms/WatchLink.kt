package com.lowpoplabs.baandwidthfarms

import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import com.lowpoplabs.baandwidthfarms.pet.Pet

/*
 * The phone's half of the watch's window onto the pet. The Wear OS app on
 * the owner's own watch asks how the pet looks; this answers with a
 * Pet.Look: its stage, form and mood, its own name and a few short lines.
 * Nothing that was heard is in it, and no place.
 *
 * It goes over Android's own link between a phone and its watch, which
 * Android carries only between this app and the app of the same name and
 * signature on a watch paired with this phone. The phone never speaks
 * first: it answers when asked, and Android starts this only for the moment
 * an ask arrives, so nothing runs here while the watch's screen is closed.
 */
class WatchLink : WearableListenerService() {

    override fun onMessageReceived(event: MessageEvent) {
        if (event.path != Pet.Look.ASK_PATH) {
            return
        }
        val watch = event.sourceNodeId
        val app = applicationContext
        // The pet may not be awake: the ask can arrive with no screen open and nothing listening.
        Pet.start(app, packageManager.getPackageInfo(packageName, 0).versionName ?: "", false)
        Pet.look { look ->
            Wearable.getMessageClient(app).sendMessage(watch, Pet.Look.ANSWER_PATH, look.bytes())
        }
    }
}
