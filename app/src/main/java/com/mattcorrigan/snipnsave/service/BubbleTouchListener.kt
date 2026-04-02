package com.mattcorrigan.snipnsave.service

import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import kotlin.math.abs

class BubbleTouchListener(
    private val windowManager: WindowManager,
    private val view: View,
    private val params: WindowManager.LayoutParams,
    private val onClick: () -> Unit,
) : View.OnTouchListener {

    private var initialX = 0
    private var initialY = 0
    private var initialTouchX = 0f
    private var initialTouchY = 0f

    override fun onTouch(v: View, event: MotionEvent): Boolean {
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                initialX = params.x
                initialY = params.y
                initialTouchX = event.rawX
                initialTouchY = event.rawY
            }
            MotionEvent.ACTION_MOVE -> {
                params.x = initialX + (event.rawX - initialTouchX).toInt()
                params.y = initialY + (event.rawY - initialTouchY).toInt()
                windowManager.updateViewLayout(view, params)
            }
            MotionEvent.ACTION_UP -> {
                val dx = abs(event.rawX - initialTouchX)
                val dy = abs(event.rawY - initialTouchY)
                if (dx < DRAG_THRESHOLD && dy < DRAG_THRESHOLD) {
                    onClick()
                }
            }
        }
        return true
    }

    companion object {
        private const val DRAG_THRESHOLD = 10f
    }
}
