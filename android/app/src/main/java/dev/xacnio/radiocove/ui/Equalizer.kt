package dev.xacnio.radiocove.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.xacnio.radiocove.R
import dev.xacnio.radiocove.core.Radio
import dev.xacnio.radiocove.core.t
import kotlin.math.abs
import kotlin.math.roundToInt

private const val MAX_DB = 12f

@Composable
fun EqualizerDialog() {
    val p = LocalPalette.current
    Overlay(Ui.equalizer, { Ui.equalizer = false }, scrim = 0.6f) {
        val bands = remember { uniffi.radiocove_mobile.eqBands() }
        val presets = remember { uniffi.radiocove_mobile.eqPresets() }
        val s = Radio.settings
        val gains = remember { mutableStateListOf<Float>().apply { addAll(List(bands.size) { s.eqGains.getOrElse(it) { 0f } }) } }
        val enabled = s.eqEnabled
        fun save(on: Boolean = enabled) {
            val list = gains.toList()
            uniffi.radiocove_mobile.eqApply(on, list)
            Radio.updateSettings { it.copy(eqEnabled = on, eqGains = list) }
        }
        fun setAll(values: List<Float>) {
            values.forEachIndexed { i, g -> if (i < gains.size) gains[i] = g }
            save()
        }
        val preset = presets.firstOrNull { it.gains == gains.toList() }
        val shape = RoundedCornerShape(24.dp)

        Column(
            Modifier.widthIn(max = 440.dp).fillMaxWidth().clip(shape).background(p.secondary)
                .border(1.dp, p.border.copy(alpha = 0.6f), shape).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(p.accent.copy(alpha = 0.15f)),
                    contentAlignment = Alignment.Center,
                ) { Ico(R.drawable.ic_audio_lines, 20.dp, p.accent) }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Txt(t("equalizer.title", "Equalizer"), size = 17.sp, weight = FontWeight.Bold)
                    val name = preset?.let { t("equalizer.preset_${it.key}", it.key) } ?: t("mobile.custom", "Custom")
                    Txt(name, size = 12.sp, color = if (enabled) p.accent else p.muted)
                }
                Toggle(enabled) { save(it) }
                Spacer(Modifier.width(8.dp))
                Box(Modifier.size(32.dp).clip(CircleShape).tap { Ui.equalizer = false }, contentAlignment = Alignment.Center) {
                    Ico(R.drawable.ic_x, 18.dp, p.muted)
                }
            }

            val dim by animateFloatAsState(if (enabled) 1f else 0.4f, label = "dim")
            Column(Modifier.graphicsLayer { alpha = dim }) {
                Graph(gains, enabled, onChange = { i, g -> gains[i] = g; uniffi.radiocove_mobile.eqApply(enabled, gains.toList()) }, onDone = { save() })
                Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                    for (hz in bands) {
                        val label = if (hz >= 1000u) "${(hz.toInt() / 100) / 10f}".removeSuffix(".0") + "k" else "$hz"
                        Txt(label, Modifier.weight(1f), size = 11.sp, color = p.muted, align = androidx.compose.ui.text.style.TextAlign.Center)
                    }
                }
            }

            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (item in presets) {
                    val selected = item == preset
                    val bg by animateColorAsState(if (selected) p.accent else p.surface, label = "chip")
                    Box(
                        Modifier.clip(RoundedCornerShape(50)).background(bg)
                            .border(1.dp, if (selected) Color.Transparent else p.border, RoundedCornerShape(50))
                            .tap { setAll(item.gains) }.padding(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        Txt(
                            t("equalizer.preset_${item.key}", item.key.replaceFirstChar { it.uppercase() }),
                            size = 13.sp, weight = FontWeight.SemiBold, color = if (selected) p.primary else p.text,
                        )
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Txt(t("mobile.eqHint", "Drag the bands to adjust"), Modifier.weight(1f), size = 12.sp, color = p.subtle)
                Row(
                    Modifier.clip(RoundedCornerShape(50)).tap { setAll(List(bands.size) { 0f }) }.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Ico(R.drawable.ic_rotate_cw, 14.dp, p.muted)
                    Txt(t("equalizer.reset", "Reset"), size = 13.sp, weight = FontWeight.SemiBold, color = p.muted)
                }
            }
        }
    }
}

