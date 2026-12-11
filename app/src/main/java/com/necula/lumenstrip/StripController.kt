package com.necula.lumenstrip

import android.content.SharedPreferences
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.necula.lumenstrip.automation.Mode
import com.necula.lumenstrip.ble.LedProtocol
import kotlin.math.roundToInt
import com.necula.lumenstrip.ble.ProtocolVariant
import com.necula.lumenstrip.effects.CustomEffect
import com.necula.lumenstrip.effects.EffectEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * State + effect engine for one "target". In linked mode there's a single group target
 * that sends to every connected strip; in separate mode each strip has its own.
 *
 * @param destinations addresses this target currently sends to
 */
class StripController(
    val id: String,
    private val hub: LedController,
    private val prefs: SharedPreferences,
    private val scope: CoroutineScope,
    private val destinations: () -> List<String>,
    defaultColor: Int,
    defaultBrightness: Int,
) {
    private val keyColor = if (id == GROUP) "color" else "s_${id}_color"
    private val keyBrightness = if (id == GROUP) "brightness" else "s_${id}_brightness"

    var power by mutableStateOf(true)
        private set
    var color by mutableIntStateOf(prefs.getInt(keyColor, defaultColor))
        private set
    var brightness by mutableIntStateOf(prefs.getInt(keyBrightness, defaultBrightness))
        private set
    var activeHw by mutableStateOf<Int?>(null)
        private set

    /** What should be playing (restored after reconnect / coming home). */
    var currentMode: Mode = Mode.Solid(color)
    private var modeBeforeOff: Mode = Mode.Solid(color)

    val engine: EffectEngine = EffectEngine(
        scope,
        output = { from, to, t, wheel, pos ->
            val off = hub.flowOffset
            val cols: List<Int> = engine.colors
            val isMusic = engine.runningId.value?.startsWith("music-") == true
            destinations().forEachIndexed { k, a ->
                val show = if (isMusic) hub.music.showFrame(hub.stripIndex(a)) else null
                if (show != null) {
                    // High/Extreme music show: color + brightness picked by the beat
                    hub.ble.sendLatest(a, KEY_COLOR, hub.fadeBytes(a, show.first, show.first, 0f, false, gain = show.second))
                } else if (k == 0 || off <= 0f || pos < 0f || cols.size < 2) {
                    hub.ble.sendLatest(a, KEY_COLOR, hub.fadeBytes(a, from, to, t, wheel, gain = if (isMusic) hub.music.gain() else 1f))
                } else {
                    // RGBIC-style flow: each next strip trails the first by [off] of a color
                    val n = cols.size
                    val p = (((pos - k * off) % n) + n) % n
                    val s = kotlin.math.floor(p).toInt() % n
                    val f = cols[s]
                    val g = cols[(s + 1) % n]
                    val w = EffectEngine.isVivid(f) && EffectEngine.isVivid(g)
                    hub.ble.sendLatest(a, KEY_COLOR, hub.fadeBytes(a, f, g, p - kotlin.math.floor(p), w, gain = if (isMusic) hub.music.gain() else 1f))
                }
            }
        },
        distance = { a, b -> hub.paceDistance(destinations().firstOrNull(), a, b) },
        timeWeight = { c -> destinations().firstOrNull()?.let { hub.calibrationFor(it).stepWeight(c) } ?: 1f },
    )

    // -------------------------------------------------------------- sending

    private inline fun cmd(build: (ProtocolVariant) -> ByteArray) {
        for (a in destinations()) hub.ble.send(a, build(hub.variantFor(a)))
    }

    private inline fun latest(key: String, build: (ProtocolVariant) -> ByteArray) {
        for (a in destinations()) hub.ble.sendLatest(a, key, build(hub.variantFor(a)))
    }

    private fun latestColor(rgb: Int) {
        for (a in destinations()) hub.ble.sendLatest(a, KEY_COLOR, hub.colorBytes(a, rgb))
    }

    private fun clearLatest(key: String) {
        for (a in destinations()) hub.ble.clearLatest(a, key)
    }

    // ---------------------------------------------------------------- modes

    fun applyMode(mode: Mode, force: Boolean = false) {
        com.necula.lumenstrip.DebugLog.log("${if (id == GROUP) "Strips" else hub.ble.displayName(id)}: play $mode")
        when (mode) {
            Mode.Off -> setPowerState(false)
            is Mode.Solid -> pickColor(mode.rgb)
            is Mode.Preset -> if (force || activeHw != mode.code) playHw(mode.code, mode.speed) else {
                ensureOn()
                mode.speed?.let { s -> latest(KEY_SPEED) { v -> LedProtocol.speed(s, v) } }
            }
            is Mode.Custom -> {
                val e = hub.findEffect(mode.effectId)
                when {
                    // an old song's theme that's gone: keep the light on in the last color
                    e == null && mode.effectId.startsWith("music-") -> pickColor(color)
                    e == null -> setPowerState(false)
                    engine.runningId.value == e.id -> {
                        ensureOn()
                        mode.speed?.let { engine.speed = it }
                        engine.resend()
                    }
                    else -> playCustom(e, mode.speed)
                }
            }
        }
        currentMode = mode
    }

    /** Re-send everything (after a strip connects). */
    fun sync() {
        if (currentMode != Mode.Off) forceOn()
        latest(KEY_BRIGHTNESS) { v -> LedProtocol.brightness(brightness, v) }
        applyMode(currentMode, force = true)
    }

    /** Lights off because you left; [currentMode] is kept for later. */
    fun goAwayOff() {
        val keep = currentMode
        engine.stop()
        clearLatest(KEY_COLOR)
        cmd { v -> LedProtocol.power(false, v) }
        currentMode = keep
    }

    fun restore() {
        if (currentMode != Mode.Off) {
            forceOn()
            latest(KEY_BRIGHTNESS) { v -> LedProtocol.brightness(brightness, v) }
            applyMode(currentMode, force = true)
        }
    }

    /** Planned mode while away: remember it, apply it when we're back. */
    fun planMode(mode: Mode, bright: Int? = null) {
        bright?.let { brightness = it.coerceIn(1, 100); prefs.edit().putInt(keyBrightness, brightness).apply() }
        currentMode = mode
        if (mode != Mode.Off) modeBeforeOff = mode
    }

    // ------------------------------------------------------- smooth transitions

    private var transitionJob: Job? = null
    @Volatile private var inTransitionEnd = false

    private fun cancelTransition() {
        transitionJob?.cancel()
        transitionJob = null
    }

    /** What the strip is showing right now (black when off). */
    private fun shownColor(): Int = when {
        !power -> 0
        engine.runningId.value != null -> engine.liveColor.value
        activeHw != null -> com.necula.lumenstrip.ble.HwEffects.all.firstOrNull { it.code == activeHw }?.colors?.firstOrNull() ?: color
        else -> color
    }

    /** The first color [mode] will show (black for off). */
    private fun startColorOf(mode: Mode): Int = when (mode) {
        Mode.Off -> 0
        is Mode.Solid -> mode.rgb
        is Mode.Preset -> com.necula.lumenstrip.ble.HwEffects.all.firstOrNull { it.code == mode.code }?.colors?.firstOrNull() ?: 0xFFFFFF
        is Mode.Custom -> hub.findEffect(mode.effectId)?.colors?.firstOrNull() ?: 0
    }

    /**
     * Fade from whatever is showing into [mode] over [ms], then start it. Switching off fades
     * down to dark first. Used by the 24h schedule.
     */
    fun transitionTo(mode: Mode, ms: Long, bright: Int? = null) {
        cancelTransition()
        val from = shownColor()
        val to = startColorOf(mode)
        val fromBright = brightness
        val toBright = bright?.coerceIn(1, 100) ?: brightness
        if (toBright != brightness) prefs.edit().putInt(keyBrightness, toBright).apply()
        if (ms <= 0L || (from == 0 && to == 0) || destinations().isEmpty()) {
            if (toBright != brightness) {
                brightness = toBright
                latest(KEY_BRIGHTNESS) { v -> LedProtocol.brightness(brightness, v) }
            }
            applyMode(mode, force = true)
            return
        }
        engine.stop()
        activeHw = null
        clearLatest(KEY_COLOR)
        if (!power) {
            // coming from off: start dark, switch on, then fade up
            latestColor(0)
            forceOn()
        }
        val wheel = EffectEngine.isVivid(from) && EffectEngine.isVivid(to)
        transitionJob = scope.launch {
            val frame = (1000L / hub.activeFps.coerceIn(5, 25)).coerceAtLeast(40L)
            val steps = (ms / frame).toInt().coerceAtLeast(1)
            for (i in 0..steps) {
                val t = i / steps.toFloat()
                for (a in destinations()) hub.ble.sendLatest(a, KEY_COLOR, hub.fadeBytes(a, from, to, t, wheel))
                if (toBright != fromBright) {
                    // brightness glides along with the color
                    val b = (fromBright + (toBright - fromBright) * t).roundToInt()
                    if (b != brightness) {
                        brightness = b
                        latest(KEY_BRIGHTNESS) { v -> LedProtocol.brightness(b, v) }
                    }
                }
                delay(frame)
            }
            transitionJob = null
            inTransitionEnd = true
            try { applyMode(mode, force = true) } finally { inTransitionEnd = false }
        }
        currentMode = mode
    }

    // -------------------------------------------------------------- control

    /** Turn on only if we think it's off (sending it on every color change floods the controller). */
    private fun ensureOn() {
        if (!power) forceOn()
    }

    private fun forceOn() {
        power = true
        cmd { v -> LedProtocol.power(true, v) }
    }

    fun setPowerState(on: Boolean) {
        if (transitionJob?.isActive == true && !inTransitionEnd) cancelTransition()
        if (!on) {
            if (currentMode != Mode.Off) modeBeforeOff = currentMode
            power = false
            engine.stop()
            clearLatest(KEY_COLOR)
            cmd { v -> LedProtocol.power(false, v) }
            currentMode = Mode.Off
        } else {
            power = true
            cmd { v -> LedProtocol.power(true, v) }
            applyMode(modeBeforeOff, force = true)
        }
    }

    fun pickColor(rgb: Int) {
        if (transitionJob?.isActive == true && !inTransitionEnd) cancelTransition()
        engine.stop()
        activeHw = null
        color = rgb and 0xFFFFFF
        ensureOn()
        latestColor(color)
        currentMode = Mode.Solid(color)
    }

    /** Used by Bluetooth-off: just remember the color, sending is done by the hub. */
    fun markColor(rgb: Int) {
        cancelTransition()
        engine.stop()
        activeHw = null
        power = true
        color = rgb and 0xFFFFFF
    }

    // ------------------------------------------- live dragging (throttled)

    private var lastColorSend = 0L
    private var colorJob: Job? = null
    private var lastBrightSend = 0L
    private var brightJob: Job? = null

    /**
     * Called continuously while dragging the wheel: the UI updates instantly, but the strip
     * gets at most one update every [LIVE_THROTTLE_MS] (the newest color wins).
     */
    fun pickColorLive(rgb: Int) {
        if (transitionJob?.isActive == true && !inTransitionEnd) cancelTransition()
        if (engine.runningId.value != null) engine.stop()
        activeHw = null
        color = rgb and 0xFFFFFF
        currentMode = Mode.Solid(color)
        ensureOn()
        val wait = LIVE_THROTTLE_MS - (SystemClock.uptimeMillis() - lastColorSend)
        if (wait <= 0) {
            lastColorSend = SystemClock.uptimeMillis()
            latestColor(color)
        } else if (colorJob?.isActive != true) {
            colorJob = scope.launch {
                delay(wait)
                lastColorSend = SystemClock.uptimeMillis()
                latestColor(color)
            }
        }
    }

    /** Finger lifted: send the final color right away and save it. */
    fun commitColor() {
        colorJob?.cancel()
        lastColorSend = SystemClock.uptimeMillis()
        latestColor(color)
        prefs.edit().putInt(keyColor, color).apply()
    }

    fun setBrightnessLevel(v: Int) {
        brightness = v.coerceIn(0, 100)
        val wait = LIVE_THROTTLE_MS - (SystemClock.uptimeMillis() - lastBrightSend)
        if (wait <= 0) {
            lastBrightSend = SystemClock.uptimeMillis()
            latest(KEY_BRIGHTNESS) { pv -> LedProtocol.brightness(brightness, pv) }
        } else if (brightJob?.isActive != true) {
            brightJob = scope.launch {
                delay(wait)
                lastBrightSend = SystemClock.uptimeMillis()
                latest(KEY_BRIGHTNESS) { pv -> LedProtocol.brightness(brightness, pv) }
            }
        }
    }

    fun commitBrightness() {
        brightJob?.cancel()
        lastBrightSend = SystemClock.uptimeMillis()
        latest(KEY_BRIGHTNESS) { pv -> LedProtocol.brightness(brightness, pv) }
        prefs.edit().putInt(keyBrightness, brightness).apply()
    }

    fun playHw(code: Int, speed: Int? = null) {
        if (transitionJob?.isActive == true && !inTransitionEnd) cancelTransition()
        engine.stop()
        clearLatest(KEY_COLOR)
        ensureOn()
        activeHw = code
        startPresetTogether(code, speed)
        currentMode = Mode.Preset(code, speed)
    }

    /**
     * Write the preset to every strip back-to-back right now (skipping the queues), so
     * their animations start within a few milliseconds of each other.
     */
    private fun startPresetTogether(code: Int, speed: Int? = null) {
        val dests = destinations()
        val failed = dests.filterNot { a -> hub.ble.sendNow(a, LedProtocol.effect(code, hub.variantFor(a))) }
        failed.forEach { a -> hub.ble.send(a, LedProtocol.effect(code, hub.variantFor(a))) }
        val s = speed ?: hub.hwSpeed
        cmd { v -> LedProtocol.speed(s, v) }
    }

    /** Restart the current preset on all strips at once (they drift apart over time). */
    fun resyncPreset() {
        val code = activeHw ?: return
        startPresetTogether(code, (currentMode as? Mode.Preset)?.speed)
    }

    fun sendHwSpeed() {
        latest(KEY_SPEED) { v -> LedProtocol.speed(hub.hwSpeed, v) }
    }

    fun toggleCustom(e: CustomEffect) {
        if (engine.runningId.value == e.id) stopEffect() else playCustom(e)
    }

    fun playCustom(e: CustomEffect, speed: Float? = null) {
        if (transitionJob?.isActive == true && !inTransitionEnd) cancelTransition()
        activeHw = null
        ensureOn()
        engine.fps = hub.activeFps
        engine.play(e)
        speed?.let { engine.speed = it.coerceIn(0.25f, 4f) }
        currentMode = Mode.Custom(e.id, speed)
    }

    fun stopEffect() {
        if (transitionJob?.isActive == true && !inTransitionEnd) cancelTransition()
        engine.stop()
        clearLatest(KEY_COLOR)
        latestColor(color)
        currentMode = Mode.Solid(color)
    }

    /** Stop anything running without sending (used when switching linked/separate). */
    fun halt() {
        engine.stop()
    }

    companion object {
        const val GROUP = "group"
        const val KEY_COLOR = "color"
        const val KEY_BRIGHTNESS = "brightness"
        const val KEY_SPEED = "speed"
        /** strip updates while dragging: 4 per second */
        const val LIVE_THROTTLE_MS = 250L
    }
}
