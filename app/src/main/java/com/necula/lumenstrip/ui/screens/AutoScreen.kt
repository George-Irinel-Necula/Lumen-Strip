package com.necula.lumenstrip.ui.screens

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BluetoothDisabled
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import com.necula.lumenstrip.DebugLog
import com.necula.lumenstrip.ui.components.Help
import com.necula.lumenstrip.ui.components.InfoButton
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.necula.lumenstrip.LedController
import com.necula.lumenstrip.automation.ScheduleSlot
import com.necula.lumenstrip.automation.SlotAction
import com.necula.lumenstrip.automation.formatTime
import com.necula.lumenstrip.automation.nowMinutes
import com.necula.lumenstrip.ble.HwEffects
import com.necula.lumenstrip.effects.CustomEffect
import com.necula.lumenstrip.ui.components.SectionCard
import com.necula.lumenstrip.ui.components.stripBrush
import com.necula.lumenstrip.ui.components.toComposeColor
import com.necula.lumenstrip.ui.components.toHex
import com.necula.lumenstrip.ui.theme.Danger
import com.necula.lumenstrip.ui.theme.Ok
import com.necula.lumenstrip.ui.theme.Pink
import com.necula.lumenstrip.ui.theme.Surface1
import com.necula.lumenstrip.ui.theme.Surface2
import com.necula.lumenstrip.ui.theme.Surface3
import com.necula.lumenstrip.ui.theme.TextLo
import com.necula.lumenstrip.ui.theme.Violet
import kotlinx.coroutines.delay
import androidx.compose.foundation.horizontalScroll
import com.necula.lumenstrip.ui.theme.TextHi
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.animation.AnimatedVisibility
import kotlin.math.roundToInt
import com.necula.lumenstrip.ui.components.EffectSpeedSlider
import com.necula.lumenstrip.ui.components.formatSpeed

