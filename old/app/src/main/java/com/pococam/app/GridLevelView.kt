package com.pococam.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import kotlin.math.abs

/** Сетка 3x3 и электронный уровень (горизонт). */
class GridLevelView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var showGrid = false
        set(value) { field = value; invalidate() }
    var showLevel = false
        set(value) { field = value; invalidate() }
    var angle = 0f
        set(value) { field = value; if (showLevel) invalidate() }

    private val dp = resources.displayMetrics.density

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(140, 255, 255, 255)
        strokeWidth = 1f * dp
    }
    private val levelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = 2f * dp
        strokeCap = Paint.Cap.ROUND
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()

        if (showGrid) {
            canvas.drawLine(w / 3, 0f, w / 3, h, gridPaint)
            canvas.drawLine(2 * w / 3, 0f, 2 * w / 3, h, gridPaint)
            canvas.drawLine(0f, h / 3, w, h / 3, gridPaint)
            canvas.drawLine(0f, 2 * h / 3, w, 2 * h / 3, gridPaint)
        }

        if (showLevel && abs(angle) < 12f) {
            val cx = w / 2
            val cy = h / 2
            val len = 60f * dp
            val ok = abs(angle) < 1.0f
            levelPaint.color = if (ok) Color.parseColor("#FFC83D") else Color.WHITE

            // неподвижные риски по краям
            canvas.drawLine(cx - len - 28 * dp, cy, cx - len - 8 * dp, cy, levelPaint)
            canvas.drawLine(cx + len + 8 * dp, cy, cx + len + 28 * dp, cy, levelPaint)

            // подвижный горизонт
            canvas.save()
            canvas.rotate(angle, cx, cy)
            canvas.drawLine(cx - len, cy, cx + len, cy, levelPaint)
            canvas.restore()
        }
    }
}
