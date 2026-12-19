package com.pococam.app

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.LinearLayout
import kotlin.math.abs

/** Строка режимов: горизонтальный свайп по ней листает режимы (dir = +1 вперёд, -1 назад). */
class SwipeLinearLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : LinearLayout(context, attrs) {

    var onSwipe: ((Int) -> Unit)? = null

    private var downX = 0f
    private var downY = 0f
    private var swiping = false
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val minDist = 40 * resources.displayMetrics.density

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y; swiping = false
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = e.x - downX
                val dy = e.y - downY
                if (abs(dx) > slop * 2 && abs(dx) > abs(dy)) {
                    swiping = true
                    return true
                }
            }
        }
        return false
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y; swiping = false
            }
            MotionEvent.ACTION_MOVE -> {
                if (abs(e.x - downX) > slop * 2 && abs(e.x - downX) > abs(e.y - downY)) swiping = true
            }
            MotionEvent.ACTION_UP -> {
                val dx = e.x - downX
                if (swiping && abs(dx) > minDist) onSwipe?.invoke(if (dx < 0) 1 else -1)
                swiping = false
            }
            MotionEvent.ACTION_CANCEL -> swiping = false
        }
        return true
    }
}
