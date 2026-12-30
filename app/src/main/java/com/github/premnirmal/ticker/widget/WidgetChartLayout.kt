package com.github.premnirmal.ticker.widget

import androidx.annotation.ColorInt
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import com.github.premnirmal.ticker.components.AppNumberFormat
import com.github.premnirmal.ticker.network.data.Quote

/**
 * How the chart layout divides a widget. Glance only tells the size of the whole widget, while the
 * chart's image has to be drawn at the size it is shown at, so every other row gets a fixed height.
 */
class WidgetChartLayout(
    size: DpSize,
    lineHeight: Dp,
    legendItems: Int,
    hideHeader: Boolean,
) {
    val lineHeight: Dp = lineHeight.coerceAtLeast(MIN_LINE_HEIGHT)
    val rangesHeight: Dp = this.lineHeight.coerceAtLeast(MIN_RANGES_HEIGHT)
    val legendColumns: Int = (size.width / MIN_LEGEND_WIDTH).toInt().coerceIn(1, legendItems.coerceAtLeast(1))
    private val legendRows = (legendItems + legendColumns - 1) / legendColumns
    private val spaceForChart = size.height - this.lineHeight * legendRows

    val showRanges: Boolean = spaceForChart - rangesHeight >= MIN_CHART_HEIGHT

    /** The header is the first to go when the widget is too small for everything. */
    val showHeader: Boolean =
        !hideHeader && spaceForChart - rangesHeight - this.lineHeight >= MIN_CHART_HEIGHT_WITH_HEADER
    val rangeCount: Int = (size.width / MIN_RANGE_WIDTH).toInt()
    val chartSize: DpSize = DpSize(
        size.width,
        (
            spaceForChart -
                (if (showRanges) rangesHeight else 0.dp) -
                (if (showHeader) this.lineHeight else 0.dp)
            ).coerceAtLeast(1.dp)
    )

    companion object {
        /** Space around the content of every widget layout. */
        val PADDING = 6.dp

        /** Height of a line of text, as a multiple of its font size. */
        const val LINE_HEIGHT = 1.5f

        private val MIN_LINE_HEIGHT = 18.dp
        private val MIN_RANGES_HEIGHT = 28.dp
        private val MIN_LEGEND_WIDTH = 130.dp
        private val MIN_RANGE_WIDTH = 34.dp
        private val MIN_CHART_HEIGHT = 30.dp
        private val MIN_CHART_HEIGHT_WITH_HEADER = 60.dp
    }
}

/**
 * What is said next to the chart about one symbol.
 *
 * @property price shown for a single symbol only, as several are compared by their change.
 * @property change in percent over the period, or null when it is not known yet.
 * @property color of the symbol's curve where there are several, to tell them apart.
 */
data class WidgetChartLegendItem(
    val symbol: String,
    val name: String,
    val price: String?,
    val change: Float?,
    @param:ColorInt @get:ColorInt val color: Int?,
) {
    fun changeString(): String {
        if (change == null) return ""
        val sign = if (change > 0) "+" else ""
        return "$sign${AppNumberFormat.TWO_DP.format(change)}%"
    }
}

/** The chart to show for the selected period and [quotes], or null while it is still being loaded. */
fun SerializableWidgetState.visibleChart(chart: WidgetChart?, quotes: List<Quote>): WidgetChart? {
    // Until the curves of a newly selected period arrive, the old ones would be mistaken for them.
    if (chart == null || chart.range != chartRange) return null
    if (chart.series.isEmpty()) return chart
    val symbols = quotes.map { it.symbol }
    return chart.copy(series = chart.series.filter { it.symbol in symbols }).takeIf { it.series.isNotEmpty() }
}

fun SerializableWidgetState.chartLegend(
    chart: WidgetChart?,
    quotes: List<Quote>,
    painter: WidgetChartPainter,
): List<WidgetChartLegendItem> {
    val series = chart?.series.orEmpty()
    val shown = if (series.isEmpty()) {
        quotes.take(WidgetChart.MAX_SERIES)
    } else {
        series.mapNotNull { s -> quotes.find { it.symbol == s.symbol } }
    }
    return shown.map { quote ->
        val index = series.indexOfFirst { it.symbol == quote.symbol }
        val price = if (showCurrency) quote.priceFormat.format(quote.lastTradePrice) else quote.priceString()
        val name = quote.properties?.displayname.takeUnless { it.isNullOrBlank() } ?: quote.symbol
        WidgetChartLegendItem(
            symbol = quote.symbol,
            name = name,
            price = price.takeIf { shown.size == 1 },
            change = series.getOrNull(index)?.let { it.changePercent(it.prices.last()) },
            color = if (chart != null && series.size > 1) painter.seriesColor(chart, index) else null,
        )
    }
}
