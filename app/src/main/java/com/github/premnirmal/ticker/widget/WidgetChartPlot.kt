package com.github.premnirmal.ticker.widget

import com.github.premnirmal.ticker.detail.paddedPriceRange
import com.github.premnirmal.ticker.detail.priceTicks
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * Where the curves of a [WidgetChart] go, whatever its size in pixels. Positions run from 0 to 1, left
 * to right and bottom to top.
 *
 * A single symbol is plotted at its price. Several have no common price scale, so they are plotted as
 * the change in percent since the close before the period.
 */
class WidgetChartPlot(val chart: WidgetChart) {

    /** @property index position of the symbol among the chart's series, which decides its color. */
    class Curve(val index: Int, val xs: List<Float>, val values: List<Double>)

    /** A label on the time axis, for the moment [time] in seconds since the epoch. */
    data class TimeTick(val x: Float, val time: Long)

    val isPercent: Boolean = chart.series.size > 1

    private val drawable = chart.series.withIndex().filter { (_, series) ->
        series.times.isNotEmpty() && (!isPercent || series.previousClose > 0f)
    }

    val isEmpty: Boolean = drawable.isEmpty()

    /** The value that changes are measured from: the previous close, or no change. */
    val baseline: Double? =
        if (isPercent) 0.0 else drawable.firstOrNull()?.value?.previousClose?.takeIf { it > 0f }?.toDouble()

    private val timeAxis: TimeAxis = drawable.map { it.value }.let { series ->
        if (chart.range == WidgetChartRange.ONE_DAY) SessionAxis(series) else PointAxis(series)
    }

    val curves: List<Curve> = drawable.map { (index, series) ->
        Curve(
            index = index,
            xs = series.times.map(timeAxis::x),
            values = series.prices.map { price ->
                if (isPercent) series.changePercent(price)!!.toDouble() else price.toDouble()
            },
        )
    }

    private val valueRange: ClosedFloatingPointRange<Double> = run {
        val values = curves.flatMap { it.values } + listOfNotNull(baseline)
        if (values.isEmpty()) 0.0..1.0 else paddedPriceRange(values.min(), values.max())
    }

    val valueTicks: List<Double> = priceTicks(valueRange)

    fun y(value: Double): Float =
        ((value - valueRange.start) / (valueRange.endInclusive - valueRange.start)).toFloat()

    /**
     * At most [maxCount] moments to label: whole hours in a day, otherwise the first prices for which
     * [labelOf] changes, e.g. the first of each month when labels are months.
     */
    fun timeTicks(maxCount: Int, zone: ZoneId, labelOf: (Long) -> String): List<TimeTick> =
        if (isEmpty || maxCount < 1) emptyList() else timeAxis.ticks(maxCount, zone, labelOf)

    /** Any plotted moment, to measure how much room time labels need. */
    fun sampleTime(): Long = drawable.first().value.times.last()

    private interface TimeAxis {
        fun x(time: Long): Float
        fun ticks(maxCount: Int, zone: ZoneId, labelOf: (Long) -> String): List<TimeTick>
    }

    /** One trading day to scale, up to the closing time so that the curve grows during the day. */
    private class SessionAxis(series: List<WidgetChartSeries>) : TimeAxis {
        private val start = series.minOfOrNull { it.times.first() } ?: 0L

        // Before the market opens the prices are still yesterday's, but the session is already today's.
        private val end = series.maxOfOrNull { s ->
            val last = s.times.last()
            if (s.sessionStart != null && s.sessionEnd != null && last >= s.sessionStart) maxOf(last, s.sessionEnd) else last
        } ?: 0L

        override fun x(time: Long): Float =
            if (end == start) CENTER else (time - start).toFloat() / (end - start)

        override fun ticks(maxCount: Int, zone: ZoneId, labelOf: (Long) -> String): List<TimeTick> {
            val first = Instant.ofEpochSecond(start).atZone(zone).truncatedTo(ChronoUnit.HOURS)
            val hours = generateSequence(first) { it.plusHours(1) }
                .takeWhile { it.toEpochSecond() <= end }
                .filter { it.toEpochSecond() >= start }
                .toList()
            val step = HOUR_STEPS.firstOrNull { step -> hours.count { it.hour % step == 0 } <= maxCount } ?: return emptyList()
            return hours.filter { it.hour % step == 0 }.map { TimeTick(x(it.toEpochSecond()), it.toEpochSecond()) }
        }
    }

    /**
     * Evenly spaced prices, like the app's own chart, so that nights and weekends leave no gaps.
     * Symbols that trade at different times still line up, as all of their times share the axis.
     */
    private class PointAxis(series: List<WidgetChartSeries>) : TimeAxis {
        private val times = series.flatMap { it.times }.distinct().sorted()
        private val indices = times.withIndex().associate { (index, time) -> time to index }

        override fun x(time: Long): Float =
            if (times.size < 2) CENTER else indices.getValue(time).toFloat() / times.lastIndex

        override fun ticks(maxCount: Int, zone: ZoneId, labelOf: (Long) -> String): List<TimeTick> {
            val changes = times.zipWithNext().filter { (previous, time) -> labelOf(previous) != labelOf(time) }.map { it.second }
            val step = (changes.size + maxCount - 1) / maxCount
            return changes.filterIndexed { index, _ -> index % step == 0 }.map { TimeTick(x(it), it) }
        }
    }

    private companion object {
        const val CENTER = 0.5f
        val HOUR_STEPS = listOf(1, 2, 3, 4, 6, 12)
    }
}
