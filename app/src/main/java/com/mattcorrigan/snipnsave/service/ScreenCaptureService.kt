package com.mattcorrigan.snipnsave.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.mattcorrigan.snipnsave.R

class ScreenCaptureService : Service() {

    private var mediaProjection: MediaProjection? = null
    private var screenshotManager: ScreenshotManager? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, -1)
                @Suppress("DEPRECATION")
                val resultData: Intent? = intent.getParcelableExtra(EXTRA_RESULT_DATA)
                if (resultData != null) {
                    startCapture(resultCode, resultData)
                }
            }
            ACTION_CAPTURE -> {
                screenshotManager?.capture()
            }
            ACTION_STOP -> {
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun startCapture(resultCode: Int, resultData: Intent) {
        startForeground(NOTIFICATION_ID, buildNotification())

        val projectionManager =
            getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        mediaProjection = projectionManager.getMediaProjection(resultCode, resultData)

        screenshotManager = ScreenshotManager(
            context = applicationContext,
            mediaProjection = mediaProjection!!
        )
    }

    private fun buildNotification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Screen Capture",
                NotificationManager.IMPORTANCE_LOW
            )
            manager.createNotificationChannel(channel)
        }

        val captureIntent = Intent(this, NotificationClickReceiver::class.java).apply {
            action = NotificationClickReceiver.ACTION_CAPTURE_SCREENSHOT
        }
        val capturePendingIntent = PendingIntent.getBroadcast(
            this,
            REQUEST_CODE_CAPTURE,
            captureIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("SnipNSave")
            .setContentText("Tap to capture a screenshot")
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setOngoing(true)
            .setContentIntent(capturePendingIntent)
            .build()
    }

    override fun onDestroy() {
        screenshotManager?.release()
        mediaProjection?.stop()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "com.mattcorrigan.snipnsave.action.START"
        const val ACTION_CAPTURE = "com.mattcorrigan.snipnsave.action.CAPTURE"
        const val ACTION_STOP = "com.mattcorrigan.snipnsave.action.STOP"
        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"
        const val CHANNEL_ID = "snipnsave_capture_channel"
        const val NOTIFICATION_ID = 1001
        private const val REQUEST_CODE_CAPTURE = 101

        fun startIntent(context: Context, resultCode: Int, resultData: Intent): Intent =
            Intent(context, ScreenCaptureService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_RESULT_DATA, resultData)
            }
    }
}
