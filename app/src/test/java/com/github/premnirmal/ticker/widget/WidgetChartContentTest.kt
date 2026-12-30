package com.github.premnirmal.ticker.widget

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.ExperimentalGlanceRemoteViewsApi
import androidx.glance.appwidget.GlanceRemoteViews
import androidx.test.core.app.ApplicationProvider
import com.github.premnirmal.ticker.TestApplication
import com.github.premnirmal.ticker.network.data.Quote
import com.github.premnirmal.tickerwidget.R
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Composes the widget the way a launcher shows it. */
@OptIn(ExperimentalGlanceRemoteViewsApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApplication::class, sdk = [33])
class WidgetChartContentTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    private val chart = WidgetChart(
        range = WidgetChartRange.ONE_DAY,
        series = listOf(series("VWCE.MI", 101f), series("ENI.MI", 98f)),
    )

    private fun series(symbol: String, last: Float) =
        WidgetChartSeries(symbol, previousClose = 100f, times = listOf(0L, 3600L), prices = listOf(100f, last))

    private fun state(layoutType: SerializableLayoutType = SerializableLayoutType.Chart) = SerializableWidgetState(
        layoutType = layoutType,
        backgroundResource = R.drawable.transparent_widget_bg,
        positiveTextColor = R.color.text_widget_positive,
        negativeTextColor = R.color.text_widget_negative,
        textColor = R.color.widget_text,
    )

    private fun show(
        chart: WidgetChart?,
        symbols: List<String>,
        state: SerializableWidgetState = state(),
        size: DpSize = DpSize(320.dp, 200.dp),
    ): List<View> {
        val quotes = symbols.map { Quote(symbol = it, lastTradePrice = 172.7f) }
        val remoteViews = runBlocking {
            GlanceRemoteViews().compose(context, size) { GlanceWidget(state, quotes, chart) }.remoteViews
        }
        return remoteViews.apply(context, FrameLayout(context)).descendants()
    }

    private fun View.descendants(): List<View> {
        val children = if (this is ViewGroup) (0 until childCount).map { getChildAt(it) } else emptyList()
        return listOf(this) + children.flatMap { it.descendants() }
    }

    private fun List<View>.texts() = filterIsInstance<TextView>().map { it.text.toString() }

    private fun List<View>.chartDescription() =
        filterIsInstance<ImageView>().mapNotNull { it.contentDescription?.toString() }.singleOrNull { it.isNotEmpty() }

    @Test fun singleSymbolShowsPriceChangeAndEveryPeriod() {
        val views = show(chart.copy(series = chart.series.take(1)), listOf("VWCE.MI"))

        val texts = views.texts()
        assertTrue("$texts", texts.containsAll(listOf("VWCE.MI", "172.70", "+1.00%")))
        assertTrue("$texts", texts.containsAll(WidgetChartRange.entries.map { context.getString(it.label) }))
        assertEquals("1D: VWCE.MI +1.00%", views.chartDescription())
    }

    @Test fun severalSymbolsShareOneChartAndAreNamedWithTheirColor() {
        val views = show(chart, listOf("VWCE.MI", "ENI.MI"))

        val texts = views.texts()
        assertEquals(2, texts.count { it.startsWith("●") })
        assertTrue("$texts", texts.containsAll(listOf("VWCE.MI", "+1.00%", "ENI.MI", "-2.00%")))
        assertEquals("1D: VWCE.MI +1.00%, ENI.MI -2.00%", views.chartDescription())
    }

    @Test fun curvesOfThePreviousPeriodAreNotShownAsTheSelectedOne() {
        val views = show(chart, listOf("VWCE.MI"), state().copy(chartRange = WidgetChartRange.ONE_YEAR))

        assertEquals(null, views.chartDescription())
        assertFalse(views.texts().contains("+1.00%"))
    }

    @Test fun failureToLoadIsReported() {
        val views = show(WidgetChart(WidgetChartRange.ONE_DAY, emptyList()), listOf("VWCE.MI"))

        assertTrue(views.texts().contains(context.getString(R.string.graph_fetch_failed)))
    }

    @Test fun smallestWidgetStillShowsAChart() {
        val views = show(chart, listOf("VWCE.MI"), size = DpSize(100.dp, 50.dp))

        assertEquals("1D: VWCE.MI +1.00%", views.chartDescription())
    }

    @Test fun otherLayoutsIgnoreTheChart() {
        SerializableLayoutType.entries.minus(SerializableLayoutType.Chart).forEach { layoutType ->
            val views = show(chart, listOf("VWCE.MI"), state(layoutType))

            assertEquals("$layoutType", null, views.chartDescription())
            assertFalse("$layoutType", views.texts().contains("Max"))
        }
    }
}