@SuppressLint("BatteryLife")
@Composable
fun AutoScreen(vm: LedController) {
    val context = LocalContext.current
    val slots by vm.slots.collectAsStateWithLifecycle()
    val effects by vm.effects.collectAsStateWithLifecycle()
    val rssi by vm.ble.rssi.collectAsStateWithLifecycle()

    var editingSlot by remember { mutableStateOf<ScheduleSlot?>(null) }
    var pickBtOffColor by remember { mutableStateOf(false) }
    var showTrouble by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    var debugMsg by remember { mutableStateOf<String?>(null) }
    var now by remember { mutableIntStateOf(nowMinutes()) }
    LaunchedEffect(Unit) { while (true) { delay(30_000); now = nowMinutes() } }

    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    fun enableBackground(on: Boolean) {
        if (on && Build.VERSION.SDK_INT >= 33) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        vm.setBackground(on)
    }

    val pm = context.getSystemService(PowerManager::class.java)
    val unrestricted = pm?.isIgnoringBatteryOptimizations(context.packageName) == true

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        SectionHeader("Schedule")
        // ------------------------------------------------------------ schedule
        ToggleCard(
            icon = Icons.Rounded.Schedule,
            title = "24h schedule",
            info = Help.SCHEDULE,
            subtitle = "Each slot runs until the next one starts",
            checked = vm.scheduleEnabled,
            onChecked = { vm.setSchedule(it) },
        ) {
            // Surprise me sits above the slot list so the list changing doesn't move the switch
            val favCount = effects.count { it.favorite }
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                    .background(if (vm.surpriseEnabled) com.necula.lumenstrip.ui.theme.VioletSoft else Surface2)
                    .padding(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Shuffle, null, tint = if (vm.surpriseEnabled) Violet else TextLo, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Surprise me", style = MaterialTheme.typography.titleSmall)
                            InfoButton(Help.SURPRISE)
                        }
                        Text(
                            when {
                                favCount == 0 && !vm.surpriseEnabled -> "Tap the heart on effects in Studio first."
                                vm.surpriseEnabled -> "On: a new favorite every ${if (vm.surpriseEveryMin == 0) "day" else if (vm.surpriseEveryMin < 60) "${vm.surpriseEveryMin} min" else "${vm.surpriseEveryMin / 60} h"}, off hours still off. Turn off = your schedule back."
                                else -> "Shuffles your favorites ($favCount) every 30 min while the lights are on; schedule off hours stay off. Your schedule is kept."
                            },
                            style = MaterialTheme.typography.bodySmall, color = TextLo,
                        )
                    }
                    Switch(
                        checked = vm.surpriseEnabled,
                        onCheckedChange = { on -> if (!on || favCount > 0) vm.setSurprise(on) },
                        colors = lumenSwitchColors(),
                    )
                }
                AnimatedVisibility(visible = vm.surpriseEnabled) {
                    Column {
                        Spacer(Modifier.height(10.dp))
                        Text("New favorite every", style = MaterialTheme.typography.labelLarge)
                        Spacer(Modifier.height(6.dp))
                        Row(
                            Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            listOf(30 to "30 min", 60 to "1 h", 120 to "2 h", 240 to "4 h", 0 to "Once a day").forEach { (m, label) ->
                                val sel = vm.surpriseEveryMin == m
                                Text(
                                    label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (sel) Color.White else TextLo,
                                    modifier = Modifier.clip(RoundedCornerShape(50)).background(if (sel) Violet else Surface1)
                                        .clickable { vm.setSurpriseEvery(m) }.padding(horizontal = 12.dp, vertical = 7.dp),
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Timeline(slots, effects, now)
            Spacer(Modifier.height(14.dp))
            val active = if (slots.isEmpty()) null else (slots.lastOrNull { it.startMin <= now } ?: slots.last())
            slots.forEach { slot ->
                SlotRow(slot, effects, isNow = slot.id == active?.id) { editingSlot = slot }
                Spacer(Modifier.height(8.dp))
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Fade between slots", style = MaterialTheme.typography.labelLarge)
                InfoButton(Help.SLOT_FADE)
                Spacer(Modifier.weight(1f))
                Text(
                    if (vm.scheduleFadeSec == 0) "instant" else "${vm.scheduleFadeSec} s",
                    style = MaterialTheme.typography.labelLarge, color = Violet,
                )
            }
            Slider(
                value = vm.scheduleFadeSec.toFloat(),
                onValueChange = { vm.setScheduleFade(it.roundToInt()) },
                valueRange = 0f..10f,
                steps = 9,
                colors = sliderColors(Violet),
            )
            Text(
                "When a new slot starts, the strip fades into it. Turning off fades out to dark first.",
                style = MaterialTheme.typography.bodySmall, color = TextLo,
            )
            Spacer(Modifier.height(14.dp))
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = {
                    val start = ((now / 30) * 30 + 60) % 1440
                    editingSlot = ScheduleSlot(startMin = start, action = SlotAction.COLOR, color = vm.color, effectId = effects.firstOrNull()?.id)
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Rounded.Add, null)
                Spacer(Modifier.width(6.dp))
                Text("Add time slot")
            }
        }

        SectionHeader("Away & Bluetooth")
        // ------------------------------------------------------------ presence
        ToggleCard(
            icon = Icons.AutoMirrored.Rounded.DirectionsWalk,
            title = "Off when I leave",
            info = Help.PRESENCE,
            subtitle = "Lights turn off when the signal gets weak and come back when you return",
            checked = vm.presenceEnabled,
            onChecked = { vm.setPresence(it) },
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(10.dp).clip(CircleShape)
                        .background(if (vm.away) Danger else Ok)
                )
                Spacer(Modifier.width(8.dp))
                Text(if (vm.away) "Away, lights off" else "Home", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.weight(1f))
                Text(
                    "Signal now: ${rssi?.let { "$it dBm" } ?: "—"}",
                    style = MaterialTheme.typography.labelLarge, color = TextLo, fontFamily = FontFamily.Monospace,
                )
            }
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Turn off below", style = MaterialTheme.typography.labelMedium, color = TextLo, modifier = Modifier.weight(1f))
                Text("${vm.presenceThreshold} dBm", style = MaterialTheme.typography.labelLarge, color = Violet)
            }
            Slider(
                value = vm.presenceThreshold.toFloat(),
                onValueChange = { vm.setPresenceDbm(it.roundToInt()) },
                valueRange = -100f..-55f,
                colors = sliderColors(Violet),
            )
            Row {
                Text("Far (front door)", style = MaterialTheme.typography.labelSmall, color = TextLo, modifier = Modifier.weight(1f))
                Text("Close (other room)", style = MaterialTheme.typography.labelSmall, color = TextLo)
            }
            Text(
                "Tip: stand at your front door, check “Signal now”, and set the slider a few dBm above it.",
                style = MaterialTheme.typography.bodySmall, color = TextLo,
                modifier = Modifier.padding(top = 10.dp),
            )
        }

        // ------------------------------------------------------- bluetooth off
        ToggleCard(
            icon = Icons.Rounded.BluetoothDisabled,
            title = "Bluetooth-off color",
            info = Help.BT_OFF,
            subtitle = "Turning Bluetooth off switches the strip to this color",
            checked = vm.btOffEnabled,
            onChecked = { vm.setBtOff(it) },
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Surface2)
                    .clickable { pickBtOffColor = true }
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(36.dp).clip(CircleShape)
                        .background(vm.btOffColor.toComposeColor())
                        .border(1.dp, Color.White.copy(alpha = 0.2f), CircleShape)
                )
                Spacer(Modifier.width(12.dp))
                Text(vm.btOffColor.toHex(), fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f))
                Text("Change", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
            }
            val watcherOn = com.necula.lumenstrip.service.BtToggleWatcher.isEnabled(context)
            Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(if (watcherOn) Ok else com.necula.lumenstrip.ui.theme.Warning))
                Spacer(Modifier.width(8.dp))
                Text(
                    if (watcherOn) "Toggle helper on, you're set" else "Needs the toggle helper (Accessibility)",
                    style = MaterialTheme.typography.bodySmall, color = if (watcherOn) TextHi else TextLo,
                )
            }
            if (!watcherOn) {
                OutlinedButton(
                    onClick = { context.startActivity(android.content.Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
                    modifier = Modifier.padding(top = 6.dp),
                ) { Text("Turn on toggle helper") }
            }
        }

        SectionHeader("App & battery")
        com.necula.lumenstrip.ui.components.SectionCard("Battery") {
            com.necula.lumenstrip.ui.components.BatteryUsage()
        }
        // ---------------------------------------------------------- background
        ToggleCard(
            icon = Icons.Rounded.BatteryChargingFull,
            title = "Background mode",
            info = Help.BACKGROUND,
            subtitle = "Keeps effects, the schedule and auto-off running with the app closed",
            checked = vm.backgroundEnabled,
            onChecked = { enableBackground(it) },
        ) {
            Text(
                "ColorOS kills background apps, so allow these two:",
                style = MaterialTheme.typography.bodySmall, color = TextLo,
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        context.startActivity(
                            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))
                        )
                    },
                    enabled = !unrestricted,
                    modifier = Modifier.weight(1f),
                ) { Text(if (unrestricted) "Battery ✓" else "Battery") }
                OutlinedButton(
                    onClick = {
                        context.startActivity(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                        )
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("App settings") }
            }
            Text(
                "In App settings → Battery usage, turn on “Allow background activity”.",
                style = MaterialTheme.typography.bodySmall, color = TextLo,
                modifier = Modifier.padding(top = 8.dp),
            )
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Pin notification", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Keeps the light controls (on/off, next, music) high in your notifications and brings them back if you swipe them away.",
                        style = MaterialTheme.typography.bodySmall, color = TextLo,
                    )
                }
                Switch(checked = vm.pinNotification, onCheckedChange = { vm.choosePinNotification(it) }, colors = lumenSwitchColors())
            }
            Spacer(Modifier.height(14.dp))
            Text("Quick Settings tiles", style = MaterialTheme.typography.titleSmall)
            Text(
                if (Build.VERSION.SDK_INT >= 33) "Add a tile to the panel you pull down from the top of the screen:"
                else "Pull down Quick Settings, tap the pencil and drag in Lights, Music mode or Surprise me.",
                style = MaterialTheme.typography.bodySmall, color = TextLo,
            )
            if (Build.VERSION.SDK_INT >= 33) {
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        Triple("Lights", com.necula.lumenstrip.service.PowerTile::class.java, com.necula.lumenstrip.R.drawable.ic_tile_power),
                        Triple("Music", com.necula.lumenstrip.service.MusicTile::class.java, com.necula.lumenstrip.R.drawable.ic_tile_music),
                        Triple("Surprise", com.necula.lumenstrip.service.SurpriseTile::class.java, com.necula.lumenstrip.R.drawable.ic_tile_shuffle),
                    ).forEach { (label, cls, icon) ->
                        OutlinedButton(
                            onClick = {
                                val sbm = context.getSystemService(android.app.StatusBarManager::class.java)
                                sbm?.requestAddTileService(
                                    android.content.ComponentName(context, cls),
                                    when (label) { "Lights" -> "Lights"; "Music" -> "Music mode"; else -> "Surprise me" },
                                    android.graphics.drawable.Icon.createWithResource(context, icon),
                                    context.mainExecutor,
                                ) { }
                            },
                            modifier = Modifier.weight(1f),
                        ) { Text(label, maxLines = 1) }
                    }
                }
            }
        }

        // ---------------------------------------------------------------- fps
        SectionCard("Updates per second", trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                InfoButton(Help.FPS)
                Text("${vm.fps}/s", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
        }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Speed, null, tint = TextLo)
                Slider(
                    value = vm.fps.toFloat(),
                    onValueChange = { vm.setFpsValue(it.roundToInt()) },
                    valueRange = 5f..LedController.MAX_FPS.toFloat(),
                    steps = LedController.MAX_FPS - 6,
                    modifier = Modifier.weight(1f).padding(start = 8.dp),
                    colors = sliderColors(MaterialTheme.colorScheme.primary),
                )
            }
            Row {
                Text("Battery saver", style = MaterialTheme.typography.labelSmall, color = TextLo, modifier = Modifier.weight(1f))
                Text("Smoothest", style = MaterialTheme.typography.labelSmall, color = TextLo)
            }
            Text(
                "Applies to custom effects. 10–15 looks smooth for most fades.",
                style = MaterialTheme.typography.bodySmall, color = TextLo,
                modifier = Modifier.padding(top = 8.dp),
            )
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("Save battery when the screen is off", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Drops to ${LedController.SAVER_FPS} updates/s and a lighter Bluetooth link while your screen is off, and goes back to full smoothness when you turn it on.",
                        style = MaterialTheme.typography.bodySmall, color = TextLo,
                    )
                }
                Switch(
                    checked = vm.screenSaver,
                    onCheckedChange = { vm.setScreenSaverOn(it) },
                    colors = lumenSwitchColors(),
                )
            }
        }
        // ------------------------------------------------------ troubleshooting
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { showTrouble = !showTrouble }.padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Troubleshooting", style = MaterialTheme.typography.titleMedium, color = TextLo, modifier = Modifier.weight(1f))
            Text(if (showTrouble) "Hide" else "Show", style = MaterialTheme.typography.labelLarge, color = Violet)
        }
        if (showTrouble) {
        // ------------------------------------------------------------ debug log
        SectionCard("Debug log", trailing = { InfoButton(Help.DEBUG) }) {
            Text(
                "Records Bluetooth on/off, connections, schedule and Bluetooth-off color events. Copy it and paste it in chat when something misbehaves.",
                style = MaterialTheme.typography.bodySmall, color = TextLo,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                Button(
                    onClick = {
                        val ver = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"
                        clipboard.setText(AnnotatedString(DebugLog.text(ver)))
                        debugMsg = "Copied!"
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Violet),
                ) { Text("Copy debug log") }
                OutlinedButton(onClick = { DebugLog.clear(); debugMsg = "Cleared" }) { Text("Clear") }
            }
            debugMsg?.let { Text(it, style = MaterialTheme.typography.labelLarge, color = Violet, modifier = Modifier.padding(top = 6.dp)) }
        }

        }
        Spacer(Modifier.height(12.dp))
    }

    editingSlot?.let { slot ->
        SlotEditorDialog(
            initial = slot,
            isNew = slots.none { it.id == slot.id },
            effects = effects,
            favorites = vm.favorites,
            onDismiss = { editingSlot = null },
            onSave = { vm.saveSlot(it); editingSlot = null },
            onDelete = { vm.deleteSlot(slot); editingSlot = null },
        )
    }
    if (pickBtOffColor) {
        ColorPickerDialog(
            favorites = vm.favorites,
            initial = vm.btOffColor,
            onDismiss = { pickBtOffColor = false },
            onPick = { vm.setBtOffColorValue(it); pickBtOffColor = false },
            onLive = { },
        )
    }
}

