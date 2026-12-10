package com.necula.lumenstrip.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.necula.lumenstrip.LedController
import com.necula.lumenstrip.effects.CustomEffect
import com.necula.lumenstrip.effects.EffectEngine
import com.necula.lumenstrip.ui.components.EffectIcons
import com.necula.lumenstrip.ui.components.GradientStrip
import com.necula.lumenstrip.ui.components.softBorder
import com.necula.lumenstrip.ui.components.stripBrush
import com.necula.lumenstrip.ui.components.toComposeColor
import com.necula.lumenstrip.ui.theme.Pink
import com.necula.lumenstrip.ui.theme.SectionLabel
import com.necula.lumenstrip.ui.theme.Surface1
import com.necula.lumenstrip.ui.theme.Surface3
import com.necula.lumenstrip.ui.theme.TextLo
import com.necula.lumenstrip.ui.theme.Violet

@Composable
fun StudioScreen(vm: LedController, onEdit: (CustomEffect) -> Unit) {
    val effects by vm.effects.collectAsStateWithLifecycle()
    val running by vm.engine.runningId.collectAsStateWithLifecycle()
    val live by vm.engine.liveColor.collectAsStateWithLifecycle()
    LazyColumn(
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 110.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item {
            Text("YOUR EFFECTS", style = SectionLabel, modifier = Modifier.padding(bottom = 2.dp))
        }
        if (effects.isEmpty()) {
            item {
                Text("No effects yet. Tap “New effect” to build one.", color = TextLo)
            }
        }
        items(effects, key = { it.id }) { e ->
            EffectCard(
                effect = e,
                playing = running == e.id,
                onPlay = { vm.toggleCustom(e) },
                onEdit = { onEdit(e) },
                onSpeed = { vm.setPlayingSpeed(it) },
                onSpeedDone = { vm.commitPlayingSpeed() },
            )
        }
    }
}

@Composable
private fun EffectCard(
    effect: CustomEffect,
    playing: Boolean,
    onPlay: () -> Unit,
    onEdit: () -> Unit,
    onSpeed: (Float) -> Unit,
    onSpeedDone: () -> Unit,
) {
    val shape = RoundedCornerShape(22.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Surface1)
            .softBorder(playing, shape)
            .clickable(onClick = onPlay)
            .padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(com.necula.lumenstrip.ui.theme.Surface2),
                contentAlignment = Alignment.Center,
            ) {
                Icon(EffectIcons.get(effect.icon), null, tint = Color.White, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(effect.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "${effect.transition.label} · " +
                        (if (effect.durations != null) "custom timing" else "${"%.1f".format(effect.stepMs / 1000f)}s") +
                        (if (effect.speed != 1f) " · ${com.necula.lumenstrip.ui.components.formatSpeed(effect.speed)}" else "") +
                        " · ${effect.colors.size} colors",
                    style = MaterialTheme.typography.bodySmall, color = TextLo,
                )
            }
            IconButton(onClick = onEdit) { Icon(Icons.Rounded.Edit, "Edit", tint = TextLo) }
            Box(
                Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(if (playing) Violet else com.necula.lumenstrip.ui.theme.Surface2)
                    .clickable(onClick = onPlay),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (playing) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                    if (playing) "Stop" else "Play",
                    tint = Color.White,
                )
            }
            Spacer(Modifier.width(8.dp))
        }
        Spacer(Modifier.height(12.dp))
        GradientStrip(effect.colors, Modifier.padding(end = 8.dp), height = 6.dp)
        if (playing) {
            var sp by remember(effect.id) { mutableFloatStateOf(effect.speed) }
            com.necula.lumenstrip.ui.components.EffectSpeedSlider(
                speed = sp,
                onChange = { sp = it; onSpeed(it) },
                onRelease = onSpeedDone,
                modifier = Modifier.padding(top = 12.dp, end = 8.dp),
            )
        }
    }
}
