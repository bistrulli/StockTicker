package com.github.premnirmal.ticker.widget

import androidx.annotation.StringRes
import com.github.premnirmal.ticker.model.Range
import com.github.premnirmal.tickerwidget.R
import kotlinx.serialization.Serializable

private const val SECOND_MS = 1000L
private const val MINUTE_MS = 60 * SECOND_MS

/**
 * The periods selectable on the chart widget.
 *
 * @property interval how far apart the fetched prices are. The app's own chart uses hourly prices for
 * one day, which is too few to draw a curve.
 * @property maxAgeMs how long fetched prices are reused. Below the widget's refresh interval for one
 * day, so that every refresh brings new prices; the longer periods barely change within minutes.
 */
@Serializable
enum class WidgetChartRange(
    val range: Range,
    val interval: String,
    val maxAgeMs: Long,
    @param:StringRes @get:StringRes val label: Int,
) {
    ONE_DAY(Range.ONE_DAY, "5m", 30 * SECOND_MS, R.string.one_day_short),
    TWO_WEEKS(Range.TWO_WEEKS, "1h", 5 * MINUTE_MS, R.string.two_weeks_short),
    ONE_MONTH(Range.ONE_MONTH, "1d", 15 * MINUTE_MS, R.string.one_month_short),
    THREE_MONTH(Range.THREE_MONTH, "1d", 15 * MINUTE_MS, R.string.three_month_short),
    ONE_YEAR(Range.ONE_YEAR, "1d", 15 * MINUTE_MS, R.string.one_year_short),
    FIVE_YEARS(Range.FIVE_YEARS, "1d", 15 * MINUTE_MS, R.string.five_years_short),
    MAX(Range.MAX, "1d", 15 * MINUTE_MS, R.string.widget_chart_range_max);

    companion object {
        /** Which periods to keep when a narrow widget cannot fit them all. */
        private val byImportance = listOf(ONE_DAY, ONE_MONTH, ONE_YEAR, THREE_MONTH, TWO_WEEKS, FIVE_YEARS, MAX)

        fun fromName(name: String?): WidgetChartRange = entries.find { it.name == name } ?: ONE_DAY

        /** At most [count] periods in chronological order, always including [selected]. */
        fun fitting(count: Int, selected: WidgetChartRange): List<WidgetChartRange> {
            val kept = (listOf(selected) + byImportance).distinct().take(count.coerceAtLeast(1))
            return entries.filter { it in kept }
        }
    }
}

/** The curves shown by a chart widget. Empty [series] means that they could not be fetched. */
@Serializable
data class WidgetChart(
    val range: WidgetChartRange,
    val series: List<WidgetChartSeries>,
) {
    companion object {
        /** More curves than this cannot be told apart in the space of a widget. */
        const val MAX_SERIES = 4
    }
}

/**
 * One symbol's prices.
 *
 * @property previousClose the close before the period, which changes are measured from.
 * @property times seconds since the epoch, ascending, one for each of [prices].
 * @property sessionStart start of the symbol's current trading session, in seconds since the epoch.
 */
@Serializable
data class WidgetChartSeries(
    val symbol: String,
    val previousClose: Float,
    val times: List<Long>,
    val prices: List<Float>,
    val sessionStart: Long? = null,
    val sessionEnd: Long? = null,
) {
    fun changePercent(price: Float): Float? =
        if (previousClose > 0f) (price - previousClose) / previousClose * 100f else null
}

/** Keeps the [last] curves when a refresh of the same period brings none, e.g. without network. */
fun WidgetChart?.orLast(last: WidgetChart?): WidgetChart? = when {
    this == null -> last
    series.isEmpty() && last?.range == range -> last
    else -> this
}
