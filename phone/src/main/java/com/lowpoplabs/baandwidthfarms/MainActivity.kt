package com.lowpoplabs.baandwidthfarms

import android.app.Activity
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.lowpoplabs.baandwidthfarms.pet.PetNative

/* For now only proof that the shared pet code runs on the phone: its version and the foods it knows. */
class MainActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (20 * resources.displayMetrics.density).toInt()
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad * 2, pad, pad)
        }
        column.addView(TextView(this).apply {
            text = "Baandwidth Farms"
            textSize = 26f
        })
        val foods = (0 until PetNative.foodCount()).joinToString(", ") { PetNative.foodLabel(it) }
        column.addView(TextView(this).apply {
            text = "No pet yet. The shared pet code is here, version " + PetNative.sharedVersion() +
                ", and it knows these foods:\n\n" + foods
            textSize = 16f
            setPadding(0, pad / 2, 0, 0)
        })
        setContentView(ScrollView(this).apply { addView(column) })
    }
}
