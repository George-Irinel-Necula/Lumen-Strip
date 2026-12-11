package com.necula.lumenstrip.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import com.necula.lumenstrip.ui.components.NowPlayingCard
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import com.necula.lumenstrip.ui.theme.Danger
import androidx.compose.material.icons.rounded.BrightnessHigh
import androidx.compose.material.icons.rounded.BrightnessLow
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Stop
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.necula.lumenstrip.LedController
import com.necula.lumenstrip.ble.HwEffects
import com.necula.lumenstrip.ui.components.ColorWheel
import com.necula.lumenstrip.ui.components.HslPicker
import com.necula.lumenstrip.ui.components.PickerModeToggle
import com.necula.lumenstrip.ui.components.SectionCard
import com.necula.lumenstrip.ui.components.hsvToRgb
import com.necula.lumenstrip.ui.components.rgbToHsv
import com.necula.lumenstrip.ui.components.toComposeColor
import com.necula.lumenstrip.ui.components.toHex
import com.necula.lumenstrip.ui.theme.Surface2
import com.necula.lumenstrip.ui.theme.Surface3
import com.necula.lumenstrip.ui.theme.TextLo
import kotlin.math.roundToInt

private val QUICK = listOf(
    0xFF0000, 0xFF6A00, 0xFFD000, 0x00FF40, 0x00FFC8, 0x00B4FF,
    0x0030FF, 0x7A00FF, 0xD000FF, 0xFF0080, 0xFFB070, 0xFFFFFF,
)

