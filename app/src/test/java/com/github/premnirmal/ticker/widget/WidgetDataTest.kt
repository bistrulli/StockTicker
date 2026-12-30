package com.github.premnirmal.ticker.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.github.premnirmal.ticker.AppPreferences
import com.github.premnirmal.ticker.FakePreferenceStore
import com.github.premnirmal.ticker.TestApplication
import com.github.premnirmal.ticker.model.AlarmScheduler
import com.github.premnirmal.ticker.model.StocksProvider
import com.github.premnirmal.ticker.network.data.Quote
import com.github.premnirmal.tickerwidget.R
import com.nhaarman.mockitokotlin2.any
import com.nhaarman.mockitokotlin2.doAnswer
import com.nhaarman.mockitokotlin2.mock
import com.nhaarman.mockitokotlin2.never
import com.nhaarman.mockitokotlin2.verify
import com.nhaarman.mockitokotlin2.verifyBlocking
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The watchlist grid is keyed by symbol, so a duplicate ticker in a widget's list crashes it. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApplication::class, sdk = [33])
class WidgetDataTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    private val chartProvider = mock<WidgetChartProvider> {
        onBlocking { load(any(), any()) } doAnswer { chartOf(it.getArgument(0), it.getArgument(1)) }
    }
    private val stocksProvider = mock<StocksProvider> {
        on { getStock(any()) } doAnswer { Quote(symbol = it.getArgument(0)) }
    }

    private fun chartOf(symbols: List<String>, range: WidgetChartRange) =
        WidgetChart(range, symbols.map { WidgetChartSeries(it, 1f, listOf(1L), listOf(2f)) })

    @Before fun setUp() {
        startKoin {
            modules(
                module {
                    single<Context> { context }
                    single { stocksProvider }
                    single { AppPreferences(FakePreferenceStore()) }
                    single { mock<WidgetDataProvider>() }
                    single { chartProvider }
                    single { mock<AlarmScheduler>() }
                    single { CoroutineScope(UnconfinedTestDispatcher()) }
                }
            )
        }
    }

    @After fun tearDown() {
        stopKoin()
    }

    private fun widgetData() = WidgetData(0, AppWidgetManager.INVALID_APPWIDGET_ID)

    private fun WidgetData.symbols() = stocks.value.map { it.symbol }

    @Test fun addTickersIgnoresDuplicatesWithinTheAddedList() {
        val widgetData = widgetData()

        widgetData.addTickers(listOf("AAPL", "MSFT", "AAPL"))
        widgetData.addTickers(listOf("GOOG", "MSFT", "GOOG"))

        assertEquals(listOf("AAPL", "MSFT", "GOOG"), widgetData.symbols())
    }

    @Test fun duplicatesInSavedListAreRemovedOnLoad() {
        context.getSharedPreferences(
            "stocks_widget_${AppWidgetManager.INVALID_APPWIDGET_ID}",
            Context.MODE_PRIVATE
        ).edit().putString(AppPreferences.SORTED_STOCK_LIST, "AAPL,MSFT,AAPL").commit()

        assertEquals(listOf("AAPL", "MSFT"), widgetData().symbols())
    }

    @Test fun otherLayoutsNeitherLoadChartsNorChangeTheRefreshSchedule() {
        val widgetData = widgetData()
        widgetData.addTickers(listOf("VWCE.MI"))

        (0..3).forEach { widgetData.setLayoutPref(it) }

        assertNull(widgetData.reloadChart())
        assertNull(widgetData.chart.value)
        verifyBlocking(chartProvider, never()) { load(any(), any()) }
        verify(stocksProvider, never()).scheduleUpdate(any())
    }

    @Test fun selectingTheChartLayoutLoadsTheChartAndReschedules() {
        val widgetData = widgetData()
        widgetData.addTickers(listOf("VWCE.MI"))

        widgetData.setLayoutPref(4)

        assertEquals(IWidgetData.LayoutType.Chart, widgetData.layoutType)
        assertEquals(chartOf(listOf("VWCE.MI"), WidgetChartRange.ONE_DAY), widgetData.chart.value)
        verify(stocksProvider).scheduleUpdate(any())
    }

    @Test fun selectedPeriodIsShownAndRemembered() {
        val widgetData = widgetData()
        widgetData.addTickers(listOf("VWCE.MI"))
        widgetData.setLayoutPref(4)

        widgetData.setChartRange(WidgetChartRange.ONE_YEAR)

        assertEquals(WidgetChartRange.ONE_YEAR, widgetData.data.value.chartRange)
        assertEquals(WidgetChartRange.ONE_YEAR, widgetData.chart.value?.range)
        assertEquals(WidgetChartRange.ONE_YEAR, widgetData().chartRange())
    }

    @Test fun chartFollowsTheTickers() {
        val widgetData = widgetData()
        widgetData.setLayoutPref(4)

        widgetData.addTickers(listOf("VWCE.MI", "ENI.MI"))
        assertEquals(listOf("VWCE.MI", "ENI.MI"), widgetData.chart.value?.series?.map { it.symbol })

        widgetData.removeStock("VWCE.MI")
        assertEquals(listOf("ENI.MI"), widgetData.chart.value?.series?.map { it.symbol })
    }

    @Test fun everyLanguageNamesEveryLayout() {
        listOf("en", "de", "es", "fr", "it", "ja", "pt-rBR", "ru").forEach { language ->
            RuntimeEnvironment.setQualifiers(language)
            val names = context.resources.getStringArray(R.array.layout_types)
            assertEquals(language, IWidgetData.LayoutType.entries.size, names.size)
        }
        IWidgetData.LayoutType.entries.forEach { assertEquals(it, IWidgetData.LayoutType.fromInt(it.ordinal)) }
    }
}
