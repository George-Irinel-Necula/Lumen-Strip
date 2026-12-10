package com.necula.lumenstrip.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.necula.lumenstrip.LedController
import com.necula.lumenstrip.effects.CustomEffect
import com.necula.lumenstrip.effects.Transition
import com.necula.lumenstrip.ui.components.ColorWheel
import com.necula.lumenstrip.ui.components.EffectIcons
import com.necula.lumenstrip.ui.components.hsvToRgb
import com.necula.lumenstrip.ui.components.rgbToHsv
import com.necula.lumenstrip.ui.components.stripBrush
import com.necula.lumenstrip.ui.components.toComposeColor
import com.necula.lumenstrip.ui.components.toHex
import com.necula.lumenstrip.ui.theme.Bg
import com.necula.lumenstrip.ui.theme.Danger
import com.necula.lumenstrip.ui.theme.Pink
import com.necula.lumenstrip.ui.theme.SectionLabel
import com.necula.lumenstrip.ui.theme.Surface1
import com.necula.lumenstrip.ui.theme.Surface2
import com.necula.lumenstrip.ui.theme.Surface3
import com.necula.lumenstrip.ui.theme.TextLo
import com.necula.lumenstrip.ui.theme.Violet
import kotlin.math.roundToInt

private const val MAX_COLORS = 12

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EffectEditor(initial: CustomEffect, isNew: Boolean, vm: LedController, onClose: () -> Unit) {
    var name by remember { mutableStateOf(initial.name) }
    var icon by remember { mutableStateOf(initial.icon) }
    var transition by remember { mutableStateOf(initial.transition) }
    var stepMs by remember { mutableFloatStateOf(initial.stepMs.toFloat()) }
    var perColor by remember { mutableStateOf(initial.durations != null) }
    var evenPace by remember { mutableStateOf(initial.evenPace) }
    /** one length per color, kept the same size as the color list */
    val lengths = remember {
        mutableStateListOf<Float>().apply { initial.colors.indices.forEach { add(initial.lengthOf(it).toFloat()) } }
    }
    val colors = remember { mutableStateListOf<Int>().apply { addAll(initial.colors) } }
    var pickerIndex by remember { mutableStateOf<Int?>(null) } // -1 = new color
    var confirmDelete by remember { mutableStateOf(false) }

    val running by vm.engine.runningId.collectAsStateWithLifecycle()
    val live by vm.engine.liveColor.collectAsStateWithLifecycle()
    val previewing = running == initial.id

    fun build() = initial.copy(
        name = name.trim().ifBlank { "My effect" },
        icon = icon,
        transition = transition,
        stepMs = if (perColor && lengths.isNotEmpty()) lengths.average().roundToInt() else stepMs.roundToInt(),
        durations = if (perColor) lengths.map { it.roundToInt() } else null,
        evenPace = evenPace,
        colors = colors.toList().ifEmpty { listOf(0xFFFFFF) },
    )

    fun close() {
        if (previewing) vm.stopEffect()
        onClose()
    }

    BackHandler { close() }

    Column(
        Modifier
            .fillMaxSize()
            .background(Bg)
            .windowInsetsPadding(WindowInsets.statusBars)
            .navigationBarsPadding()
            .imePadding()
    ) {
        // top bar
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { close() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
            Text(
                if (isNew) "New effect" else "Edit effect",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f),
            )
            Button(
                onClick = {
                    vm.saveEffect(build())
                    close()
                },
                colors = ButtonDefaults.buttonColors(containerColor = Violet),
                modifier = Modifier.padding(end = 8.dp),
            ) { Text("Save") }
        }

        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
        ) {
            // live preview
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(120.dp)
                    .clip(RoundedCornerShape(26.dp))
                    .background(if (previewing) live.toComposeColor() else Surface1),
                contentAlignment = Alignment.Center,
            ) {
                if (!previewing) {
                    com.necula.lumenstrip.ui.components.GradientStrip(
                        colors.toList(),
                        Modifier.align(Alignment.BottomCenter).padding(horizontal = 20.dp, vertical = 16.dp),
                        height = 4.dp,
                    )
                }
                Box(
                    Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(if (previewing) Color.Black.copy(alpha = 0.35f) else Violet)
                        .clickable {
                            if (previewing) vm.stopEffect() else vm.playCustom(build())
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (previewing) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                        if (previewing) "Stop preview" else "Preview on strip",
                        tint = Color.White,
                        modifier = Modifier.size(34.dp),
                    )
                }
            }
            Text(
                if (previewing) "Previewing on your strip. Changes apply when you hit play again"
                else "Tap play to preview it on the strip",
                style = MaterialTheme.typography.bodySmall,
                color = TextLo,
                modifier = Modifier.padding(top = 8.dp),
            )

            Spacer(Modifier.height(20.dp))
            OutlinedTextField(
                value = name,
                onValueChange = { if (it.length <= 28) name = it },
                label = { Text("Name") },
                placeholder = { Text("My effect") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Violet,
                    unfocusedBorderColor = Surface3,
                ),
            )

            Spacer(Modifier.height(22.dp))
            Text("Icon", style = SectionLabel)
            Spacer(Modifier.height(10.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                itemsIndexed(EffectIcons.all) { _, (key, vec) ->
                    val sel = key == icon
                    Box(
                        Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (sel) Violet else Surface2)
                            .clickable { icon = key },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(vec, key, tint = if (sel) Color.White else TextLo)
                    }
                }
            }

            Spacer(Modifier.height(22.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Colors", style = SectionLabel, modifier = Modifier.weight(1f))
                Text("${colors.size}/$MAX_COLORS · tap to edit", style = MaterialTheme.typography.labelSmall, color = TextLo)
            }
            Spacer(Modifier.height(10.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                itemsIndexed(colors.toList()) { idx, c ->
                    Box {
                        Box(
                            Modifier
                                .size(54.dp)
                                .clip(CircleShape)
                                .background(c.toComposeColor())
                                .border(1.dp, Color.White.copy(alpha = 0.15f), CircleShape)
                                .clickable { pickerIndex = idx }
                        )
                        if (colors.size > 1) {
                            Box(
                                Modifier
                                    .align(Alignment.TopEnd)
                                    .offset(x = 4.dp, y = (-4).dp)
                                    .size(20.dp)
                                    .clip(CircleShape)
                                    .background(Surface3)
                                    .clickable {
                                        colors.removeAt(idx)
                                        if (idx < lengths.size) lengths.removeAt(idx)
                                    },
                                contentAlignment = Alignment.Center,
                            ) { Icon(Icons.Rounded.Close, "Remove", tint = Color.White, modifier = Modifier.size(13.dp)) }
                        }
                    }
                }
                if (colors.size < MAX_COLORS) {
                    item {
                        Box(
                            Modifier
                                .size(54.dp)
                                .clip(CircleShape)
                                .border(1.5.dp, Surface3, CircleShape)
                                .clickable { pickerIndex = -1 },
                            contentAlignment = Alignment.Center,
                        ) { Icon(Icons.Rounded.Add, "Add color", tint = TextLo) }
                    }
                }
            }

            Spacer(Modifier.height(22.dp))
            Text("Transition", style = SectionLabel)
            Spacer(Modifier.height(8.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(Transition.entries) { _, t ->
                    FilterChip(
                        selected = t == transition,
                        onClick = { transition = t },
                        label = { Text(t.label) },
                        shape = RoundedCornerShape(50),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Violet,
                            selectedLabelColor = Color.White,
                            containerColor = Surface1,
                            labelColor = TextLo,
                        ),
                    )
                }
            }
            Text(transition.hint, style = MaterialTheme.typography.bodySmall, color = TextLo, modifier = Modifier.padding(top = 6.dp))

            Spacer(Modifier.height(22.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Speed", style = SectionLabel, modifier = Modifier.weight(1f))
                if (!perColor) {
                    Text(
                        "%.2fs per color".format(stepMs / 1000f),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Surface1)
                    .clickable {
                        perColor = !perColor
                        if (perColor) for (k in lengths.indices) lengths[k] = stepMs
                    }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Different length per color", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Each color gets its own time before moving to the next",
                        style = MaterialTheme.typography.bodySmall, color = TextLo,
                    )
                }
                androidx.compose.material3.Switch(
                    checked = perColor,
                    onCheckedChange = {
                        perColor = it
                        if (it) for (k in lengths.indices) lengths[k] = stepMs
                    },
                    colors = androidx.compose.material3.SwitchDefaults.colors(checkedTrackColor = Violet, checkedThumbColor = Color.White),
                )
            }
            Spacer(Modifier.height(8.dp))
            if (!perColor) {
                Slider(
                    value = stepMs,
                    onValueChange = { stepMs = it },
                    valueRange = 80f..5000f,
                    colors = SliderDefaults.colors(
                        thumbColor = Color.White,
                        activeTrackColor = MaterialTheme.colorScheme.primary,
                        inactiveTrackColor = Surface3,
                    ),
                )
                Row {
                    Text("Fast", style = MaterialTheme.typography.labelSmall, color = TextLo, modifier = Modifier.weight(1f))
                    Text("Slow", style = MaterialTheme.typography.labelSmall, color = TextLo)
                }
                if (transition == Transition.FADE) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Surface1)
                            .clickable { evenPace = !evenPace }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Even pace", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Moves at a steady speed: close colors pass quicker, far-apart ones get more time",
                                style = MaterialTheme.typography.bodySmall, color = TextLo,
                            )
                        }
                        androidx.compose.material3.Switch(
                            checked = evenPace,
                            onCheckedChange = { evenPace = it },
                            colors = androidx.compose.material3.SwitchDefaults.colors(checkedTrackColor = Violet, checkedThumbColor = Color.White),
                        )
                    }
                }
            } else {
                colors.forEachIndexed { idx, c ->
                    val next = colors[(idx + 1) % colors.size]
                    val len = lengths.getOrElse(idx) { stepMs }
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // this color → next color
                        Box(Modifier.size(22.dp).clip(CircleShape).background(c.toComposeColor()))
                        if (transition == Transition.FADE && colors.size > 1) {
                            Box(
                                Modifier.padding(horizontal = 4.dp).size(width = 18.dp, height = 4.dp).clip(RoundedCornerShape(2.dp))
                                    .background(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(c.toComposeColor(), next.toComposeColor())))
                            )
                            Box(Modifier.size(14.dp).clip(CircleShape).background(next.toComposeColor()))
                        }
                        Slider(
                            value = len,
                            onValueChange = { v -> if (idx < lengths.size) lengths[idx] = v },
                            valueRange = 80f..10000f,
                            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                            colors = SliderDefaults.colors(
                                thumbColor = Color.White,
                                activeTrackColor = c.toComposeColor(),
                                inactiveTrackColor = Surface3,
                            ),
                        )
                        Text(
                            "%.1fs".format(len / 1000f),
                            style = MaterialTheme.typography.labelLarge,
                            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                            modifier = Modifier.width(48.dp),
                        )
                    }
                }
                Text(
                    if (transition == Transition.FADE) "Time to fade from each color into the next one."
                    else "How long each color lasts.",
                    style = MaterialTheme.typography.bodySmall, color = TextLo, modifier = Modifier.padding(top = 4.dp),
                )
            }

            if (!isNew) {
                Spacer(Modifier.height(28.dp))
                OutlinedButton(
                    onClick = { confirmDelete = true },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Danger),
                ) {
                    Icon(Icons.Rounded.DeleteOutline, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Delete effect")
                }
            }
            Spacer(Modifier.height(32.dp))
        }
    }

    pickerIndex?.let { idx ->
        ColorPickerDialog(
            favorites = vm.favorites,
            initial = if (idx >= 0 && idx < colors.size) colors[idx] else 0xFF0080,
            onDismiss = { pickerIndex = null },
            onPick = { picked ->
                if (idx >= 0 && idx < colors.size) colors[idx] = picked else {
                    colors.add(picked)
                    lengths.add(stepMs)
                }
                pickerIndex = null
            },
            onLive = { vm.pickColorLive(it) },
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete “${initial.name}”?") },
            text = { Text("This can't be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    vm.deleteEffect(initial)
                    onClose()
                }) { Text("Delete", color = Danger) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
            containerColor = Surface1,
        )
    }
}

