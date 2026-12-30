package com.github.premnirmal.ticker.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.text.format.DateFormat
import androidx.annotation.ColorInt
import androidx.compose.ui.unit.DpSize
import androidx.core.content.ContextCompat
import androidx.core.graphics.createBitmap
import com.github.premnirmal.tickerwidget.R
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.time.ZoneId
import java.util.Date
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * Draws a [WidgetChart] into an image, as widgets have no canvas of their own.
 *
 * The image is not redrawn when the system switches between light and dark mode, so all of its colors
 * are ones that can be read on both backgrounds.
 */
class WidgetChartPainter(private val context: Context) {

    fun draw(chart: WidgetChart, size: DpSize): Bitmap {
        val metrics = context.resources.displayMetrics
        val fullWidth = size.width.value.coerceAtLeast(1f) * metrics.density
        val fullHeight = size.height.value.coerceAtLeast(1f) * metrics.density
        val scale = minOf(1f, sqrt(MAX_PIXELS / (fullWidth * fullHeight)))
        val bitmap = createBitmap(
            (fullWidth * scale).toInt().coerceAtLeast(1),
            (fullHeight * scale).toInt().coerceAtLeast(1)
        )
        val plot = WidgetChartPlot(chart)
        if (!plot.isEmpty) {
            Drawing(
                canvas = Canvas(bitmap),
                plot = plot,
                range = chart.range,
                dp = metrics.density * scale,
                sp = metrics.density * context.resources.configuration.fontScale * scale,
            ).draw()
        }
        return bitmap
    }

    /** The color of a series: up or down for a single one, otherwise one that tells it apart. */
    @ColorInt
    fun seriesColor(chart: WidgetChart, index: Int): Int {
        val single = chart.series.singleOrNull() ?: return SERIES_COLORS[index % SERIES_COLORS.size]
        val isDown = single.prices.isNotEmpty() && single.prices.last() < single.previousClose
        return ContextCompat.getColor(
            context,
            if (isDown) R.color.text_widget_negative else R.color.text_widget_positive_dark
        )
    }

    private inner class Drawing(
        private val canvas: Canvas,
        private val plot: WidgetChartPlot,
        private val range: WidgetChartRange,
        private val dp: Float,
        sp: Float,
    ) {
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AXIS_COLOR
            textSize = LABEL_SP * sp
        }
        private val textHeight = textPaint.descent() - textPaint.ascent()

        private val decimals = plot.valueTicks.zipWithNext { a, b -> b - a }.firstOrNull()
            ?.let { step -> ceil(-log10(step)).toInt().coerceIn(0, MAX_DECIMALS) } ?: 2
        private val valueLabels: Map<Double, String> = buildMap {
            // The previous close comes first: rounded prices give way to it where both do not fit.
            plot.baseline?.let { put(it, valueLabel(it, if (plot.isPercent) decimals else maxOf(decimals, 2))) }
            plot.valueTicks.forEach { if (it !in this) put(it, valueLabel(it, decimals)) }
        }
        private val labelsWidth = valueLabels.values.maxOf { textPaint.measureText(it) }

        private val showValues = canvas.width > labelsWidth * MIN_WIDTH_IN_LABELS
        private val showTimes = canvas.height > textHeight * MIN_HEIGHT_IN_LABELS
        private val left = EDGE_DP * dp
        private val right = canvas.width - EDGE_DP * dp - if (showValues) labelsWidth + LABEL_GAP_DP * dp else 0f
        private val top = EDGE_DP * dp
        private val bottom = canvas.height - EDGE_DP * dp - if (showTimes) textHeight else 0f

        private fun x(position: Float) = left + position * (right - left)
        private fun y(value: Double) = bottom - plot.y(value) * (bottom - top)

        fun draw() {
            drawValueAxis()
            if (showTimes) drawTimeAxis()
            if (!plot.isPercent) drawArea()
            drawBaseline()
            plot.curves.forEach(::drawCurve)
        }

        private fun valueLabel(value: Double, decimals: Int): String {
            val format = NumberFormat.getNumberInstance().apply {
                minimumFractionDigits = decimals
                maximumFractionDigits = decimals
            }
            return if (plot.isPercent) "${if (value > 0) "+" else ""}${format.format(value)}%" else format.format(value)
        }

        private fun drawValueAxis() {
            val gridPaint = Paint().apply {
                color = GRID_COLOR
                strokeWidth = dp
            }
            val taken = mutableListOf<Float>()
            valueLabels.forEach { (value, label) ->
                val y = y(value)
                if (taken.any { kotlin.math.abs(it - y) < textHeight }) return@forEach
                taken += y
                if (value != plot.baseline) canvas.drawLine(left, y, right, y, gridPaint)
                if (showValues) {
                    val baseline = (y + textHeight / 2 - textPaint.descent())
                        .coerceIn(-textPaint.ascent(), canvas.height - textPaint.descent())
                    canvas.drawText(label, right + LABEL_GAP_DP * dp, baseline, textPaint)
                }
            }
        }

