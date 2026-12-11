package com.necula.lumenstrip.ui.screens

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.delay
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.necula.lumenstrip.LedController
import com.necula.lumenstrip.ui.components.Help
import com.necula.lumenstrip.ui.components.InfoButton
import kotlin.math.roundToInt
import com.necula.lumenstrip.automation.Calibration
import com.necula.lumenstrip.ble.ColorOrder
import com.necula.lumenstrip.ui.components.toComposeColor
import com.necula.lumenstrip.ui.theme.Bg
import com.necula.lumenstrip.ui.theme.SectionLabel
import com.necula.lumenstrip.ui.theme.Surface1
import com.necula.lumenstrip.ui.theme.Surface2
import com.necula.lumenstrip.ui.theme.Surface3
import com.necula.lumenstrip.ui.theme.TextLo
import com.necula.lumenstrip.ui.theme.Violet

private enum class Primary(val label: String, val letter: Char, val rgb: Int) {
    RED("Red", 'R', 0xFF0000), GREEN("Green", 'G', 0x00FF00), BLUE("Blue", 'B', 0x0000FF)
}

private val TEST_COLORS = listOf(
    "Orange" to 0xFF8000,
    "Pink" to 0xFF4FA0,
    "Purple" to 0x8000FF,
    "Mint" to 0x40FFA0,
)

/**
 * Step-by-step calibration for one strip:
 * 0 intro → 1/2 wiring order → 3 white balance → 4 color curve → 5 done.
 */
