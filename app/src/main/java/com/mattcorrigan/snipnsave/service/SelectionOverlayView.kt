package com.mattcorrigan.snipnsave.service

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.Gravity
import android.view.MotionEvent
import android.widget.Button
import android.widget.FrameLayout
import kotlin.math.abs

class SelectionOverlayView(context: Context) : FrameLayout(context) {

    var onSelectionComplete: ((left: Int, top: Int, right: Int, bottom: Int) -> Unit)? = null
    var onSelectionCancelled: (() -> Unit)? = null
    var onFullScreenCapture: (() -> Unit)? = null

    private var startX = 0f
    private var startY = 0f
    private var endX = 0f
    private var endY = 0f
    private var isDragging = false

    private val overlayPaint = Paint().apply {
        color = Color.argb(140, 0, 0, 0)
    }
    private val borderPaint = Paint().apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 2f * context.resources.displayMetrics.density
        isAntiAlias = true
    }

    init {
        setWillNotDraw(false)

        val marginPx = (16 * context.resources.displayMetrics.density).toInt()
        val button = Button(context).apply {
            text = "Full Screen"
            setOnClickListener { onFullScreenCapture?.invoke() }
        }
        addView(button, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            bottomMargin = marginPx
        })
    }

    override fun onDraw(canvas: Canvas) {
        if (!isDragging) {
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), overlayPaint)
            return
        }

        val left = minOf(startX, endX)
        val top = minOf(startY, endY)
        val right = maxOf(startX, endX)
        val bottom = maxOf(startY, endY)

        // Four rects around the clear selection area
        canvas.drawRect(0f, 0f, width.toFloat(), top, overlayPaint)
        canvas.drawRect(0f, top, left, bottom, overlayPaint)
        canvas.drawRect(right, top, width.toFloat(), bottom, overlayPaint)
        canvas.drawRect(0f, bottom, width.toFloat(), height.toFloat(), overlayPaint)
        canvas.drawRect(left, top, right, bottom, borderPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                startX = event.x
                startY = event.y
                endX = event.x
                endY = event.y
                isDragging = true
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                endX = event.x
                endY = event.y
                invalidate()
            }
            MotionEvent.ACTION_UP -> {
                isDragging = false
                val w = abs(endX - startX)
                val h = abs(endY - startY)
                if (w < MIN_SELECTION_PX || h < MIN_SELECTION_PX) {
                    onSelectionCancelled?.invoke()
                } else {
                    val selLeft = minOf(startX, endX).toInt().coerceAtLeast(0)
                    val selTop = minOf(startY, endY).toInt().coerceAtLeast(0)
                    val selRight = maxOf(startX, endX).toInt().coerceAtMost(width)
                    val selBottom = maxOf(startY, endY).toInt().coerceAtMost(height)
                    onSelectionComplete?.invoke(selLeft, selTop, selRight, selBottom)
                }
            }
        }
        return true
    }

    companion object {
        private const val MIN_SELECTION_PX = 10f
    }
}
