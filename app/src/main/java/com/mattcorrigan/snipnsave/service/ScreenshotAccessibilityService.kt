package com.mattcorrigan.snipnsave.service

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.ImageButton
import android.widget.Toast
import androidx.annotation.RequiresApi
import com.mattcorrigan.snipnsave.R

class ScreenshotAccessibilityService : AccessibilityService() {

    private var windowManager: WindowManager? = null
    private var bubbleView: ImageButton? = null
    private var bubbleParams: WindowManager.LayoutParams? = null

    override fun onServiceConnected() {
        instance = this
        if (Settings.canDrawOverlays(this)) {
            showBubble()
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        instance = null
        removeBubble()
        super.onDestroy()
    }

    private fun showBubble() {
        windowManager = getSystemService(WindowManager::class.java)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0
            y = 200
        }

        val button = ImageButton(this).apply {
            setImageResource(R.drawable.ic_launcher_foreground)
            setBackgroundResource(R.drawable.ic_launcher_background)
            contentDescription = "Capture screenshot"
        }
        button.setOnTouchListener(
            BubbleTouchListener(windowManager!!, button, params, onClick = { capture() })
        )

        windowManager?.addView(button, params)
        bubbleView = button
        bubbleParams = params
    }

    private fun removeBubble() {
        bubbleView?.let { windowManager?.removeView(it) }
        bubbleView = null
        bubbleParams = null
    }

    fun capture() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            Toast.makeText(this, "Screenshot capture requires Android 11+", Toast.LENGTH_SHORT).show()
            return
        }
        bubbleView?.visibility = View.INVISIBLE
        Handler(Looper.getMainLooper()).postDelayed({ captureInternal() }, CAPTURE_DELAY_MS)
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun captureInternal() {
        takeScreenshot(
            Display.DEFAULT_DISPLAY,
            applicationContext.mainExecutor,
            object : TakeScreenshotCallback {
                override fun onSuccess(result: ScreenshotResult) {
                    val hardwareBuffer = result.hardwareBuffer
                    val bitmap = Bitmap.wrapHardwareBuffer(hardwareBuffer, result.colorSpace)
                        ?.copy(Bitmap.Config.ARGB_8888, false)
                    hardwareBuffer.close()
                    if (bitmap != null) {
                        ScreenshotManager.saveToMediaStore(applicationContext, bitmap)
                        bitmap.recycle()
                    }
                    bubbleView?.visibility = View.VISIBLE
                }

                override fun onFailure(errorCode: Int) {
                    bubbleView?.visibility = View.VISIBLE
                    Toast.makeText(
                        applicationContext,
                        "Screenshot failed (error $errorCode)",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        )
    }

    companion object {
        var instance: ScreenshotAccessibilityService? = null
            private set

        private const val CAPTURE_DELAY_MS = 200L
    }
}
