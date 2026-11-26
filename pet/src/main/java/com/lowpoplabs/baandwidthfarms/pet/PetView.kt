package com.lowpoplabs.baandwidthfarms.pet

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView

/*
 * The pet's picture: the watch's own screen, drawn by the shared code at the
 * watch's size and shown at a whole multiple of it (twice, on most phones),
 * the largest that fits. A whole multiple keeps every edge sharp; stretching
 * to fill the width exactly would smooth the picture into a blur. Touches are
 * passed back in the picture's points, so taps and swipes work as on the
 * watch.
 */
@SuppressLint("ViewConstructor")
class PetView(context: Context) : SurfaceView(context), SurfaceHolder.Callback {

    private var scale = 1

    init {
        holder.setFormat(PixelFormat.RGB_565)
        holder.addCallback(this)
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val wide = MeasureSpec.getSize(widthSpec)
        val tall = MeasureSpec.getSize(heightSpec)
        var k = wide / Pet.screenWidth
        if (MeasureSpec.getMode(heightSpec) != MeasureSpec.UNSPECIFIED) {
            k = minOf(k, tall / Pet.screenHeight)
        }
        if (k >= 1) {
            scale = k.coerceAtMost(4)
            setMeasuredDimension(Pet.screenWidth * scale, Pet.screenHeight * scale)
        } else {
            // A screen narrower than the watch's: fit it, and let the phone shrink the picture.
            scale = 1
            setMeasuredDimension(wide, wide * Pet.screenHeight / Pet.screenWidth)
        }
    }

    override fun surfaceCreated(holder: SurfaceHolder) = Pet.setSurface(holder.surface, scale)

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) =
        Pet.setSurface(holder.surface, scale)

    override fun surfaceDestroyed(holder: SurfaceHolder) = Pet.setSurface(null, scale)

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
