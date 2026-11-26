package com.lowpoplabs.baandwidthfarms.pet

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.ViewConfiguration

/*
 * The pet's square: the pet and nothing else, drawn by the shared code at
 * exactly this view's size in pixels (Pet.size), so nothing is stretched and
 * its curves are as smooth as the phone's own text. A tap pats the pet, as on
 * the watch; holding it is the phone's to act on (onHold), since the shared
 * code draws only the pet here and has no card to open. Start the pet
 * (Pet.start) before making one of these.
 */
@SuppressLint("ViewConstructor")
class PetView(context: Context) : SurfaceView(context), SurfaceHolder.Callback {

    /** Called when the pet is pressed and held, as the watch opens its card. */
    var onHold: (() -> Unit)? = null

    private var downX = 0f
    private var downY = 0f
    private var wasHeld = false     // the rest of this touch is not the pet's
    private val held = Runnable {
        // Let go of the pet first, so the hold does not end as a pat.
        wasHeld = true
        Pet.touch(0, 0, false)
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        onHold?.invoke()
    }

    init {
        holder.setFormat(PixelFormat.RGB_565)
        holder.setFixedSize(Pet.size, Pet.size)
        holder.addCallback(this)
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        // Its own size where there is room. On a narrower screen (a fold, a split window) the phone shrinks it.
        var side = Pet.size
        if (MeasureSpec.getMode(widthSpec) != MeasureSpec.UNSPECIFIED) {
            side = minOf(side, MeasureSpec.getSize(widthSpec))
        }
        setMeasuredDimension(side, side)
    }

    override fun surfaceCreated(holder: SurfaceHolder) = Pet.setSurface(holder.surface)

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) =
        Pet.setSurface(holder.surface)

    override fun surfaceDestroyed(holder: SurfaceHolder) = Pet.setSurface(null)

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (width == 0 || height == 0) {
            return false
        }
        val x = (event.x * Pet.size / width).toInt().coerceIn(0, Pet.size - 1)
        val y = (event.y * Pet.size / height).toInt().coerceIn(0, Pet.size - 1)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                wasHeld = false
                Pet.touch(x, y, true)
                postDelayed(held, ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_MOVE -> {
                val slop = ViewConfiguration.get(context).scaledTouchSlop
                if (Math.abs(event.x - downX) > slop || Math.abs(event.y - downY) > slop) {
                    removeCallbacks(held)
                }
                if (!wasHeld) {
                    Pet.touch(x, y, true)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(held)
                Pet.touch(x, y, false)
            }
        }
        return true
    }
}
