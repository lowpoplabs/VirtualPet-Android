package com.lowpoplabs.baandwidthfarms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/*
 * Starts the pet listening again after the phone restarts, and after the app
 * is updated (which stops it). In the tests a restart for a system update
 * left the listener off for fifteen hours before anyone noticed.
 *
 * It only starts what the owner had already switched on.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }
        if (ListenService.wanted(context) && ListenService.canHearBluetooth(context)) {
            try {
                context.startForegroundService(Intent(context, ListenService::class.java))
            } catch (e: Exception) {
                // Android refused; the pet starts listening again when the app is next opened.
            }
        }
    }
}