@Composable
fun CalibrationWizard(vm: LedController, address: String, onClose: () -> Unit) {
    val name = vm.ble.displayName(address)
    val start = remember { vm.calibrationFor(address) }
    var step by remember { mutableIntStateOf(0) }
    val seen = remember { mutableStateListOf<Primary>() }   // what slot 1 and 2 showed
    var order by remember { mutableStateOf(vm.colorOrderFor(address)) }
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    var shareMsg by remember { mutableStateOf<String?>(null) }
    fun calText(): String {
        val ver = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"
        return Calibration.exportText(vm.calibrationFor(address), vm.colorOrderFor(address).name, name, ver)
    }
    // export / import as a .json file (Files, Drive, Downloads…)
    val saveFile = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) shareMsg = runCatching {
            context.contentResolver.openOutputStream(uri)?.use { it.write(calText().toByteArray()) }
            "Saved to file."
        }.getOrElse { "Couldn't save the file." }
    }
    var importClose by remember { mutableStateOf(false) }
    val openFile = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val got = runCatching {
            context.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() }
        }.getOrNull()?.let { Calibration.importText(it) }
        if (got == null) shareMsg = "That file has no calibration in it."
        else {
            val o = got.second?.let { n -> runCatching { ColorOrder.valueOf(n) }.getOrNull() } ?: vm.colorOrderFor(address)
            vm.saveCalibration(address, o, got.first)
            importClose = true
        }
    }
    var temp by remember { mutableFloatStateOf(start.temp) }
    var tint by remember { mutableFloatStateOf(start.tint) }
    val gains = Calibration.gainsFor(temp, tint)
    val gr = gains.first
    val gg = gains.second
    val gb = gains.third
    var gamma by remember { mutableFloatStateOf(start.gamma) }
    var testIdx by remember { mutableIntStateOf(0) }
    val shift = remember { mutableStateListOf<Float>().apply { addAll(start.hueShift) } }
    var anchor by remember { mutableIntStateOf(0) } // guided matching starts on red
    val matched = remember { mutableStateListOf<Int>() }
    var noLight by remember { mutableStateOf(false) }
    var lowR by remember { mutableFloatStateOf(start.lowR) }
    var lowG by remember { mutableFloatStateOf(start.lowG) }
    var lowB by remember { mutableFloatStateOf(start.lowB) }
    var lowFocus by remember { mutableIntStateOf(0) } // 0 = red, 1 = green, 2 = blue
    val pace = remember { mutableStateListOf<Float>().apply { addAll(start.pace) } }
    var paceSel by remember { mutableIntStateOf(4) } // start on Green
    var even by remember { mutableFloatStateOf(start.even) }
    var loopSec by remember { mutableFloatStateOf(14f) } // test rainbow: seconds per full loop
    var focusMode by remember { mutableStateOf(false) } // (unused now)
    val warp = remember { mutableStateListOf<Float>().apply { addAll(Calibration.normalizeWarp(start.timeWarp)) } }
    // fine-tune one section (colors + halfway points)
    var fineFrom by remember { mutableIntStateOf(8) } // Blue
    var fineTo by remember { mutableIntStateOf(10) } // Magenta
    val fineTaps = remember { mutableStateListOf<Float>() }
    fun warpAt(g: Int): Float = if (g >= 24) warp[0] + 360f else warp[g]
    fun fineLabel(g: Int): String = if (g % 2 == 1)
        "Halfway ${Calibration.ANCHORS[(g - 1) / 2 % 12]} → ${Calibration.ANCHORS[(g + 1) / 2 % 12]}"
        else Calibration.ANCHORS[g / 2 % 12]
    var tapPhase by remember { mutableIntStateOf(0) } // 0 = preview, 1 = countdown, 2 = tapping, 3 = done
    var countdown by remember { mutableIntStateOf(3) }
    /** hue (raw, degrees) where you saw each color, already corrected for reaction time */
    val taps = remember { mutableStateListOf<Float>() }
    var runStart by remember { mutableLongStateOf(0L) } // when the current stretch started
    var baseHue by remember { mutableFloatStateOf(0f) } // hue the current stretch started from
    var currentHue by remember { mutableFloatStateOf(0f) }
    var tapLoopSec by remember { mutableFloatStateOf(26f) }
    var tapMult by remember { mutableIntStateOf(1) } // slow-motion multiplier
    var retrySlow by remember { mutableFloatStateOf(1f) } // 2× extra slow right after an undo
    var tapResult by remember { mutableStateOf<String?>(null) }
    var focusSec by remember { mutableFloatStateOf(1f) } // around-color test: seconds per transition

    fun cal() = Calibration(gr, gg, gb, gamma, temp, tint, shift.toList(), lowR, lowG, lowB, pace.toList(), warp.toList(), even)
    fun nudge(dTemp: Float, dTint: Float) {
        temp = (temp + dTemp).coerceIn(-1f, 1f)
        tint = (tint + dTint).coerceIn(-1f, 1f)
    }

    LaunchedEffect(Unit) { vm.beginCalibration(address) }

    // keep the strip showing whatever the current step is testing
    LaunchedEffect(step, seen.size, gr, gg, gb, gamma, testIdx, order, anchor, shift.toList(), lowR, lowG, lowB, lowFocus) {
        when (step) {
            1 -> vm.previewOn(address, 0xFF0000, ColorOrder.RGB, null)   // raw slot 1
            2 -> vm.previewOn(address, 0x00FF00, ColorOrder.RGB, null)   // raw slot 2
            3 -> vm.previewOn(address, 0xFFFFFF, order, Calibration(gr, gg, gb, 1f))
            4 -> vm.previewOn(address, TEST_COLORS[testIdx].second, order, cal())
            5 -> vm.previewOn(address, anchorColor(anchor), order, cal())
            7 -> Unit // the test rainbow below runs on its own
            6 -> {
                // only the focused color, raw, at the chosen level
                val level = ((when (lowFocus) { 0 -> lowR; 1 -> lowG; else -> lowB }) * 255f).toInt().coerceIn(0, 255)
                val rgb = when (lowFocus) { 0 -> level shl 16; 1 -> level shl 8; else -> level }
                vm.previewOn(address, rgb, order, null)
            }
            else -> Unit
        }
    }

    // step 7: preview rainbow with the timing map, or the tap test itself
    val calNow by rememberUpdatedState(cal())
    val orderNow by rememberUpdatedState(order)
    val loopNow by rememberUpdatedState(loopSec)
    val tapLoopNow by rememberUpdatedState(tapLoopSec)
    LaunchedEffect(step == 7, tapPhase) {
        if (step != 7) return@LaunchedEffect
        val anchors = (0 until 12).map { anchorColor(it) }
        when (tapPhase) {
            1 -> {
                for (k in 3 downTo 1) {
                    countdown = k
                    vm.sendLedColor(address, vm.tapTestColor(calNow, 0f), orderNow)
                    delay(1000L)
                }
                taps.clear()
                baseHue = 0f
                currentHue = 0f
                retrySlow = 1f
                runStart = SystemClock.uptimeMillis()
                tapPhase = 2
            }
            2 -> {
                while (true) {
                    val loopMs = tapLoopNow * tapMult * retrySlow * 1000f
                    // plays forward from baseHue; Undo rewinds baseHue to your previous tap
                    val hue = baseHue + 360f * (SystemClock.uptimeMillis() - runStart) / loopMs
                    // the 12th tap is red again, a bit past the end of the loop (pink → red)
                    if (taps.size >= 12 || hue > 360f + Calibration.RED_RANGE + 15f) break
                    currentHue = hue
                    vm.sendLedColor(address, vm.tapTestColor(calNow, hue), orderNow)
                    delay(30L)
                }
                if (taps.size >= 11) {
                    // where (in raw hue) each color appeared to you; xs[0] = where red really starts
                    val xs = FloatArray(12)
                    val redTap = taps.getOrNull(11)?.minus(360f) ?: 0f
                    val r = Calibration.RED_RANGE
                    xs[0] = maxOf(minOf(redTap, r, taps[0] - 3f), -r, taps[10] - 360f + 3f)
                    for (k in 1..11) xs[k] = taps[k - 1]
                    for (k in 1..11) xs[k] = maxOf(xs[k - 1] + 3f, minOf(xs[k], xs[0] + 360f - 3f * (12 - k)))
                    for (k in 0..11) {
                        warp[2 * k] = xs[k]
                        warp[2 * k + 1] = (xs[k] + (if (k < 11) xs[k + 1] else xs[0] + 360f)) / 2f
                    }
                    tapResult = if (taps.size >= 12) "Timing measured. The strip now plays your new timing."
                        else "Timing measured (missed the last red tap, so red stays at its default)."
                } else {
                    tapResult = "Missed some colors (${taps.size}/11 taps). Try again, maybe a bit slower."
                }
                tapPhase = 3
            }
            4 -> {
                for (k in 3 downTo 1) {
                    countdown = k
                    vm.sendLedColor(address, vm.tapTestColor(calNow, warpAt(2 * fineFrom)), orderNow)
                    delay(1000L)
                }
                fineTaps.clear()
                baseHue = warpAt(2 * fineFrom)
                currentHue = baseHue
                retrySlow = 1f
                runStart = SystemClock.uptimeMillis()
                tapPhase = 5
            }
            5 -> {
                val n = 2 * (fineTo - fineFrom)
                val hStart = warpAt(2 * fineFrom)
                val hEnd = warpAt(2 * fineTo)
                while (true) {
                    // twice as slow as the main test (halfway points need time)
                    val spanMs = (fineTo - fineFrom) * tapLoopNow / 12f * 2f * tapMult * retrySlow * 1000f
                    val hue = baseHue + (hEnd - hStart) * (SystemClock.uptimeMillis() - runStart) / spanMs
                    if (fineTaps.size >= n || hue > hEnd + 15f) break
                    currentHue = hue
                    vm.sendLedColor(address, vm.tapTestColor(calNow, hue), orderNow)
                    delay(30L)
                }
                if (fineTaps.size >= n) {
                    for (j in 0 until n) {
                        val g = 2 * fineFrom + 1 + j
                        if (g >= 24) warp[0] = (fineTaps[j] - 360f).coerceIn(-Calibration.RED_RANGE, Calibration.RED_RANGE)
                        else warp[g] = fineTaps[j]
                    }
                    // keep the whole map strictly increasing
                    for (k in 1..23) warp[k] = maxOf(warp[k], warp[k - 1] + 1.5f).coerceAtMost(warp[0] + 360f - 1.5f * (24 - k))
                    tapResult = "Fine-tuned ${Calibration.ANCHORS[fineFrom]} → ${Calibration.ANCHORS[fineTo % 12]}."
                } else {
                    tapResult = "Missed some points (${fineTaps.size}/$n). Try again, maybe with more slow motion."
                }
                tapPhase = 3
            }
            else -> {
                // preview: equal time per color using the timing map
                var seg = 0
                while (true) {
                    val wsum = (0 until 12).sumOf { calNow.stepWeight(anchors[it]).toDouble() }.toFloat()
                    val ms = (loopNow * 1000f * calNow.stepWeight(anchors[seg]) / wsum).toLong().coerceAtLeast(80L)
                    val frames = (ms / 40L).toInt().coerceAtLeast(1)
                    for (f in 0..frames) {
                        vm.sendLedColor(address, vm.fadeColorWith(calNow, anchors[seg], anchors[(seg + 1) % 12], f / frames.toFloat(), true), orderNow)
                        delay(40L)
                    }
                    seg = (seg + 1) % 12
                }
            }
        }
    }

    fun close() {
        vm.endCalibration(address)
        onClose()
    }
    androidx.compose.runtime.LaunchedEffect(importClose) { if (importClose) close() }
    BackHandler {
        when (step) {
            0 -> close()
            1, 2, 3 -> { seen.clear(); step = if (step == 1) 0 else 1 }
            else -> step--
        }
    }

    fun pickSeen(p: Primary) {
        seen.add(p)
        if (step == 1) {
            step = 2
        } else {
            val third = Primary.entries.first { it !in seen }
            val letters = "${seen[0].letter}${seen[1].letter}${third.letter}"
            order = runCatching { ColorOrder.valueOf(letters) }.getOrDefault(ColorOrder.RGB)
            step = 3
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Bg)
            .windowInsetsPadding(WindowInsets.statusBars)
            .navigationBarsPadding()
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { close() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Close") }
            Column(Modifier.weight(1f)) {
                Text("Calibrate", style = MaterialTheme.typography.titleLarge)
                Text(name, style = MaterialTheme.typography.bodySmall, color = TextLo)
            }
            if (step in 1..7) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(end = 16.dp)) {
                    val idx = if (step <= 2) 0 else step - 2
                    repeat(6) { i ->
                        Box(Modifier.size(width = if (i == idx) 18.dp else 6.dp, height = 6.dp).clip(CircleShape)
                            .background(if (i <= idx) Violet else Surface3))
                    }
                }
            }
        }

        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            when (step) {
                0 -> {
                    Title("Match the strip to the app")
                    Body(
                        "LEDs show colors differently from a phone screen: whites look bluish and oranges turn yellow. " +
                            "This takes about a minute and fixes that for this strip."
                    )
                    Spacer(Modifier.height(16.dp))
                    Text("What each step fixes", style = SectionLabel)
                    Tip("Wiring: red shows as green, colors swapped")
                    Tip("White: whites look blue or pink")
                    Tip("Curve: orange looks yellow, pink looks white-ish")
                    Tip("Match colors: one color looks a bit off")
                    Tip("Dim levels: a color pops in suddenly in fades")
                    Tip("Fade timing & brightness: colors rush or linger, some look brighter")
                    Spacer(Modifier.height(10.dp))
                    Text("Before you start", style = SectionLabel)
                    Tip("Dim the room and look straight at the LEDs, not their reflection on the wall.")
                    Tip("Set your phone screen to a normal brightness, with eye comfort / night mode off.")
                    vm.calibrationLink(address)?.let { src ->
                        Tip("This strip shares its calibration with ${vm.ble.displayName(src)}, so changes apply to both. Wiring is still set per strip.")
                    }
                    if (!start.isDefault) {
                        Spacer(Modifier.height(16.dp))
                        OutlinedButton(onClick = { step = 5 }, modifier = Modifier.fillMaxWidth()) {
                            Text("Just match colors")
                        }
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(onClick = { step = 6 }, modifier = Modifier.fillMaxWidth()) {
                            Text("Just set dim levels")
                        }
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(onClick = { step = 7 }, modifier = Modifier.fillMaxWidth()) {
                            Text("Just set fade timing & brightness")
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                val ver = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"
                                clipboard.setText(AnnotatedString(Calibration.exportText(start, order.name, vm.ble.displayName(address), ver ?: "?")))
                                shareMsg = "Copied! Paste it in a message."
                            },
                            modifier = Modifier.weight(1f),
                        ) { Text("Copy calibration") }
                        OutlinedButton(
                            onClick = {
                                val got = clipboard.getText()?.text?.let { Calibration.importText(it) }
                                if (got == null) {
                                    shareMsg = "No calibration found in the clipboard."
                                } else {
                                    val o = got.second?.let { n -> runCatching { ColorOrder.valueOf(n) }.getOrNull() } ?: order
                                    vm.saveCalibration(address, o, got.first)
                                    shareMsg = null
                                    close()
                                }
                            },
                            modifier = Modifier.weight(1f),
                        ) { Text("Paste calibration") }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { saveFile.launch("NeoLumen calibration ${name.replace(Regex("[^A-Za-z0-9 _-]"), "")}.json") },
                            modifier = Modifier.weight(1f),
                        ) { Text("Save file") }
                        OutlinedButton(
                            onClick = { openFile.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
                            modifier = Modifier.weight(1f),
                        ) { Text("Load file") }
                        OutlinedButton(
                            onClick = {
                                val i = android.content.Intent(android.content.Intent.ACTION_SEND)
                                    .setType("text/plain")
                                    .putExtra(android.content.Intent.EXTRA_SUBJECT, "NeoLumen calibration ($name)")
                                    .putExtra(android.content.Intent.EXTRA_TEXT, calText())
                                context.startActivity(android.content.Intent.createChooser(i, "Share calibration"))
                            },
                            modifier = Modifier.weight(1f),
                        ) { Text("Share") }
                    }
                    shareMsg?.let { Text(it, style = MaterialTheme.typography.labelLarge, color = Violet, modifier = Modifier.padding(top = 6.dp)) }
                    if (!start.isDefault) {
                        TextButton(onClick = { vm.resetCalibration(address); close() }) {
                            Text(
                                if (vm.calibrationLink(address) != null) "Stop sharing, use no calibration on this strip"
                                else "Reset this strip to no calibration",
                                color = TextLo,
                            )
                        }
                    }
                }
                1, 2 -> {
                    Title("Step 1 · Wiring", fixes = "red shows as green, colors swapped", info = Help.WIRING)
                    Body(if (step == 1) "Your strip is now lit in one color. Which one do you see?" else "And now?")
                    Spacer(Modifier.height(20.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Primary.entries.filter { it !in seen }.forEach { p ->
                            Column(
                                Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(Surface1)
                                    .clickable { pickSeen(p) }
                                    .padding(vertical = 18.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Box(Modifier.size(56.dp).clip(CircleShape).background(p.rgb.toComposeColor()))
                                Spacer(Modifier.height(10.dp))
                                Text(p.label, style = MaterialTheme.typography.titleSmall)
                            }
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    TextButton(onClick = { noLight = true }) { Text("The strip isn't lighting up", color = TextLo) }
                    if (noLight) {
                        Body(
                            "Close this, open the device menu and switch this strip's type " +
                                "(ELK-BLEDOM ↔ ELK-BLEDOB / MELK), then try again."
                        )
                    }
                }
                3 -> {
                    Title("Step 2 · White", fixes = "whites look blue or pink", info = Help.WHITE)
                    Body("Look at the strip. What does its white look like? Tap until it looks plain white, then hit Next.")
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        NudgeButton("Too blue", Color(0xFF7FA8FF), Modifier.weight(1f)) { nudge(0.12f, 0f) }
                        NudgeButton("Too yellow", Color(0xFFFFD27F), Modifier.weight(1f)) { nudge(-0.12f, 0f) }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        NudgeButton("Too green", Color(0xFF9DFFB0), Modifier.weight(1f)) { nudge(0f, 0.12f) }
                        NudgeButton("Too pink", Color(0xFFFFA8E0), Modifier.weight(1f)) { nudge(0f, -0.12f) }
                    }
                    Spacer(Modifier.height(20.dp))
                    Text("Fine-tune", style = SectionLabel)
                    Spacer(Modifier.height(4.dp))
                    BalanceSlider("Cooler (bluer)", "Warmer (yellower)", Color(0xFF7FA8FF), Color(0xFFFFC266), temp) { temp = it }
                    BalanceSlider("Greener", "Pinker", Color(0xFF9DFFB0), Color(0xFFFF8FD0), tint) { tint = it }
                    Text(
                        "Sending R ${pct(gr)} · G ${pct(gg)} · B ${pct(gb)}",
                        style = MaterialTheme.typography.labelSmall, color = TextLo, fontFamily = FontFamily.Monospace,
                    )
                    Spacer(Modifier.height(10.dp))
                    Body(
                        "Heads up: RGB strips mix white from three tiny LEDs, so it'll never be as clean as a white bulb. " +
                            "Aim for \"no obvious color\", not perfect."
                    )
                    TextButton(onClick = { temp = 0f; tint = 0f }) { Text("Reset", color = TextLo) }
                }
                4 -> {
                    Title("Step 3 · Color curve", fixes = "orange looks yellow, pink looks white-ish", info = Help.CURVE)
                    Body("Move the slider until the strip looks like the color here. Check a few test colors.")
                    Spacer(Modifier.height(16.dp))
                    Reference(TEST_COLORS[testIdx].second.toComposeColor())
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TEST_COLORS.forEachIndexed { i, (label, rgb) ->
                            Column(
                                Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(if (i == testIdx) Surface2 else Color.Transparent)
                                    .clickable { testIdx = i }
                                    .padding(vertical = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Box(
                                    Modifier.size(28.dp).clip(CircleShape).background(rgb.toComposeColor())
                                        .border(if (i == testIdx) 2.dp else 0.dp, Color.White, CircleShape)
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(label, style = MaterialTheme.typography.labelSmall, color = TextLo)
                            }
                        }
                    }
                    Spacer(Modifier.height(18.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Curve", style = SectionLabel, modifier = Modifier.weight(1f))
                        Text("%.1f".format(gamma), style = MaterialTheme.typography.labelLarge, color = Violet, fontFamily = FontFamily.Monospace)
                    }
                    Slider(
                        value = gamma,
                        onValueChange = { gamma = it },
                        valueRange = 1f..3f,
                        colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Violet, inactiveTrackColor = Surface3),
                    )
                    Row {
                        Text("Too dark / too red", style = MaterialTheme.typography.labelSmall, color = TextLo, modifier = Modifier.weight(1f))
                        Text("Too yellow / washed out", style = MaterialTheme.typography.labelSmall, color = TextLo)
                    }
                    Body("Tip: most strips look right somewhere around 2.0–2.4. If one color still won't match, you can fix it on its own in the next step.")
                }
                5 -> {
                    val prev = (anchor + 11) % 12
                    val next = (anchor + 1) % 12
                    Title("Step 4 · Match each color", fixes = "one color looks a bit off", info = Help.MATCH)
                    Body(
                        "Compare the strip with the color below. Fix it until it looks the same, then tap Looks right. " +
                            "When every color matches standing still, fades flow evenly too."
                    )
                    Spacer(Modifier.height(14.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(Calibration.ANCHORS[anchor].uppercase(), style = SectionLabel, modifier = Modifier.weight(1f))
                        Text("${matched.size} / 12 matched", style = MaterialTheme.typography.labelLarge, color = Violet)
                    }
                    Spacer(Modifier.height(8.dp))
                    Box(
                        Modifier.fillMaxWidth().height(120.dp).clip(RoundedCornerShape(24.dp))
                            .background(anchorColor(anchor).toComposeColor())
                    )
                    Spacer(Modifier.height(14.dp))
                    Text("On the strip it looks…", style = MaterialTheme.typography.bodyMedium, color = TextLo)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        // looks too much like the previous color → lean toward the next one
                        NudgeButton("Too ${Calibration.ANCHORS[prev].lowercase()}", anchorColor(prev).toComposeColor(), Modifier.weight(1f)) {
                            shift[anchor] = (shift[anchor] + 0.1f).coerceIn(-1.5f, 1.5f)
                            matched.remove(anchor)
                        }
                        NudgeButton("Too ${Calibration.ANCHORS[next].lowercase()}", anchorColor(next).toComposeColor(), Modifier.weight(1f)) {
                            shift[anchor] = (shift[anchor] - 0.1f).coerceIn(-1.5f, 1.5f)
                            matched.remove(anchor)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = {
                            if (anchor !in matched) matched.add(anchor)
                            val nextUnmatched = (1..12).map { (anchor + it) % 12 }.firstOrNull { it !in matched }
                            if (nextUnmatched == null) step = 6 else anchor = nextUnmatched
                        },
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Violet),
                    ) { Text("Looks right  →") }
                    Spacer(Modifier.height(14.dp))
                    // overview: tap any color to jump to it
                    (0 until 12).chunked(6).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                            row.forEach { i ->
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .aspectRatio(1f)
                                        .clip(CircleShape)
                                        .background(anchorColor(i).toComposeColor())
                                        .border(if (i == anchor) 3.dp else 0.dp, Color.White, CircleShape)
                                        .clickable { anchor = i },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (i in matched) Icon(Icons.Rounded.Check, null, tint = Color.Black.copy(alpha = 0.6f), modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    LeanSlider(
                        left = Calibration.ANCHORS[prev], right = Calibration.ANCHORS[next],
                        leftColor = anchorColor(prev).toComposeColor(), rightColor = anchorColor(next).toComposeColor(),
                        value = shift[anchor],
                    ) { shift[anchor] = it; matched.remove(anchor) }
                    TextButton(onClick = { shift[anchor] = 0f; matched.remove(anchor) }) { Text("Reset this color", color = TextLo) }
                }
                6 -> {
                    Title("Step 5 · Dim levels", fixes = "a color pops in suddenly during fades", info = Help.DIM)
                    Body(
                        "Cheap controllers don't light the LEDs at all below a certain level, which makes fades pause on pure colors and then jump. " +
                            "For each color: tap it, then slide up from zero until the strip just starts to glow."
                    )
                    Spacer(Modifier.height(16.dp))
                    Tip("Look at the LEDs themselves in a dim room. The very first faint glow is what you're after.")
                    Spacer(Modifier.height(8.dp))
                    listOf(
                        Triple("Red", Color(0xFFFF4D4D), 0),
                        Triple("Green", Color(0xFF3DDC84), 1),
                        Triple("Blue", Color(0xFF4D7CFF), 2),
                    ).forEach { (label, tintC, idx) ->
                        val value = when (idx) { 0 -> lowR; 1 -> lowG; else -> lowB }
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(if (lowFocus == idx) Surface2 else Surface1)
                                .clickable { lowFocus = idx }
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(12.dp).clip(CircleShape).background(tintC))
                                Spacer(Modifier.width(10.dp))
                                Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                                Text(
                                    "${(value * 100).toInt()}%",
                                    style = MaterialTheme.typography.labelLarge, color = TextLo, fontFamily = FontFamily.Monospace,
                                )
                            }
                            Slider(
                                value = value,
                                onValueChange = { v ->
                                    lowFocus = idx
                                    when (idx) { 0 -> lowR = v; 1 -> lowG = v; else -> lowB = v }
                                },
                                valueRange = 0f..0.35f,
                                colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = tintC, inactiveTrackColor = Surface3),
                            )
                        }
                    }
                    Body("Typical values are 5–20%. Leave a color at 0% if it glows right from the start.")
                }
                7 -> {
                    Title("Step 6 · Fade timing", fixes = "some colors rush by, others linger", info = Help.TIMING)
                    when (tapPhase) {
                        1, 4 -> {
                            Spacer(Modifier.height(20.dp))
                            Text("Get ready… $countdown", style = MaterialTheme.typography.displaySmall)
                            Body(
                                if (tapPhase == 1) "The strip is red. When the rainbow starts, tap the moment the strip looks like the color shown."
                                else "The strip is ${Calibration.ANCHORS[fineFrom]}. It will fade slowly to ${Calibration.ANCHORS[fineTo % 12]}: tap at each color AND each halfway point."
                            )
                        }
                        5 -> {
                            val n = 2 * (fineTo - fineFrom)
                            val g = 2 * fineFrom + 1 + fineTaps.size
                            val done = fineTaps.size >= n
                            if (retrySlow != 1f) {
                                Text("Replaying 2× slower. Take your time.", style = MaterialTheme.typography.labelLarge, color = Violet,
                                    modifier = Modifier.padding(bottom = 6.dp))
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(if (done) "All tapped!" else "Tap when the strip looks", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                                Text("${fineTaps.size} / $n", style = MaterialTheme.typography.labelLarge, color = Violet)
                            }
                            Spacer(Modifier.height(8.dp))
                            Box(
                                Modifier.fillMaxWidth().height(110.dp).clip(RoundedCornerShape(24.dp))
                                    .background((android.graphics.Color.HSVToColor(floatArrayOf((g * 15f) % 360f, 1f, 1f)) and 0xFFFFFF).toComposeColor()),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(if (done) "" else fineLabel(g).uppercase(), style = MaterialTheme.typography.titleLarge, color = Color.Black.copy(alpha = 0.7f))
                            }
                            Spacer(Modifier.height(16.dp))
                            Button(
                                enabled = !done,
                                onClick = {
                                    if (fineTaps.size < n) {
                                        val spanMs = (fineTo - fineFrom) * tapLoopSec / 12f * 2f * tapMult * retrySlow * 1000f
                                        val back = (warpAt(2 * fineTo) - warpAt(2 * fineFrom)) * REACTION_MS / spanMs
                                        val prev = fineTaps.lastOrNull() ?: warpAt(2 * fineFrom)
                                        fineTaps.add((currentHue - back).coerceAtLeast(prev + 0.5f))
                                        if (retrySlow != 1f) {
                                            baseHue = currentHue
                                            runStart = SystemClock.uptimeMillis()
                                            retrySlow = 1f
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth().height(150.dp),
                                shape = RoundedCornerShape(28.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Violet),
                            ) { Text("TAP", style = MaterialTheme.typography.displaySmall) }
                            Row {
                                TextButton(onClick = {
                                    if (fineTaps.isNotEmpty()) {
                                        fineTaps.removeAt(fineTaps.lastIndex)
                                        baseHue = fineTaps.lastOrNull() ?: warpAt(2 * fineFrom)
                                        currentHue = baseHue
                                        retrySlow = 2f
                                        runStart = SystemClock.uptimeMillis()
                                    }
                                }) { Text("Undo & replay slower", color = TextLo) }
                                Spacer(Modifier.weight(1f))
                                TextButton(onClick = { tapPhase = 0 }) { Text("Stop", color = TextLo) }
                            }
                        }
                        2 -> {
                            val finishing = taps.size >= 12
                            val k = (taps.size + 1) % 12
                            if (retrySlow != 1f) {
                                Text(
                                    "Replaying 2× slower. Take your time.",
                                    style = MaterialTheme.typography.labelLarge, color = Violet, modifier = Modifier.padding(bottom = 6.dp),
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    when {
                                        finishing -> "All tapped!"
                                        taps.size == 11 -> "Last one: tap when the pink is fully gone"
                                        else -> "Tap when the strip looks"
                                    },
                                    style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f),
                                )
                                Text("${taps.size} / 12", style = MaterialTheme.typography.labelLarge, color = Violet)
                            }
                            Spacer(Modifier.height(8.dp))
                            Box(
                                Modifier.fillMaxWidth().height(110.dp).clip(RoundedCornerShape(24.dp))
                                    .background(anchorColor(k).toComposeColor()),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    Calibration.ANCHORS[k].uppercase(),
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = Color.Black.copy(alpha = 0.7f),
                                )
                            }
                            Spacer(Modifier.height(16.dp))
                            Button(
                                enabled = !finishing,
                                onClick = {
                                    if (taps.size < 12) {
                                        // subtract a typical reaction time (in hue degrees at the current speed)
                                        val loopMs = tapLoopSec * tapMult * retrySlow * 1000f
                                        val back = 360f * REACTION_MS / loopMs
                                        val prev = taps.lastOrNull() ?: 0f
                                        taps.add((currentHue - back).coerceAtLeast(prev + 1f))
                                        if (retrySlow != 1f) {
                                            // caught it: back to normal speed, continuing from here
                                            baseHue = currentHue
                                            runStart = SystemClock.uptimeMillis()
                                            retrySlow = 1f
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth().height(150.dp),
                                shape = RoundedCornerShape(28.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Violet),
                            ) { Text("TAP", style = MaterialTheme.typography.displaySmall) }
                            Row {
                                TextButton(onClick = {
                                    if (taps.isNotEmpty()) {
                                        taps.removeAt(taps.lastIndex)
                                        // rewind to where you saw the previous color, then replay 2× slower
                                        baseHue = taps.lastOrNull() ?: 0f
                                        currentHue = baseHue
                                        retrySlow = 2f
                                        runStart = SystemClock.uptimeMillis()
                                    }
                                }) { Text("Undo & replay slower", color = TextLo) }
                                Spacer(Modifier.weight(1f))
                                TextButton(onClick = { tapPhase = 0 }) { Text("Stop", color = TextLo) }
                            }
                        }
                        else -> {
                            Body(
                                "Tap along to set the timing: the strip plays a slow rainbow, and you tap the moment it looks like each color. " +
                                    "From that, every color gets an equal share of the time in fades. About 30 seconds."
                            )
                            tapResult?.let {
                                Spacer(Modifier.height(10.dp))
                                Text(it, style = MaterialTheme.typography.titleSmall, color = Violet)
                            }
                            Spacer(Modifier.height(14.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Tap test speed", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                                Text("${tapLoopSec.roundToInt()} s", style = MaterialTheme.typography.labelLarge, color = Violet, fontFamily = FontFamily.Monospace)
                            }
                            Slider(
                                value = tapLoopSec,
                                onValueChange = { tapLoopSec = it },
                                valueRange = 16f..45f,
                                colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Violet, inactiveTrackColor = Surface3),
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Slow motion", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                                Row(Modifier.clip(RoundedCornerShape(50)).background(Surface1).padding(3.dp)) {
                                    (1..4).forEach { m ->
                                        val sel = m == tapMult
                                        Box(
                                            Modifier
                                                .clip(RoundedCornerShape(50))
                                                .background(if (sel) Violet else Color.Transparent)
                                                .clickable { tapMult = m }
                                                .padding(horizontal = 14.dp, vertical = 6.dp),
                                        ) { Text("×$m", style = MaterialTheme.typography.labelLarge, color = if (sel) Color.White else TextLo) }
                                    }
                                }
                            }
                            Text(
                                "One loop takes ${(tapLoopSec * tapMult).roundToInt()} s (about ${"%.1f".format(tapLoopSec * tapMult / 12f)} s per color). After an undo, the replay runs 2× slower.",
                                style = MaterialTheme.typography.bodySmall, color = TextLo, modifier = Modifier.padding(top = 6.dp, bottom = 10.dp),
                            )
                            Button(
                                onClick = { tapResult = null; tapPhase = 1 },
                                modifier = Modifier.fillMaxWidth().height(52.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Violet),
                            ) { Text(if (tapResult == null) "Start tap test" else "Run tap test again") }
                            Spacer(Modifier.height(18.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Fine-tune a section", style = SectionLabel)
                                InfoButton(Help.FINE_TUNE)
                            }
                            Body("If one stretch still rushes (like blue → magenta), replay just that part twice as slow and also tap the halfway points.")
                            Spacer(Modifier.height(6.dp))
                            Text("From", style = MaterialTheme.typography.labelLarge)
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                (0..11).forEach { a ->
                                    AnchorPill(a, a == fineFrom) {
                                        fineFrom = a
                                        if (fineTo <= a) fineTo = (a + 2).coerceAtMost(12)
                                    }
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Text("To", style = MaterialTheme.typography.labelLarge)
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                (fineFrom + 1..12).forEach { a -> AnchorPill(a % 12, a == fineTo) { fineTo = a } }
                            }
                            Spacer(Modifier.height(8.dp))
                            val secAvg = (fineFrom until fineTo).map { pace[it % 12] }.average().toFloat()
                            Spacer(Modifier.height(6.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Time for this section", style = MaterialTheme.typography.labelLarge)
                                InfoButton(Help.SECTION_TIME)
                                Spacer(Modifier.weight(1f))
                                Text("×${"%.1f".format(secAvg)}", style = MaterialTheme.typography.labelLarge, color = Violet, fontFamily = FontFamily.Monospace)
                            }
                            Slider(
                                value = secAvg,
                                onValueChange = { v -> val r = (v * 10f).roundToInt() / 10f; (fineFrom until fineTo).forEach { pace[it % 12] = r } },
                                valueRange = 0.5f..2.5f,
                                colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Violet, inactiveTrackColor = Surface3),
                            )
                            Text(
                                "If this stretch changes too much too quickly (even with good timing), give it more time. The rest of the loop gets a bit faster, so the total stays the same. Watch the preview below.",
                                style = MaterialTheme.typography.bodySmall, color = TextLo, modifier = Modifier.padding(bottom = 6.dp),
                            )
                            OutlinedButton(
                                onClick = { tapResult = null; tapPhase = 4 },
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text("Fine-tune ${Calibration.ANCHORS[fineFrom]} → ${Calibration.ANCHORS[fineTo % 12]} (${2 * (fineTo - fineFrom)} taps)") }
                            Spacer(Modifier.height(18.dp))
                            Text("Preview", style = SectionLabel)
                            Body("The strip is playing a rainbow with your current timing. Each color should get the same time.")
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Preview speed", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                                Text("${loopSec.roundToInt()} s per loop", style = MaterialTheme.typography.labelLarge, color = Violet, fontFamily = FontFamily.Monospace)
                            }
                            Slider(
                                value = loopSec,
                                onValueChange = { loopSec = it },
                                valueRange = 4f..40f,
                                colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Violet, inactiveTrackColor = Surface3),
                            )
                            Spacer(Modifier.height(10.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Even brightness", style = MaterialTheme.typography.labelLarge)
                                InfoButton(Help.EVEN)
                                Spacer(Modifier.weight(1f))
                                Text("${(even * 100).roundToInt()}%", style = MaterialTheme.typography.labelLarge, color = Violet, fontFamily = FontFamily.Monospace)
                            }
                            Slider(
                                value = even,
                                onValueChange = { even = (it * 20f).roundToInt() / 20f },
                                valueRange = 0f..1f,
                                colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Violet, inactiveTrackColor = Surface3),
                            )
                            Text(
                                "Green and blue LEDs are way stronger than red, so yellow/green/cyan surge in brightness. Raise this until the rainbow stays about equally bright. 0% = full power on every color.",
                                style = MaterialTheme.typography.bodySmall, color = TextLo,
                            )
                            TextButton(onClick = { for (k in 0..23) warp[k] = k * 15f; tapResult = null }) {
                                Text("Reset timing", color = TextLo)
                            }
                        }
                    }
                }
                else -> {
                    Title("All set")
                    Body("Colors, fades and the schedule on $name now match the app. Built-in presets are generated by the controller itself, so calibration doesn't change those.")
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0xFF2D78, 0xFF8000, 0xFFFFFF, 0x00B4FF, 0x8000FF).forEach { c ->
                            Box(
                                Modifier.weight(1f).aspectRatio(1f).clip(CircleShape).background(c.toComposeColor())
                                    .clickable { vm.previewOn(address, c, order, cal()) }
                            )
                        }
                    }
                    Text("Tap a color to check it on the strip.", style = MaterialTheme.typography.bodySmall, color = TextLo,
                        modifier = Modifier.padding(top = 8.dp))
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "Wiring $order · R ${pct(gr)} · G ${pct(gg)} · B ${pct(gb)} · curve ${"%.1f".format(gamma)} · " +
                            "${shift.count { it != 0f }} colors tuned",
                        style = MaterialTheme.typography.labelSmall, color = TextLo, fontFamily = FontFamily.Monospace,
                    )
                }
            }
        }

        // bottom buttons
        Row(Modifier.fillMaxWidth().padding(20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            when (step) {
                0 -> Button(onClick = { seen.clear(); step = 1 }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Violet)) {
                    Text("Start")
                }
                1, 2 -> OutlinedButton(onClick = { seen.clear(); step = 3 }, modifier = Modifier.fillMaxWidth()) {
                    Text("Skip, keep current wiring ($order)")
                }
                3, 4, 5, 6, 7 -> {
                    OutlinedButton(onClick = { if (step == 3) { seen.clear(); step = 1 } else step-- }, modifier = Modifier.weight(1f)) { Text("Back") }
                    Button(onClick = { step++ }, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = Violet)) { Text("Next") }
                }
                else -> Button(
                    onClick = { vm.saveCalibration(address, order, cal()); close() },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = Violet),
                ) { Text("Save calibration") }
            }
        }
    }
}