@Composable
private fun sliderColors(active: Color) = SliderDefaults.colors(
    thumbColor = Color.White,
    activeTrackColor = active,
    inactiveTrackColor = Surface3,
    activeTickColor = Color.Transparent,
    inactiveTickColor = Color.Transparent,
)

@Composable
private fun SectionHeader(t: String) {
    Text(t, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 10.dp))
}

@Composable
private fun ToggleCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onChecked: (Boolean) -> Unit,
    info: Help? = null,
    content: @Composable () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(Surface1)
            .padding(18.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(42.dp).clip(RoundedCornerShape(14.dp))
                    .background(if (checked) Violet else Surface2),
                contentAlignment = Alignment.Center,
            ) { Icon(icon, null, tint = Color.White) }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    info?.let { InfoButton(it) }
                }
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = TextLo)
            }
            Spacer(Modifier.width(8.dp))
            Switch(
                checked = checked,
                onCheckedChange = onChecked,
                colors = lumenSwitchColors(),
            )
        }
        Spacer(Modifier.height(16.dp))
        content()
    }
}

// ------------------------------------------------------------------ timeline

private fun slotBrush(slot: ScheduleSlot, effects: List<CustomEffect>): Brush = when (slot.action) {
    SlotAction.OFF -> Brush.linearGradient(listOf(Surface3, Surface3))
    SlotAction.COLOR -> Brush.linearGradient(listOf(slot.color.toComposeColor(), slot.color.toComposeColor()))
    SlotAction.PRESET -> stripBrush(HwEffects.all.firstOrNull { it.code == slot.presetCode }?.colors ?: listOf(0xFFFFFF))
    SlotAction.CUSTOM -> stripBrush(effects.firstOrNull { it.id == slot.effectId }?.colors ?: listOf(0x333344))
}

