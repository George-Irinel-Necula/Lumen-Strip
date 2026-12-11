package com.necula.lumenstrip.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.necula.lumenstrip.BatteryLog
import com.necula.lumenstrip.ui.theme.Line
import com.necula.lumenstrip.ui.theme.Ok
import com.necula.lumenstrip.ui.theme.Surface3
import com.necula.lumenstrip.ui.theme.TextHi
import com.necula.lumenstrip.ui.theme.TextLo
import com.necula.lumenstrip.ui.theme.Violet
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Battery level over the last 24 h + % used per day for the last week. */
@Composable
fun BatteryUsage() {
    val samples by BatteryLog.samples.collectAsStateWithLifecycle()
    var now by remember { mutableLongStateOf(System.currentTimeMillis() / 1000) }
    LaunchedEffect(Unit) { while (true) { delay(60_000); now = System.currentTimeMillis() / 1000 } }
    val from = now - 24 * 3600L
    val day = samples.filter { it.timeSec >= from }
    val used24 = BatteryLog.usedBetween(samples, from, now)
    val covered = if (day.size < 2) 0f else (day.last().timeSec - day.first().timeSec) / 3600f

    Row(verticalAlignment = Alignment.Bottom) {
        Text("$used24%", style = MaterialTheme.typography.headlineMedium, color = TextHi)
        Spacer(Modifier.width(8.dp))
        Text(
            "used in the last 24 h" + if (covered in 0.1f..23f) " (${"%.0f".format(covered)} h recorded)" else "",
            style = MaterialTheme.typography.bodySmall, color = TextLo,
            modifier = Modifier.padding(bottom = 6.dp),
        )
    }
    Spacer(Modifier.height(10.dp))

    if (day.size < 2) {
        Text(
            "Collecting data… the first points show up after a few minutes.",
            style = MaterialTheme.typography.bodySmall, color = TextLo,
        )
    } else {
        Canvas(Modifier.fillMaxWidth().height(120.dp)) {
            val w = size.width; val h = size.height
            fun x(t: Long) = ((t - from).toFloat() / (24 * 3600f)) * w
            fun y(level: Int) = h - level / 100f * h
            // grid: 0 / 50 / 100 %
            listOf(0, 50, 100).forEach { l ->
                drawLine(Line, Offset(0f, y(l)), Offset(w, y(l)), strokeWidth = 1.dp.toPx())
            }
            // line, split at gaps (app not running) and colored green while charging
            var path = Path(); var started = false
            var prev: BatteryLog.Sample? = null
            fun flush(charging: Boolean) {
                if (started) drawPath(
                    path, if (charging) Ok else Violet,
                    style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
                path = Path(); started = false
            }
            day.forEach { s ->
                val p = prev
                if (p != null && (s.timeSec - p.timeSec > 3600 || p.charging != s.charging)) {
                    flush(p.charging)
                    if (s.timeSec - p.timeSec <= 3600) { path.moveTo(x(p.timeSec), y(p.level)); started = true }
                }
                if (!started) { path.moveTo(x(s.timeSec), y(s.level)); started = true } else path.lineTo(x(s.timeSec), y(s.level))
                prev = s
            }
            flush(prev?.charging == true)
            prev?.let { drawCircle(TextHi, 3.5.dp.toPx(), Offset(x(it.timeSec), y(it.level))) }
        }
        Row(Modifier.fillMaxWidth()) {
            Text("24 h ago", style = MaterialTheme.typography.labelSmall, color = TextLo, modifier = Modifier.weight(1f))
            Text("12 h", style = MaterialTheme.typography.labelSmall, color = TextLo, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
            Text("now", style = MaterialTheme.typography.labelSmall, color = TextLo, modifier = Modifier.weight(1f), textAlign = TextAlign.End)
        }
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(Violet))
            Text(" on battery   ", style = MaterialTheme.typography.labelSmall, color = TextLo)
            Box(Modifier.size(8.dp).clip(CircleShape).background(Ok))
            Text(" charging", style = MaterialTheme.typography.labelSmall, color = TextLo)
        }
    }

    // ---- % used per day, last 7 days
    val perDay = BatteryLog.usedPerDay(samples)
    if (perDay.count { (start, _) -> BatteryLog.hasDataFor(samples, start, start + 86400L) } >= 2) {
        Spacer(Modifier.height(16.dp))
        Text("Used per day", style = MaterialTheme.typography.labelLarge)
        Spacer(Modifier.height(8.dp))
        val max = (perDay.maxOf { it.second }).coerceAtLeast(10)
        val dayFmt = remember { SimpleDateFormat("EEE", Locale.getDefault()) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            perDay.forEachIndexed { i, (start, used) ->
                val has = BatteryLog.hasDataFor(samples, start, start + 86400L)
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(if (has) "$used%" else "–", style = MaterialTheme.typography.labelSmall, color = if (has) TextHi else TextLo)
                    Spacer(Modifier.height(4.dp))
                    Canvas(Modifier.fillMaxWidth().height(64.dp)) {
                        val bh = if (has) (used / max.toFloat()) * size.height else 0f
                        drawRoundRect(Surface3, size = size, cornerRadius = CornerRadius(6.dp.toPx()))
                        if (bh > 0f) drawRoundRect(
                            if (i == perDay.lastIndex) Violet else Violet.copy(alpha = 0.6f),
                            topLeft = Offset(0f, size.height - bh), size = Size(size.width, bh),
                            cornerRadius = CornerRadius(6.dp.toPx()),
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        if (i == perDay.lastIndex) "Today" else dayFmt.format(Date(start * 1000)),
                        style = MaterialTheme.typography.labelSmall, color = TextLo, maxLines = 1,
                    )
                }
            }
        }
    }
    Spacer(Modifier.height(10.dp))
    Text(
        "Whole-phone battery (Android doesn't show apps their own use). Recorded every 5 min while NeoLumen runs in the background; charging time isn't counted.",
        style = MaterialTheme.typography.bodySmall, color = TextLo,
    )
}
