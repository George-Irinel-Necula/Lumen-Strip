package com.necula.lumenstrip.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

private val HUES = listOf(
    Color(0xFFFF0000), Color(0xFFFFFF00), Color(0xFF00FF00),
    Color(0xFF00FFFF), Color(0xFF0000FF), Color(0xFFFF00FF), Color(0xFFFF0000),
)

/** Fraction of the radius reserved for the center content (power button). */
const val WHEEL_HOLE = 0.34f

fun rgbToHsv(rgb: Int): FloatArray {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(rgb or 0xFF000000.toInt(), hsv)
    return hsv
}

fun hsvToRgb(h: Float, s: Float, v: Float): Int =
    android.graphics.Color.HSVToColor(floatArrayOf(h, s, v)) and 0xFFFFFF

fun Int.toComposeColor(): Color = Color(this or 0xFF000000.toInt())

fun Int.toHex(): String = "#%06X".format(this and 0xFFFFFF)

/**
 * Hue/saturation donut wheel. Angle = hue, distance from the hole = saturation.
 * [onChange] fires continuously while dragging, [onRelease] when the finger lifts.
 */
@Composable
fun ColorWheel(
    hue: Float,
    saturation: Float,
    onChange: (hue: Float, sat: Float) -> Unit,
    modifier: Modifier = Modifier,
    onRelease: () -> Unit = {},
    center: @Composable BoxScope.() -> Unit = {},
) {
    val change by rememberUpdatedState(onChange)
    val release by rememberUpdatedState(onRelease)

    Box(
        modifier = modifier
            .aspectRatio(1f)
            .pointerInput(Unit) {
                fun pick(p: Offset): Boolean {
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val r = minOf(cx, cy)
                    val dx = p.x - cx
                    val dy = p.y - cy
                    val d = hypot(dx, dy)
                    var deg = Math.toDegrees(atan2(dy, dx).toDouble()).toFloat()
                    if (deg < 0) deg += 360f
                    val s = ((d - r * WHEEL_HOLE) / (r * (1 - WHEEL_HOLE))).coerceIn(0f, 1f)
                    change(deg, s)
                    return true
                }
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val r = minOf(cx, cy)
                    val d = hypot(down.position.x - cx, down.position.y - cy)
                    if (d < r * WHEEL_HOLE || d > r * 1.05f) return@awaitEachGesture
                    pick(down.position)
                    down.consume()
                    while (true) {
                        val event = awaitPointerEvent()
                        val ch = event.changes.firstOrNull() ?: break
                        if (!ch.pressed) break
                        pick(ch.position)
                        ch.consume()
                    }
                    release()
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.matchParentSize()) {
            val r = size.minDimension / 2f
            val c = Offset(size.width / 2f, size.height / 2f)
            drawCircle(brush = Brush.sweepGradient(HUES, center = c), radius = r, center = c)
            drawCircle(
                brush = Brush.radialGradient(
                    0f to Color.White,
                    WHEEL_HOLE to Color.White,
                    1f to Color.White.copy(alpha = 0f),
                    center = c,
                    radius = r,
                ),
                radius = r,
                center = c,
            )
            // inner hole
            drawCircle(color = Color(0xFF09090F), radius = r * WHEEL_HOLE, center = c)

            // thumb
            val rad = Math.toRadians(hue.toDouble())
            val dist = r * WHEEL_HOLE + saturation * r * (1 - WHEEL_HOLE)
            val tp = Offset(c.x + (cos(rad) * dist).toFloat(), c.y + (sin(rad) * dist).toFloat())
            val thumbColor = hsvToRgb(hue, saturation, 1f).toComposeColor()
            drawCircle(Color.Black.copy(alpha = 0.35f), radius = 17.dp2px(this.density), center = tp.copy(y = tp.y + 2f))
            drawCircle(thumbColor, radius = 14.dp2px(this.density), center = tp)
            drawCircle(Color.White, radius = 14.dp2px(this.density), center = tp, style = Stroke(width = 3.dp2px(this.density)))
        }
        Box(Modifier.fillMaxSize(WHEEL_HOLE * 0.82f), contentAlignment = Alignment.Center, content = center)
    }
}

private fun Int.dp2px(density: Float): Float = this * density
