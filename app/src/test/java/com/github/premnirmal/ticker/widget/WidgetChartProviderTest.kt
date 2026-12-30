package com.github.premnirmal.ticker.widget

import com.github.premnirmal.ticker.components.AppClock
import com.github.premnirmal.ticker.model.ChartData
import com.github.premnirmal.ticker.model.FetchException
import com.github.premnirmal.ticker.model.FetchResult
import com.github.premnirmal.ticker.model.HistoryProvider
import com.github.premnirmal.ticker.model.Range
import com.github.premnirmal.ticker.network.data.DataPoint
import com.nhaarman.mockitokotlin2.any
import com.nhaarman.mockitokotlin2.eq
import com.nhaarman.mockitokotlin2.mock
import com.nhaarman.mockitokotlin2.times
import com.nhaarman.mockitokotlin2.verify
import com.nhaarman.mockitokotlin2.whenever
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetChartProviderTest {

    private val historyProvider = mock<HistoryProvider>()
    private var now = 1_000_000L
    private val clock = mock<AppClock> { on { elapsedRealtime() }.thenAnswer { now } }
    private val provider = WidgetChartProvider(historyProvider, clock)

    private fun answer(vararg points: Pair<Long, Float>) = FetchResult.success(
        ChartData(
            chartPreviousClose = 100f,
            regularMarketPrice = 101f,
            dataPoints = points.map { (time, price) -> DataPoint(time.toFloat(), price, price, price, price) },
            sessionStart = 1L,
            sessionEnd = 2L,
        )
    )

    private fun failure() = FetchResult.failure<ChartData>(FetchException("offline"))

    private suspend fun givenAnswer(symbol: String, result: FetchResult<ChartData>) {
        whenever(historyProvider.fetchDataByRange(eq(symbol), any(), any())).thenReturn(result)
    }

    @Test fun dayUsesFiveMinutePricesAtTheirExactTime() = runBlocking<Unit> {
        // 2026-12-30 09:05 in Rome: a Float cannot hold this, and is off by up to a minute.
        val time = 1_798_617_900L
        givenAnswer("VWCE.MI", answer(time to 101f))

        val series = provider.load(listOf("VWCE.MI"), WidgetChartRange.ONE_DAY).series.single()

        verify(historyProvider).fetchDataByRange("VWCE.MI", Range.ONE_DAY, "5m")
        assertEquals(listOf(time), series.times)
        assertEquals(1f, series.changePercent(series.prices.last())!!, 1e-4f)
        assertEquals(1L to 2L, series.sessionStart to series.sessionEnd)
    }

    @Test fun recentCurvesAreReusedUntilTheyAreOld() = runBlocking<Unit> {
        givenAnswer("VWCE.MI", answer(1000L to 101f))

        provider.load(listOf("VWCE.MI"), WidgetChartRange.ONE_DAY)
        now += 29_000
        provider.load(listOf("VWCE.MI"), WidgetChartRange.ONE_DAY)
        verify(historyProvider, times(1)).fetchDataByRange(any(), any(), any())

        // The widget refreshes every minute, which has to bring new prices.
        now += 31_000
        provider.load(listOf("VWCE.MI"), WidgetChartRange.ONE_DAY)
        verify(historyProvider, times(2)).fetchDataByRange(any(), any(), any())
    }

    @Test fun failedRefreshKeepsTheLastCurve() = runBlocking<Unit> {
        givenAnswer("VWCE.MI", answer(1000L to 101f))
        val loaded = provider.load(listOf("VWCE.MI"), WidgetChartRange.ONE_DAY)
        now += 60_000
        givenAnswer("VWCE.MI", failure())

        assertEquals(loaded, provider.load(listOf("VWCE.MI"), WidgetChartRange.ONE_DAY))
    }

    @Test fun symbolsThatFailAreLeftOut() = runBlocking<Unit> {
        givenAnswer("VWCE.MI", answer(1000L to 101f))
        givenAnswer("GONE", failure())
        givenAnswer("NEW", answer())

        val chart = provider.load(listOf("GONE", "NEW", "VWCE.MI"), WidgetChartRange.ONE_YEAR)

        assertEquals(listOf("VWCE.MI"), chart.series.map { it.symbol })
    }

    @Test fun onlyTheFirstSymbolsAreLoaded() = runBlocking<Unit> {
        val symbols = listOf("A", "B", "C", "D", "E")
        symbols.forEach { givenAnswer(it, answer(1000L to 101f)) }

        val chart = provider.load(symbols, WidgetChartRange.ONE_YEAR)

        assertEquals(symbols.take(WidgetChart.MAX_SERIES), chart.series.map { it.symbol })
    }

    @Test fun longCurvesAreThinnedButKeepTheCurrentPrice() = runBlocking<Unit> {
        val points = (1L..1266L).map { it * 86_400 to it.toFloat() }
        givenAnswer("VWCE.MI", answer(*points.toTypedArray()))

        val prices = provider.load(listOf("VWCE.MI"), WidgetChartRange.FIVE_YEARS).series.single().prices

        assertTrue("${prices.size} points", prices.size in 200..260)
        assertEquals(1266f, prices.last())
        assertEquals(prices.sorted(), prices)
    }

    @Test fun emptyRefreshOnlyKeepsCurvesOfTheSamePeriod() {
        val day = WidgetChart(WidgetChartRange.ONE_DAY, listOf(WidgetChartSeries("A", 1f, listOf(1L), listOf(1f))))
        val emptyDay = WidgetChart(WidgetChartRange.ONE_DAY, emptyList())
        val emptyYear = WidgetChart(WidgetChartRange.ONE_YEAR, emptyList())

        assertEquals(day, emptyDay.orLast(day))
        assertEquals(emptyYear, emptyYear.orLast(day))
        assertEquals(day, (null as WidgetChart?).orLast(day))
    }
}