private fun slotLabel(slot: ScheduleSlot, effects: List<CustomEffect>): String {
    val base = when (slot.action) {
        SlotAction.OFF -> "Lights off"
        SlotAction.COLOR -> "Color ${slot.color.toHex()}"
        SlotAction.PRESET -> "Preset · " + (HwEffects.all.firstOrNull { it.code == slot.presetCode }?.name ?: "?")
        SlotAction.CUSTOM -> "Effect · " + (effects.firstOrNull { it.id == slot.effectId }?.name ?: "deleted (off)")
    }
    if (slot.action == SlotAction.OFF) return base
    val extra = listOfNotNull(
        slot.brightness?.let { "$it%" },
        slot.effectSpeed?.takeIf { slot.action == SlotAction.CUSTOM }?.let { formatSpeed(it) },
        slot.presetSpeed?.takeIf { slot.action == SlotAction.PRESET }?.let { "speed $it%" },
    )
    return if (extra.isEmpty()) base else base + " · " + extra.joinToString(" · ")
}

@Composable
private fun Timeline(slots: List<ScheduleSlot>, effects: List<CustomEffect>, now: Int) {
    if (slots.isEmpty()) {
        Text("No slots yet", color = TextLo)
        return
    }
    // segments across 00:00 → 24:00
    val segments = buildList {
        if (slots.first().startMin > 0) add(slots.first().startMin to slots.last())
        slots.forEachIndexed { i, s ->
            val end = if (i + 1 < slots.size) slots[i + 1].startMin else 1440
            if (end > s.startMin) add((end - s.startMin) to s)
        }
    }
    Box(Modifier.fillMaxWidth().height(30.dp)) {
        Row(
            Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp)),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            segments.forEach { (len, slot) ->
                Box(Modifier.weight(len.toFloat()).fillMaxHeight().background(slotBrush(slot, effects)))
            }
        }
        // "now" marker
        Row(Modifier.fillMaxSize()) {
            Spacer(Modifier.weight(now.coerceAtLeast(1).toFloat()))
            Box(Modifier.width(3.dp).fillMaxHeight().clip(RoundedCornerShape(2.dp)).background(Color.White))
            Spacer(Modifier.weight((1440 - now).coerceAtLeast(1).toFloat()))
        }
    }
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        listOf("00", "06", "12", "18", "24").forEach {
            Text(it, style = MaterialTheme.typography.labelSmall, color = TextLo)
        }
    }
}

