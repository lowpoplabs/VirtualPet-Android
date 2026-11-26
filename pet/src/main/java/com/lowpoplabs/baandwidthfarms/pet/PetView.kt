package com.lowpoplabs.baandwidthfarms.pet

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView

/*
 * The pet's picture: the watch's own screen, drawn by the shared code at the
 * watch's size and enlarged to the width of the phone. Touches are passed
 * back in the picture's points, so taps and swipes work as on the watch.
 */
@SuppressLint("ViewConstructor")
class PetView(context: Context) : SurfaceView(context), SurfaceHolder.Callback {

    init {
        holder.setFormat(PixelFormat.RGB_565)
        holder.addCallback(this)
    }

    /* As wide as it is given, and as tall as the watch's shape then makes it. */
    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        var w = MeasureSpec.getSize(widthSpec)
        var h = w * Pet.screenHeight / Pet.screenWidth
        val room = MeasureSpec.getSize(heightSpec)
        if (MeasureSpec.getMode(heightSpec) != MeasureSpec.UNSPECIFIED && h > room) {
            h = room
            w = h * Pet.screenWidth / Pet.screenHeight
        }
        setMeasuredDimension(w, h)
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
        val x = (event.x * Pet.screenWidth / width).toInt().coerceIn(0, Pet.screenWidth - 1)
        val y = (event.y * Pet.screenHeight / height).toInt().coerceIn(0, Pet.screenHeight - 1)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                // A swipe is the pet's, not a scroll of whatever holds this view.
                parent?.requestDisallowInterceptTouchEvent(true)
                Pet.touch(x, y, true)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> Pet.touch(x, y, false)
        }
        return true
    }
}
