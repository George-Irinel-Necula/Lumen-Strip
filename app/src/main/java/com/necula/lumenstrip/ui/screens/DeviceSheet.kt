package com.necula.lumenstrip.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.necula.lumenstrip.LedController
import com.necula.lumenstrip.ui.components.Help
import com.necula.lumenstrip.ui.components.InfoButton
import com.necula.lumenstrip.ble.BleLedManager
import com.necula.lumenstrip.ble.ProtocolVariant
import com.necula.lumenstrip.ui.theme.Danger
import com.necula.lumenstrip.ui.theme.Ok
import com.necula.lumenstrip.ui.theme.SectionLabel
import com.necula.lumenstrip.ui.theme.Surface1
import com.necula.lumenstrip.ui.theme.Surface2
import com.necula.lumenstrip.ui.theme.Surface3
import com.necula.lumenstrip.ui.theme.TextLo
import com.necula.lumenstrip.ui.theme.Violet

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeviceSheet(vm: LedController, onDismiss: () -> Unit, onCalibrate: (String) -> Unit, onAddStrip: () -> Unit) {
    val saved by vm.ble.saved.collectAsStateWithLifecycle()
    val links by vm.ble.links.collectAsStateWithLifecycle()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var renaming by remember { mutableStateOf<BleLedManager.SavedDevice?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Surface1,
    ) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            // ------------------------------------------------------ my strips
            if (saved.isNotEmpty()) {
                Text("My strips", style = SectionLabel)
                Spacer(Modifier.height(10.dp))
                saved.forEach { d ->
                    val st = links[d.address]?.status ?: BleLedManager.Status.DISCONNECTED
                    val rssi = links[d.address]?.rssi
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(Surface2)
                            .padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 12.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier.size(10.dp).clip(CircleShape).background(
                                    when (st) {
                                        BleLedManager.Status.CONNECTED -> Ok
                                        BleLedManager.Status.CONNECTING -> Color(0xFFFBBF24)
                                        BleLedManager.Status.DISCONNECTED -> Surface3
                                    }
                                )
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(d.name, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    when (st) {
                                        BleLedManager.Status.CONNECTED -> "Connected" + (rssi?.let { " · $it dBm" } ?: "")
                                        BleLedManager.Status.CONNECTING -> "Connecting…"
                                        BleLedManager.Status.DISCONNECTED -> "Not connected · tap to connect"
                                    },
                                    style = MaterialTheme.typography.bodySmall, color = TextLo,
                                    modifier = Modifier.clickable(enabled = st == BleLedManager.Status.DISCONNECTED) {
                                        vm.ble.connect(d.address)
                                    },
                                )
                            }
                            IconButton(onClick = { renaming = d }) { Icon(Icons.Rounded.Edit, "Rename", tint = TextLo) }
                            IconButton(onClick = { vm.forgetStrip(d.address) }) { Icon(Icons.Rounded.Close, "Remove", tint = TextLo) }
                        }
                        Spacer(Modifier.height(6.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(start = 22.dp)) {
                            items(ProtocolVariant.entries) { v ->
                                SettingChip(v.label, v == vm.variantFor(d.address), small = true) { vm.setVariantFor(d.address, v) }
                            }
                        }
                        val linkedTo = vm.calibrationLink(d.address)
                        val calibrated = remember(vm.calRev, linkedTo) { !vm.calibrationFor(d.address).isDefault }
                        Row(
                            Modifier
                                .padding(start = 22.dp, top = 6.dp, end = 10.dp)
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(Surface1)
                                .clickable(enabled = st == BleLedManager.Status.CONNECTED) { onCalibrate(d.address) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Rounded.Tune, null, tint = if (calibrated) Violet else TextLo, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(10.dp))
                            Text(
                                when {
                                    st != BleLedManager.Status.CONNECTED -> "Connect to calibrate colors"
                                    linkedTo != null -> "Shared with ${vm.ble.displayName(linkedTo)} · recalibrate both"
                                    calibrated -> "Colors calibrated · recalibrate"
                                    else -> "Calibrate colors to match the app"
                                },
                                style = MaterialTheme.typography.labelLarge,
                                color = if (st == BleLedManager.Status.CONNECTED) MaterialTheme.colorScheme.onSurface else TextLo,
                            )
                        }
                        val others = saved.filter { it.address != d.address }
                        if (others.isNotEmpty()) {
                            Row(
                                Modifier.padding(start = 22.dp, top = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("Calibration", style = MaterialTheme.typography.labelSmall, color = TextLo)
                                InfoButton(Help.CAL_SHARE)
                                Spacer(Modifier.width(8.dp))
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    item {
                                        SettingChip("Own", linkedTo == null, small = true) { vm.setCalibrationLink(d.address, null) }
                                    }
                                    items(others, key = { it.address }) { o ->
                                        SettingChip("Same as ${o.name}", linkedTo == o.address, small = true) {
                                            vm.setCalibrationLink(d.address, o.address)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (saved.size >= 2) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(Surface2)
                            .clickable { vm.setLinkedMode(!vm.linked) }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.Link, null, tint = if (vm.linked) Violet else TextLo)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Link strips", style = MaterialTheme.typography.titleSmall)
                                InfoButton(Help.LINK)
                            }
                            Text(
                                if (vm.linked) "All strips do the same thing, perfectly in sync"
                                else "Each strip has its own color and effect. Pick one at the top.",
                                style = MaterialTheme.typography.bodySmall, color = TextLo,
                            )
                        }
                        Switch(
                            checked = vm.linked,
                            onCheckedChange = { vm.setLinkedMode(it) },
                            colors = SwitchDefaults.colors(checkedTrackColor = Violet, checkedThumbColor = Color.White),
                        )
                    }
                    if (vm.linked) {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(Surface2)
                                .padding(horizontal = 14.dp, vertical = 12.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Flow offset", style = MaterialTheme.typography.titleSmall)
                                InfoButton(Help.FLOW)
                                Spacer(Modifier.weight(1f))
                                Text(
                                    if (vm.flowOffset <= 0f) "Off" else "${(vm.flowOffset * 100).roundToInt()}% of a color",
                                    style = MaterialTheme.typography.labelLarge, color = Violet,
                                )
                            }
                            Slider(
                                value = vm.flowOffset,
                                onValueChange = { vm.setFlowOffsetValue((it * 20f).roundToInt() / 20f) },
                                onValueChangeFinished = { vm.commitFlowOffset() },
                                valueRange = 0f..1.5f,
                                colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Violet, inactiveTrackColor = Surface3),
                            )
                            Text(
                                "RGBIC look: during fade effects, the second strip runs a little behind the first, so the colors flow from one to the other. Small values (20–40%) give a slightly different tint.",
                                style = MaterialTheme.typography.bodySmall, color = TextLo,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(20.dp))
            }

            // ------------------------------------------------------ add strip
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(Surface2)
                    .clickable { onAddStrip() }
                    .padding(horizontal = 14.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(38.dp).clip(CircleShape).background(Violet), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Add, null, tint = Color.White, modifier = Modifier.size(22.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Pair a strip", style = MaterialTheme.typography.titleSmall)
                    Text("Find and add a new controller", style = MaterialTheme.typography.bodySmall, color = TextLo)
                }
            }

        }
    }

    renaming?.let { d ->
        var text by remember(d.address) { mutableStateOf(d.name) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            containerColor = Surface1,
            title = { Text("Rename strip") },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { if (it.length <= 24) text = it },
                    singleLine = true,
                    placeholder = { Text("e.g. Desk, Bed") },
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Violet, unfocusedBorderColor = Surface3),
                )
            },
            confirmButton = {
                TextButton(onClick = { vm.ble.rename(d.address, text.trim()); renaming = null }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text("Cancel", color = Danger) } },
        )
    }
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PairSheet(vm: LedController, onDismiss: () -> Unit) {
    val devices by vm.ble.devices.collectAsStateWithLifecycle()
    val scanning by vm.ble.scanning.collectAsStateWithLifecycle()
    val saved by vm.ble.saved.collectAsStateWithLifecycle()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    LaunchedEffect(Unit) { vm.ble.startScan() }

    ModalBottomSheet(
        onDismissRequest = {
            vm.ble.stopScan()
            onDismiss()
        },
        sheetState = sheetState,
        containerColor = Surface1,
    ) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            // --------------------------------------------------- nearby devices
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Pair a strip", style = MaterialTheme.typography.titleLarge)
                    Text("Plug the strip in and keep your phone close", style = MaterialTheme.typography.bodySmall, color = TextLo)
                }
                if (scanning) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Violet)
                } else {
                    TextButton(onClick = { vm.ble.startScan() }) {
                        Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Scan")
                    }
                }
            }
            Spacer(Modifier.height(8.dp))

            val fresh = devices.filter { f -> saved.none { it.address == f.address } }
            if (fresh.isEmpty()) {
                Text(
                    if (scanning) "Looking for strips…"
                    else "Nothing new found. Make sure the strip is plugged in and close the duoCo / Lotus app. A controller only accepts one connection at a time.",
                    style = MaterialTheme.typography.bodyMedium, color = TextLo,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
            }
            Column(Modifier.heightIn(max = 320.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                fresh.forEach { d ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(Surface2)
                            .clickable { vm.connect(d); onDismiss() }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier.size(38.dp).clip(CircleShape)
                                .background(if (d.looksLikeLed) Violet else Surface3),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                if (d.looksLikeLed) Icons.Rounded.Lightbulb else Icons.Rounded.Bluetooth,
                                null, tint = Color.White, modifier = Modifier.size(20.dp),
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(d.name, style = MaterialTheme.typography.titleSmall)
                            Text(
                                (if (d.looksLikeLed) "LED controller · " else "") + "${d.rssi} dBm",
                                style = MaterialTheme.typography.bodySmall, color = TextLo,
                            )
                        }
                        Text("Add", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingChip(label: String, selected: Boolean, small: Boolean = false, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, style = if (small) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelLarge) },
        shape = RoundedCornerShape(50),
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = Violet,
            selectedLabelColor = Color.White,
            containerColor = if (small) Surface1 else Surface2,
            labelColor = TextLo,
        ),
    )
}

/** Row of strip chips shown under the title in separate mode. */
@Composable
fun StripSwitcher(vm: LedController) {
    val saved by vm.ble.saved.collectAsStateWithLifecycle()
    val links by vm.ble.links.collectAsStateWithLifecycle()
    if (vm.linked || saved.size < 2) return
    val focusedId = vm.focused.id
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 6.dp),
    ) {
        items(saved, key = { it.address }) { d ->
            val sel = d.address == focusedId
            val connected = links[d.address]?.status == BleLedManager.Status.CONNECTED
            Row(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (sel) Violet else Surface2)
                    .clickable { vm.selectStrip(d.address) }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(if (connected) Ok else Color(0xFF55556A)))
                Spacer(Modifier.width(8.dp))
                Text(d.name, style = MaterialTheme.typography.labelLarge, color = if (sel) Color.White else TextLo)
            }
        }
    }
}
