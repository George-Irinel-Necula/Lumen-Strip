package com.necula.lumenstrip

import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.necula.lumenstrip.ble.BleLedManager
import com.necula.lumenstrip.effects.CustomEffect
import com.necula.lumenstrip.ui.screens.AutoScreen
import com.necula.lumenstrip.ui.screens.CalibrationWizard
import com.necula.lumenstrip.ui.screens.ControlScreen
import com.necula.lumenstrip.ui.screens.DeviceSheet
import com.necula.lumenstrip.ui.screens.PairSheet
import com.necula.lumenstrip.ui.screens.EffectEditor
import com.necula.lumenstrip.ui.screens.PresetsScreen
import com.necula.lumenstrip.ui.screens.StripSwitcher
import com.necula.lumenstrip.ui.screens.StudioScreen
import com.necula.lumenstrip.ui.theme.Bg
import com.necula.lumenstrip.ui.theme.LumenTheme
import com.necula.lumenstrip.ui.theme.Ok
import com.necula.lumenstrip.ui.theme.Pink
import com.necula.lumenstrip.ui.theme.Surface1
import com.necula.lumenstrip.ui.theme.Surface2
import com.necula.lumenstrip.ui.theme.TextLo
import com.necula.lumenstrip.ui.theme.Violet

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            LumenTheme {
                LumenApp()
            }
        }
    }
}

private data class Tab(val label: String, val icon: ImageVector)

private val TABS = listOf(
    Tab("Color", Icons.Rounded.Palette),
    Tab("Studio", Icons.Rounded.AutoAwesome),
    Tab("Presets", Icons.Rounded.Tune),
    Tab("Auto", Icons.Rounded.Schedule),
)

@Composable
fun LumenApp(vm: LedController = (LocalContext.current.applicationContext as LumenApplication).controller) {
    val context = LocalContext.current
    val status by vm.ble.status.collectAsStateWithLifecycle()
    val deviceName by vm.ble.deviceName.collectAsStateWithLifecycle()
    val message by vm.ble.message.collectAsStateWithLifecycle()

    var tab by rememberSaveable { mutableIntStateOf(0) }
    var showDevices by remember { mutableStateOf(false) }
    var showPair by remember { mutableStateOf(false) }
    val savedStrips by vm.ble.saved.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<CustomEffect?>(null) }
    var editingIsNew by remember { mutableStateOf(false) }
    var calibrating by remember { mutableStateOf<String?>(null) }

    val enableBt = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (vm.ble.isBluetoothOn) vm.autoConnect()
    }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        if (res.values.all { it }) {
            if (vm.ble.isBluetoothOn) vm.autoConnect()
            else enableBt.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
        } else {
            Toast.makeText(context, "Bluetooth permission is needed to control the strip", Toast.LENGTH_LONG).show()
        }
    }

    fun ensureReady(then: () -> Unit) {
        when {
            !vm.ble.hasPermissions() -> permLauncher.launch(BleLedManager.requiredPermissions())
            !vm.ble.isBluetoothOn -> enableBt.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
            else -> then()
        }
    }

    LaunchedEffect(Unit) {
        if (vm.ble.status.value == BleLedManager.Status.DISCONNECTED) ensureReady { vm.autoConnect() }
    }

    LaunchedEffect(message) {
        message?.let {
            Toast.makeText(context, it, Toast.LENGTH_LONG).show()
            vm.ble.clearMessage()
        }
    }

    calibrating?.let { addr ->
        CalibrationWizard(vm, addr, onClose = { calibrating = null })
        return
    }

    val current = editing
    if (current != null) {
        EffectEditor(
            initial = current,
            isNew = editingIsNew,
            vm = vm,
            onClose = { editing = null },
        )
        return
    }

    Scaffold(
        containerColor = Bg,
        topBar = {
            Column {
                TopBar(
                    status = status,
                    deviceName = deviceName,
                    onDeviceClick = { ensureReady { if (savedStrips.isEmpty()) showPair = true else showDevices = true } },
                )
                StripSwitcher(vm)
            }
        },
        bottomBar = {
            NavigationBar(containerColor = Surface1, tonalElevation = 0.dp) {
                TABS.forEachIndexed { i, t ->
                    NavigationBarItem(
                        selected = tab == i,
                        onClick = { tab = i },
                        icon = { Icon(t.icon, contentDescription = t.label) },
                        label = { Text(t.label) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = Color.White,
                            selectedTextColor = Color.White,
                            indicatorColor = Violet,
                            unselectedIconColor = TextLo,
                            unselectedTextColor = TextLo,
                        ),
                    )
                }
            }
        },
        floatingActionButton = {
            if (tab == 1) {
                ExtendedFloatingActionButton(
                    onClick = {
                        editingIsNew = true
                        editing = CustomEffect.blank()
                    },
                    icon = { Icon(Icons.Rounded.Add, null) },
                    text = { Text("New effect") },
                    containerColor = Violet,
                    contentColor = Color.White,
                    shape = RoundedCornerShape(20.dp),
                )
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            AnimatedContent(
                targetState = tab,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "tabs",
            ) { t ->
                when (t) {
                    0 -> ControlScreen(vm)
                    1 -> StudioScreen(vm, onEdit = {
                        editingIsNew = false
                        editing = it
                    })
                    2 -> PresetsScreen(vm)
                    else -> AutoScreen(vm)
                }
            }
        }
    }

    if (showDevices) {
        DeviceSheet(
            vm,
            onDismiss = { showDevices = false },
            onCalibrate = { addr ->
                showDevices = false
                calibrating = addr
            },
            onAddStrip = { ensureReady { showDevices = false; showPair = true } },
        )
    }
    if (showPair) {
        PairSheet(vm, onDismiss = { showPair = false })
    }
}

@Composable
private fun TopBar(status: BleLedManager.Status, deviceName: String?, onDeviceClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(start = 20.dp, end = 16.dp, top = 10.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(color = com.necula.lumenstrip.ui.theme.VioletInk)) { append("Neo") }
                    append("Lumen")
                },
                style = MaterialTheme.typography.headlineMedium,
            )
        }
        val (dot, label) = when (status) {
            BleLedManager.Status.CONNECTED -> Ok to (deviceName ?: "Connected")
            BleLedManager.Status.CONNECTING -> com.necula.lumenstrip.ui.theme.Warning to "Connecting…"
            BleLedManager.Status.DISCONNECTED -> com.necula.lumenstrip.ui.theme.Danger to "Connect"
        }
        Row(
            Modifier
                .clip(RoundedCornerShape(50))
                .background(Surface2)
                .clickable(onClick = onDeviceClick)
                .padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
            Spacer(Modifier.width(8.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}
