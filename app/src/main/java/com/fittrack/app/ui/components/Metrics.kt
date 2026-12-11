package com.fittrack.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.fittrack.app.ui.theme.FitTrack
import com.fittrack.app.ui.theme.NumericBody

/**
 * Prominent number with label and unit, e.g. "Daily target · 2,309 kcal · Estimate". Read as one
 * phrase by screen readers.
 */
@Composable
fun MetricDisplay(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    unit: String? = null,
    caption: String? = null,
    tag: String? = null,
    large: Boolean = true,
) {
    val spoken = listOfNotNull(label, listOfNotNull(value, unit).joinToString(" "), tag, caption).joinToString(", ")
    Column(modifier.clearAndSetSemantics { contentDescription = spoken }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FitTrack.spacing.s)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            tag?.let { InfoTag(it) }
        }
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                value,
                style = if (large) MaterialTheme.typography.displaySmall else MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            unit?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = FitTrack.spacing.xs, bottom = FitTrack.spacing.xs),
                )
            }
        }
        caption?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

data class MacroSegment(val label: String, val kcal: Double, val grams: String, val color: Color)

/**
 * Horizontal stacked bar of the protein / carbohydrate / fat energy split with a text legend, so
 * the information never depends on colour alone. [summary] is read by screen readers.
 */
@Composable
fun MacroSplitBar(segments: List<MacroSegment>, summary: String, modifier: Modifier = Modifier) {
    val total = segments.sumOf { it.kcal }
    Column(modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = summary }, verticalArrangement = Arrangement.spacedBy(FitTrack.spacing.s)) {
        val gap = 2.dp
        val track = MaterialTheme.colorScheme.surfaceContainerHighest
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(12.dp)
                .clip(MaterialTheme.shapes.extraSmall)
                .clearAndSetSemantics { },
        ) {
            drawRoundRect(track, cornerRadius = CornerRadius(4.dp.toPx()))
            if (total > 0.0) {
                var x = 0f
                val gapPx = gap.toPx()
                segments.forEach { seg ->
                    val width = (seg.kcal / total * size.width).toFloat()
                    if (width > 0f) {
                        drawRect(seg.color, topLeft = Offset(x, 0f), size = Size((width - gapPx).coerceAtLeast(0f), size.height))
                    }
                    x += width
                }
            }
        }
        segments.forEach { seg ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clearAndSetSemantics { }) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(seg.color))
                Text(seg.label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = FitTrack.spacing.s).weight(1f))
                Text(seg.grams, style = NumericBody)
                val pct = if (total > 0) seg.kcal / total * 100.0 else 0.0
                Text(
                    "${Math.round(pct)}%",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = FitTrack.spacing.m),
                )
            }
        }
    }
}
