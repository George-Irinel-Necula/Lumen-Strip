package com.necula.lumenstrip.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils
import com.necula.lumenstrip.ui.theme.Surface1
import com.necula.lumenstrip.ui.theme.Surface2
import com.necula.lumenstrip.ui.theme.Surface3
import com.necula.lumenstrip.ui.theme.TextLo
import com.necula.lumenstrip.ui.theme.Violet
import kotlin.math.roundToInt

fun rgbToHsl(rgb: Int): FloatArray {
    val out = FloatArray(3)
    ColorUtils.colorToHSL(rgb or 0xFF000000.toInt(), out)
    return out
}

fun hslToRgb(h: Float, s: Float, l: Float): Int =
    ColorUtils.HSLToColor(floatArrayOf(h, s, l)) and 0xFFFFFF

/**
 * Hue / Saturation / Lightness sliders plus a hex field.
 * [onLive] fires while dragging, [onRelease] when the finger lifts (or a hex code is entered).
 */
@Composable
fun HslPicker(
    rgb: Int,
    onLive: (Int) -> Unit,
    onRelease: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val start = remember { rgbToHsl(rgb) }
    var h by remember { mutableFloatStateOf(start[0]) }
    var s by remember { mutableFloatStateOf(start[1]) }
    var l by remember { mutableFloatStateOf(start[2]) }

    // a color picked elsewhere (swatch, wheel, hex) moves the sliders too
    LaunchedEffect(rgb) {
        if (rgb != hslToRgb(h, s, l)) {
            val n = rgbToHsl(rgb)
            if (n[1] > 0.01f && n[2] in 0.01f..0.99f) h = n[0] // keep hue when gray
            s = n[1]; l = n[2]
        }
    }

    fun push() = onLive(hslToRgb(h, s, l))

    Column(modifier) {
        HslRow("Hue", "${h.roundToInt()}°") {
            GradientSlider(
                value = h / 360f,
                colors = (0..6).map { hslToRgb(it * 60f % 360f, s.coerceAtLeast(0.15f), l.coerceIn(0.25f, 0.75f)).toComposeColor() },
                thumb = hslToRgb(h, s, l).toComposeColor(),
                onChange = { h = it * 359.9f; push() },
                onRelease = onRelease,
            )
        }
        HslRow("Saturation", "${(s * 100).roundToInt()}%") {
            GradientSlider(
                value = s,
                colors = listOf(hslToRgb(h, 0f, l).toComposeColor(), hslToRgb(h, 1f, l).toComposeColor()),
                thumb = hslToRgb(h, s, l).toComposeColor(),
                onChange = { s = it; push() },
                onRelease = onRelease,
            )
        }
        HslRow("Lightness", "${(l * 100).roundToInt()}%") {
            GradientSlider(
                value = l,
                colors = listOf(Color.Black, hslToRgb(h, s, 0.5f).toComposeColor(), Color.White),
                thumb = hslToRgb(h, s, l).toComposeColor(),
                onChange = { l = it; push() },
                onRelease = onRelease,
            )
        }
        Spacer(Modifier.height(4.dp))
        HexField(rgb) { picked ->
            val n = rgbToHsl(picked)
            h = n[0]; s = n[1]; l = n[2]
            onLive(picked)
            onRelease()
        }
    }
}

@Composable
private fun HslRow(label: String, value: String, slider: @Composable () -> Unit) {
    Column(Modifier.padding(bottom = 14.dp)) {
        Row(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
            Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            Text(value, style = MaterialTheme.typography.labelLarge, color = TextLo, fontFamily = FontFamily.Monospace)
        }
        slider()
    }
}

@Composable
private fun HexField(rgb: Int, onPick: (Int) -> Unit) {
    val focus = LocalFocusManager.current
    var text by remember(rgb) { mutableStateOf(rgb.toHex().drop(1)) }
    val valid = text.length == 6 && text.all { it.isDigit() || it.uppercaseChar() in 'A'..'F' }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Hex", style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(72.dp))
        OutlinedTextField(
            value = text,
            onValueChange = { v ->
                val clean = v.removePrefix("#").filter { it.isLetterOrDigit() }.take(6).uppercase()
                text = clean
                if (clean.length == 6 && clean.all { it.isDigit() || it in 'A'..'F' }) onPick(clean.toInt(16))
            },
            prefix = { Text("#", color = TextLo) },
            singleLine = true,
            isError = text.isNotEmpty() && text.length == 6 && !valid,
            textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Violet, unfocusedBorderColor = Surface3),
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(12.dp))
        Box(Modifier.height(48.dp).width(48.dp).clip(RoundedCornerShape(14.dp)).background(rgb.toComposeColor()))
    }
}

/** A slider whose track is a color gradient, with a thumb filled with the current color. */
@Composable
fun GradientSlider(
    value: Float,
    colors: List<Color>,
    thumb: Color,
    onChange: (Float) -> Unit,
    onRelease: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val change by rememberUpdatedState(onChange)
    val release by rememberUpdatedState(onRelease)
    Box(
        modifier
            .fillMaxWidth()
            .height(36.dp)
            .pointerInput(Unit) {
                val r = 18.dp.toPx()
                fun at(x: Float) = ((x - r) / (size.width - 2 * r)).coerceIn(0f, 1f)
                awaitEachGesture {
                    val down = awaitFirstDown()
                    change(at(down.position.x))
                    down.consume()
                    while (true) {
                        val ev = awaitPointerEvent()
                        val c = ev.changes.firstOrNull() ?: break
                        if (!c.pressed) break
                        change(at(c.position.x))
                        c.consume()
                    }
                    release()
                }
            }
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val r = 18.dp.toPx()
            val trackH = 14.dp.toPx()
            val top = (size.height - trackH) / 2
            drawRoundRect(
                brush = Brush.horizontalGradient(colors, startX = r, endX = size.width - r),
                topLeft = Offset(0f, top),
                size = Size(size.width, trackH),
                cornerRadius = CornerRadius(trackH / 2, trackH / 2),
            )
            val cx = r + value.coerceIn(0f, 1f) * (size.width - 2 * r)
            val c = Offset(cx, size.height / 2)
            drawCircle(Color.Black.copy(alpha = 0.35f), radius = 13.dp.toPx(), center = c.copy(y = c.y + 1.5f))
            drawCircle(thumb, radius = 12.dp.toPx(), center = c)
            drawCircle(Color.White, radius = 12.dp.toPx(), center = c, style = Stroke(width = 3.dp.toPx()))
        }
    }
}

/** "Wheel | Sliders" pill toggle. */
@Composable
fun PickerModeToggle(sliders: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .clip(RoundedCornerShape(50))
            .background(Surface1)
            .padding(4.dp)
    ) {
        listOf(false to "Wheel", true to "Sliders").forEach { (mode, label) ->
            val sel = mode == sliders
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (sel) Surface2 else Color.Transparent)
                    .clickable { onChange(mode) }
                    .padding(horizontal = 18.dp, vertical = 8.dp),
            ) {
                Text(label, style = MaterialTheme.typography.labelLarge, color = if (sel) Color.White else TextLo)
            }
        }
    }
}
