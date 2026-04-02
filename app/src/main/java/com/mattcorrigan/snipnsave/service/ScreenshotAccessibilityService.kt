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
    private var overlayView: SelectionOverlayView? = null
    private var capturedBitmap: Bitmap? = null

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
        removeOverlay()
        capturedBitmap?.recycle()
        capturedBitmap = null
        super.onDestroy()
    }

    // region Bubble

    private fun showBubble() {
        windowManager = getSystemService(WindowManager::class.java)

        val sizePx = (resources.displayMetrics.density * BUBBLE_SIZE_DP).toInt()

        val params = WindowManager.LayoutParams(
            sizePx,
            sizePx,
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
            scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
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

    // endregion

    // region Capture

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
                        capturedBitmap = bitmap
                        showSelectionOverlay()
                    } else {
                        bubbleView?.visibility = View.VISIBLE
                    }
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

    // endregion

    // region Selection overlay

    private fun showSelectionOverlay() {
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            }
        }

        val overlay = SelectionOverlayView(this).apply {
            onSelectionComplete = { left, top, right, bottom -> onSelectionMade(left, top, right, bottom) }
            onSelectionCancelled = { onSelectionCancelled() }
            onFullScreenCapture = { onFullScreenCaptureSelected() }
        }

        windowManager?.addView(overlay, params)
        overlayView = overlay
    }

    private fun onSelectionMade(left: Int, top: Int, right: Int, bottom: Int) {
        val full = capturedBitmap
        if (full != null) {
            val cropped = Bitmap.createBitmap(full, left, top, right - left, bottom - top)
            full.recycle()
            capturedBitmap = null
            ScreenshotManager.saveToMediaStore(applicationContext, cropped)
            ImageAnalyser(applicationContext).analyse(cropped) // takes ownership, recycles when done
        }
        removeOverlay()
        bubbleView?.visibility = View.VISIBLE
    }

    private fun onFullScreenCaptureSelected() {
        val full = capturedBitmap
        if (full != null) {
            capturedBitmap = null
            ScreenshotManager.saveToMediaStore(applicationContext, full)
            ImageAnalyser(applicationContext).analyse(full) // takes ownership, recycles when done
        }
        removeOverlay()
        bubbleView?.visibility = View.VISIBLE
    }

    private fun onSelectionCancelled() {
        capturedBitmap?.recycle()
        capturedBitmap = null
        removeOverlay()
        bubbleView?.visibility = View.VISIBLE
    }

    private fun removeOverlay() {
        overlayView?.let { windowManager?.removeView(it) }
        overlayView = null
    }

    // endregion

    companion object {
        var instance: ScreenshotAccessibilityService? = null
            private set

        private const val BUBBLE_SIZE_DP = 48f
        private const val CAPTURE_DELAY_MS = 200L
    }
}