private fun pct(v: Float) = "${(v * 100).toInt()}%"

/** typical time between seeing a change and tapping */
private const val REACTION_MS = 250L

@Composable
private fun AnchorPill(i: Int, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(if (selected) Violet else Surface1)
            .clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(anchorColor(i).toComposeColor()))
        Spacer(Modifier.width(6.dp))
        Text(Calibration.ANCHORS[i], style = MaterialTheme.typography.labelMedium, color = if (selected) Color.White else TextLo)
    }
}

private fun anchorColor(i: Int): Int =
    android.graphics.Color.HSVToColor(floatArrayOf(i * 30f, 1f, 1f)) and 0xFFFFFF

@Composable
private fun LeanSlider(left: String, right: String, leftColor: Color, rightColor: Color, value: Float, onChange: (Float) -> Unit) {
    Column {
        Slider(
            value = value,
            onValueChange = { onChange(if (kotlin.math.abs(it) < 0.04f) 0f else it) },
            // ±1 = 40°, extended to ±1.5 (60°) for strips that need a bigger push (e.g. green)
            valueRange = -1.5f..1.5f,
            colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Surface3, inactiveTrackColor = Surface3),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(leftColor))
            Spacer(Modifier.width(6.dp))
            Text("More ${left.lowercase()}", style = MaterialTheme.typography.labelSmall, color = TextLo, modifier = Modifier.weight(1f))
            Text("More ${right.lowercase()}", style = MaterialTheme.typography.labelSmall, color = TextLo)
            Spacer(Modifier.width(6.dp))
            Box(Modifier.size(8.dp).clip(CircleShape).background(rightColor))
        }
    }
}

