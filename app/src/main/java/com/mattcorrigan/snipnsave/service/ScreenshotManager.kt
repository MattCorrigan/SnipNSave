package com.mattcorrigan.snipnsave.service

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.provider.MediaStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.IOException

class ScreenshotManager(
    private val context: Context,
    private val mediaProjection: MediaProjection,
) {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private val handlerThread = HandlerThread("ScreenshotManagerThread").also { it.start() }
    private val handler = Handler(handlerThread.looper)

    private val displayMetrics = context.resources.displayMetrics
    private val screenWidth = displayMetrics.widthPixels
    private val screenHeight = displayMetrics.heightPixels
    private val screenDensity = displayMetrics.densityDpi

    private val imageReader = ImageReader.newInstance(
        screenWidth, screenHeight, PixelFormat.RGBA_8888, 2
    )

    private val virtualDisplay = mediaProjection.createVirtualDisplay(
        "SnipNSaveCapture",
        screenWidth,
        screenHeight,
        screenDensity,
        DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
        imageReader.surface,
        null,
        handler
    )

    fun capture() {
        scope.launch {
            val image = imageReader.acquireLatestImage() ?: return@launch
            try {
                val plane = image.planes[0]
                val rowStride = plane.rowStride
                val pixelStride = plane.pixelStride
                val rowPadding = rowStride - pixelStride * screenWidth
                val bitmap = Bitmap.createBitmap(
                    screenWidth + rowPadding / pixelStride,
                    screenHeight,
                    Bitmap.Config.ARGB_8888
                )
                bitmap.copyPixelsFromBuffer(plane.buffer)
                val croppedBitmap = Bitmap.createBitmap(bitmap, 0, 0, screenWidth, screenHeight)
                bitmap.recycle()
                saveToMediaStore(croppedBitmap)
                croppedBitmap.recycle()
            } finally {
                image.close()
            }
        }
    }

    private fun saveToMediaStore(bitmap: Bitmap) {
        val filename = "Screenshot_${System.currentTimeMillis()}.png"
        val contentValues = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, filename)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/SnipNSave")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }

        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, contentValues)
            ?: return

        try {
            resolver.openOutputStream(uri)?.use { stream ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                contentValues.clear()
                contentValues.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, contentValues, null, null)
            }
        } catch (e: IOException) {
            resolver.delete(uri, null, null)
        }
    }

    fun release() {
        scope.cancel()
        virtualDisplay.release()
        imageReader.close()
        handlerThread.quit()
    }
}
