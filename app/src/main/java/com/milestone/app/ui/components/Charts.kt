package com.milestone.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.milestone.app.ui.theme.LabelMedium
import com.milestone.app.ui.theme.LabelSmall
import com.milestone.app.ui.theme.OnSurface
import com.milestone.app.ui.theme.OnSurfaceVariant
import com.milestone.app.ui.theme.OutlineText
import com.milestone.app.ui.theme.OutlineVariant
import com.milestone.app.ui.theme.Primary
import com.milestone.app.ui.theme.SurfaceContainerHigh
import com.milestone.app.util.formatMinutes

/**
 * Small Canvas charts shared by the Progress screen and the "Why?" sheets.
 *
 * They are deliberately plain: no chart library, no animation state and no interaction, so they can
 * be dropped into a scrolling screen or a bottom sheet without extra wiring. Every chart carries a
 * spoken summary through [contentDescription], because a drawing on a Canvas is invisible to TalkBack.
 */

/** One slice of a [StackedShareBar] / [ShareLegend]. */
data class SharePart(val label: String, val minutes: Int, val color: Color)

/** Horizontal 100% bar: each subject's share of the studied time in one line. */
@Composable
fun StackedShareBar(parts: List<SharePart>, modifier: Modifier = Modifier) {
    val total = parts.sumOf { it.minutes }.coerceAtLeast(1)
    Row(
        modifier.fillMaxWidth().height(14.dp).clip(RoundedCornerShape(7.dp)).background(SurfaceContainerHigh)
            .semantics {
                contentDescription = "Share of study time: " + parts.filter { it.minutes > 0 }.joinToString {
                    "${it.label} ${it.minutes * 100 / total} percent"
                }
            },
    ) {
        // Weights, not fractions: inside a Row a fraction would be taken of the *remaining* width,
        // so each segment after the first would come out too small and leave a grey tail.
        parts.filter { it.minutes > 0 }.forEach { p ->
            Box(Modifier.weight(p.minutes.toFloat()).fillMaxHeight().background(p.color))
        }
    }
}

/** The rows under a [StackedShareBar]: colour dot, name, time and percentage. */
@Composable
fun ShareLegend(parts: List<SharePart>, modifier: Modifier = Modifier) {
    val total = parts.sumOf { it.minutes }.coerceAtLeast(1)
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        parts.forEach { p ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(p.color))
                Text(p.label, style = LabelMedium, color = OnSurface, modifier = Modifier.weight(1f))
                Text(formatMinutes(p.minutes), style = LabelMedium, color = OnSurface)
                Text("${p.minutes * 100 / total}%", style = LabelSmall, color = OnSurfaceVariant,
                    modifier = Modifier.width(38.dp), textAlign = androidx.compose.ui.text.style.TextAlign.End)
            }
        }
    }
}

/**
 * Vertical bars with a label under each one (weekdays, parts of the day).
 * The tallest bar is drawn in [color], the rest in a muted tint, so the pattern is readable at a glance.
 */
@Composable
fun CategoryBars(
    values: List<Int>,
    labels: List<String>,
    modifier: Modifier = Modifier,
    color: Color = Primary,
    description: String = "",
) {
    val max = (values.maxOrNull() ?: 0).coerceAtLeast(1)
    val best = values.indices.maxByOrNull { values[it] }?.takeIf { values[it] > 0 }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            Modifier.fillMaxWidth().height(96.dp).semantics { contentDescription = description },
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            values.forEachIndexed { i, v ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        Modifier.fillMaxWidth()
                            // A bar is never fully flat: an empty day keeps a 4dp stub so the grid stays readable.
                            .height((4 + 88f * v / max).dp)
                            .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp, bottomStart = 2.dp, bottomEnd = 2.dp))
                            .background(if (i == best) color else color.copy(alpha = 0.22f)),
                    )
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            labels.forEach { l ->
                Text(l, style = LabelSmall, color = OutlineText, modifier = Modifier.weight(1f),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center, maxLines = 1)
            }
        }
    }
}

/**
 * The weekly forecast as a picture: cumulative minutes from Monday to today as a solid line, the
 * model's projection to Sunday as a dashed line, and the weekly goal as a horizontal marker.
 *
 * @param daily minutes for Monday..Sunday (days after today are 0)
 * @param dayIndex 0 = Monday … 6 = Sunday
 */
