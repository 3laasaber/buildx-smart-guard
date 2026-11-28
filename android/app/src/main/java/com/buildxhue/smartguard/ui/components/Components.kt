package com.buildxhue.smartguard.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.buildxhue.smartguard.R
import com.buildxhue.smartguard.core.alarm.DisplayState
import com.buildxhue.smartguard.ui.icons.SgIcons
import com.buildxhue.smartguard.ui.theme.NumberStyle
import com.buildxhue.smartguard.ui.theme.Sg

@Composable
fun stateColor(s: DisplayState): Color = when (s) {
    DisplayState.NORMAL -> Sg.colors.normal
    DisplayState.WARMUP, DisplayState.WARNING, DisplayState.SENSOR_ERROR -> Sg.colors.warning
    DisplayState.DANGER -> Sg.colors.danger
    DisplayState.CRITICAL -> Sg.colors.critical
    DisplayState.STALE, DisplayState.CONNECTING, DisplayState.DISCONNECTED -> Sg.colors.neutral
}

@Composable
fun severityColor(sev: Int): Color = when (sev) {
    3 -> Sg.colors.critical; 2 -> Sg.colors.danger; 1 -> Sg.colors.warning; else -> Sg.colors.normal
}

@Composable
fun SgCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, padding: Dp = 16.dp, content: @Composable () -> Unit) {
    Surface(
        modifier = modifier.fillMaxWidth().let { if (onClick != null) it.clip(MaterialTheme.shapes.large).clickable(onClick = onClick) else it },
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
    ) { Box(Modifier.padding(padding)) { content() } }
}

@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(top = 20.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text.uppercase(), style = MaterialTheme.typography.labelMedium, color = Sg.colors.textMuted, modifier = Modifier.weight(1f))
        action?.invoke()
    }
}

/** The large state banner. CRITICAL pulses; it never shows NORMAL unless the evaluator decided so. */
@Composable
fun StatusBanner(state: DisplayState, title: String, subtitle: String, modifier: Modifier = Modifier) {
    val target = stateColor(state)
    val color by animateColorAsState(target, tween(400), label = "banner")
    val pulse = rememberInfiniteTransition(label = "pulse")
    val a by pulse.animateFloat(1f, if (state == DisplayState.CRITICAL) 0.55f else 1f,
        infiniteRepeatable(tween(650), RepeatMode.Reverse), label = "a")
    val onColor = if (state == DisplayState.DANGER || state == DisplayState.CRITICAL) Color.White else Sg.colors.onStatus
    Surface(modifier.fillMaxWidth().semantics { contentDescription = "$title. $subtitle" }, shape = MaterialTheme.shapes.large, color = color.copy(alpha = a)) {
        Row(Modifier.padding(horizontal = 20.dp, vertical = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (state == DisplayState.NORMAL) SgIcons.Shield else SgIcons.Alert, null, tint = onColor, modifier = Modifier.size(34.dp))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.headlineSmall, color = onColor, fontWeight = FontWeight.Bold)
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = onColor.copy(alpha = 0.85f))
            }
        }
    }
}

@Composable
fun MetricTile(
    label: String, value: String, unit: String, icon: ImageVector, modifier: Modifier = Modifier,
    accent: Color = MaterialTheme.colorScheme.onSurface, caption: String? = null, dimmed: Boolean = false,
) {
    SgCard(modifier, padding = 14.dp) {
        Column(Modifier.alpha(if (dimmed) 0.55f else 1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, tint = accent, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(label, style = MaterialTheme.typography.labelMedium, color = Sg.colors.textMuted)
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(value, style = NumberStyle, color = accent)
                if (unit.isNotEmpty()) Text(" $unit", style = MaterialTheme.typography.titleSmall, color = Sg.colors.textMuted, modifier = Modifier.padding(bottom = 5.dp))
            }
            if (caption != null) Text(caption, style = MaterialTheme.typography.bodySmall, color = Sg.colors.textMuted)
        }
    }
}

@Composable
fun Pill(text: String, color: Color, modifier: Modifier = Modifier) {
    Box(modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.16f)).padding(horizontal = 10.dp, vertical = 4.dp)) {
        Text(text, style = MaterialTheme.typography.labelMedium, color = color)
    }
}

@Composable
fun Dot(color: Color, size: Dp = 8.dp) { Box(Modifier.size(size).clip(CircleShape).background(color)) }

@Composable
fun KeyValue(key: String, value: String, valueColor: Color = MaterialTheme.colorScheme.onSurface) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Text(key, style = MaterialTheme.typography.bodyMedium, color = Sg.colors.textMuted, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium, color = valueColor, textAlign = TextAlign.End)
    }
}

/** Persistent label shown on every screen while demo data is displayed. */
@Composable
fun DemoBanner() {
    Surface(color = Sg.colors.warning, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.demo_banner), color = Sg.colors.onStatus, style = MaterialTheme.typography.labelLarge,
            textAlign = TextAlign.Center, modifier = Modifier.padding(vertical = 6.dp, horizontal = 12.dp))
    }
}

