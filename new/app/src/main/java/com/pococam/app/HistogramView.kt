package com.pococam.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View

/** Живая гистограмма яркости (64 столбца). */
class HistogramView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private var bins = IntArray(64)
    private val path = Path()

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(170, 255, 255, 255)
        style = Paint.Style.FILL
    }
    private val bg = Paint().apply { color = Color.argb(90, 0, 0, 0) }

    fun setData(data: IntArray) {
        bins = data
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bg)
        val max = (bins.maxOrNull() ?: 0).coerceAtLeast(1).toFloat()
        val step = width.toFloat() / bins.size
        path.reset()
        path.moveTo(0f, height.toFloat())
        for (i in bins.indices) {
            // sqrt сглаживает доминирование чёрных/белых пикселей
            val h = Math.sqrt((bins[i] / max).toDouble()).toFloat() * (height - 4)
            path.lineTo(i * step, height - h)
            path.lineTo((i + 1) * step, height - h)
        }
        path.lineTo(width.toFloat(), height.toFloat())
        path.close()
        canvas.drawPath(path, fill)
    }
}
