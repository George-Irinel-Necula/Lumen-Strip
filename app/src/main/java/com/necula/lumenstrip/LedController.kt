package com.necula.lumenstrip

import android.app.Application
import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.necula.lumenstrip.automation.Calibration
import com.necula.lumenstrip.automation.ScheduleSlot
import com.necula.lumenstrip.automation.ScheduleStore
import com.necula.lumenstrip.automation.activeSlot
import com.necula.lumenstrip.automation.nowMinutes
import com.necula.lumenstrip.ble.BleLedManager
import com.necula.lumenstrip.ble.ColorOrder
import com.necula.lumenstrip.ble.LedProtocol
import com.necula.lumenstrip.ble.ProtocolVariant
import com.necula.lumenstrip.effects.CustomEffect
import com.necula.lumenstrip.effects.EffectEngine
import com.necula.lumenstrip.effects.EffectStore
import com.necula.lumenstrip.service.LumenService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Lives for the whole app process (not tied to a screen), so the schedule, presence
 * detection and custom effects keep running while the background service is on.
 *
 * Linked mode: one [StripController] (the group) drives every connected strip from a
 * single effect timer, so they stay perfectly in sync.
 * Separate mode: every strip has its own [StripController]; the UI controls [focused].
 */
class LedController(private val app: Application, private val scope: CoroutineScope) : com.necula.lumenstrip.music.MusicHost {

    private val prefs = app.getSharedPreferences("lumen", Context.MODE_PRIVATE)
    private val store = EffectStore(app)
    private val scheduleStore = ScheduleStore(app)

    val ble = BleLedManager(app, scope)

    // ------------------------------------------------------------ settings
    var colorOrder by mutableStateOf(
        runCatching { ColorOrder.valueOf(prefs.getString("order", null)!!) }.getOrDefault(ColorOrder.RGB)
    )
        private set
    var hwSpeed by mutableIntStateOf(prefs.getInt("hw_speed", 50))
        private set
    /** "wheel" or "sliders" – which color picker the Color tab shows */
    var pickerSliders by mutableStateOf(prefs.getBoolean("picker_sliders", false))
        private set

    /** Global speed for all custom effects (1 = as designed). Default is a bit slower. */
    var effectSpeedScale by mutableFloatStateOf(prefs.getFloat("effect_speed_scale", 0.7f))
        private set

    fun setEffectSpeedScaleLive(v: Float) {
        effectSpeedScale = (Math.round(v * 20f) / 20f).coerceIn(0.25f, 2f)
        com.necula.lumenstrip.effects.EffectEngine.globalScale = effectSpeedScale
    }

    fun commitEffectSpeedScale() {
        prefs.edit().putFloat("effect_speed_scale", effectSpeedScale).apply()
    }

    fun choosePickerSliders(on: Boolean) {
        pickerSliders = on
        prefs.edit().putBoolean("picker_sliders", on).apply()
    }
    var fps by mutableIntStateOf(prefs.getInt("fps", 15).coerceIn(5, MAX_FPS))
        private set

    /** Screen-off saver: fewer updates and a lighter Bluetooth link while the screen is off. */
    var screenSaver by mutableStateOf(prefs.getBoolean("screen_saver", true))
        private set
    @Volatile private var screenOff = !(app.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager).isInteractive

    /** updates per second actually used right now */
    val activeFps: Int get() = when {
        // music light shows need every frame to land on the beat
        music.controlling && music.punch >= 2 -> MAX_FPS
        screenSaver && screenOff -> minOf(fps, SAVER_FPS)
        else -> fps
    }

    private fun applyFps() {
        (strips.values + group).forEach { it.engine.fps = activeFps }
    }

