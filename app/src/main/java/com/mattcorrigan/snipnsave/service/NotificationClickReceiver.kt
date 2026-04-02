package com.mattcorrigan.snipnsave.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class NotificationClickReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_CAPTURE_SCREENSHOT) {
            val serviceIntent = Intent(context, ScreenCaptureService::class.java).apply {
                action = ScreenCaptureService.ACTION_CAPTURE
            }
            context.startForegroundService(serviceIntent)
        }
    }

    companion object {
        const val ACTION_CAPTURE_SCREENSHOT =
            "com.mattcorrigan.snipnsave.action.NOTIFICATION_CLICK_CAPTURE"
    }
}
