package com.orion.browser.ui

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View

/**
 * GitHub-style contribution heatmap view showing daily user activeness as a matrix
 * of rounded squares (7 rows = days of week, N columns = recent weeks).
 */
class ActivityHeatmapView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val density = resources.displayMetrics.density
    private fun dp(v: Float): Float = v * density

    private val rows = 7
    private val cellGap = dp(3.5f)
    private val cellRadius = dp(2.8f)
    private var cellSize = dp(10.5f)
    private var visibleWeeks = 18

    private var counts: IntArray = IntArray(0)
    private val cellPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(0.6f)
    }
    private val rect = RectF()

    // GitHub-inspired contribution color ramps (Light & Dark themes)
    private val lightLevels = intArrayOf(
        Color.parseColor("#EBEDF0"),
        Color.parseColor("#9BE9A8"),
        Color.parseColor("#40C463"),
        Color.parseColor("#30A14E"),
        Color.parseColor("#216E39")
    )

    private val darkLevels = intArrayOf(
        Color.parseColor("#1D222B"),
        Color.parseColor("#0E4429"),
        Color.parseColor("#006D32"),
        Color.parseColor("#26A641"),
        Color.parseColor("#39D353")
    )

    fun setDailyCounts(dailyCounts: IntArray) {
        counts = dailyCounts
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val availW = MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
        if (availW > 0) {
            val targetCols = 18
            val computed = (availW - cellGap * (targetCols - 1)) / targetCols
            cellSize = computed.coerceIn(dp(8.5f), dp(13.5f))
            visibleWeeks = ((availW + cellGap) / (cellSize + cellGap)).toInt().coerceIn(10, 26)
        }
        val desiredH = (rows * cellSize + (rows - 1) * cellGap + paddingTop + paddingBottom).toInt()
        setMeasuredDimension(
            resolveSize(availW + paddingLeft + paddingRight, widthMeasureSpec),
            resolveSize(desiredH, heightMeasureSpec)
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val availW = width - paddingLeft - paddingRight
        if (availW <= 0) return

        val isNight = (resources.configuration.uiMode and
            Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val palette = if (isNight) darkLevels else lightLevels
        borderPaint.color = if (isNight) Color.parseColor("#14FFFFFF") else Color.parseColor("#10000000")

        val cols = visibleWeeks
        val totalCells = cols * rows
        val gridWidth = cols * cellSize + (cols - 1) * cellGap
        val startX = paddingLeft + (availW - gridWidth) * 0.5f
        val startY = paddingTop.toFloat()

        // Align the last cell (bottom-right) to today's count
        val offset = counts.size - totalCells

        for (col in 0 until cols) {
            for (row in 0 until rows) {
                val cellIndex = col * rows + row
                val dataIdx = offset + cellIndex
                val count = if (dataIdx in counts.indices) counts[dataIdx] else 0
                val level = when {
                    count <= 0 -> 0
                    count <= 2 -> 1
                    count <= 5 -> 2
                    count <= 10 -> 3
                    else -> 4
                }

                val left = startX + col * (cellSize + cellGap)
                val top = startY + row * (cellSize + cellGap)
                rect.set(left, top, left + cellSize, top + cellSize)

                cellPaint.color = palette[level]
                canvas.drawRoundRect(rect, cellRadius, cellRadius, cellPaint)
                canvas.drawRoundRect(rect, cellRadius, cellRadius, borderPaint)
            }
        }
    }
}