@Composable
fun ColorPickerDialog(
    initial: Int,
    onDismiss: () -> Unit,
    onPick: (Int) -> Unit,
    onLive: (Int) -> Unit,
    favorites: List<Int> = emptyList(),
) {
    val hsv0 = remember { rgbToHsv(initial) }
    var h by remember { mutableFloatStateOf(hsv0[0]) }
    var s by remember { mutableFloatStateOf(hsv0[1]) }
    var v by remember { mutableFloatStateOf(hsv0[2].coerceAtLeast(0.05f)) }
    var sliders by remember { mutableStateOf(false) }
    val rgb = hsvToRgb(h, s, v)

    fun setFromRgb(c: Int) {
        val n = rgbToHsv(c)
        if (n[1] > 0.01f) h = n[0]
        s = n[1]; v = n[2].coerceAtLeast(0.05f)
    }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
                .background(Surface1)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Pick a color", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                com.necula.lumenstrip.ui.components.PickerModeToggle(sliders = sliders, onChange = { sliders = it })
            }
            Spacer(Modifier.height(16.dp))
            if (!sliders) {
                ColorWheel(
                    hue = h,
                    saturation = s,
                    onChange = { nh, ns -> h = nh; s = ns; onLive(hsvToRgb(nh, ns, v)) },
                    modifier = Modifier.fillMaxWidth(0.9f),
                ) {
                    Box(Modifier.fillMaxSize().clip(CircleShape).background(rgb.toComposeColor()))
                }
                Spacer(Modifier.height(16.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Value", style = MaterialTheme.typography.labelMedium, color = TextLo, modifier = Modifier.width(48.dp))
                    Slider(
                        value = v,
                        onValueChange = { v = it; onLive(hsvToRgb(h, s, it)) },
                        valueRange = 0.05f..1f,
                        modifier = Modifier.weight(1f),
                        colors = SliderDefaults.colors(
                            thumbColor = Color.White,
                            activeTrackColor = rgb.toComposeColor(),
                            inactiveTrackColor = Surface3,
                        ),
                    )
                }
                Text(rgb.toHex(), style = MaterialTheme.typography.labelLarge, color = TextLo)
            } else {
                Box(Modifier.fillMaxWidth().height(72.dp).clip(RoundedCornerShape(20.dp)).background(rgb.toComposeColor()))
                Spacer(Modifier.height(16.dp))
                com.necula.lumenstrip.ui.components.HslPicker(
                    rgb = rgb,
                    onLive = { c -> setFromRgb(c); onLive(c) },
                    onRelease = { },
                )
            }
            if (favorites.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))
                Text("Favorites", style = MaterialTheme.typography.labelSmall, color = TextLo, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    items(favorites.size) { i ->
                        val c = favorites[i]
                        Box(
                            Modifier.size(36.dp).clip(CircleShape).background(c.toComposeColor())
                                .border(if (c == rgb) 2.dp else 0.dp, Color.White, CircleShape)
                                .clickable { setFromRgb(c); onLive(c) }
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("Cancel") }
                Spacer(Modifier.width(8.dp))
                Button(onClick = { onPick(rgb) }, colors = ButtonDefaults.buttonColors(containerColor = Violet)) { Text("Use color") }
            }
        }
    }
}
