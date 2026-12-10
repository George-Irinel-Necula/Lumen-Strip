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
 * Runs custom effects on the phone: it computes a color ~25 times a second and pushes
 * each frame to [output] (which sends it to the strip). The controller itself only knows
 * a few fixed animations, so this is what makes fully custom fades possible.
 */
class EffectEngine(
    private val scope: CoroutineScope,
    private val output: (Int) -> Unit,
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
        lastSent = -1
        speed = effect.speed
        _runningId.value = effect.id
        job = scope.launch(Dispatchers.Default) { runEffect(effect) }
    }

    fun stop() {
        job?.cancel()
        job = null
        _runningId.value = null
    }

    @Volatile private var lastSent = -1

    /** Force the next frame to be sent even if unchanged (e.g. a strip just reconnected). */
    fun resend() { lastSent = -1 }

    private fun emit(c: Int) {
        _liveColor.value = c
        if (c == lastSent) return // nothing changed, save a Bluetooth packet
        lastSent = c
        output(c)
    }

    /** Updates per second sent to the strip (user setting, 5..25). Lower = less battery. */
    @Volatile var fps: Int = 15

    @Suppress("UNUSED_PARAMETER")
    private fun frameFor(stepMs: Long): Long = (1000L / fps.coerceIn(1, 60)).coerceAtLeast(16L)

    private suspend fun runEffect(e: CustomEffect) {
        val cols = e.colors.ifEmpty { listOf(0xFFFFFF) }
        var i = 0
        while (true) {
            val step = (e.lengthOf(i % cols.size) / speed.coerceIn(0.25f, 4f)).toLong().coerceAtLeast(60L)
            val from = cols[i % cols.size]
            val to = cols[(i + 1) % cols.size]
            when (e.transition) {
                Transition.FADE -> {
                    val frame = frameFor(step)
                    val frames = max(1, (step / frame).toInt())
                    for (f in 0..frames) {
                        emit(mix(from, to, f / frames.toFloat()))
                        delay(frame)
                    }
                }
                Transition.JUMP -> {
                    emit(from)
                    // re-send occasionally so a reconnect picks the color up
                    lastSent = -1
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
                        emit(scale(from, k * k)) // LEDs look too bright at low power, so curve it
                        delay(frame)
                    }
                }
                Transition.FLICKER -> {
                    emit(scale(lerp(from, to, Random.nextFloat()), 0.45f + Random.nextFloat() * 0.55f))
                    delay(Random.nextLong(40L, step.coerceAtLeast(41L) + 1))
                    i-- // stay on the same pair, the lerp mixes them
                }
            }
            i = (i + 1).mod(cols.size * 1000)
        }
    }

    companion object {
        private const val FRAME_MS = 40L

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