@Composable
private fun SlotRow(slot: ScheduleSlot, effects: List<CustomEffect>, isNow: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Surface2)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(formatTime(slot.startMin), style = MaterialTheme.typography.titleMedium, fontFamily = FontFamily.Monospace)
        Spacer(Modifier.width(14.dp))
        Box(Modifier.size(22.dp).clip(CircleShape).background(slotBrush(slot, effects)))
        Spacer(Modifier.width(10.dp))
        Text(slotLabel(slot, effects), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f), maxLines = 1)
        if (isNow) {
            Text(
                "NOW",
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(Violet).padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }
        Icon(Icons.Rounded.ChevronRight, null, tint = TextLo)
    }
}

// ---------------------------------------------------------------- slot editor

@Composable
private fun SlotToggle(label: String, value: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.labelLarge)
            Text(value, style = MaterialTheme.typography.bodySmall, color = if (on) Violet else TextLo)
        }
        Switch(
            checked = on,
            onCheckedChange = onChange,
            colors = lumenSwitchColors(),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SlotEditorDialog(
    initial: ScheduleSlot,
    isNew: Boolean,
    effects: List<CustomEffect>,
    favorites: List<Int>,
    onDismiss: () -> Unit,
    onSave: (ScheduleSlot) -> Unit,
    onDelete: () -> Unit,
) {
    var startMin by remember { mutableIntStateOf(initial.startMin) }
    var action by remember { mutableStateOf(initial.action) }
    var color by remember { mutableIntStateOf(initial.color) }
    var preset by remember { mutableIntStateOf(initial.presetCode) }
    var effectId by remember { mutableStateOf(initial.effectId ?: effects.firstOrNull()?.id) }
    var showTime by remember { mutableStateOf(false) }
    var showColor by remember { mutableStateOf(false) }
    var brightOn by remember { mutableStateOf(initial.brightness != null) }
    var bright by remember { mutableIntStateOf(initial.brightness ?: 100) }
    var espOn by remember { mutableStateOf(initial.effectSpeed != null) }
    var esp by remember { mutableFloatStateOf(initial.effectSpeed ?: effects.firstOrNull { it.id == initial.effectId }?.speed ?: 1f) }
    var pspOn by remember { mutableStateOf(initial.presetSpeed != null) }
    var psp by remember { mutableIntStateOf(initial.presetSpeed ?: 50) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Surface1,
        title = { Text(if (isNew) "New time slot" else "Edit time slot") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Starts at", style = MaterialTheme.typography.labelSmall, color = TextLo)
                Text(
                    formatTime(startMin),
                    style = MaterialTheme.typography.displaySmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable { showTime = true }.padding(4.dp),
                )
                Spacer(Modifier.height(14.dp))
                Text("Do this", style = MaterialTheme.typography.labelSmall, color = TextLo)
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(SlotAction.entries) { a ->
                        FilterChip(
                            selected = a == action,
                            onClick = { action = a },
                            label = {
                                Text(
                                    when (a) {
                                        SlotAction.OFF -> "Off"
                                        SlotAction.COLOR -> "Color"
                                        SlotAction.PRESET -> "Preset"
                                        SlotAction.CUSTOM -> "Effect"
                                    }
                                )
                            },
                            shape = RoundedCornerShape(50),
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = Violet,
                                selectedLabelColor = Color.White,
                                containerColor = Surface2,
                                labelColor = TextLo,
                            ),
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                when (action) {
                    SlotAction.OFF -> Text("The strip turns off.", color = TextLo)
                    SlotAction.COLOR -> Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Surface2)
                            .clickable { showColor = true }.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(32.dp).clip(CircleShape).background(color.toComposeColor()))
                        Spacer(Modifier.width(12.dp))
                        Text(color.toHex(), fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f))
                        Text("Change", color = MaterialTheme.colorScheme.primary)
                    }
                    SlotAction.PRESET -> ChoiceList(
                        items = HwEffects.all.map { Triple(it.code.toString(), it.name, it.colors) },
                        selected = preset.toString(),
                        onSelect = { preset = it.toInt() },
                    )
                    SlotAction.CUSTOM -> if (effects.isEmpty()) {
                        Text("Make an effect in Studio first.", color = TextLo)
                    } else ChoiceList(
                        items = effects.map { Triple(it.id, it.name, it.colors) },
                        selected = effectId ?: "",
                        onSelect = { effectId = it },
                    )
                }
                if (action != SlotAction.OFF) {
                    Spacer(Modifier.height(14.dp))
                    SlotToggle("Set brightness", if (brightOn) "$bright%" else "Keep current", brightOn) { brightOn = it }
                    if (brightOn) {
                        Slider(
                            value = bright.toFloat(),
                            onValueChange = { bright = it.roundToInt().coerceIn(1, 100) },
                            valueRange = 1f..100f,
                            colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Violet, inactiveTrackColor = Surface3),
                        )
                    }
                }
                if (action == SlotAction.CUSTOM && effects.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    SlotToggle("Set speed", if (espOn) formatSpeed(esp) else "Effect's own", espOn) { espOn = it }
                    if (espOn) EffectSpeedSlider(esp, onChange = { esp = it }, onRelease = {})
                }
                if (action == SlotAction.PRESET) {
                    Spacer(Modifier.height(6.dp))
                    SlotToggle("Set speed", if (pspOn) "$psp%" else "Keep current", pspOn) { pspOn = it }
                    if (pspOn) {
                        Slider(
                            value = psp.toFloat(),
                            onValueChange = { psp = it.roundToInt().coerceIn(0, 100) },
                            valueRange = 0f..100f,
                            colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Violet, inactiveTrackColor = Surface3),
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(
                    initial.copy(
                        startMin = startMin,
                        action = action,
                        color = color,
                        presetCode = preset,
                        effectId = effectId,
                        brightness = if (brightOn && action != SlotAction.OFF) bright else null,
                        effectSpeed = if (espOn && action == SlotAction.CUSTOM) esp else null,
                        presetSpeed = if (pspOn && action == SlotAction.PRESET) psp else null,
                    )
                )
            }) { Text("Save") }
        },
        dismissButton = {
            Row {
                if (!isNew) TextButton(onClick = onDelete) { Text("Delete", color = Danger) }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )

    if (showTime) {
        val state = rememberTimePickerState(initialHour = startMin / 60, initialMinute = startMin % 60, is24Hour = true)
        AlertDialog(
            onDismissRequest = { showTime = false },
            containerColor = Surface1,
            text = { TimePicker(state = state) },
            confirmButton = {
                TextButton(onClick = {
                    startMin = state.hour * 60 + state.minute
                    showTime = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { showTime = false }) { Text("Cancel") } },
        )
    }
    if (showColor) {
        ColorPickerDialog(
            favorites = favorites,
            initial = color,
            onDismiss = { showColor = false },
            onPick = { color = it; showColor = false },
            onLive = { },
        )
    }
}

@Composable
private fun ChoiceList(items: List<Triple<String, String, List<Int>>>, selected: String, onSelect: (String) -> Unit) {
    Column(
        Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        items.forEach { (key, name, cols) ->
            val sel = key == selected
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (sel) Violet.copy(alpha = 0.25f) else Surface2)
                    .clickable { onSelect(key) }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(20.dp).clip(CircleShape).background(stripBrush(cols)))
                Spacer(Modifier.width(10.dp))
                Text(name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                if (sel) Box(Modifier.size(8.dp).clip(CircleShape).background(Violet))
            }
        }
    }
}

/** Violet Night switch: violet + white when on, quiet grey when off. */
@Composable
fun lumenSwitchColors() = SwitchDefaults.colors(
    checkedTrackColor = Violet, checkedThumbColor = Color.White, checkedBorderColor = Violet,
    uncheckedTrackColor = Surface3, uncheckedThumbColor = TextLo, uncheckedBorderColor = Surface3,
)
