package com.github.premnirmal.ticker.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class WidgetChartPlotTest {

    private val rome = ZoneId.of("Europe/Rome")
    private val monday = LocalDate.of(2026, 12, 28)

    private fun at(time: String, day: LocalDate = monday) =
        day.atTime(LocalTime.parse(time)).atZone(rome).toEpochSecond()

    private fun series(
        vararg points: Pair<Long, Float>,
        symbol: String = "VWCE.MI",
        previousClose: Float = 100f,
        session: Pair<Long, Long>? = null,
    ) = WidgetChartSeries(
        symbol = symbol,
        previousClose = previousClose,
        times = points.map { it.first },
        prices = points.map { it.second },
        sessionStart = session?.first,
        sessionEnd = session?.second,
    )

    private fun hour(time: Long) = Instant.ofEpochSecond(time).atZone(rome).hour.toString()

    @Test fun singleSymbolIsPlottedAtItsPriceAgainstThePreviousClose() {
        val plot = WidgetChartPlot(
            WidgetChart(WidgetChartRange.ONE_MONTH, listOf(series(1L to 101f, 2L to 103f)))
        )

        assertFalse(plot.isPercent)
        assertEquals(100.0, plot.baseline!!, 0.0)
        assertEquals(listOf(101.0, 103.0), plot.curves.single().values)
        // The previous close is part of the scale even though no price of the period is that low.
        assertTrue(plot.y(100.0) > 0f)
        assertTrue(plot.y(103.0) < 1f)
    }

    @Test fun severalSymbolsArePlottedAsChangeInPercent() {
        val plot = WidgetChartPlot(
            WidgetChart(
                WidgetChartRange.ONE_MONTH,
                listOf(
                    series(1L to 101f, 2L to 110f),
                    series(1L to 1f, 2L to 3f, symbol = "ENI.MI", previousClose = 2f)
                )
            )
        )

        assertTrue(plot.isPercent)
        assertEquals(0.0, plot.baseline!!, 0.0)
        assertEquals(10.0, plot.curves[0].values.last(), 1e-4)
        assertEquals(listOf(-50.0, 50.0), plot.curves[1].values)
    }

    @Test fun symbolWithoutPreviousCloseIsLeftOutOfAPercentChartWithoutRecoloringTheOthers() {
        val plot = WidgetChartPlot(
            WidgetChart(
                WidgetChartRange.ONE_MONTH,
                listOf(series(1L to 1f, previousClose = 0f), series(1L to 101f, symbol = "ENI.MI"))
            )
        )

        assertEquals(listOf(1), plot.curves.map { it.index })
    }

    @Test fun dayLeavesRoomUntilTheMarketCloses() {
        val session = at("09:00") to at("17:30")
        val plot = WidgetChartPlot(
            WidgetChart(
                WidgetChartRange.ONE_DAY,
                listOf(series(at("09:00") to 101f, at("13:15") to 102f, session = session))
            )
        )

        assertEquals(listOf(0f, 0.5f), plot.curves.single().xs)
    }

    @Test fun lastDaysPricesFillTheChartBeforeTheMarketOpens() {
        val tuesday = monday.plusDays(1)
        val plot = WidgetChartPlot(
            WidgetChart(
                WidgetChartRange.ONE_DAY,
                listOf(
                    series(
                        at("09:00") to 101f,
                        at("17:30") to 102f,
                        session = at("09:00", tuesday) to at("17:30", tuesday),
                    )
                )
            )
        )

        assertEquals(listOf(0f, 1f), plot.curves.single().xs)
    }

    @Test fun daysAreEvenlySpacedAcrossWeekendsAndAlignedBetweenSymbols() {
        val friday = at("09:00", monday.minusDays(3))
        val plot = WidgetChartPlot(
            WidgetChart(
                WidgetChartRange.ONE_MONTH,
                listOf(
                    series(friday to 101f, at("09:00") to 102f, at("09:00", monday.plusDays(1)) to 103f),
                    series(at("09:00") to 5f, symbol = "ENI.MI"),
                )
            )
        )

        assertEquals(listOf(0f, 0.5f, 1f), plot.curves[0].xs)
        assertEquals(listOf(0.5f), plot.curves[1].xs)
    }

    @Test fun dayIsLabeledWithWholeHours() {
        val session = at("09:00") to at("17:30")
        val plot = WidgetChartPlot(
            WidgetChart(WidgetChartRange.ONE_DAY, listOf(series(at("09:05") to 101f, session = session)))
        )

        assertEquals(listOf(12, 15), plot.timeTicks(3, rome, ::hour).map { hour(it.time).toInt() })
        assertEquals(listOf(10, 12, 14, 16), plot.timeTicks(5, rome, ::hour).map { hour(it.time).toInt() })
        assertTrue(plot.timeTicks(0, rome, ::hour).isEmpty())
    }

    @Test fun longPeriodsAreLabeledWhereTheLabelChanges() {
        val days = (0L..90L).map { at("09:00", monday.plusDays(it)) to 100f + it }
        val plot = WidgetChartPlot(WidgetChart(WidgetChartRange.THREE_MONTH, listOf(series(*days.toTypedArray()))))
        val month = { time: Long -> Instant.ofEpochSecond(time).atZone(rome).monthValue.toString() }

        val ticks = plot.timeTicks(4, rome, month)

        assertEquals(listOf("1", "2", "3"), ticks.map { month(it.time) })
        assertEquals(at("09:00", LocalDate.of(2027, 1, 1)), ticks.first().time)
    }

    @Test fun chartWithoutPricesIsEmpty() {
        assertTrue(WidgetChartPlot(WidgetChart(WidgetChartRange.ONE_DAY, emptyList())).isEmpty)
        assertTrue(WidgetChartPlot(WidgetChart(WidgetChartRange.ONE_YEAR, listOf(series()))).isEmpty)
    }

    @Test fun narrowWidgetKeepsTheSelectedPeriod() {
        assertEquals(WidgetChartRange.entries, WidgetChartRange.fitting(10, WidgetChartRange.ONE_DAY))
        assertEquals(
            listOf(WidgetChartRange.ONE_DAY, WidgetChartRange.ONE_MONTH, WidgetChartRange.FIVE_YEARS),
            WidgetChartRange.fitting(3, WidgetChartRange.FIVE_YEARS)
        )
        assertEquals(listOf(WidgetChartRange.MAX), WidgetChartRange.fitting(0, WidgetChartRange.MAX))
    }

    @Test fun unknownPeriodFallsBackToOneDay() {
        assertEquals(WidgetChartRange.ONE_DAY, WidgetChartRange.fromName("gone"))
        assertEquals(WidgetChartRange.ONE_DAY, WidgetChartRange.fromName(null))
        assertEquals(WidgetChartRange.MAX, WidgetChartRange.fromName("MAX"))
    }
}