    fun setScreenSaverOn(on: Boolean) {
        screenSaver = on
        prefs.edit().putBoolean("screen_saver", on).apply()
        applyFps()
        updateFastMode()
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            screenOff = intent.action == Intent.ACTION_SCREEN_OFF
            if (screenSaver) DebugLog.log("Screen " + (if (screenOff) "off: saver on ($SAVER_FPS/s)" else "on: full smoothness"))
            applyFps()
            updateFastMode()
        }
    }

    private val _effects = MutableStateFlow(store.load())
    val effects: StateFlow<List<CustomEffect>> = _effects.asStateFlow()

    val favorites = mutableStateListOf<Int>().apply {
        prefs.getString("favorites", "")!!.split(",").filter { it.isNotBlank() }
            .mapNotNull { it.toIntOrNull() }.forEach { add(it) }
    }

    // --------------------------------------------------------------- strips

    /** true = all strips do the same thing; false = control each one on its own */
    var linked by mutableStateOf(prefs.getBoolean("linked", true))
        private set

    /** Linked fades: how far (in colors, 0..1.5) each next strip trails the first. 0 = identical. */
    var flowOffset by mutableFloatStateOf(prefs.getFloat("flow_offset", 0f))
        private set

    fun setFlowOffsetValue(v: Float) {
        flowOffset = v.coerceIn(0f, 1.5f)
    }

    fun commitFlowOffset() {
        prefs.edit().putFloat("flow_offset", flowOffset).apply()
        group.engine.resend()
    }
    var selectedAddress by mutableStateOf(prefs.getString("selected", null))
        private set

    private val group = StripController(
        StripController.GROUP, this, prefs, scope,
        destinations = { ble.connectedAddresses() },
        defaultColor = 0xFF2D78, defaultBrightness = 100,
    )
    private val strips = mutableStateMapOf<String, StripController>()

    private fun stripFor(address: String): StripController = strips.getOrPut(address) {
        StripController(
            address, this, prefs, scope,
            destinations = { if (ble.connectedAddresses().contains(address)) listOf(address) else emptyList() },
            defaultColor = group.color, defaultBrightness = group.brightness,
        ).also { watchEngine(it) }
    }

    /** Use the fast Bluetooth mode only while something is streaming frames. */
    private fun watchEngine(t: StripController) {
        scope.launch { t.engine.runningId.collect { updateFastMode() } }
    }

    private fun updateFastMode() {
        val streaming = (strips.values + group).any { it.engine.runningId.value != null }
        ble.setFastMode(streaming && !(screenSaver && screenOff))
    }

    /** Restart the current built-in preset on every strip at the same moment. */
    fun resyncPresets() = focused.resyncPreset()

    /** The target the UI is showing and controlling right now. */
    val focused: StripController
        get() {
            if (linked) return group
            val saved = ble.saved.value
            val addr = selectedAddress?.takeIf { a -> saved.any { it.address == a } } ?: saved.firstOrNull()?.address
            return addr?.let { stripFor(it) } ?: group
        }

    /** Every target that should follow the schedule / presence. */
    private fun activeTargets(): List<StripController> =
        if (linked) listOf(group) else ble.saved.value.map { stripFor(it.address) }

    // ---------------------------------------------------- UI-facing (focused)
    val power: Boolean get() = focused.power
    val color: Int get() = focused.color
    val brightness: Int get() = focused.brightness
    val activeHw: Int? get() = focused.activeHw
    val engine: EffectEngine get() = focused.engine

    fun setPowerState(on: Boolean) = focused.setPowerState(on)
    fun pickColor(rgb: Int) = focused.pickColor(rgb)
    fun pickColorLive(rgb: Int) = focused.pickColorLive(rgb)
    fun commitColor() = focused.commitColor()
    fun setBrightnessLevel(v: Int) = focused.setBrightnessLevel(v)
    fun commitBrightness() = focused.commitBrightness()
    fun playHw(code: Int) = focused.playHw(code)
    fun toggleCustom(e: CustomEffect) = focused.toggleCustom(e)

    // ------------------------------------------------------------- music mode
    val music = com.necula.lumenstrip.music.MusicMode(app, prefs, scope, this)
    /** what each strip played before the music took over */
    private var beforeMusic: Map<String, com.necula.lumenstrip.automation.Mode>? = null

    /** Saved effects plus the theme of the song that's playing. */
    fun findEffect(id: String): CustomEffect? =
        _effects.value.firstOrNull { it.id == id } ?: music.effect?.takeIf { it.id == id }

    override fun musicPlay(e: CustomEffect) {
        if (away) return
        if (beforeMusic == null) beforeMusic = activeTargets().associate { it.id to it.currentMode }
        musicTo(e, 1f)
    }

    /** same song already running: only change its speed (no restart); new song: fade into it */
    private fun musicTo(e: CustomEffect, rawSpeed: Float) = activeTargets().forEach { t ->
        // music themes set their own tempo: undo the "Speed of all effects" slider
        val speed = (rawSpeed / com.necula.lumenstrip.effects.EffectEngine.globalScale).coerceIn(0.25f, 4f)
        if (t.engine.runningId.value == e.id) {
            t.engine.speed = speed
            t.currentMode = com.necula.lumenstrip.automation.Mode.Custom(e.id, speed)
        } else t.transitionTo(com.necula.lumenstrip.automation.Mode.Custom(e.id, speed), 1200L)
    }

    /** paused: keep all the song's colors, just drift through them slowly */
    override fun musicHold(e: CustomEffect) {
        if (away) return
        musicTo(e, 0.3f)
    }

    override fun musicEnd() {
        val saved = beforeMusic
        beforeMusic = null
        applyFps()
        if (away) return
        if (scheduleEnabled) { lastSlotId = null; tickSchedule(force = true) }
        else activeTargets().forEach { t -> saved?.get(t.id)?.let { t.transitionTo(it, 1200L) } }
    }

    /** Save the song's theme as a normal effect. */
    fun saveMusicTheme(): Boolean {
        val e = music.effect ?: return false
        val t = music.track
        saveEffect(e.copy(id = java.util.UUID.randomUUID().toString(), name = t?.title?.take(40) ?: e.name.removePrefix("♪ "),
            createdAt = System.currentTimeMillis()))
        return true
    }

    // ------------------------------------------------------ favorites + surprise me

    fun toggleFavoriteEffect(e: CustomEffect) = saveEffect(e.copy(favorite = !e.favorite))

    /**
     * "Surprise me" for the schedule. Your own schedule is saved; while this is on, today's
     * copy has every effect/preset slot set to a random favorite (off and color slots stay).
     * New picks every day, and optionally every few hours inside a slot.
     */
    var surpriseEnabled by mutableStateOf(prefs.getBoolean("surprise_on", false))
        private set
    /** new favorite every N minutes while the lights are on (0 = once a day). Default 30 min. */
    var surpriseEveryMin by mutableIntStateOf(
        if (prefs.contains("surprise_every_min")) prefs.getInt("surprise_every_min", 30) else 30
    )
        private set
    private var surpriseLastId: String? = null
    private var surprisePickedAt = 0L
    private var surpriseSlotActive = false

    private fun randomFavorite(): CustomEffect? {
        val favs = _effects.value.filter { it.favorite }
        if (favs.isEmpty()) return null
        val pool = favs.filter { it.id != surpriseLastId }.ifEmpty { favs }
        return pool.random().also { surpriseLastId = it.id }
    }

    /** everything except "off" gets a surprise effect (colors too) */
    private fun isSurpriseSlot(s: ScheduleSlot) = s.action != com.necula.lumenstrip.automation.SlotAction.OFF

    /** your own schedule, saved while Surprise me is on */
    private fun savedSchedule(): List<ScheduleSlot>? = prefs.getString("surprise_backup", null)?.let { raw ->
        runCatching {
            val arr = org.json.JSONArray(raw)
            List(arr.length()) { ScheduleSlot.fromJson(arr.getJSONObject(it)) }
        }.getOrNull()
    }

    private fun saveSchedule(list: List<ScheduleSlot>?) {
        prefs.edit().apply {
            if (list == null) remove("surprise_backup")
            else putString("surprise_backup", org.json.JSONArray().also { a -> list.forEach { a.put(it.toJson()) } }.toString())
        }.apply()
    }

    private fun surprised(s: ScheduleSlot): ScheduleSlot =
        if (!isSurpriseSlot(s)) s else randomFavorite()?.let { f ->
            s.copy(action = com.necula.lumenstrip.automation.SlotAction.CUSTOM, effectId = f.id, effectSpeed = null, presetSpeed = null)
        } ?: s

    private fun today(): String = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())

    /** build today's surprise copy from your saved schedule */
    private fun applySurpriseDay() {
        // (turned on in an older version that didn't save a copy: the current schedule is still yours)
        val own = savedSchedule() ?: _slots.value.also { saveSchedule(it) }
        prefs.edit().putString("surprise_day", today()).apply()
        DebugLog.log("Surprise me: new picks for ${today()}")
        updateSlots(own.map { surprised(it) })
    }

    fun setSurprise(on: Boolean) {
        if (on == surpriseEnabled) return
        if (on) {
            if (_effects.value.none { it.favorite }) return
            saveSchedule(_slots.value)
            surpriseEnabled = true
            prefs.edit().putBoolean("surprise_on", true).apply()
            applySurpriseDay()
        } else {
            val own = savedSchedule()
            surpriseEnabled = false
            surpriseSlotActive = false
            prefs.edit().putBoolean("surprise_on", false).apply()
            saveSchedule(null)
            if (own != null) updateSlots(own)
        }
    }

    fun setSurpriseEvery(minutes: Int) {
        surpriseEveryMin = minutes
        surprisePickedAt = android.os.SystemClock.elapsedRealtime() // count from now
        prefs.edit().putInt("surprise_every_min", minutes).apply()
    }

    /** Tile / notification "next": a random favorite, or any effect if there are none. */
    fun surpriseOrAny(): Boolean {
        if (surpriseNow()) return true
        val e = _effects.value.filter { it.id != focused.engine.runningId.value }.randomOrNull() ?: return false
        focused.playCustom(e)
        return true
    }

    /** One line for the notification / tiles: what the lights are doing. */
    fun nowPlayingName(): String {
        if (!power) return "Lights off"
        focused.engine.runningId.value?.let { id -> findEffect(id)?.let { return it.name } }
        focused.activeHw?.let { code -> com.necula.lumenstrip.ble.HwEffects.all.firstOrNull { it.code == code }?.let { return it.name } }
        return "Color #%06X".format(color and 0xFFFFFF)
    }

    /** keep the controls notification pinned: it comes back if swiped away */
    var pinNotification by mutableStateOf(prefs.getBoolean("pin_notif", false))
        private set

    fun choosePinNotification(on: Boolean) {
        pinNotification = on
        prefs.edit().putBoolean("pin_notif", on).apply()
        if (on && !backgroundEnabled) setBackground(true)
        com.necula.lumenstrip.service.LumenService.refresh(app)
    }

    /** Studio's "Surprise me" button: play a random favorite right now. */
    fun surpriseNow(): Boolean {
        val e = randomFavorite() ?: return false
        DebugLog.log("Surprise me: ${e.name}")
        focused.playCustom(e)
        return true
    }

    private fun tickSurprise() {
        if (!surpriseEnabled) return
        // a new day: new picks
        if (prefs.getString("surprise_day", null) != today()) { applySurpriseDay(); return }
        if (surpriseEveryMin <= 0 || away || music.controlling) return
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - surprisePickedAt < surpriseEveryMin * 60_000L) return
        if (!scheduleEnabled) {
            // no schedule: just shuffle favorites while the lights are on
            if (!power) return
            val e = randomFavorite() ?: return
            surprisePickedAt = now
            DebugLog.log("Surprise me: shuffled to ${e.name}")
            activeTargets().forEach { it.transitionTo(com.necula.lumenstrip.automation.Mode.Custom(e.id), scheduleFadeSec * 1000L) }
            return
        }
        // schedule on: only in slots that aren't "off" in your own schedule
        if (!surpriseSlotActive) return
        val slot = activeSlot(_slots.value, nowMinutes()) ?: return
        val e = randomFavorite() ?: return
        surprisePickedAt = now
        DebugLog.log("Surprise me: shuffled to ${e.name}")
        // keep today's copy in sync so the schedule shows what's playing
        val updated = slot.copy(effectId = e.id)
        val list = _slots.value.map { if (it.id == slot.id) updated else it }
        _slots.value = list
        scheduleStore.save(list)
        activeTargets().forEach { it.transitionTo(com.necula.lumenstrip.automation.Mode.Custom(e.id), scheduleFadeSec * 1000L, slot.brightness) }
    }
    fun playCustom(e: CustomEffect) = focused.playCustom(e)
    fun stopEffect() = focused.stopEffect()

    /** Live speed change for the effect that's playing (no restart). */
    fun setPlayingSpeed(v: Float) {
        focused.engine.speed = v.coerceIn(0.25f, 4f)
    }

    /** Save the speed into the playing effect so it's remembered next time. */
    fun commitPlayingSpeed() {
        val id = focused.engine.runningId.value ?: return
        val e = _effects.value.firstOrNull { it.id == id } ?: return
        saveEffect(e.copy(speed = focused.engine.speed))
    }

    fun setHwSpeedLevel(v: Int) {
        hwSpeed = v.coerceIn(0, 100)
        focused.sendHwSpeed()
    }

    fun commitHwSpeed() {
        prefs.edit().putInt("hw_speed", hwSpeed).apply()
    }

    fun selectStrip(address: String) {
        selectedAddress = address
        prefs.edit().putString("selected", address).apply()
    }

    fun setLinkedMode(on: Boolean) {
        if (on == linked) return
        // stop the targets we're leaving so two timers never fight over the same strip
        val leaving = activeTargets()
        leaving.forEach { it.halt() }
        linked = on
        prefs.edit().putBoolean("linked", on).apply()
        val musicNow = music.effect?.takeIf { music.controlling }
        if (musicNow != null) {
            // keep the song going on the new setup; remember the old modes for afterwards
            val before = beforeMusic?.values?.firstOrNull()
            beforeMusic = before?.let { b -> activeTargets().associate { it.id to b } }
            activeTargets().forEach { it.currentMode = com.necula.lumenstrip.automation.Mode.Custom(musicNow.id) }
        }
        activeTargets().forEach { it.sync() }
    }

    // ------------------------------------------------------- protocol per strip

    /** bumped when a strip's protocol changes so the UI refreshes */
    private var variantRev by mutableIntStateOf(0)

    fun variantFor(address: String): ProtocolVariant {
        @Suppress("UNUSED_VARIABLE") val rev = variantRev
        prefs.getString("variant_$address", null)?.let { v ->
            runCatching { ProtocolVariant.valueOf(v) }.getOrNull()?.let { return it }
        }
        return ProtocolVariant.forName(ble.savedDevice(address)?.btName)
    }

    fun setVariantFor(address: String, v: ProtocolVariant) {
        prefs.edit().putString("variant_$address", v.name).apply()
        variantRev++
        LedProtocol.handshake(v)?.let { ble.send(address, it) }
        targetFor(address).sync()
    }

    // --------------------------------------------------- calibration per strip

    private val calCache = HashMap<String, Calibration>()
    private val orderCache = HashMap<String, ColorOrder>()
    /** bumped when calibration changes so the UI refreshes */
    var calRev by mutableIntStateOf(0)
        private set

    /** The strip whose calibration [address] uses (itself, or the strip it's linked to). */
    fun calibrationOwner(address: String): String {
        @Suppress("UNUSED_VARIABLE") val rev = calRev
        var a = address
        repeat(4) { // follow links, guarding against loops
            val next = prefs.getString("cal_link_$a", null) ?: return a
            if (next == address || ble.savedDevice(next) == null) return a
            a = next
        }
        return a
    }

    /** Which strip [address] is linked to, or null if it has its own calibration. */
    fun calibrationLink(address: String): String? {
        @Suppress("UNUSED_VARIABLE") val rev = calRev
        return prefs.getString("cal_link_$address", null)?.takeIf { ble.savedDevice(it) != null && it != address }
    }

    fun setCalibrationLink(address: String, source: String?) {
        if (source == null || source == address || calibrationOwner(source) == address) {
            prefs.edit().remove("cal_link_$address").apply()
        } else {
            prefs.edit().putString("cal_link_$address", source).apply()
        }
        calCache.clear()
        calRev++
        targetFor(address).sync()
    }

    fun calibrationFor(address: String): Calibration {
        val owner = calibrationOwner(address)
        return calCache.getOrPut(owner) { Calibration.fromJson(prefs.getString("cal_$owner", null)) }
    }

    fun colorOrderFor(address: String): ColorOrder = orderCache.getOrPut(address) {
        prefs.getString("order_$address", null)?.let { runCatching { ColorOrder.valueOf(it) }.getOrNull() } ?: colorOrder
    }

    /** Final bytes for a color on one strip: calibration + wiring order + protocol. */
    fun colorBytes(address: String, rgb: Int): ByteArray {
        val cal = calibrationFor(address)
        return LedProtocol.color(cal.lift(cal.apply(rgb)), variantFor(address), colorOrderFor(address))
    }

    /** Wiring order stays per strip; the tint goes to the owner, so linked strips share it. */
    /**
     * One effect frame for one strip: calibrate the two end colors, then blend them on the
     * LEDs. Calibration therefore only decides what each color looks like, never how the
     * fade travels between them.
     */
    /** [gain] dims the calibrated color (music beat pulse / light show), 1 = as is */
    fun fadeBytes(address: String, from: Int, to: Int, t: Float, wheel: Boolean, gain: Float = 1f): ByteArray =
        fadeColorWith(calibrationFor(address), from, to, t, wheel).let { c ->
            LedProtocol.color(scaled(c, gain), variantFor(address), colorOrderFor(address))
        }

    val stripCount: Int get() = ble.saved.value.size

    /** this strip's place in your strip list (music shows use it so strips can take turns) */
    fun stripIndex(address: String): Int = ble.saved.value.indexOfFirst { it.address == address }.coerceAtLeast(0)

    private fun scaled(c: Int, g: Float): Int {
        if (g >= 0.999f) return c
        if (g <= 0.001f) return 0
        val r = ((c shr 16 and 0xFF) * g).toInt(); val gg = ((c shr 8 and 0xFF) * g).toInt(); val b = ((c and 0xFF) * g).toInt()
        return (r shl 16) or (gg shl 8) or b
    }

    /** Pale/dark fades: blend the two calibrated stops on the LEDs. */
    private fun ledBlendPath(cal: Calibration, from: Int, to: Int): (Float) -> Int {
        val a = cal.apply(from)
        val b = cal.apply(to)
        return { u -> EffectEngine.linearLed(a, b, u) }
    }

    private fun paceTableFor(cal: Calibration, from: Int, to: Int): FloatArray =
        synchronized(paceCache) {
            paceCache.getOrPut(PaceKey(cal, from, to, false)) {
                com.necula.lumenstrip.effects.Perceptual.paceTable(
                    ledBlendPath(cal, from, to),
                    com.necula.lumenstrip.effects.Perceptual::oklabLed,
                )
            }
        }

    /**
     * Final LED color for "t of the way from → to" with calibration [cal].
     * Vivid colors walk the app's color wheel at a steady speed and every frame is
     * calibrated, so once each color matches standing still, the fade flows evenly.
     */
    fun fadeColorWith(cal: Calibration, from: Int, to: Int, t: Float, wheel: Boolean): Int {
        if (t <= 0f || from == to) return cal.lift(cal.apply(from))
        if (t >= 1f) return cal.lift(cal.apply(to))
        if (wheel) return cal.lift(cal.apply(wheelColor(cal, from, to, t)))
        val u = com.necula.lumenstrip.effects.Perceptual.remap(paceTableFor(cal, from, to), t)
        return cal.lift(ledBlendPath(cal, from, to)(u))
    }

    private fun hsvOf(c: Int): FloatArray {
        val out = FloatArray(3)
        android.graphics.Color.colorToHSV(c or 0xFF000000.toInt(), out)
        return out
    }

    private fun circ(d: Float): Float = ((d + 540f) % 360f) - 180f

    /** Perceived arc (degrees) from a to b along the shortest way round, using the tap timing map. */
    private fun perceivedArc(cal: Calibration, a: FloatArray, b: FloatArray): Float {
        val d = circ(b[0] - a[0])
        var dp = circ(cal.perceivedOf(b[0]) - cal.perceivedOf(a[0]))
        if (d != 0f && (dp == 0f || kotlin.math.sign(dp) != kotlin.math.sign(d))) dp = d
        return dp
    }

    /** App color at "t of the way" from a to b, moving evenly in perceived position. */
    private fun wheelColor(cal: Calibration, from: Int, to: Int, t: Float): Int {
        val a = hsvOf(from)
        val b = hsvOf(to)
        val p = cal.perceivedOf(a[0]) + perceivedArc(cal, a, b) * t
        val h = cal.appOf(p)
        val s = a[1] + (b[1] - a[1]) * t
        val v = a[2] + (b[2] - a[2]) * t
        return android.graphics.Color.HSVToColor(floatArrayOf(h, s, v)) and 0xFFFFFF
    }

    /** How long the fade a→b should take compared to other fades. */
    fun paceDistance(address: String?, a: Int, b: Int, cal: Calibration? = null): Float {
        val c = cal ?: address?.let { calibrationFor(it) } ?: Calibration()
        val wheel = EffectEngine.isVivid(a) && EffectEngine.isVivid(b)
        if (wheel) {
            val x = hsvOf(a)
            val y = hsvOf(b)
            return kotlin.math.abs(perceivedArc(c, x, y)) + 60f * kotlin.math.abs(y[2] - x[2])
        }
        return com.necula.lumenstrip.effects.Perceptual.length(paceTableFor(c, a, b))
    }

    /** One frame of the tap test: raw app hue on the wheel, calibrated but WITHOUT timing map. */
    fun tapTestColor(cal: Calibration, hue: Float): Int {
        val c = cal.copy(timeWarp = Calibration.NO_WARP)
        val rgb = android.graphics.Color.HSVToColor(floatArrayOf(((hue % 360f) + 360f) % 360f, 1f, 1f)) and 0xFFFFFF
        return c.lift(c.apply(rgb))
    }

    /** Send an already-calibrated LED color to one strip (calibration wizard previews). */
    fun sendLedColor(address: String, ledColor: Int, order: ColorOrder) {
        ble.sendLatest(address, StripController.KEY_COLOR, LedProtocol.color(ledColor, variantFor(address), order))
    }

    private data class PaceKey(val cal: Calibration, val from: Int, val to: Int, val wheel: Boolean)

    /** small LRU cache of pacing tables (one per strip calibration + color pair) */
    private val paceCache = object : LinkedHashMap<PaceKey, FloatArray>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<PaceKey, FloatArray>?) = size > 96
    }

    fun saveCalibration(address: String, order: ColorOrder, cal: Calibration) {
        val owner = calibrationOwner(address)
        calCache.clear()
        orderCache[address] = order
        prefs.edit().putString("cal_$owner", cal.toJson()).putString("order_$address", order.name).apply()
        calRev++
        // strips sharing this calibration pick it up right away
        ble.saved.value.filter { calibrationOwner(it.address) == owner && it.address != address }
            .forEach { targetFor(it.address).sync() }
    }

    /** Linked strip: just unlink. Own calibration: clear it. */
    fun resetCalibration(address: String) {
        calCache.clear()
        orderCache.remove(address)
        if (calibrationLink(address) != null) {
            prefs.edit().remove("cal_link_$address").remove("order_$address").apply()
        } else {
            prefs.edit().remove("cal_$address").remove("order_$address").apply()
        }
        calRev++
    }

    /** Pause whatever drives this strip and light it up full brightness for testing. */
    fun beginCalibration(address: String) {
        targetFor(address).halt()
        ble.clearLatest(address, StripController.KEY_COLOR)
        val v = variantFor(address)
        ble.send(address, LedProtocol.power(true, v))
        ble.send(address, LedProtocol.brightness(100, v))
    }

    /** Show a test color on one strip with an explicit order/calibration (null = raw). */
    fun previewOn(address: String, rgb: Int, order: ColorOrder, cal: Calibration?) {
        val out = cal?.let { it.lift(it.apply(rgb)) } ?: rgb
        ble.sendLatest(address, StripController.KEY_COLOR, LedProtocol.color(out, variantFor(address), order))
    }

    fun endCalibration(address: String) {
        targetFor(address).sync()
    }

    private fun targetFor(address: String): StripController = if (linked) group else stripFor(address)

    fun changeColorOrder(o: ColorOrder) {
        colorOrder = o
        prefs.edit().putString("order", o.name).apply()
        activeTargets().forEach { if (it.engine.runningId.value == null && it.activeHw == null && it.power) it.pickColor(it.color) }
    }

    // ------------------------------------------------------------ automation
    var backgroundEnabled by mutableStateOf(prefs.getBoolean("bg", false))
        private set
    var scheduleEnabled by mutableStateOf(prefs.getBoolean("sched_on", false))
        private set
    /** seconds the schedule takes to fade from one slot into the next (0 = instant) */
    var scheduleFadeSec by mutableIntStateOf(prefs.getInt("sched_fade", 3))
        private set

    fun setScheduleFade(sec: Int) {
        scheduleFadeSec = sec.coerceIn(0, 10)
        prefs.edit().putInt("sched_fade", scheduleFadeSec).apply()
    }
    private val _slots = MutableStateFlow(
        scheduleStore.load(_effects.value.firstOrNull { it.name == "Ocean" }?.id ?: _effects.value.firstOrNull()?.id)
    )
    val slots: StateFlow<List<ScheduleSlot>> = _slots.asStateFlow()
    private var lastSlotId: String? = null

    var presenceEnabled by mutableStateOf(prefs.getBoolean("presence_on", false))
        private set
    var presenceThreshold by mutableIntStateOf(prefs.getInt("presence_dbm", -85))
        private set
    /** true while the phone is "away" and the lights were switched off because of it */
    private var awayState by mutableStateOf(false)
    var away: Boolean
        get() = awayState
        private set(v) {
            if (v != awayState) DebugLog.log("Presence: " + if (v) "away (lights off)" else "back home")
            awayState = v
        }
    private val rssiSamples = ArrayDeque<Int>()

    var btOffEnabled by mutableStateOf(prefs.getBoolean("btoff_on", false))
        private set
    var btOffColor by mutableIntStateOf(prefs.getInt("btoff_color", 0xFFB070))
        private set
    private var btShuttingDown = false

    private fun btLog(line: String) = DebugLog.log("BT-off: $line")
    private fun btLogBegin(title: String) = DebugLog.log("BT-off: ==== $title ====")
    private val reconnectJobs = HashMap<String, Job>()

    private val btReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val st = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1)
            DebugLog.log("Bluetooth state: " + when (st) {
                BluetoothAdapter.STATE_OFF -> "OFF"
                BluetoothAdapter.STATE_TURNING_ON -> "TURNING_ON"
                BluetoothAdapter.STATE_ON -> "ON"
                BluetoothAdapter.STATE_TURNING_OFF -> "TURNING_OFF"
                else -> st.toString()
            })
            when (st) {
                BluetoothAdapter.STATE_TURNING_OFF -> onBluetoothTurningOff()
                BluetoothAdapter.STATE_ON -> onBluetoothOn()
            }
        }
    }

    init {
        watchEngine(group)
        ContextCompat.registerReceiver(
            app, btReceiver, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        ContextCompat.registerReceiver(
            app, screenReceiver, IntentFilter().apply { addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_SCREEN_ON) },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        com.necula.lumenstrip.effects.EffectEngine.globalScale = effectSpeedScale
        scope.launch { ble.connectedEvents.collect { onStripConnected(it) } }
        scope.launch { ble.disconnectedEvents.collect { onStripDisconnected(it) } }
        scope.launch { ble.rssi.collect { r -> if (r != null) onRssi(r) } }
        scope.launch {
            while (true) {
                tickSchedule()
                tickSurprise()
                BatteryLog.tick(app)
                delay(15_000)
            }
        }
        if (backgroundEnabled) startService()
        music.refresh()
    }

    // ------------------------------------------------------------ connection

    private fun onStripConnected(address: String) {
        reconnectJobs.remove(address)?.cancel()
        LedProtocol.handshake(variantFor(address))?.let { ble.send(address, it) }
        if (away && !linked) {
            away = false
            activeTargets().forEach { it.restore() }
        } else if (away) {
            away = false
            group.restore()
        } else {
            targetFor(address).sync()
        }
    }

    private fun onStripDisconnected(address: String) {
        rssiSamples.clear()
        // every strip dropped before we caught the signal fading out
        if (presenceEnabled && !away && !btShuttingDown && ble.connectedAddresses().isEmpty()) away = true
        // reconnecting after an unexpected drop is handled by BleLedManager itself
    }

    fun autoConnect() {
        if (backgroundEnabled) startService()
        if (!ble.connectSaved()) ble.startScan()
    }

    fun connect(d: BleLedManager.FoundDevice) = ble.connect(d.address, d.name)

    fun forgetStrip(address: String) {
        reconnectJobs.remove(address)?.cancel()
        strips.remove(address)?.halt()
        ble.forget(address)
    }

    // ---------------------------------------------------------------- misc

    fun addFavorite(rgb: Int) {
        if (favorites.contains(rgb)) return
        favorites.add(0, rgb)
        if (favorites.size > 16) favorites.removeAt(favorites.lastIndex)
        saveFavorites()
    }

    fun removeFavorite(rgb: Int) {
        favorites.remove(rgb)
        saveFavorites()
    }

    fun removeFavorites(colors: Collection<Int>) {
        favorites.removeAll(colors.toSet())
        saveFavorites()
    }

    fun moveFavorite(from: Int, to: Int) {
        if (from !in favorites.indices || to !in favorites.indices || from == to) return
        val c = favorites.removeAt(from)
        favorites.add(to, c)
        saveFavorites()
    }

    private fun saveFavorites() {
        prefs.edit().putString("favorites", favorites.joinToString(",")).apply()
    }

    fun saveEffect(e: CustomEffect) {
        val list = _effects.value.toMutableList()
        val idx = list.indexOfFirst { it.id == e.id }
        if (idx >= 0) list[idx] = e else list.add(0, e)
        _effects.value = list
        store.save(list)
    }

    fun deleteEffect(e: CustomEffect) {
        (strips.values + group).forEach { if (it.engine.runningId.value == e.id) it.stopEffect() }
        val list = _effects.value.filterNot { it.id == e.id }
        _effects.value = list
        store.save(list)
    }

    fun setFpsValue(v: Int) {
        fps = v.coerceIn(5, MAX_FPS)
        applyFps()
        prefs.edit().putInt("fps", fps).apply()
    }

    // --------------------------------------------------------------- schedule

    private fun tickSchedule(force: Boolean = false) {
        if (!scheduleEnabled) return
        if (music.controlling) return // the song's theme wins while music plays
        val slot = activeSlot(_slots.value, nowMinutes()) ?: return
        if (!force && slot.id == lastSlotId) return
        lastSlotId = slot.id
        DebugLog.log("Schedule: slot ${com.necula.lumenstrip.automation.formatTime(slot.startMin)} ${slot.action} starts (away=$away)")
        val mode = slot.toMode()
        // in Surprise me, slots that were effects/presets in your own schedule can shuffle
        surpriseSlotActive = surpriseEnabled && (savedSchedule()?.firstOrNull { it.id == slot.id }?.let { isSurpriseSlot(it) } ?: false)
        surprisePickedAt = android.os.SystemClock.elapsedRealtime()
        activeTargets().forEach { t ->
            if (away) t.planMode(mode, slot.brightness) else t.transitionTo(mode, scheduleFadeSec * 1000L, slot.brightness)
        }
    }

    fun setSchedule(on: Boolean) {
        scheduleEnabled = on
        prefs.edit().putBoolean("sched_on", on).apply()
        lastSlotId = null
        if (on) {
            setBackground(true)
            tickSchedule(force = true)
        }
    }

    fun saveSlot(slot: ScheduleSlot) {
        if (surpriseEnabled) {
            // edits go into your own (saved) schedule too; today's copy gets a surprise pick
            savedSchedule()?.let { own -> saveSchedule(own.filterNot { it.id == slot.id } + slot) }
            updateSlots(_slots.value.filterNot { it.id == slot.id } + surprised(slot))
            return
        }
        updateSlots(_slots.value.filterNot { it.id == slot.id } + slot)
    }

    fun deleteSlot(slot: ScheduleSlot) {
        if (surpriseEnabled) savedSchedule()?.let { own -> saveSchedule(own.filterNot { it.id == slot.id }) }
        updateSlots(_slots.value.filterNot { it.id == slot.id })
    }

    private fun updateSlots(list: List<ScheduleSlot>) {
        val sorted = list.sortedBy { it.startMin }
        _slots.value = sorted
        scheduleStore.save(sorted)
        lastSlotId = null
        tickSchedule(force = true)
    }

    // --------------------------------------------------------------- presence

    private fun onRssi(r: Int) {
        rssiSamples.addLast(r)
        while (rssiSamples.size > 3) rssiSamples.removeFirst()
        if (!presenceEnabled || rssiSamples.size < 3) return
        val avg = rssiSamples.average()
        if (!away && avg < presenceThreshold) goAway()
        else if (away && avg > presenceThreshold + HYSTERESIS_DB) comeBack()
    }

    private fun goAway() {
        away = true
        activeTargets().forEach { if (it.power) it.goAwayOff() }
    }

    private fun comeBack() {
        away = false
        activeTargets().forEach { it.restore() }
    }

    fun setPresence(on: Boolean) {
        presenceEnabled = on
        prefs.edit().putBoolean("presence_on", on).apply()
        if (on) setBackground(true) else if (away) comeBack()
    }

    fun setPresenceDbm(v: Int) {
        presenceThreshold = v
        prefs.edit().putInt("presence_dbm", v).apply()
    }

    // -------------------------------------------------------- bluetooth on/off

    private fun onBluetoothTurningOff() {
        btShuttingDown = true
        btLogBegin("Bluetooth turning off")
        if (!btOffEnabled) { btLog("Bluetooth-off color is disabled"); return }
        if (ble.frozen) { btLog("color was already sent (toggle tap or shortcut)"); return }
        val addrs = ble.connectedAddresses()
        btLog("${addrs.size} strip(s) still connected")
        if (addrs.isEmpty()) return
        // no waiting at all: the window is ~70 ms. Log exactly what Android answers (0 = success).
        ble.frozen = true
        activeTargets().forEach { it.markColor(btOffColor) }
        for (round in 1..3) {
            addrs.forEach { a ->
                ble.clearLatest(a, StripController.KEY_COLOR)
                if (round == 2) btLog("${ble.displayName(a)}: power " + ble.sendLastChance(a, LedProtocol.power(true, variantFor(a))))
                btLog("${ble.displayName(a)}: color#$round " + ble.sendLastChance(a, colorBytes(a, btOffColor)))
            }
        }
    }

    private var toggleCheckJob: Job? = null

    /**
     * The Bluetooth toggle was just tapped (seen by the accessibility helper). If Bluetooth is
     * on, it's about to turn off: send the color NOW, while writes still work.
     */
    fun onBluetoothToggleTapped(source: String) {
        if (!btOffEnabled || !ble.isBluetoothOn || ble.frozen) return
        val addrs = ble.connectedAddresses()
        btLogBegin("Bluetooth toggle tapped ($source)")
        btLog("${addrs.size} strip(s) connected")
        if (addrs.isEmpty()) return
        ble.frozen = true
        // strips that are off need power-on before the color shows
        val wasOff = activeTargets().any { !it.power }
        activeTargets().forEach { it.markColor(btOffColor) }
        // the window before Android cuts Bluetooth is ~50-90 ms: retry "busy" answers until then
        val deadline = android.os.SystemClock.uptimeMillis() + 45
        val steps = buildList {
            if (wasOff) add("power" to { a: String -> LedProtocol.power(true, variantFor(a)) })
            add("color" to { a: String -> colorBytes(a, btOffColor) })
            if (!wasOff) add("power" to { a: String -> LedProtocol.power(true, variantFor(a)) })
            add("color again" to { a: String -> colorBytes(a, btOffColor) })
        }
        addrs.forEach { a -> ble.clearLatest(a, StripController.KEY_COLOR) }
        for ((name, bytes) in steps) {
            addrs.forEach { a -> btLog("${ble.displayName(a)}: $name " + ble.sendFast(a, bytes(a), deadline)) }
        }
        // a tap that didn't turn Bluetooth off (e.g. opened the Bluetooth page): undo
        toggleCheckJob?.cancel()
        toggleCheckJob = scope.launch {
            delay(2_500)
            if (ble.isBluetoothOn && !btShuttingDown) cancelBtOffShortcut()
        }
    }

    /** The tap didn't turn Bluetooth off: go back to what was playing. */
    fun cancelBtOffShortcut() {
        btLog("Bluetooth stayed on, restoring")
        ble.frozen = false
        activeTargets().forEach { it.restore() }
    }

    /** Tiny window before the radio dies: freeze everything else, then push color, power on, color. */
    private fun pushBtOffColor(addrs: List<String>, timeoutMs: Long = 300) {
        ble.frozen = true
        activeTargets().forEach { it.markColor(btOffColor) }
        addrs.forEach { a ->
            ble.clearLatest(a, StripController.KEY_COLOR)
            btLog("${ble.displayName(a)}: color " + if (ble.sendUrgent(a, colorBytes(a, btOffColor), timeoutMs)) "sent" else "FAILED")
        }
        addrs.forEach { a ->
            btLog("${ble.displayName(a)}: power on " + if (ble.sendUrgent(a, LedProtocol.power(true, variantFor(a)), timeoutMs)) "sent" else "FAILED")
        }
        addrs.forEach { a ->
            btLog("${ble.displayName(a)}: color again " + if (ble.sendUrgent(a, colorBytes(a, btOffColor), timeoutMs)) "sent" else "FAILED")
        }
    }

    private fun onBluetoothOn() {
        btShuttingDown = false
        ble.frozen = false
        away = false
        if (ble.hasPermissions()) ble.connectSaved(background = true)
    }

    fun setBtOff(on: Boolean) {
        btOffEnabled = on
        prefs.edit().putBoolean("btoff_on", on).apply()
    }

    fun setBtOffColorValue(rgb: Int) {
        btOffColor = rgb and 0xFFFFFF
        prefs.edit().putInt("btoff_color", btOffColor).apply()
    }

    // ------------------------------------------------------------- background

    fun setBackground(on: Boolean) {
        backgroundEnabled = on
        prefs.edit().putBoolean("bg", on).apply()
        if (on) startService() else app.stopService(Intent(app, LumenService::class.java))
    }

    private fun startService() {
        if (!ble.hasPermissions()) return
        try {
            ContextCompat.startForegroundService(app, Intent(app, LumenService::class.java))
        } catch (_: Exception) {
            // Android blocks starting it from the background in some cases; it starts next time the app opens
        }
    }

    companion object {
        private const val HYSTERESIS_DB = 6
        /** what one Bluetooth link can reliably carry with the 40 ms write gap */
        const val SAVER_FPS = 10
        const val MAX_FPS = 25
    }
}