@Composable
private fun Graph(gains: List<Float>, enabled: Boolean, onChange: (Int, Float) -> Unit, onDone: () -> Unit) {
    val p = LocalPalette.current
    val count = gains.size
    var active by remember { mutableIntStateOf(-1) }
    val color = if (enabled) p.accent else p.muted
    Box(
        Modifier.fillMaxWidth().height(230.dp).clip(RoundedCornerShape(16.dp)).background(p.surface)
            .pointerInput(count) {
                val pad = 22.dp.toPx()
                fun gainAt(y: Float): Float {
                    val ratio = ((y - pad) / (size.height - 2 * pad)).coerceIn(0f, 1f)
                    return (((1 - ratio) * 2 - 1) * MAX_DB * 2).roundToInt() / 2f
                }
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val band = (down.position.x / size.width * count).toInt().coerceIn(0, count - 1)
                    active = band
                    down.consume()
                    onChange(band, gainAt(down.position.y))
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        change.consume()
                        onChange(band, gainAt(change.position.y))
                    }
                    active = -1
                    onDone()
                }
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val pad = 22.dp.toPx()
            val h = size.height - 2 * pad
            val step = size.width / count
            fun y(g: Float) = pad + (1 - (g + MAX_DB) / (2 * MAX_DB)) * h
            for (g in listOf(-12f, -6f, 6f, 12f)) {
                drawLine(p.border.copy(alpha = 0.5f), Offset(0f, y(g)), Offset(size.width, y(g)), 1f)
            }
            drawLine(
                p.muted.copy(alpha = 0.6f), Offset(0f, y(0f)), Offset(size.width, y(0f)), 1.5f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)),
            )
            val points = gains.mapIndexed { i, g -> Offset(step * (i + 0.5f), y(g)) }
            for ((i, pt) in points.withIndex()) {
                val top = y(MAX_DB)
                val bottom = y(-MAX_DB)
                drawLine(
                    if (i == active) color.copy(alpha = 0.35f) else p.border.copy(alpha = 0.35f),
                    Offset(pt.x, top), Offset(pt.x, bottom), if (i == active) 3.dp.toPx() else 2.dp.toPx(), StrokeCap.Round,
                )
            }
            val curve = Path().apply {
                moveTo(0f, points.first().y)
                lineTo(points.first().x, points.first().y)
                for (i in 1 until points.size) {
                    val a = points[i - 1]
                    val b = points[i]
                    val mid = (a.x + b.x) / 2
                    cubicTo(mid, a.y, mid, b.y, b.x, b.y)
                }
                lineTo(size.width, points.last().y)
            }
            val fill = Path().apply {
                addPath(curve)
                lineTo(size.width, size.height)
                lineTo(0f, size.height)
                close()
            }
            drawPath(fill, Brush.verticalGradient(listOf(color.copy(alpha = 0.35f), color.copy(alpha = 0.02f))))
            drawPath(curve, color, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
            for ((i, pt) in points.withIndex()) {
                val r = if (i == active) 11.dp.toPx() else 8.dp.toPx()
                if (i == active) drawCircle(color.copy(alpha = 0.25f), r * 1.9f, pt)
                drawCircle(color, r, pt)
                drawCircle(p.primary, r * 0.45f, pt)
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            for ((i, g) in gains.withIndex()) {
                val text = (if (g > 0) "+" else "") + (if (abs(g % 1f) < 0.01f) "${g.toInt()}" else "$g")
                Txt(
                    text, Modifier.weight(1f), size = 10.sp, weight = if (i == active) FontWeight.Bold else FontWeight.Medium,
                    color = if (i == active) color else p.muted, align = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        }
    }
}