@Composable
fun ControlScreen(vm: LedController) {
    val running by vm.engine.runningId.collectAsStateWithLifecycle()
    val live by vm.engine.liveColor.collectAsStateWithLifecycle()
    val effects by vm.effects.collectAsStateWithLifecycle()

    // keep hue/sat locally so the thumb doesn't jump when saturation hits 0
    val focusId = vm.focused.id
    val initial = remember(focusId) { rgbToHsv(vm.color) }
    var hue by remember(focusId) { mutableFloatStateOf(initial[0]) }
    var sat by remember(focusId) { mutableFloatStateOf(initial[1]) }

    var deleting by remember { mutableStateOf(false) }
    var moving by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf<Int?>(null) }
    val toDelete = remember { mutableStateListOf<Int>() }
    LaunchedEffect(vm.favorites.size) { if (vm.favorites.size < 2) moving = false; if (vm.favorites.isEmpty()) deleting = false }

    val shownRgb = if (running != null) live else vm.color
    val glow by animateColorAsState(
        targetValue = if (vm.power) shownRgb.toComposeColor() else Color(0xFF222230),
        animationSpec = tween(220),
        label = "glow",
    )

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(4.dp))
        PickerModeToggle(sliders = vm.pickerSliders, onChange = { vm.choosePickerSliders(it) })
        Spacer(Modifier.height(16.dp))

        if (!vm.pickerSliders) {
            Box(
                Modifier.fillMaxWidth(0.88f),
                contentAlignment = Alignment.Center,
            ) {
                ColorWheel(
                    hue = hue,
                    saturation = sat,
                    onChange = { h, s ->
                        hue = h; sat = s
                        vm.pickColorLive(hsvToRgb(h, s, 1f))
                    },
                    onRelease = { vm.commitColor() },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    PowerOrb(on = vm.power, color = glow, onClick = { vm.setPowerState(!vm.power) })
                }
            }
        } else {
            // big preview of the current color with the power button on it
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(130.dp)
                    .clip(RoundedCornerShape(28.dp))
                    .background(glow),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Box(Modifier.padding(end = 18.dp).size(64.dp)) {
                    PowerOrb(on = vm.power, color = Color.Black.copy(alpha = 0.25f), onClick = { vm.setPowerState(!vm.power) })
                }
            }
            Spacer(Modifier.height(14.dp))
            SectionCard("Color") {
                HslPicker(
                    rgb = vm.color,
                    onLive = { c ->
                        val hsv = rgbToHsv(c)
                        if (hsv[1] > 0.01f) hue = hsv[0]
                        sat = hsv[1]
                        vm.pickColorLive(c)
                    },
                    onRelease = { vm.commitColor() },
                )
            }
        }

        Spacer(Modifier.height(16.dp))

        // what's playing right now: effect/preset card with its speed, or the color + ♡
        if (vm.power && (running != null || vm.activeHw != null)) {
            NowPlayingCard(vm)
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Surface2)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(glow))
                    Spacer(Modifier.width(10.dp))
                    Text(
                        if (vm.power) vm.color.toHex() else "Lights off",
                        style = MaterialTheme.typography.labelLarge,
                        fontFamily = if (vm.power) FontFamily.Monospace else null,
                    )
                }
                if (vm.power) {
                    val isFav = vm.favorites.contains(vm.color)
                    Spacer(Modifier.width(10.dp))
                    Box(
                        Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(Surface2)
                            .clickable { if (isFav) vm.removeFavorite(vm.color) else vm.addFavorite(vm.color) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            if (isFav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            contentDescription = if (isFav) "Remove from favorites" else "Add to favorites",
                            tint = if (isFav) MaterialTheme.colorScheme.primary else TextLo,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        SectionCard("Brightness", trailing = {
            Text("${vm.brightness}%", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.BrightnessLow, null, tint = TextLo)
                Slider(
                    value = vm.brightness.toFloat(),
                    onValueChange = { vm.setBrightnessLevel(it.roundToInt()) },
                    onValueChangeFinished = { vm.commitBrightness() },
                    valueRange = 0f..100f,
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                    colors = SliderDefaults.colors(
                        thumbColor = Color.White,
                        activeTrackColor = MaterialTheme.colorScheme.primary,
                        inactiveTrackColor = Surface3,
                    ),
                )
                Icon(Icons.Rounded.BrightnessHigh, null, tint = TextLo)
            }
        }

        Spacer(Modifier.height(14.dp))

        com.necula.lumenstrip.ui.components.MusicCard(vm)

        Spacer(Modifier.height(14.dp))

        // one card for quick colors + your saved ones
        SectionCard("Colors", trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                when {
                    deleting || moving -> TextAction(if (deleting) "Cancel" else "Done", MaterialTheme.colorScheme.primary) {
                        deleting = false; moving = false; picked = null; toDelete.clear()
                    }
                    vm.favorites.isNotEmpty() -> {
                        if (vm.favorites.size > 1) TextAction("Reorder", TextLo) { moving = true; picked = null }
                        TextAction("Delete", TextLo) { deleting = true; toDelete.clear() }
                    }
                }
            }
        }) {
            if (!deleting && !moving) {
                QUICK.chunked(6).forEachIndexed { rowIdx, row ->
                    if (rowIdx > 0) Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        row.forEach { c ->
                            Swatch(
                                rgb = c,
                                selected = running == null && vm.activeHw == null && vm.color == c,
                                modifier = Modifier.weight(1f),
                                onTap = {
                                    val hsv = rgbToHsv(c); hue = hsv[0]; sat = hsv[1]
                                    vm.pickColor(c); vm.commitColor()
                                },
                            )
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
            Text("Favorites", style = MaterialTheme.typography.labelLarge, color = TextLo)
            Spacer(Modifier.height(8.dp))
            if (deleting) {
                Text("Tap the colors you want to delete", style = MaterialTheme.typography.bodySmall, color = TextLo)
                Spacer(Modifier.height(10.dp))
            }
            if (vm.favorites.isEmpty()) {
                Text("Tap ♡ next to a color to save it here.", style = MaterialTheme.typography.bodySmall, color = TextLo)
            }
            if (moving) {
                Text(
                    if (picked == null) "Tap a color to pick it up, then tap where it should go."
                    else "Now tap the spot to move it to (or the same color to cancel).",
                    style = MaterialTheme.typography.bodySmall, color = TextLo,
                )
                Spacer(Modifier.height(10.dp))
                vm.favorites.toList().chunked(6).forEachIndexed { r, row ->
                    if (r > 0) Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        row.forEach { c ->
                            val isPicked = picked == c
                            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                Swatch(
                                    rgb = c,
                                    selected = isPicked,
                                    modifier = Modifier.fillMaxWidth(if (isPicked) 0.82f else 1f),
                                    onTap = {
                                        val p = picked
                                        if (p == null) picked = c
                                        else {
                                            if (p != c) vm.moveFavorite(vm.favorites.indexOf(p), vm.favorites.indexOf(c))
                                            picked = null
                                        }
                                    },
                                )
                            }
                        }
                        repeat(6 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            } else LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(vm.favorites.toList(), key = { it }) { c ->
                    val marked = c in toDelete
                    Box(contentAlignment = Alignment.Center) {
                        Swatch(
                            rgb = c,
                            selected = !deleting && running == null && vm.activeHw == null && vm.color == c,
                            modifier = Modifier.size(44.dp),
                            onTap = {
                                if (deleting) {
                                    if (marked) toDelete.remove(c) else toDelete.add(c)
                                } else {
                                    val hsv = rgbToHsv(c); hue = hsv[0]; sat = hsv[1]
                                    vm.pickColor(c); vm.commitColor()
                                }
                            },
                        )
                        if (deleting) {
                            Box(
                                Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(if (marked) Color.Black.copy(alpha = 0.45f) else Color.Transparent)
                                    .border(if (marked) 2.dp else 0.dp, Danger, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (marked) Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(22.dp))
                            }
                        }
                    }
                }
            }
            if (deleting) {
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TextButton(
                        onClick = {
                            if (toDelete.size == vm.favorites.size) toDelete.clear()
                            else { toDelete.clear(); toDelete.addAll(vm.favorites) }
                        },
                        modifier = Modifier.weight(1f),
                    ) { Text(if (toDelete.size == vm.favorites.size) "Select none" else "Select all", color = TextLo) }
                    Button(
                        onClick = {
                            vm.removeFavorites(toDelete.toList())
                            toDelete.clear()
                            deleting = false
                        },
                        enabled = toDelete.isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(containerColor = Danger),
                        modifier = Modifier.weight(1f),
                    ) { Text(if (toDelete.isEmpty()) "Delete" else "Delete (${toDelete.size})") }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun PowerOrb(on: Boolean, color: Color, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .clip(CircleShape)
            .background(if (on) color else Surface2)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Rounded.PowerSettingsNew,
            contentDescription = if (on) "Turn off" else "Turn on",
            tint = if (on) Color.White else TextLo,
            modifier = Modifier.fillMaxSize(0.42f),
        )
    }
}

@Composable
fun Swatch(
    rgb: Int,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onTap: () -> Unit,
    onLongPress: (() -> Unit)? = null,
) {
    Box(
        modifier
            .aspectRatio(1f)
            .clip(CircleShape)
            .background(rgb.toComposeColor())
            .border(
                if (selected) 3.dp else 1.dp,
                if (selected) Color.White else Color.White.copy(alpha = 0.12f),
                CircleShape,
            )
            .pointerInput(rgb, onLongPress) {
                detectTapGestures(
                    onTap = { onTap() },
                    onLongPress = if (onLongPress != null) { _ -> onLongPress() } else null,
                )
            }
    )
}

@Composable
private fun TextAction(label: String, color: Color, onClick: () -> Unit) {
    Text(
        label,
        style = MaterialTheme.typography.labelLarge,
        color = color,
        modifier = Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 4.dp),
    )
}