@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, loading: Boolean = false) {
    Button(onClick, modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = enabled && !loading, shape = MaterialTheme.shapes.medium,
        contentPadding = PaddingValues(horizontal = 20.dp)) {
        if (loading) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
        else Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    OutlinedButton(onClick, modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = enabled, shape = MaterialTheme.shapes.medium) {
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
fun DangerButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Button(onClick, modifier.fillMaxWidth().heightIn(min = 52.dp), shape = MaterialTheme.shapes.medium,
        colors = ButtonDefaults.buttonColors(containerColor = Sg.colors.danger, contentColor = Color.White)) {
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
fun TopBar(title: String, onBack: (() -> Unit)? = null, actions: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) IconButton(onBack) { Icon(SgIcons.Back, stringResource(R.string.back)) } else Spacer(Modifier.width(12.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f).padding(horizontal = 4.dp), maxLines = 1)
        actions()
    }
}

@Composable
fun EmptyState(icon: ImageVector, title: String, body: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Column(modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(72.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = Sg.colors.textMuted, modifier = Modifier.size(32.dp))
        }
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(body, style = MaterialTheme.typography.bodyMedium, color = Sg.colors.textMuted, textAlign = TextAlign.Center)
        if (action != null) { Spacer(Modifier.height(20.dp)); action() }
    }
}

@Composable
fun LoadingState(text: String) {
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        CircularProgressIndicator()
        Spacer(Modifier.height(12.dp))
        Text(text, color = Sg.colors.textMuted)
    }
}

@Composable
fun InlineNotice(text: String, color: Color = Sg.colors.warning, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(color.copy(alpha = 0.12f)).padding(12.dp), verticalAlignment = Alignment.Top) {
        Icon(SgIcons.Alert, null, tint = color, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
    }
}

/** A threshold line drawn on a chart. */
data class Threshold(val value: Float, val color: Color)

/**
 * Lightweight line chart (no chart library). Gaps (null values) break the line instead of drawing zeros.
 * Drag horizontally to inspect a value. Respects RTL by mirroring time direction.
 */
@Composable
fun LineChart(
    values: List<Float?>,
    color: Color,
    modifier: Modifier = Modifier,
    thresholds: List<Threshold> = emptyList(),
    minY: Float? = null,
    maxY: Float? = null,
    height: Dp = 160.dp,
    labelFor: (Int) -> String = { "" },
) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    var touchX by remember { mutableStateOf<Float?>(null) }
    val muted = Sg.colors.textMuted
    val grid = Sg.colors.divider
    val valid = values.filterNotNull()
    if (valid.isEmpty()) {
        Box(modifier.fillMaxWidth().height(height), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.chart_no_data), color = muted, style = MaterialTheme.typography.bodySmall)
        }
        return
    }
    val lo = minY ?: minOf(valid.min(), thresholds.minOfOrNull { it.value } ?: valid.min())
    val hi0 = maxY ?: maxOf(valid.max(), thresholds.maxOfOrNull { it.value } ?: valid.max())
    val hi = if (hi0 - lo < 1e-3f) lo + 1f else hi0
    val selected = touchX
    Column(modifier) {
        Box(Modifier.fillMaxWidth().height(height)) {
            Canvas(Modifier.fillMaxSize().pointerInput(values.size) {
                detectDragGestures(onDragEnd = { touchX = null }, onDragCancel = { touchX = null }) { change, _ -> touchX = change.position.x }
            }) {
                val w = size.width; val h = size.height
                fun x(i: Int): Float { val f = if (values.size <= 1) 0.5f else i / (values.size - 1f); return if (rtl) w * (1 - f) else w * f }
                fun y(v: Float) = h - (v - lo) / (hi - lo) * h
                for (k in 0..3) drawLine(grid, Offset(0f, h * k / 3f), Offset(w, h * k / 3f), 1f)
                thresholds.forEach { t ->
                    if (t.value in lo..hi) drawLine(t.color.copy(alpha = 0.7f), Offset(0f, y(t.value)), Offset(w, y(t.value)), 2f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)))
                }
                val path = Path(); var pen = false
                values.forEachIndexed { i, v ->
                    if (v == null) { pen = false } else {
                        if (!pen) path.moveTo(x(i), y(v)) else path.lineTo(x(i), y(v)); pen = true
                    }
                }
                drawPath(path, color, style = Stroke(width = 4f, cap = StrokeCap.Round))
                selected?.let { tx ->
                    val f = (if (rtl) 1 - tx / w else tx / w).coerceIn(0f, 1f)
                    val i = (f * (values.size - 1)).toInt()
                    values.getOrNull(i)?.let { v -> drawCircle(color, 8f, Offset(x(i), y(v))); drawLine(muted, Offset(x(i), 0f), Offset(x(i), h), 1f) }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            Text(labelFor(0), style = MaterialTheme.typography.labelSmall, color = muted, modifier = Modifier.weight(1f))
            Text(labelFor(values.size - 1), style = MaterialTheme.typography.labelSmall, color = muted)
        }
    }
}
