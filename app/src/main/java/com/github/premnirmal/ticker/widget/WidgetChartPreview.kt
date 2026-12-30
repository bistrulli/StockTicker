package com.github.premnirmal.ticker.widget

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.premnirmal.ticker.network.data.Quote
import com.github.premnirmal.tickerwidget.R

private val SELECTED_RANGE_COLOR = Color(0x33808080)

/** The in-app counterpart of [ChartContent]. */
@Composable
internal fun ChartPreview(
    widgetData: SerializableWidgetState,
    quotes: List<Quote>,
    chart: WidgetChart?,
    onRangeClick: (WidgetChartRange) -> Unit,
    header: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val painter = remember(context) { WidgetChartPainter(context) }
    val visibleChart = widgetData.visibleChart(chart, quotes)
    val legend = widgetData.chartLegend(visibleChart, quotes, painter)
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val layout = WidgetChartLayout(
            size = DpSize(maxWidth, maxHeight),
            lineHeight = (widgetData.fontSize * LocalDensity.current.fontScale * WidgetChartLayout.LINE_HEIGHT).dp,
            legendItems = legend.size,
            hideHeader = widgetData.hideWidgetHeader,
        )
        Column {
            if (layout.showHeader) {
                Box(Modifier.height(layout.lineHeight), Alignment.CenterStart) { header() }
            }
            legend.chunked(layout.legendColumns).forEach { items ->
                Row(Modifier.fillMaxWidth().height(layout.lineHeight)) {
                    items.forEach { LegendItem(it, widgetData, Modifier.weight(1f)) }
                }
            }
            Box(Modifier.fillMaxWidth().height(layout.chartSize.height), Alignment.Center) {
                when {
                    visibleChart == null -> CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        color = colorResource(R.color.text_widget_header),
                    )
                    visibleChart.series.isEmpty() -> Text(
                        text = stringResource(R.string.graph_fetch_failed),
                        style = TextStyle(color = colorResource(R.color.text_widget_header), fontSize = 12.sp),
                    )
                    else -> Image(
                        modifier = Modifier.fillMaxSize(),
                        bitmap = remember(visibleChart, layout.chartSize) {
                            painter.draw(visibleChart, layout.chartSize).asImageBitmap()
                        },
                        contentDescription = visibleChart.description(context, legend),
                        contentScale = ContentScale.FillBounds,
                    )
                }
            }
            if (layout.showRanges) {
                RangeSelector(widgetData, layout, onRangeClick)
            }
        }
    }
}

@Composable
private fun LegendItem(item: WidgetChartLegendItem, widgetData: SerializableWidgetState, modifier: Modifier) {
    val style = TextStyle(color = colorResource(widgetData.textColor), fontSize = widgetData.fontSize.sp)
    Row(
        modifier = modifier.padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (item.color != null) {
            Text(text = "● ", style = style.copy(color = Color(item.color)), maxLines = 1)
        }
        Text(
            modifier = Modifier.weight(1f),
            text = item.name,
            style = style.copy(fontWeight = FontWeight.Medium),
            maxLines = 1,
        )
        if (item.price != null) {
            Text(modifier = Modifier.padding(horizontal = 4.dp), text = item.price, style = style, maxLines = 1)
        }
        Text(
            modifier = Modifier.padding(horizontal = 2.dp),
            text = item.changeString(),
            style = style.copy(
                color = colorResource(widgetData.getChangeColor(item.change ?: 0f, item.change ?: 0f)),
                fontWeight = if (widgetData.boldText) FontWeight.Bold else FontWeight.Normal,
            ),
            maxLines = 1,
        )
    }
}

@Composable
private fun RangeSelector(
    widgetData: SerializableWidgetState,
    layout: WidgetChartLayout,
    onRangeClick: (WidgetChartRange) -> Unit,
) {
    Row(Modifier.fillMaxWidth().height(layout.rangesHeight)) {
        WidgetChartRange.fitting(layout.rangeCount, widgetData.chartRange).forEach { range ->
            val selected = range == widgetData.chartRange
            Box(
                modifier = Modifier.weight(1f).height(layout.rangesHeight)
                    .background(
                        color = if (selected) SELECTED_RANGE_COLOR else Color.Transparent,
                        shape = RoundedCornerShape(8.dp),
                    )
                    .clickable { onRangeClick(range) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(range.label),
                    style = TextStyle(
                        color = colorResource(widgetData.textColor),
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                    ),
                    maxLines = 1,
                )
            }
        }
    }
}
