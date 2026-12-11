package com.necula.lumenstrip.effects

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Runs custom effects on the phone: several times a second it pushes a frame to [output]
 * (which sends it to the strip). The controller itself only knows a few fixed animations,
 * so this is what makes fully custom fades possible.
 *
 * A frame is (from, to, t): "t of the way from color A to color B". The strip side
 * calibrates A and B and blends them on the LEDs, so calibration never bends the
 * in-between colors (no wobbles, no rushed sections).
 */
class EffectEngine(
    private val scope: CoroutineScope,
    /** [pos] = position in the color list (index + t) for fades, -1 otherwise (used for the flow offset) */
    private val output: (from: Int, to: Int, t: Float, wheel: Boolean, pos: Float) -> Unit,
    /** how long the fade a→b should take relative to others (per-strip pacing); null = default */
    private val distance: ((Int, Int) -> Float)? = null,
    /** extra time for a fade step starting at a color (calibration "section time"); null = none */
    private val timeWeight: ((Int) -> Float)? = null,
) {
    private var job: Job? = null

    private val _runningId = MutableStateFlow<String?>(null)
    val runningId: StateFlow<String?> = _runningId.asStateFlow()

    private val _liveColor = MutableStateFlow(0xFFFFFF)
    val liveColor: StateFlow<Int> = _liveColor.asStateFlow()

    /** live playback speed (1 = as designed) */
    @Volatile var speed: Float = 1f

    fun play(effect: CustomEffect) {
        stop()
        lastKey = Long.MIN_VALUE
        speed = effect.speed
        colors = effect.colors.ifEmpty { listOf(0xFFFFFF) }
        _runningId.value = effect.id
        liveFrames = effect.id.startsWith("music-")
        job = scope.launch(Dispatchers.Default) { runEffect(effect) }
    }

    fun stop() {
        job?.cancel()
        job = null
        _runningId.value = null
    }

    @Volatile private var lastKey = Long.MIN_VALUE
    /** music themes: send every frame (the light show is drawn on top of the engine's clock) */
    @Volatile var liveFrames = false

    /** Force the next frame to be sent even if unchanged (e.g. a strip just reconnected). */
    fun resend() { lastKey = Long.MIN_VALUE }

    private fun emit(c: Int) = emitFade(c, c, 0f)

    private fun emitFade(from: Int, to: Int, t: Float, wheel: Boolean = false, pos: Float = -1f) {
        val tt = t.coerceIn(0f, 1f)
        _liveColor.value = when {
            tt <= 0f -> from
            tt >= 1f -> to
            wheel -> hueMix(from, to, tt)
            else -> lerp(from, to, tt)
        }
        val key = (from.toLong() shl 40) xor (to.toLong() shl 12) xor
            ((tt * 1000f).roundToInt().toLong() shl 1) xor (if (wheel) 1L else 0L)
        if (key == lastKey && !liveFrames) return // nothing changed, save a Bluetooth packet
        lastKey = key
        output(from, to, tt, wheel, pos)
    }

    /** Updates per second sent to the strip (user setting, 5..25). Lower = less battery. */
    @Volatile var fps: Int = 15

    /** colors of the effect that's playing (for strips that trail behind, see the flow offset) */
    @Volatile var colors: List<Int> = emptyList()
        private set

    @Suppress("UNUSED_PARAMETER")
    private fun frameFor(stepMs: Long): Long = (1000L / fps.coerceIn(1, 60)).coerceAtLeast(16L)

    private suspend fun runEffect(e: CustomEffect) {
        val cols = e.colors.ifEmpty { listOf(0xFFFFFF) }
        val lengths = segmentLengths(e, cols, distance).let { base ->
            val tw = timeWeight
            if (tw == null || e.transition != Transition.FADE || cols.size < 2) base else {
                // stretch the chosen sections, shrink the rest: the loop keeps its total length
                val w = cols.map { tw(it).coerceIn(0.3f, 4f) }
                val weighted = base.mapIndexed { i, l -> l * w[i] }
                val k = base.sum() / weighted.sum().coerceAtLeast(1f)
                weighted.map { it * k }
            }
        }
        var i = 0
        while (true) {
            val step = (lengths[i % cols.size] / (speed.coerceIn(0.25f, 4f) * globalScale.coerceIn(0.25f, 2f))).toLong().coerceAtLeast(60L)
            val from = cols[i % cols.size]
            val to = cols[(i + 1) % cols.size]
            when (e.transition) {
                Transition.FADE -> {
                    val frame = frameFor(step)
                    val frames = max(1, (step / frame).toInt())
                    // two vivid colors: travel around the color wheel (stays bright and saturated)
                    val wheel = isVivid(from) && isVivid(to)
                    for (f in 0..frames) {
                        val t = f / frames.toFloat()
                        emitFade(from, to, t, wheel, pos = (i % cols.size) + t)
                        delay(frame)
                    }
                }
                Transition.JUMP -> {
                    emit(from)
                    // re-send occasionally so a reconnect picks the color up
                    lastKey = Long.MIN_VALUE
                    delay(step)
                }
                Transition.STROBE -> {
                    val on = min(step / 2, 120L).coerceAtLeast(30L)
                    emit(from)
                    delay(on)
                    emit(0)
                    delay((step - on).coerceAtLeast(30L))
                }
                Transition.BREATHE -> {
                    val frame = frameFor(step)
                    val frames = max(2, (step / frame).toInt())
                    for (f in 0..frames) {
                        val t = f / frames.toFloat()
                        val k = ((1 - cos(2 * PI * t)) / 2).toFloat()
                        emitFade(0, from, k) // blended on the LEDs with the perceptual curve
                        delay(frame)
                    }
                }
                Transition.FLICKER -> {
                    emitFade(0, lerp(from, to, Random.nextFloat()), 0.6f + Random.nextFloat() * 0.4f)
                    delay(Random.nextLong(40L, step.coerceAtLeast(41L) + 1))
                    i-- // stay on the same pair, the lerp mixes them
                }
            }
            i = (i + 1).mod(cols.size * 1000)
        }
    }

    companion object {
        /** app-wide speed for every effect (the "Speed of all effects" slider in Studio) */
        @Volatile var globalScale: Float = 0.7f

        private const val FRAME_MS = 40L

        private fun hsv(c: Int): FloatArray {
            val out = FloatArray(3)
            android.graphics.Color.colorToHSV(c or 0xFF000000.toInt(), out)
            return out
        }

        fun isVivid(c: Int): Boolean {
            val h = hsv(c)
            return h[1] >= 0.6f && h[2] >= 0.5f
        }

        /** Blend along the color wheel (shortest way round), keeping colors vivid. */
        fun hueMix(a: Int, b: Int, t: Float): Int {
            val x = hsv(a)
            val y = hsv(b)
            var d = y[0] - x[0]
            if (d > 180f) d -= 360f
            if (d < -180f) d += 360f
            val h = ((x[0] + d * t) % 360f + 360f) % 360f
            val s = x[1] + (y[1] - x[1]) * t
            val v = x[2] + (y[2] - x[2]) * t
            return android.graphics.Color.HSVToColor(floatArrayOf(h, s, v)) and 0xFFFFFF
        }

        /** How different the fade from a to b looks (perceptual path length in OKLab). */
        fun colorDistance(a: Int, b: Int): Float {
            val wheel = isVivid(a) && isVivid(b)
            val table = Perceptual.paceTable(
                { u -> if (wheel) hueMix(a, b, u) else lerp(a, b, u) },
                Perceptual::cone,
            )
            return Perceptual.length(table)
        }

        /**
         * Time for each step. With even pace (fades without custom per-color lengths) the
         * loop's total time is shared out by how far apart each pair of colors is, so the
         * fade moves at a steady speed instead of crawling through close colors and rushing
         * through distant ones.
         */
        fun segmentLengths(e: CustomEffect, cols: List<Int>, distance: ((Int, Int) -> Float)? = null): List<Float> {
            val base = cols.indices.map { e.lengthOf(it).toFloat() }
            if (e.durations != null || !e.evenPace || e.transition != Transition.FADE || cols.size < 2) return base
            val n = cols.size
            val dist = (0 until n).map { (distance ?: ::colorDistance)(cols[it], cols[(it + 1) % n]) }
            val avg = dist.average().toFloat()
            if (avg <= 0f) return base
            val w = dist.map { maxOf(it, avg * 0.3f) }
            val total = base.sum()
            val sum = w.sum()
            return w.map { total * it / sum }
        }

        /**
         * Perceptual crossfade. LEDs look much brighter than their power level at the low end
         * (20% power ≈ half as bright), so a plain blend makes the next color pop in almost
         * instantly. Blending in a "perceived" space makes the change look even over time.
         */
        fun mix(a: Int, b: Int, t: Float): Int {
            val tt = t.coerceIn(0f, 1f)
            fun ch(shift: Int): Int {
                val x = sqrt(((a shr shift) and 0xff) / 255f)
                val y = sqrt(((b shr shift) and 0xff) / 255f)
                val p = x + (y - x) * tt
                return (p * p * 255f).roundToInt().coerceIn(0, 255)
            }
            return (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
        }

        /**
         * Blend two already-calibrated LED colors: perceptual per channel (each channel only
         * moves one way, so no hue wobble), and brightness glides smoothly between the two
         * endpoints instead of dipping in the middle.
         */
        fun mixLed(a: Int, b: Int, t: Float): Int {
            val m = mix(a, b, t)
            fun maxCh(c: Int) = maxOf((c shr 16) and 0xff, (c shr 8) and 0xff, c and 0xff) / 255f
            val ma = sqrt(maxCh(a))
            val mb = sqrt(maxCh(b))
            val target = (ma + (mb - ma) * t.coerceIn(0f, 1f)).let { it * it }
            val cur = maxCh(m)
            if (cur <= 0f) return m
            val k = target / cur
            fun ch(shift: Int) = (((m shr shift) and 0xff) * k).roundToInt().coerceIn(0, 255)
            return (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
        }

        /** Straight blend of LED power levels with the brightness gliding between the two ends. */
        fun linearLed(a: Int, b: Int, t: Float): Int {
            val m = lerp(a, b, t)
            fun maxCh(c: Int) = maxOf((c shr 16) and 0xff, (c shr 8) and 0xff, c and 0xff) / 255f
            val target = maxCh(a) + (maxCh(b) - maxCh(a)) * t.coerceIn(0f, 1f)
            val cur = maxCh(m)
            if (cur <= 0f) return m
            val k = target / cur
            fun ch(shift: Int) = (((m shr shift) and 0xff) * k).roundToInt().coerceIn(0, 255)
            return (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
        }

        fun lerp(a: Int, b: Int, t: Float): Int {
            val tt = t.coerceIn(0f, 1f)
            fun ch(shift: Int): Int {
                val x = (a shr shift) and 0xff
                val y = (b shr shift) and 0xff
                return (x + (y - x) * tt).roundToInt().coerceIn(0, 255)
            }
            return (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
        }

        fun scale(c: Int, k: Float): Int {
            val kk = k.coerceIn(0f, 1f)
            val r = (((c shr 16) and 0xff) * kk).roundToInt()
            val g = (((c shr 8) and 0xff) * kk).roundToInt()
            val b = ((c and 0xff) * kk).roundToInt()
            return (r shl 16) or (g shl 8) or b
        }
    }
}