        private fun drawTimeAxis() {
            val zone = ZoneId.systemDefault()
            val format = timeFormat()
            val labelOf = { time: Long -> format.format(Date(time * MS_PER_SECOND)) }
            val sampleWidth = textPaint.measureText(labelOf(plot.sampleTime()))
            val maxCount = ((right - left) / (sampleWidth * TIME_LABEL_SPACING)).toInt().coerceAtMost(MAX_TIME_LABELS)
            var previousEnd = Float.NEGATIVE_INFINITY
            plot.timeTicks(maxCount, zone, labelOf).forEach { tick ->
                val label = labelOf(tick.time)
                val width = textPaint.measureText(label)
                val start = (x(tick.x) - width / 2).coerceIn(left, maxOf(left, right - width))
                if (start > previousEnd) {
                    canvas.drawText(label, start, canvas.height - textPaint.descent(), textPaint)
                    previousEnd = start + width + LABEL_GAP_DP * dp
                }
            }
        }

        private fun timeFormat(): java.text.DateFormat {
            val skeleton = when (range) {
                WidgetChartRange.ONE_DAY -> return DateFormat.getTimeFormat(context)
                WidgetChartRange.TWO_WEEKS, WidgetChartRange.ONE_MONTH, WidgetChartRange.THREE_MONTH -> "dMMM"
                WidgetChartRange.ONE_YEAR -> "MMM"
                WidgetChartRange.FIVE_YEARS, WidgetChartRange.MAX -> "yyyy"
            }
            val locale = Locale.getDefault()
            return SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, skeleton), locale)
        }

        private fun drawBaseline() {
            val y = y(plot.baseline ?: return)
            canvas.drawLine(
                left,
                y,
                right,
                y,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = AXIS_COLOR
                    style = Paint.Style.STROKE
                    strokeWidth = BASELINE_DP * dp
                    pathEffect = DashPathEffect(floatArrayOf(DASH_ON_DP * dp, DASH_OFF_DP * dp), 0f)
                }
            )
        }

        /** Shades the distance of a single curve from the previous close. */
        private fun drawArea() {
            val baseline = plot.baseline ?: return
            val curve = plot.curves.single()
            val path = Path()
            path.moveTo(x(curve.xs.first()), y(baseline))
            curve.xs.zip(curve.values).forEach { (x, value) -> path.lineTo(x(x), y(value)) }
            path.lineTo(x(curve.xs.last()), y(baseline))
            path.close()
            canvas.drawPath(
                path,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = colorOf(curve)
                    alpha = AREA_ALPHA
                }
            )
        }

        private fun drawCurve(curve: WidgetChartPlot.Curve) {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = colorOf(curve)
                style = Paint.Style.STROKE
                strokeWidth = LINE_DP * dp
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }
            val path = Path()
            curve.xs.zip(curve.values).forEachIndexed { i, (x, value) ->
                if (i == 0) path.moveTo(x(x), y(value)) else path.lineTo(x(x), y(value))
            }
            canvas.drawPath(path, paint)
            paint.style = Paint.Style.FILL
            canvas.drawCircle(x(curve.xs.last()), y(curve.values.last()), END_DOT_DP * dp, paint)
        }

        @ColorInt
        private fun colorOf(curve: WidgetChartPlot.Curve) = seriesColor(plot.chart, curve.index)
    }

    companion object {
        /**
         * Android rejects widgets whose images take more memory than about 1.5 screens, and there is one
         * image for each orientation of the phone.
         */
        private const val MAX_PIXELS = 1_000_000f

        /** Told apart also by color blind people when used in this order. */
        private val SERIES_COLORS =
            intArrayOf(0xFF338CED.toInt(), 0xFFE76624.toInt(), 0xFF00A888.toInt(), 0xFFD28E05.toInt())
        private const val AXIS_COLOR = 0xFF808080.toInt()
        private const val GRID_COLOR = 0x33808080
        private const val AREA_ALPHA = 0x26

        private const val LABEL_SP = 10f
        private const val LINE_DP = 2f
        private const val BASELINE_DP = 1.5f
        private const val DASH_ON_DP = 6f
        private const val DASH_OFF_DP = 4f
        private const val END_DOT_DP = 3f
        private const val EDGE_DP = 4f
        private const val LABEL_GAP_DP = 4f

        private const val MAX_DECIMALS = 6
        private const val MAX_TIME_LABELS = 5
        private const val TIME_LABEL_SPACING = 1.6f
        private const val MIN_WIDTH_IN_LABELS = 3
        private const val MIN_HEIGHT_IN_LABELS = 5
        private const val MS_PER_SECOND = 1000L
    }
}
