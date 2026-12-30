package com.github.premnirmal.ticker.widget

import com.github.premnirmal.ticker.components.AppClock
import com.github.premnirmal.ticker.model.ChartData
import com.github.premnirmal.ticker.model.HistoryProvider
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

/**
 * Fetches the curves for chart widgets, reusing recent ones so that several widgets, or an alarm and a
 * worker that refresh at the same moment, do not repeat the same requests.
 */
class WidgetChartProvider(
    private val historyProvider: HistoryProvider,
    private val clock: AppClock,
) {
    private class Entry(val fetchedAtMs: Long, val series: WidgetChartSeries)

    private val cache = ConcurrentHashMap<Pair<String, WidgetChartRange>, Entry>()
    private val mutex = Mutex()

    /** Loads the first [WidgetChart.MAX_SERIES] of [symbols]. Symbols that cannot be fetched are left out. */
    suspend fun load(symbols: List<String>, range: WidgetChartRange): WidgetChart = mutex.withLock {
        val series = coroutineScope {
            symbols.distinct().take(WidgetChart.MAX_SERIES).map { async { seriesFor(it, range) } }.awaitAll()
        }
        WidgetChart(range, series.filterNotNull())
    }

    private suspend fun seriesFor(symbol: String, range: WidgetChartRange): WidgetChartSeries? {
        val cached = cache[symbol to range]
        val now = clock.elapsedRealtime()
        if (cached != null && now - cached.fetchedAtMs < range.maxAgeMs) return cached.series
        val result = historyProvider.fetchDataByRange(symbol, range.range, range.interval)
        val series = if (result.wasSuccessful) result.data.toSeries(symbol, range) else null
        if (series == null) return cached?.series
        cache[symbol to range] = Entry(now, series)
        return series
    }

    private fun ChartData.toSeries(symbol: String, range: WidgetChartRange): WidgetChartSeries? {
        if (dataPoints.isEmpty()) return null
        val points = dataPoints.thinnedTo(MAX_POINTS)
        return WidgetChartSeries(
            symbol = symbol,
            previousClose = chartPreviousClose,
            times = points.map { point ->
                // Data points keep their time in a Float, which is only exact to about two minutes.
                val time = point.xVal.toLong()
                if (range == WidgetChartRange.ONE_DAY) (time + STEP_S / 2) / STEP_S * STEP_S else time
            },
            prices = points.map { it.closeVal },
            sessionStart = sessionStart,
            sessionEnd = sessionEnd,
        )
    }

    /** Drops evenly spaced items, always keeping the last one: the current price. */
    private fun <T> List<T>.thinnedTo(max: Int): List<T> {
        val step = (size + max - 1) / max
        return if (step <= 1) this else filterIndexed { index, _ -> (lastIndex - index) % step == 0 }
    }

    private companion object {
        /** About one point for every few pixels; more would only grow the saved widget state. */
        const val MAX_POINTS = 260

        /** Spacing of the one-day prices, in seconds. */
        const val STEP_S = 300L
    }
}