@Composable
fun ForecastChart(
    daily: List<Int>,
    dayIndex: Int,
    predictedTotal: Int,
    goal: Int,
    modifier: Modifier = Modifier,
    lineColor: Color = Primary,
    onDark: Boolean = false,
) {
    val cumulative = daily.runningFold(0) { acc, m -> acc + m }.drop(1)      // 7 values, Mon..Sun
    val soFar = cumulative.getOrElse(dayIndex) { 0 }
    val top = maxOf(goal, predictedTotal, cumulative.maxOrNull() ?: 0, 60) * 1.1f
    val grid = if (onDark) Color.White.copy(alpha = 0.18f) else OutlineVariant
    val labelColor = if (onDark) Color.White.copy(alpha = 0.7f) else OutlineText
    val days = listOf("M", "T", "W", "T", "F", "S", "S")

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Canvas(
            Modifier.fillMaxWidth().height(104.dp).semantics {
                contentDescription = "Forecast chart. ${formatMinutes(soFar)} studied so far this week, " +
                    "about ${formatMinutes(predictedTotal)} expected by Sunday" +
                    if (goal > 0) ", weekly goal ${formatMinutes(goal)}." else "."
            },
        ) {
            val h = size.height
            val w = size.width
            fun x(i: Int) = w * i / 6f
            fun y(v: Int) = h - 6.dp.toPx() - (h - 12.dp.toPx()) * (v / top)

            if (goal > 0) {
                val gy = y(goal)
                drawLine(grid, Offset(0f, gy), Offset(w, gy), 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)))
            }
            // Solid: what actually happened, Monday to today.
            val done = Path()
            for (i in 0..dayIndex) {
                val px = x(i); val py = y(cumulative[i])
                if (i == 0) done.moveTo(px, py) else done.lineTo(px, py)
            }
            drawPath(done, lineColor, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            // Dashed: the straight run from today's total to the predicted Sunday total.
            if (dayIndex < 6) {
                val forecast = Path().apply {
                    moveTo(x(dayIndex), y(soFar))
                    lineTo(x(6), y(maxOf(predictedTotal, soFar)))
                }
                drawPath(forecast, lineColor.copy(alpha = 0.55f),
                    style = Stroke(2.dp.toPx(), cap = StrokeCap.Round,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f))))
                drawCircle(lineColor.copy(alpha = 0.35f), 5.dp.toPx(), Offset(x(6), y(maxOf(predictedTotal, soFar))))
            }
            drawCircle(lineColor, 4.dp.toPx(), Offset(x(dayIndex), y(soFar)))
        }
        Row(Modifier.fillMaxWidth()) {
            days.forEachIndexed { i, d ->
                Text(d, style = LabelSmall, color = if (i == dayIndex) lineColor else labelColor,
                    modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
    }
}

/** One row of [RankedBars]: a label, a 0–1 value and the text printed on the right. */
data class RankedBar(val label: String, val fraction: Float, val value: String, val color: Color)

/** Horizontal bars used for model output that is ranked (need per subject, probabilities). */
@Composable
fun RankedBars(bars: List<RankedBar>, modifier: Modifier = Modifier, description: String = "") {
    Column(modifier.fillMaxWidth().semantics { if (description.isNotEmpty()) contentDescription = description },
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        bars.forEach { b ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(b.label, style = LabelMedium, color = OnSurface, modifier = Modifier.weight(1f))
                    Text(b.value, style = LabelSmall, color = OnSurfaceVariant)
                }
                Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(SurfaceContainerHigh)) {
                    Box(Modifier.fillMaxWidth(b.fraction.coerceIn(0f, 1f)).height(8.dp)
                        .clip(RoundedCornerShape(4.dp)).background(b.color))
                }
            }
        }
    }
}

/**
 * Distribution of past session lengths in 15-minute buckets, with the suggested length marked.
 * This is what makes the duration model's answer checkable: the student sees the shape of their
 * own sessions and where the suggestion sits in it.
 */
@Composable
fun DurationHistogram(minutes: List<Int>, suggested: Int, modifier: Modifier = Modifier) {
    if (minutes.isEmpty()) return
    val bucket = 15
    val maxMinutes = maxOf(minutes.max(), suggested)
    val buckets = (maxMinutes / bucket) + 1
    val counts = IntArray(buckets)
    minutes.forEach { counts[(it / bucket).coerceIn(0, buckets - 1)]++ }
    val maxCount = counts.max().coerceAtLeast(1)
    val suggestedBucket = (suggested / bucket).coerceIn(0, buckets - 1)

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(
            Modifier.fillMaxWidth().height(80.dp).semantics {
                contentDescription = "Your past session lengths. The suggestion of " +
                    "${formatMinutes(suggested)} sits in the ${suggestedBucket * bucket} to " +
                    "${(suggestedBucket + 1) * bucket} minute group."
            },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val gap = 3.dp.toPx()
                val barW = (size.width - gap * (buckets - 1)) / buckets
                counts.forEachIndexed { i, c ->
                    val barH = if (c == 0) 2.dp.toPx() else (size.height - 2.dp.toPx()) * c / maxCount
                    drawRoundRect(
                        color = if (i == suggestedBucket) Primary else Primary.copy(alpha = 0.25f),
                        topLeft = Offset(i * (barW + gap), size.height - barH),
                        size = Size(barW, barH),
                        cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                    )
                }
            }
        }
        Row(Modifier.fillMaxWidth()) {
            Text("0m", style = LabelSmall, color = OutlineText, modifier = Modifier.weight(1f))
            Text("suggested ${formatMinutes(suggested)}", style = LabelSmall, color = Primary)
            Text("${buckets * bucket}m", style = LabelSmall, color = OutlineText, modifier = Modifier.weight(1f),
                textAlign = androidx.compose.ui.text.style.TextAlign.End)
        }
    }
}

/** Compact "x of y" meter used by the insight tiles (consistency, goal weeks). */
@Composable
fun MeterRow(label: String, value: String, fraction: Float, color: Color = Primary, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(vertical = 2.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = LabelMedium, color = OnSurfaceVariant, modifier = Modifier.weight(1f))
            Text(value, style = LabelMedium, color = OnSurface)
        }
        Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(SurfaceContainerHigh)) {
            Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(8.dp).clip(RoundedCornerShape(4.dp)).background(color))
        }
    }
}
