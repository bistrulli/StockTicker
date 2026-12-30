package com.github.premnirmal.ticker.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.TextUnitType
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.CircularProgressIndicator
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.github.premnirmal.ticker.home.HomeActivity
import com.github.premnirmal.ticker.network.data.Quote
import com.github.premnirmal.tickerwidget.R
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/** The [SerializableLayoutType.Chart] layout: one chart with the curves of all symbols. */
@Composable
internal fun ChartContent(
    widgetData: SerializableWidgetState,
    quotes: List<Quote>,
    chart: WidgetChart?,
    header: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val painter = remember(context) { WidgetChartPainter(context) }
    val visibleChart = widgetData.visibleChart(chart, quotes)
    val legend = widgetData.chartLegend(visibleChart, quotes, painter)
    val padding = WidgetChartLayout.PADDING * 2
    val size = LocalSize.current
    val layout = WidgetChartLayout(
        size = DpSize(size.width - padding, size.height - padding),
        lineHeight = (widgetData.fontSize * context.resources.configuration.fontScale * WidgetChartLayout.LINE_HEIGHT).dp,
        legendItems = legend.size,
        hideHeader = widgetData.hideWidgetHeader,
    )
    Column(modifier = GlanceModifier.fillMaxSize()) {
        if (layout.showHeader) {
            Box(
                modifier = GlanceModifier.fillMaxWidth().height(layout.lineHeight),
                contentAlignment = Alignment.CenterStart,
            ) { header() }
        }
        legend.chunked(layout.legendColumns).forEach { items ->
            Row(modifier = GlanceModifier.fillMaxWidth().height(layout.lineHeight)) {
                items.forEach { LegendItem(it, widgetData, GlanceModifier.defaultWeight()) }
            }
        }
        ChartImage(visibleChart, legend, layout.chartSize, painter)
        if (layout.showRanges) {
            RangeSelector(widgetData, layout)
        }
    }
}

@Composable
private fun LegendItem(
    item: WidgetChartLegendItem,
    widgetData: SerializableWidgetState,
    modifier: GlanceModifier,
) {
    val fontSize = TextUnit(widgetData.fontSize, TextUnitType.Sp)
    val textColor = ColorProvider(widgetData.textColor)
    Row(
        modifier = modifier.padding(horizontal = 2.dp).clickable(openApp(listOf(item))),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (item.color != null) {
            Text(
                text = "● ",
                style = TextStyle(color = ColorProvider(Color(item.color)), fontSize = fontSize),
                maxLines = 1,
            )
        }
        Text(
            modifier = GlanceModifier.defaultWeight(),
            text = item.name,
            style = TextStyle(color = textColor, fontSize = fontSize, fontWeight = FontWeight.Medium),
            maxLines = 1,
        )
        if (item.price != null) {
            Text(
                modifier = GlanceModifier.padding(horizontal = 4.dp),
                text = item.price,
                style = TextStyle(color = textColor, fontSize = fontSize),
                maxLines = 1,
            )
        }
        Text(
            modifier = GlanceModifier.padding(horizontal = 2.dp),
            text = item.changeString(),
            style = TextStyle(
                color = ColorProvider(widgetData.getChangeColor(item.change ?: 0f, item.change ?: 0f)),
                fontSize = fontSize,
                fontWeight = if (widgetData.boldText) FontWeight.Bold else FontWeight.Normal,
                textAlign = TextAlign.End,
            ),
            maxLines = 1,
        )
    }
}

@Composable
private fun ChartImage(
    chart: WidgetChart?,
    legend: List<WidgetChartLegendItem>,
    size: DpSize,
    painter: WidgetChartPainter,
) {
    val context = LocalContext.current
    Box(
        modifier = GlanceModifier.fillMaxWidth().height(size.height).clickable(openApp(legend)),
        contentAlignment = Alignment.Center,
    ) {
        when {
            chart == null -> CircularProgressIndicator(
                modifier = GlanceModifier.size(18.dp),
                color = ColorProvider(R.color.text_widget_header),
            )
            chart.series.isEmpty() -> Text(
                text = context.getString(R.string.graph_fetch_failed),
                style = TextStyle(
                    color = ColorProvider(R.color.text_widget_header),
                    fontSize = TextUnit(12f, TextUnitType.Sp),
                    textAlign = TextAlign.Center,
                ),
            )
            else -> Image(
                modifier = GlanceModifier.fillMaxSize(),
                provider = ImageProvider(remember(chart, size) { painter.draw(chart, size) }),
                contentDescription = chart.description(context, legend),
                contentScale = ContentScale.FillBounds,
            )
        }
    }
}

@Composable
private fun RangeSelector(widgetData: SerializableWidgetState, layout: WidgetChartLayout) {
    val context = LocalContext.current
    Row(modifier = GlanceModifier.fillMaxWidth().height(layout.rangesHeight)) {
        WidgetChartRange.fitting(layout.rangeCount, widgetData.chartRange).forEach { range ->
            val selected = range == widgetData.chartRange
            Box(
                modifier = GlanceModifier.defaultWeight().height(layout.rangesHeight)
                    .then(
                        if (selected) {
                            GlanceModifier.background(ImageProvider(R.drawable.widget_chart_range_selected))
                        } else {
                            GlanceModifier
                        }
                    )
                    .clickable(
                        actionRunCallback<SelectChartRangeCallback>(
                            actionParametersOf(SelectChartRangeCallback.RANGE to range.name)
                        )
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = context.getString(range.label),
                    style = TextStyle(
                        color = ColorProvider(widgetData.textColor),
                        fontSize = TextUnit(12f, TextUnitType.Sp),
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        textAlign = TextAlign.Center,
                    ),
                    maxLines = 1,
                )
            }
        }
    }
}

/** Opens the symbol if there is only one, otherwise the app. */
private fun openApp(items: List<WidgetChartLegendItem>) = actionStartActivity<HomeActivity>(
    items.singleOrNull()?.let {
        actionParametersOf(ActionParameters.Key<String>(HomeActivity.EXTRA_SYMBOL) to it.symbol)
    } ?: actionParametersOf()
)

internal fun WidgetChart.description(context: Context, legend: List<WidgetChartLegendItem>): String =
    "${context.getString(range.label)}: " + legend.joinToString { "${it.name} ${it.changeString()}" }

/** Shows the period that was tapped on the widget. */
class SelectChartRangeCallback : ActionCallback, KoinComponent {
    private val widgetDataProvider: WidgetDataProvider by inject()

    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters
    ) {
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(glanceId)
        widgetDataProvider.dataForWidgetId(appWidgetId)
            .setChartRange(WidgetChartRange.fromName(parameters[RANGE]))
            ?.join()
    }

    companion object {
        val RANGE = ActionParameters.Key<String>("chart_range")
    }
}
