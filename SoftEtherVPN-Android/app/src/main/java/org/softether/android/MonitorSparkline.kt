package org.softether.android

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// One latency sample on the history plot. A null RTT is a probe that produced no
// number (down, timed out, or switched off): the line breaks there instead of
// drawing an invented value.
data class SparkPoint(val at: Long, val rttMs: Float?)

// Latency history for one host, drawn straight onto a Compose Canvas: a line per
// contiguous run of samples, a faint scale grid, and the newest sample marked.
// The axis starts at zero so two hosts' plots stay comparable at a glance.
// Nothing here needs a chart library, and the caller decides what to show when
// there is no history at all (this helper draws nothing in that case).
// The canvas carries a spoken summary, because the plot is the only place the
// history appears and a screen reader cannot sample it.
@Composable
fun LatencySparkline(
    points: List<SparkPoint>,
    modifier: Modifier = Modifier,
    height: Dp = 96.dp,
    lineColor: Color = MaterialTheme.colorScheme.primary,
    gridColor: Color = MaterialTheme.colorScheme.outlineVariant,
    description: String = "Latency history",
) {
    val values = points.mapNotNull { it.rttMs }
    val slowest = values.maxOrNull()
    val spoken = if (values.isEmpty()) {
        description + ": no samples"
    } else {
        description + ": " + values.size + " samples, fastest " +
            values.minOrNull()!!.toInt() + " ms, slowest " + slowest!!.toInt() + " ms"
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .semantics { contentDescription = spoken },
    ) {
        val plotW = size.width
        val plotH = size.height
        if (plotW <= 0f || plotH <= 0f) return@Canvas

        val pad = 3.dp.toPx()
        val top = (slowest ?: 1f).coerceAtLeast(1f)

        fun xAt(i: Int): Float =
            if (points.size <= 1) pad
            else pad + (plotW - 2 * pad) * (i.toFloat() / (points.size - 1).toFloat())

        fun yAt(v: Float): Float =
            plotH - pad - (plotH - 2 * pad) * (v / top).coerceIn(0f, 1f)

        // no axis labels: four grid lines carry the "0 .. slowest" scale
        val gridStroke = 1.dp.toPx()
        for (i in 0..3) {
            val y = pad + (plotH - 2 * pad) * (i / 3f)
            drawLine(gridColor, Offset(0f, y), Offset(plotW, y), strokeWidth = gridStroke)
        }

        val stroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
        var path: Path? = null
        var newest: Offset? = null

        points.forEachIndexed { i, p ->
            val v = p.rttMs
            if (v == null) {
                path?.let { drawPath(it, lineColor, style = stroke) }
                path = null
                return@forEachIndexed
            }
            val o = Offset(xAt(i), yAt(v))
            val current = path
            if (current == null) {
                path = Path().apply { moveTo(o.x, o.y) }
            } else {
                current.lineTo(o.x, o.y)
            }
            newest = o
        }
        path?.let { drawPath(it, lineColor, style = stroke) }

        // the last sample stays visible even when it is the only one
        newest?.let { drawCircle(lineColor, radius = 2.5.dp.toPx(), center = it) }

        // a scatter of single samples (every other probe failed) has no line at
        // all: mark those points so the plot is not blank
        if (values.size == 1) {
            points.forEachIndexed { i, p ->
                val v = p.rttMs ?: return@forEachIndexed
                drawCircle(lineColor, radius = 2.dp.toPx(), center = Offset(xAt(i), yAt(v)))
            }
        }
    }
}