@Composable
private fun Title(t: String, fixes: String? = null, info: Help? = null) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
        Text(t, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f, fill = false))
        info?.let { InfoButton(it) }
    }
    fixes?.let {
        Text("Fixes: $it", style = MaterialTheme.typography.labelLarge, color = com.necula.lumenstrip.ui.theme.VioletInk,
            modifier = Modifier.padding(top = 2.dp))
    }
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun Body(t: String) {
    Text(t, style = MaterialTheme.typography.bodyLarge, color = TextLo, modifier = Modifier.padding(top = 4.dp))
}

@Composable
private fun Tip(t: String) {
    Row(Modifier.padding(vertical = 4.dp)) {
        Box(Modifier.padding(top = 8.dp).size(6.dp).clip(CircleShape).background(Violet))
        Spacer(Modifier.width(10.dp))
        Text(t, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun Reference(c: Color) {
    Column {
        Text("In the app", style = SectionLabel)
        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxWidth().height(110.dp).clip(RoundedCornerShape(24.dp)).background(c))
    }
}

@Composable
private fun NudgeButton(label: String, dot: Color, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Surface1)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(18.dp).clip(CircleShape).background(dot))
        Spacer(Modifier.width(10.dp))
        Text(label, style = MaterialTheme.typography.titleSmall)
    }
}

@Composable
private fun BalanceSlider(left: String, right: String, leftColor: Color, rightColor: Color, value: Float, onChange: (Float) -> Unit) {
    Column {
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = -1f..1f,
            colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Surface3, inactiveTrackColor = Surface3),
        )
        Row {
            Text(left, style = MaterialTheme.typography.labelSmall, color = leftColor, modifier = Modifier.weight(1f))
            Text(right, style = MaterialTheme.typography.labelSmall, color = rightColor)
        }
        Spacer(Modifier.height(8.dp))
    }
}
