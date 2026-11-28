package com.lowpoplabs.baandwidthfarms.wear

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.concurrent.futures.CallbackToFutureAdapter
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.ColorBuilders.argb
import androidx.wear.protolayout.DimensionBuilders.dp
import androidx.wear.protolayout.DimensionBuilders.expand
import androidx.wear.protolayout.DimensionBuilders.sp
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.tiles.EventBuilders
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import com.google.android.gms.wearable.MessageClient
import com.google.android.gms.wearable.Wearable
import com.google.common.util.concurrent.ListenableFuture
import com.lowpoplabs.baandwidthfarms.pet.Pet

/*
 * The pet's tile: the phone's pet a swipe away from the watch face, without
 * opening the app. It is a still picture with the pet's name above it and
 * how it is below; a tap opens the app, where the pet moves.
 *
 * It costs the battery nothing between looks. The watch asks for the tile
 * when the owner swipes to it; only then is the phone asked how the pet
 * looks (once), and the picture drawn (once) by the same shared code that
 * draws the pet in the app. There is no timer, and nothing is kept: a watch
 * out of the phone's reach says so and shows no pet.
 */
class PetTile : TileService() {

    override fun onTileRequest(request: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> =
        CallbackToFutureAdapter.getFuture { done ->
            val side = side(this)
            askPhone(applicationContext) { look ->
                if (look == null) {
                    done.set(tile(null, null, "Phone not reached", NO_PICTURE))
                    return@askPhone
                }
                Pet.startMirror(side)
                Pet.show(look) { drawn ->
                    when {
                        !drawn -> done.set(tile(null, look.name, "Update the app on the phone and the watch", NO_PICTURE))
                        look.empty -> done.set(tile(null, "Empty pasture", "No pet lives on the phone", NO_PICTURE))
                        else -> Pet.picture { bytes ->
                            // Each picture gets a name of its own, so the watch asks for it anew.
                            val version = if (bytes != null) "pet" + (++count) else NO_PICTURE
                            picture = bytes
                            pictureVersion = version
                            done.set(tile(side, look.name.ifEmpty { look.stage }, look.bell.ifEmpty { look.mood }, version))
                        }
                    }
                }
            }
            "the pet's tile"
        }

    override fun onTileResourcesRequest(
        request: RequestBuilders.ResourcesRequest
    ): ListenableFuture<ResourceBuilders.Resources> = CallbackToFutureAdapter.getFuture { done ->
        val resources = ResourceBuilders.Resources.Builder().setVersion(request.version)
        val bytes = picture
        if (bytes != null && request.version == pictureVersion) {
            val side = side(this)
            resources.addIdToImageMapping(
                PICTURE,
                ResourceBuilders.ImageResource.Builder().setInlineResource(
                    ResourceBuilders.InlineImageResource.Builder()
                        .setData(bytes)
                        .setWidthPx(side)
                        .setHeightPx(side)
                        .setFormat(ResourceBuilders.IMAGE_FORMAT_RGB_565)
                        .build()
                ).build()
            )
        }
        done.set(resources.build())
        "the pet's picture"
    }

    @Deprecated("The newer call tells the same thing later; this one is told at once.")
    override fun onTileEnterEvent(event: EventBuilders.TileEnterEvent) {
        // The owner has swiped to the tile: what it shows may be hours old, so have the watch ask again.
        getUpdater(this).requestUpdate(PetTile::class.java)
    }

    /** The tile's layout: a line, the picture if there is one, a line. A tap anywhere opens the app. */
    private fun tile(side: Int?, title: String?, under: String, version: String): TileBuilders.Tile {
        val column = LayoutElementBuilders.Column.Builder()
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
        if (!title.isNullOrEmpty()) {
            column.addContent(words(title, 16f, true))
        }
        if (side != null && version != NO_PICTURE) {
            val across = side / resources.displayMetrics.density
            column.addContent(
                LayoutElementBuilders.Image.Builder()
                    .setResourceId(PICTURE)
                    .setWidth(dp(across))
                    .setHeight(dp(across))
                    .build()
            )
        }
        column.addContent(words(under, 13f, false))

        val open = ModifiersBuilders.Clickable.Builder()
            .setId("open")
            .setOnClick(
                ActionBuilders.LaunchAction.Builder().setAndroidActivity(
                    ActionBuilders.AndroidActivity.Builder()
                        .setPackageName(packageName)
                        .setClassName(WearActivity::class.java.name)
                        .build()
                ).build()
            ).build()
        val whole = LayoutElementBuilders.Box.Builder()
            .setWidth(expand())
            .setHeight(expand())
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
            .setModifiers(ModifiersBuilders.Modifiers.Builder().setClickable(open).build())
            .addContent(column.build())
            .build()
        return TileBuilders.Tile.Builder()
            .setResourcesVersion(version)
            .setTileTimeline(TimelineBuilders.Timeline.fromLayoutElement(whole))
            .build()      // no freshness interval: it is drawn anew when the owner comes to it, and not otherwise
    }

    private fun words(text: String, size: Float, bold: Boolean) = LayoutElementBuilders.Text.Builder()
        .setText(text)
        .setMaxLines(2)
        .setMultilineAlignment(LayoutElementBuilders.TEXT_ALIGN_CENTER)
        .setFontStyle(
            LayoutElementBuilders.FontStyle.Builder()
                .setSize(sp(size))
                .setColor(argb(0xFFFFFFFF.toInt()))
                .setWeight(
                    if (bold) LayoutElementBuilders.FONT_WEIGHT_BOLD else LayoutElementBuilders.FONT_WEIGHT_NORMAL
                )
                .build()
        )
        .build()

    private companion object {
        const val PICTURE = "pet"
        const val NO_PICTURE = "none"
        const val ANSWER_WAIT_MS = 4_000L

        // The last picture drawn, for the watch's second call, which fetches it. Held in memory only.
        @Volatile var picture: ByteArray? = null
        @Volatile var pictureVersion = NO_PICTURE
        var count = 0

        /** The pet's square, as the app chooses it: the two must agree, since it is fixed at the first start. */
        fun side(context: Context): Int {
            val m = context.resources.displayMetrics
            return minOf(m.widthPixels, m.heightPixels) * 11 / 20
        }

        /** Asks the phone once how its pet looks. then hears the answer, or null, once, on the main thread. */
        fun askPhone(context: Context, then: (Pet.Look?) -> Unit) {
            val main = Handler(Looper.getMainLooper())
            val messages = Wearable.getMessageClient(context)
            var over = false
            lateinit var answers: MessageClient.OnMessageReceivedListener
            fun end(look: Pet.Look?) {
                if (!over) {
                    over = true
                    main.removeCallbacksAndMessages(null)
                    messages.removeListener(answers)
                    then(look)
                }
            }
            answers = MessageClient.OnMessageReceivedListener { event ->
                if (event.path == Pet.Look.ANSWER_PATH) {
                    Pet.Look.from(event.data)?.let { main.post { end(it) } }
                }
            }
            messages.addListener(answers)
            Wearable.getNodeClient(context).connectedNodes
                .addOnSuccessListener { nodes ->
                    if (nodes.isEmpty()) {
                        end(null)
                    }
                    for (node in nodes) {
                        messages.sendMessage(node.id, Pet.Look.ASK_PATH, null)
                    }
                }
                .addOnFailureListener { end(null) }
            main.postDelayed({ end(null) }, ANSWER_WAIT_MS)
        }
    }
}
