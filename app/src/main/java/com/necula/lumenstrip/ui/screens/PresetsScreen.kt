package com.necula.lumenstrip.ui.screens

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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.Animation
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.necula.lumenstrip.LedController
import com.necula.lumenstrip.ble.HwEffect
import com.necula.lumenstrip.ble.HwEffects
import com.necula.lumenstrip.ble.HwGroup
import com.necula.lumenstrip.ui.components.SectionCard
import com.necula.lumenstrip.ui.components.softBorder
import com.necula.lumenstrip.ui.components.stripBrush
import com.necula.lumenstrip.ui.theme.SectionLabel
import com.necula.lumenstrip.ui.theme.Surface1
import com.necula.lumenstrip.ui.theme.Surface3
import com.necula.lumenstrip.ui.theme.TextLo
import kotlin.math.roundToInt

@Composable
fun PresetsScreen(vm: LedController) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column {
                Text(
                    "These run on the controller itself, so they keep going even when your phone disconnects.",
                    style = MaterialTheme.typography.bodyMedium, color = TextLo,
                )
                val links by vm.ble.links.collectAsStateWithLifecycle()
                val connectedCount = links.values.count { it.status == com.necula.lumenstrip.ble.BleLedManager.Status.CONNECTED }
                if (vm.linked && connectedCount >= 2) {
                    Spacer(Modifier.height(12.dp))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(Surface1)
                            .clickable(enabled = vm.activeHw != null) { vm.resyncPresets() }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.Sync, null, tint = if (vm.activeHw != null) MaterialTheme.colorScheme.primary else TextLo)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Sync strips", style = MaterialTheme.typography.titleSmall)
                            Text(
                                if (vm.activeHw != null) "Restart the preset on all strips at the same moment"
                                else "Start a preset first",
                                style = MaterialTheme.typography.bodySmall, color = TextLo,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                SectionCard("Animation speed", trailing = {
                    Text("${vm.hwSpeed}%", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Speed, null, tint = TextLo)
                        Slider(
                            value = vm.hwSpeed.toFloat(),
                            onValueChange = { vm.setHwSpeedLevel(it.roundToInt()) },
                            onValueChangeFinished = { vm.commitHwSpeed() },
                            valueRange = 0f..100f,
                            modifier = Modifier.weight(1f).padding(start = 8.dp),
                            colors = SliderDefaults.colors(
                                thumbColor = Color.White,
                                activeTrackColor = MaterialTheme.colorScheme.primary,
                                inactiveTrackColor = Surface3,
                            ),
                        )
                    }
                }
            }
        }
        HwGroup.entries.forEach { group ->
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(group.title.uppercase(), style = SectionLabel, modifier = Modifier.padding(top = 8.dp))
            }
            items(HwEffects.all.filter { it.group == group }, key = { it.code }) { e ->
                PresetCard(e, selected = vm.activeHw == e.code) { vm.playHw(e.code) }
            }
        }
    }
}

@Composable
private fun PresetCard(e: HwEffect, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    val icon = when (e.group) {
        HwGroup.JUMP -> if (e.name.startsWith("Jump")) Icons.Rounded.Bolt else Icons.Rounded.Animation
        HwGroup.PULSE -> Icons.Rounded.Waves
        HwGroup.STROBE -> Icons.Rounded.FlashOn
    }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Surface1)
            .softBorder(selected, shape)
            .clickable(onClick = onClick)
            .padding(14.dp)
    ) {
        Box(
            Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(com.necula.lumenstrip.ui.theme.Surface2),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, tint = Color.White, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.height(12.dp))
        Text(e.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(8.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(50))
                .background(stripBrush(e.colors))
        )
    }
}
