package com.necula.lumenstrip.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.necula.lumenstrip.LedController
import com.necula.lumenstrip.ble.HwEffects
import com.necula.lumenstrip.ui.theme.Surface1
import com.necula.lumenstrip.ui.theme.Surface2
import com.necula.lumenstrip.ui.theme.Surface3
import com.necula.lumenstrip.ui.theme.TextLo
import com.necula.lumenstrip.ui.theme.Violet
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt

fun formatSpeed(s: Float): String = if (s >= 0.995f && s <= 1.005f) "1×" else "%.2f×".format(s).replace(".00", "")

/** 0.25× … 4× on a log scale (1× sits in the middle), snaps to 1× near the center. */
@Composable
fun EffectSpeedSlider(speed: Float, onChange: (Float) -> Unit, onRelease: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Speed, null, tint = TextLo, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Speed", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            Text(formatSpeed(speed), style = MaterialTheme.typography.labelLarge, color = Violet, fontFamily = FontFamily.Monospace)
        }
        Slider(
            value = log2(speed.coerceIn(0.25f, 4f)),
            onValueChange = { x ->
                val snapped = if (kotlin.math.abs(x) < 0.08f) 0f else x
                onChange(2f.pow(snapped))
            },
            onValueChangeFinished = onRelease,
            valueRange = -2f..2f,
            colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Violet, inactiveTrackColor = Surface3),
        )
        Row {
            Text("Slower", style = MaterialTheme.typography.labelSmall, color = TextLo, modifier = Modifier.weight(1f))
            Text("Faster", style = MaterialTheme.typography.labelSmall, color = TextLo)
        }
    }
}

/** Shown on the Color tab while a custom effect or built-in preset is running. */
@Composable
fun NowPlayingCard(vm: LedController) {
    val running by vm.engine.runningId.collectAsStateWithLifecycle()
    val live by vm.engine.liveColor.collectAsStateWithLifecycle()
    val effects by vm.effects.collectAsStateWithLifecycle()
    val effect = effects.firstOrNull { it.id == running } ?: vm.music.effect?.takeIf { it.id == running }
    val preset = if (running == null) HwEffects.all.firstOrNull { it.code == vm.activeHw } else null
    if (effect == null && preset == null) return

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(Surface1)
            .padding(18.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(40.dp).clip(RoundedCornerShape(12.dp))
                    .background(if (effect != null) live.toComposeColor() else Surface2),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (effect != null) EffectIcons.get(effect.icon) else Icons.Rounded.Tune,
                    null, tint = Color.White, modifier = Modifier.size(20.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Now playing", style = MaterialTheme.typography.labelSmall, color = TextLo)
                Text(effect?.name ?: preset!!.name, style = MaterialTheme.typography.titleMedium)
            }
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(Surface2)
                    .clickable { if (effect != null) vm.stopEffect() else vm.pickColor(vm.color) },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.Stop, "Stop", tint = Color.White) }
        }
        Spacer(Modifier.height(12.dp))
        if (effect != null) {
            var sp by remember(effect.id) { mutableFloatStateOf(vm.engine.speed) }
            EffectSpeedSlider(
                speed = sp,
                onChange = { sp = it; vm.setPlayingSpeed(it) },
                onRelease = { vm.commitPlayingSpeed() },
            )
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Speed, null, tint = TextLo, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Speed", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                Text("${vm.hwSpeed}%", style = MaterialTheme.typography.labelLarge, color = Violet, fontFamily = FontFamily.Monospace)
            }
            Slider(
                value = vm.hwSpeed.toFloat(),
                onValueChange = { vm.setHwSpeedLevel(it.roundToInt()) },
                onValueChangeFinished = { vm.commitHwSpeed() },
                valueRange = 0f..100f,
                colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Violet, inactiveTrackColor = Surface3),
            )
        }
    }
}
