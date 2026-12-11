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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Shuffle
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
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
    var cat by rememberSaveable { mutableStateOf("all") }
    var series by rememberSaveable { mutableStateOf<String?>(null) }
    var sort by rememberSaveable { mutableStateOf(0) } // 0 newest, 1 oldest, 2 A-Z
    val inCat = effects.filter { cat == "all" || (cat == "fav" && it.favorite) || it.category == cat }
    val favCount = effects.count { it.favorite }
    var surpriseMsg by remember { mutableStateOf<String?>(null) }
    val seriesList = inCat.mapNotNull { it.series }.distinct().sorted()
    if (series != null && series !in seriesList) series = null
    val shown = inCat.filter { series == null || it.series == series }.let { l ->
        when (sort) {
            0 -> l.sortedByDescending { it.createdAt }
            1 -> l.sortedBy { it.createdAt }
            else -> l.sortedBy { it.name.lowercase() }
        }
    }
    LazyColumn(
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 110.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item { com.necula.lumenstrip.ui.components.MusicCard(vm) }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Your effects · ${shown.size}", style = SectionLabel, modifier = Modifier.weight(1f))
                Text(
                    when (sort) { 0 -> "Newest ▾"; 1 -> "Oldest ▾"; else -> "A–Z ▾" },
                    style = MaterialTheme.typography.labelLarge, color = Violet,
                    modifier = Modifier.clip(RoundedCornerShape(50)).clickable { sort = (sort + 1) % 3 }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
            Spacer(Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(listOf("all" to "All", "fav" to "Favorites", CustomEffect.CAT_MINE to "Mine", CustomEffect.CAT_GENERAL to "General",
                    CustomEffect.CAT_GAMES to "Games", CustomEffect.CAT_ANIME to "Anime")) { (key, label) ->
                    FilterPill(label, cat == key) { cat = key; series = null }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(50))
                    .background(if (favCount > 0) Violet else Surface1)
                    .clickable {
                        surpriseMsg = if (vm.surpriseNow()) null else "Tap the heart on a few effects first"
                    }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Icon(Icons.Rounded.Shuffle, null, tint = if (favCount > 0) Color.White else TextLo, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    if (favCount > 0) "Surprise me · $favCount favorites" else "Surprise me",
                    style = MaterialTheme.typography.labelLarge, color = if (favCount > 0) Color.White else TextLo,
                )
            }
            surpriseMsg?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = TextLo, modifier = Modifier.padding(top = 4.dp)) }
            Spacer(Modifier.height(8.dp))
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Surface1)
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Speed of all effects", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                    Text(
                        com.necula.lumenstrip.ui.components.formatSpeed(vm.effectSpeedScale),
                        style = MaterialTheme.typography.labelLarge, color = Violet,
                    )
                }
                androidx.compose.material3.Slider(
                    value = vm.effectSpeedScale,
                    onValueChange = { vm.setEffectSpeedScaleLive(it) },
                    onValueChangeFinished = { vm.commitEffectSpeedScale() },
                    valueRange = 0.25f..2f,
                    colors = androidx.compose.material3.SliderDefaults.colors(
                        thumbColor = Color.White, activeTrackColor = Violet, inactiveTrackColor = Surface3,
                    ),
                )
                Row {
                    Text("Slower", style = MaterialTheme.typography.labelSmall, color = TextLo, modifier = Modifier.weight(1f))
                    Text("Faster", style = MaterialTheme.typography.labelSmall, color = TextLo)
                }
            }
            if (seriesList.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item { FilterPill("All series", series == null, small = true) { series = null } }
                    items(seriesList) { sname -> FilterPill(sname, series == sname, small = true) { series = sname } }
                }
            }
        }
        if (shown.isEmpty()) {
            item {
                Text(
                    if (effects.isEmpty()) "No effects yet. Tap “New effect” to build one."
                    else if (cat == CustomEffect.CAT_MINE) "No effects of your own yet. Tap “New effect” to build one."
                    else if (cat == "fav") "No favorites yet. Tap the heart on an effect to add it."
                    else "Nothing here.",
                    color = TextLo,
                )
            }
        }
        items(shown, key = { it.id }) { e ->
            EffectCard(
                effect = e,
                playing = running == e.id,
                onPlay = { vm.toggleCustom(e) },
                onEdit = { onEdit(e) },
                onFav = { vm.toggleFavoriteEffect(e) },
                onSpeed = { vm.setPlayingSpeed(it) },
                onSpeedDone = { vm.commitPlayingSpeed() },
            )
        }
    }
}

@Composable
private fun FilterPill(label: String, selected: Boolean, small: Boolean = false, onClick: () -> Unit) {
    Text(
        label,
        style = if (small) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge,
        color = if (selected) Color.White else TextLo,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) Violet else Surface1)
            .clickable(onClick = onClick)
            .padding(horizontal = if (small) 12.dp else 14.dp, vertical = if (small) 6.dp else 8.dp),
    )
}

@Composable
private fun EffectCard(
    effect: CustomEffect,
    playing: Boolean,
    onPlay: () -> Unit,
    onEdit: () -> Unit,
    onFav: () -> Unit,
    onSpeed: (Float) -> Unit,
    onSpeedDone: () -> Unit,
) {
    val shape = RoundedCornerShape(24.dp)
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
            IconButton(onClick = onFav) {
                Icon(
                    if (effect.favorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    if (effect.favorite) "Remove from favorites" else "Add to favorites",
                    tint = if (effect.favorite) Violet else TextLo,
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
