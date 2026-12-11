package com.necula.lumenstrip.music

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color as AColor
import android.media.MediaMetadata
import android.media.audiofx.Visualizer
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.necula.lumenstrip.DebugLog
import com.necula.lumenstrip.effects.CustomEffect
import com.necula.lumenstrip.effects.Transition
import com.necula.lumenstrip.service.MediaListener
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/** What the lights should do; implemented by LedController. */
interface MusicHost {
    fun musicPlay(e: CustomEffect)
    fun musicHold(e: CustomEffect)
    fun musicEnd()
}

/** A song the music mode turned into a theme. */
data class MusicTrack(
    val title: String,
    val artist: String,
    val app: String,
    val cover: Bitmap?,
    val colors: List<Int>,
    val energy: Float,
    val mood: String,
)

/**
 * Music mode: watches what YouTube / YouTube Music / Spotify / … is playing (through the
 * media controls Android shares with apps that have notification access), takes the colors
 * from the cover or thumbnail and builds a fade around them. No microphone involved.
 */
class MusicMode(
    private val app: Context,
    private val prefs: SharedPreferences,
    private val scope: CoroutineScope,
    private val host: MusicHost,
) {
    var enabled by mutableStateOf(prefs.getBoolean("music_on", false))
        private set
    var pulseOn by mutableStateOf(prefs.getBoolean("music_pulse", false))
        private set
    /** 0 soft, 1 punchy, 2 high, 3 intense, 4 extreme */
    var punch by mutableStateOf(
        prefs.getInt("music_punch", 1).let { p ->
            // 1.62–1.63 had extreme at 3: keep it extreme now that intense sits there
            if (!prefs.getBoolean("music_punch_v2", false)) {
                val np = if (p == 3) 4 else p
                prefs.edit().putInt("music_punch", np).putBoolean("music_punch_v2", true).apply()
                np
            } else p
        }
    )
        private set
    private var lastTheme: Triple<String, ArtColors.Palette, Float>? = null
    var track by mutableStateOf<MusicTrack?>(null)
        private set
    var effect by mutableStateOf<CustomEffect?>(null)
        private set
    var playing by mutableStateOf(false)
        private set
    /** music is driving the lights right now (the schedule waits) */
    var controlling by mutableStateOf(false)
        private set

    val beat = BeatPulse()

    private var msm: MediaSessionManager? = null
    private var current: MediaController? = null
    private var lastKey: String? = null
    private var endJob: Job? = null
    private var holdJob: Job? = null
    private var themeJob: Job? = null

    fun hasAccess(): Boolean = NotificationManagerCompat.getEnabledListenerPackages(app).contains(app.packageName)

    fun hasAudioPermission(): Boolean =
        ContextCompat.checkSelfPermission(app, android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    fun setOn(on: Boolean) {
        enabled = on
        prefs.edit().putBoolean("music_on", on).apply()
        if (on) refresh() else {
            detach()
            stopControlling()
            track = null; effect = null; lastKey = null
        }
    }

    fun setPulse(on: Boolean) {
        pulseOn = on
        prefs.edit().putBoolean("music_pulse", on).apply()
        updatePulse()
    }

    fun setPunchLevel(level: Int) {
        punch = level.coerceIn(0, 4)
        prefs.edit().putInt("music_punch", punch).apply()
        // rebuild the current song's theme with the new punch
        lastTheme?.let { (title, pal, energy) ->
            val e = SongStyle.build(title, pal, energy, punch)
            effect = e
            if (controlling) host.musicPlay(e)
        }
    }

    private fun updatePulse() {
        if (pulseOn && controlling && playing && hasAudioPermission()) beat.start() else beat.stop()
    }

    /** brightness multiplier for the current frame (1 = no pulse) */
    /**
     * Brightness for this frame. Real beats when the pulse can hear the phone's audio;
     * otherwise Punchy/Extreme fake a beat at a tempo guessed from the song.
     */
    fun gain(): Float {
        if (!controlling || !playing) return 1f
        val real = pulseOn && beat.hasBeat()
        val g = when (punch) {
            0 -> if (real) beat.gain(0) else 1f
            1 -> if (real) beat.gain(1) else synthetic(0.45f, 170f)
            else -> if (real) beat.gain(2) else synthetic(0.04f, 95f) // (High and up use showFrame)
        }
        return g * loudness()
    }

    /**
     * "Follows bass": louder parts brighter, quiet parts dimmer (1 = steady). Needs the
     * pulse to hear the music; otherwise everything stays steady.
     */
    private fun loudness(): Float =
        if (followBass && pulseOn && beat.isHearing()) {
            val depth = if (brightMode == 2) 0.7f else 0.35f
            1f - depth + depth * beat.bassSmooth()
        } else 1f

    fun beatMs(): Long = (60_000f / (95f + (track?.energy ?: 0.5f) * 75f)).toLong()

    private fun synthetic(floor: Float, decay: Float): Float {
        val phase = (SystemClock.uptimeMillis() % beatMs()).toFloat()
        return floor + (1 - floor) * exp(-phase / decay)
    }

    /**
     * High/Extreme light show for one strip ([strip] = its place in your strip list).
     * Returns the color and its brightness for this frame, or null for normal fades.
     *
     * High: hard blink + next song color on every beat.
     * Intense: High, plus a smaller flicker on every kick in between (same color).
     * Extreme: every kick, soft ones too, switches the color. Brightness is either steady
     * (every hit equally bright) or follows the bass. Intense/Extreme need Pulse to the beat
     * to hear kicks; without it they're snappier Highs at the guessed tempo.
     */
    fun showFrame(strip: Int): Pair<Int, Float>? {
        if (punch < 2 || !controlling || !playing) return null
        val cols = effect?.colors?.filter { it != 0 }?.takeIf { it.isNotEmpty() } ?: return null
        val shift = if (takeTurns) strip else 0
        fun col(i: Long) = cols[(((i + shift) % cols.size) + cols.size).toInt() % cols.size]
        val t = SystemClock.uptimeMillis()
        if (punch == 4 && pulseOn && beat.isHearing()) {
            val hit = exp(-(t - beat.lastKickAt()) / 90f)
            val g = when (brightMode) {
                2 -> beat.bassLevel().let { it * it }
                1 -> hit * (0.6f + 0.4f * beat.bassSmooth())
                else -> hit
            }
            return col(beat.kicks) to (0.03f + 0.97f * g)
        }
        val loud = loudness()
        if (punch == 3 && pulseOn && beat.hasBeat()) {
            val onBeat = exp(-(t - beat.lastBeatAt()) / 100f)
            val onKick = 0.7f * exp(-(t - beat.lastKickAt()) / 70f)
            return col(beat.count) to (0.04f + 0.96f * maxOf(onBeat, onKick)) * loud
        }
        val real = pulseOn && beat.hasBeat()
        val len = if (real) beat.intervalMs() else beatMs()
        val turn = takeTurns && strip % 2 == 1
        val now = t + if (turn) len / 2 else 0L
        val n: Long; var phase: Long
        if (real) {
            phase = now - beat.lastBeatAt()
            n = beat.count + phase / len
            phase %= len
        } else { n = now / len; phase = now % len }
        val decay = when (punch) { 2 -> 110f; 3 -> 95f; else -> 80f }
        return col(n) to (0.04f + 0.96f * exp(-phase / decay)) * loud
    }

    /** every mode: 0 steady, 1 balanced (half), 2 follows bass */
    var brightMode by mutableStateOf(
        prefs.getInt("music_bright_mode", if (prefs.getBoolean("music_follow_bass", false)) 2 else 0)
    )
        private set
    private val followBass get() = brightMode > 0

    fun chooseBrightMode(level: Int) {
        brightMode = level.coerceIn(0, 2)
        prefs.edit().putInt("music_bright_mode", brightMode).apply()
    }

    /** linked strips: same color at the same time (false) or taking turns (true) */
    var takeTurns by mutableStateOf(prefs.getBoolean("music_turns", false))
        private set

    fun setTurns(on: Boolean) {
        takeTurns = on
        prefs.edit().putBoolean("music_turns", on).apply()
    }

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { list -> pick(list.orEmpty()) }

    /** (Re)connect to Android's media sessions. Safe to call any time. */
    fun refresh() {
        if (!enabled) return
        if (!hasAccess()) { DebugLog.log("Music: no notification access yet"); return }
        val m = msm ?: app.getSystemService(MediaSessionManager::class.java) ?: return
        msm = m
        val comp = ComponentName(app, MediaListener::class.java)
        runCatching {
            m.removeOnActiveSessionsChangedListener(sessionsListener)
            m.addOnActiveSessionsChangedListener(sessionsListener, comp)
            pick(m.getActiveSessions(comp))
        }.onFailure { DebugLog.log("Music: can't read media sessions (${it.javaClass.simpleName})") }
    }

    private fun detach() {
        runCatching { msm?.removeOnActiveSessionsChangedListener(sessionsListener) }
        current?.unregisterCallback(callback)
        current = null
    }

    private fun pick(list: List<MediaController>) {
        val best = list.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: list.firstOrNull()
        if (best?.sessionToken != current?.sessionToken) {
            current?.unregisterCallback(callback)
            current = best
            best?.registerCallback(callback)
            DebugLog.log("Music: following ${best?.packageName ?: "nothing"}")
        }
        val c = current
        if (c == null) { onState(null); return }
        onMeta(c.metadata)
        onState(c.playbackState)
    }

    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = onMeta(metadata)
        override fun onPlaybackStateChanged(state: PlaybackState?) = onState(state)
        override fun onSessionDestroyed() { scope.launch { msm?.let { m -> runCatching { pick(m.getActiveSessions(ComponentName(app, MediaListener::class.java))) } } } }
    }

    private fun onState(state: PlaybackState?) {
        if (!enabled) return
        val isPlaying = state?.state == PlaybackState.STATE_PLAYING || state?.state == PlaybackState.STATE_BUFFERING
        playing = isPlaying
        if (isPlaying) {
            endJob?.cancel(); holdJob?.cancel()
            effect?.let { startControlling(it) }
        } else if (controlling) {
            // paused: hold the main color; nothing for a while: give the lights back
            holdJob?.cancel()
            holdJob = scope.launch {
                delay(1_500)
                effect?.let { host.musicHold(it) }
            }
            endJob?.cancel()
            endJob = scope.launch {
                delay(if (state == null || state.state == PlaybackState.STATE_STOPPED || state.state == PlaybackState.STATE_NONE) 10_000 else 3 * 60_000L)
                stopControlling()
            }
        }
        updatePulse()
    }

    private fun onMeta(md: MediaMetadata?) {
        if (!enabled || md == null) return
        val title = md.getString(MediaMetadata.METADATA_KEY_TITLE) ?: md.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE) ?: return
        val artist = md.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: md.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
            ?: md.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE) ?: ""
        val key = "$title|$artist|${current?.packageName}"
        if (key == lastKey) {
            // same song, the cover sometimes arrives a moment later
            if (track?.cover != null || artOf(md) == null) return
        }
        lastKey = key
        val pkg = current?.packageName.orEmpty()
        themeJob?.cancel()
        themeJob = scope.launch {
            val art = withContext(Dispatchers.IO) { loadArt(md) }
            val small = art?.let { withContext(Dispatchers.Default) { ArtColors.small(it) } }
            val pal = small?.let { ArtColors.extract(it) }
                ?: ArtColors.Palette(listOf(0xFFC890, 0xFF7A50, 0xB98CFF), listOf(1f, 0.8f, 0.8f))
            val colors = pal.colors
            val energy = SongStyle.energy(title, artist, small)
            val mood = SongStyle.mood(energy)
            lastTheme = Triple(title, pal, energy)
            val e = SongStyle.build(title, pal, energy, punch)
            track = MusicTrack(title, artist, appName(pkg), small, colors, energy, mood)
            effect = e
            DebugLog.log("Music: \"$title\" → $mood, ${colors.joinToString { "#%06X".format(it) }}")
            if (playing) startControlling(e)
        }
    }

    private fun startControlling(e: CustomEffect) {
        endJob?.cancel(); holdJob?.cancel()
        controlling = true
        host.musicPlay(e)
        updatePulse()
    }

    private fun stopControlling() {
        if (!controlling) return
        controlling = false
        beat.stop()
        DebugLog.log("Music: stopped, giving the lights back")
        host.musicEnd()
    }

    /** Music stays on, but the lights go back to the normal mode until the next play. */
    fun release() = stopControlling()

    private fun artOf(md: MediaMetadata): Bitmap? =
        md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: md.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: md.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)

    private fun loadArt(md: MediaMetadata): Bitmap? {
        artOf(md)?.let { return it }
        val uris = listOf(MediaMetadata.METADATA_KEY_ALBUM_ART_URI, MediaMetadata.METADATA_KEY_ART_URI, MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI)
            .mapNotNull { md.getString(it) }.filter { it.isNotBlank() }
        for (u in uris) {
            val b = runCatching {
                if (u.startsWith("http")) {
                    val c = URL(u).openConnection() as HttpURLConnection
                    c.connectTimeout = 4000; c.readTimeout = 4000
                    c.inputStream.use { BitmapFactory.decodeStream(it) }
                } else app.contentResolver.openInputStream(android.net.Uri.parse(u))?.use { BitmapFactory.decodeStream(it) }
            }.getOrNull()
            if (b != null) return b
        }
        return null
    }

    private fun appName(pkg: String) = when (pkg) {
        "com.google.android.youtube" -> "YouTube"
        "com.google.android.apps.youtube.music" -> "YouTube Music"
        "com.spotify.music" -> "Spotify"
        "app.revanced.android.youtube", "app.rvx.android.youtube" -> "YouTube (ReVanced)"
        "app.revanced.android.apps.youtube.music" -> "YouTube Music (ReVanced)"
        "com.android.chrome" -> "Chrome"
        "com.soundcloud.android" -> "SoundCloud"
        "deezer.android.app" -> "Deezer"
        else -> pkg.substringAfterLast('.').replaceFirstChar { it.uppercase() }
    }
}

/** Picks LED-friendly colors out of a cover. */
object ArtColors {
    fun small(src: Bitmap): Bitmap {
        val soft = if (Build.VERSION.SDK_INT >= 26 && src.config == Bitmap.Config.HARDWARE) src.copy(Bitmap.Config.ARGB_8888, false) else src
        // YouTube thumbnails are 16:9 with black bars sometimes: use the middle square
        val side = minOf(soft.width, soft.height)
        val sq = Bitmap.createBitmap(soft, (soft.width - side) / 2, (soft.height - side) / 2, side, side)
        return Bitmap.createScaledBitmap(sq, 64, 64, true)
    }

    /** colors + how much of the cover each covers (1 = the biggest) */
    data class Palette(val colors: List<Int>, val weights: List<Float>)

    /** 2–5 vivid colors that go together, strongest first, then around the color wheel. */
    fun extract(bmp: Bitmap): Palette {
        val px = IntArray(bmp.width * bmp.height)
        bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
        val bins = 36
        val weight = FloatArray(bins); val sx = FloatArray(bins); val sy = FloatArray(bins); val ss = FloatArray(bins)
        val hsv = FloatArray(3)
        var greyW = 0f; var warmGrey = 0f
        for (c in px) {
            AColor.colorToHSV(c, hsv)
            val s = hsv[1]; val v = hsv[2]
            if (v < 0.15f) continue
            if (s < 0.12f) { greyW += v; warmGrey += (AColor.red(c) - AColor.blue(c)) / 255f; continue }
            // muted colors count too (a teal figure on a pink sky is part of the cover)
            val w = s * v
            val b = ((hsv[0] / 360f) * bins).toInt().coerceIn(0, bins - 1)
            weight[b] += w
            val rad = Math.toRadians(hsv[0].toDouble())
            sx[b] += (cos(rad) * w).toFloat(); sy[b] += (sin(rad) * w).toFloat(); ss[b] += s * w
        }
        // smooth neighbours so one hue split over two bins still counts as one
        val sm = FloatArray(bins) { i -> weight[i] + 0.5f * (weight[(i + 1) % bins] + weight[(i + bins - 1) % bins]) }
        val order = (0 until bins).sortedByDescending { sm[it] }
        val total = weight.sum()
        val picked = mutableListOf<Pair<Float, Float>>() // hue, sat
        val pickedW = mutableListOf<Float>()
        for (b in order) {
            if (picked.size >= 5 || total <= 0f || sm[b] < total * 0.04f) break
            var x = 0f; var y = 0f; var s = 0f; var w = 0f
            for (d in -1..1) { val k = (b + d + bins) % bins; x += sx[k]; y += sy[k]; s += ss[k]; w += weight[k] }
            if (w <= 0f) continue
            val hue = ((Math.toDegrees(atan2(y, x).toDouble()) + 360) % 360).toFloat()
            if (picked.any { hueDist(it.first, hue) < 28f }) continue
            picked += hue to (s / w); pickedW += w
        }
        if (picked.isEmpty()) return Palette(
            if (warmGrey > 0) listOf(0xFFD6A8, 0xFFB070, 0xFFE8D0) else listOf(0xE0E8FF, 0xA8B8FF, 0xFFFFFF),
            listOf(1f, 0.8f, 0.6f),
        )
        // every color that covers a real part of the cover stays (accents like purple hair
        // on a lime cover are what makes it that cover); nothing gets invented
        val top = pickedW.first()
        val keptHue = picked.map { it.first }.toMutableList()
        val keptSat = picked.map { it.second }.toMutableList()
        val keptW = pickedW.toMutableList()
        if (keptHue.size == 1) {
            // one-color cover: add a lighter tint of that same color (covers have highlights)
            keptHue += keptHue[0]; keptSat += keptSat[0] * 0.45f; keptW += top * 0.5f
        }
        val cols = keptHue.indices.map { i ->
            val sat = if (i > 0 && keptHue[i] == keptHue[0]) keptSat[i] else (keptSat[i] * 1.4f).coerceIn(0.7f, 1f)
            AColor.HSVToColor(floatArrayOf(keptHue[i], sat, 1f)) and 0xFFFFFF
        }.toMutableList()
        val ws = keptW.toMutableList()
        if (greyW > total * 1.5f && cols.size < 5) { cols += 0xFFFFFF; ws += top * 0.4f } // white/grey cover: keep some white
        // strongest first, then around the color wheel so every fade is between neighbours
        val firstHue = keptHue[0]
        val seq = listOf(0) + cols.indices.drop(1).sortedBy { ((hueOf(cols[it]) - firstHue) + 360f) % 360f }
        return Palette(seq.map { cols[it] }, seq.map { ws[it] / top })
    }

    private fun hueOf(c: Int): Float { val h = FloatArray(3); AColor.colorToHSV(c or 0xFF000000.toInt(), h); return h[0] }
    private fun hueDist(a: Float, b: Float): Float { val d = abs(a - b) % 360f; return if (d > 180f) 360f - d else d }
}

/** Turns a song into a style: how energetic it feels decides how fast the theme moves. */
object SongStyle {
    private val fast = listOf("phonk", "remix", "nightcore", "sped up", "speed up", "hardstyle", "edm", "dubstep", "drum and bass", "dnb",
        "metal", "trap", "hype", "rave", "techno", "house", "drift", "opening", " op ", "fight", "battle", "boss", "rock", "punk", "workout", "bass boosted")
    private val slow = listOf("lofi", "lo-fi", "slowed", "reverb", "acoustic", "piano", "ambient", "sleep", "chill", "ballad", "rain",
        "relax", "calm", "jazz", "study", "ost", "soundtrack", "lullaby", "orchestral", "instrumental", "ending", " ed ")

    fun energy(title: String, artist: String, cover: Bitmap?): Float {
        var e = 0.5f
        if (cover != null) {
            val px = IntArray(cover.width * cover.height)
            cover.getPixels(px, 0, cover.width, 0, 0, cover.width, cover.height)
            val hsv = FloatArray(3)
            var sat = 0f; var bright = 0f; var dark = 0
            for (c in px) { AColor.colorToHSV(c, hsv); sat += hsv[1]; bright += hsv[2]; if (hsv[2] < 0.2f) dark++ }
            val n = px.size.toFloat()
            // saturated, punchy covers feel louder; dark muted ones calmer
            e = 0.25f + 0.55f * (sat / n) + 0.25f * (bright / n) - 0.15f * (dark / n)
        }
        val text = " ${title.lowercase()} ${artist.lowercase()} "
        if (fast.any { it in text }) e += 0.3f
        if (slow.any { it in text }) e -= 0.3f
        return e.coerceIn(0f, 1f)
    }

    /** More vivid, same hues; pale tints and white stay as they are. */
    private fun exaggerate(colors: List<Int>): List<Int> {
        val hsv = FloatArray(3)
        return colors.map { c ->
            AColor.colorToHSV(c or 0xFF000000.toInt(), hsv)
            if (hsv[1] < 0.6f) return@map c
            AColor.HSVToColor(floatArrayOf(hsv[0], (hsv[1] * 1.15f).coerceAtMost(1f), 1f)) and 0xFFFFFF
        }
    }

    private fun hueGap(a: Int, b: Int): Float {
        if (a == 0 || b == 0) return 0f
        val x = FloatArray(3); val y = FloatArray(3)
        AColor.colorToHSV(a or 0xFF000000.toInt(), x); AColor.colorToHSV(b or 0xFF000000.toInt(), y)
        if (x[1] < 0.3f || y[1] < 0.3f) return 0f
        val d = abs(x[0] - y[0]) % 360f
        return if (d > 180f) 360f - d else d
    }

    fun mood(energy: Float) = when {
        energy < 0.35f -> "Chill"
        energy < 0.65f -> "Groove"
        else -> "Hype"
    }

    /**
     * [punch]: 0 soft (smooth fades), 1 punchy (full color, hues pushed apart, faster),
     * 2 extreme (hype songs cut hard between colors, chill songs breathe in and out).
     */
    fun build(title: String, pal: ArtColors.Palette, energy: Float, punch: Int = 1): CustomEffect {
        // soft: chill ≈ 9 s per color, hype ≈ 2 s. punchy: 2.2 s … 0.9 s.
        // extreme: the beat picks the colors (see MusicMode.showColor); the fade only keeps time
        val step = when (punch) {
            0 -> (9000 - energy * 7000).roundToInt()
            1 -> (2200 - energy * 1300).roundToInt()
            else -> 4000
        }
        // punch makes colors more vivid but never changes their hue
        val base = if (punch == 0) pal.colors else exaggerate(pal.colors)
        val transition = Transition.FADE
        val baseDur = pal.weights.map { w -> (step * (0.7f + 0.6f * w.coerceIn(0f, 1f))).roundToInt() }
        // fades between very different colors (lime → purple) would sweep through hues that
        // aren't on the cover; dip through dark instead. (High and up jump, so no dips.)
        val colors = mutableListOf<Int>(); val durations = mutableListOf<Int>()
        base.forEachIndexed { i, c ->
            colors += c; durations += baseDur[i]
            val next = base[(i + 1) % base.size]
            if (punch <= 1 && base.size > 1 && hueGap(c, next) > 100f) { colors += 0; durations += (step * 0.4f).roundToInt() }
        }
        return CustomEffect(
            id = "music-v2-" + Integer.toHexString((title + colors.joinToString() + punch).hashCode()),
            name = "♪ $title",
            colors = colors,
            transition = transition,
            stepMs = step,
            icon = "music",
            durations = durations,
            category = CustomEffect.CAT_MINE,
        )
    }
}

/**
 * Optional beat pulse: reads the sound the phone is playing (Android's Visualizer on the
 * output mix, not the microphone) and briefly brightens the strip on bass hits.
 */
class BeatPulse {
    private var viz: Visualizer? = null
    @Volatile private var lastBeat = 0L
    @Volatile private var avg = 0f
    @Volatile private var heard = 0L
    /** beats counted so far (Extreme switches color on each) */
    @Volatile var count = 0L
        private set

    @Volatile private var interval = 450f
    @Volatile private var bassBase = 0f
    @Volatile private var bassPeak = 1f
    @Volatile private var bass = 0f
    @Volatile private var bassAt = 0L
    @Volatile private var fastAvg = 0f
    @Volatile private var lastKick = 0L
    /** soft and hard kicks counted (Extreme switches color on each) */
    @Volatile var kicks = 0L
        private set

    /** bass over the last moment, 0..1, slow release (how loud this part of the song is) */
    fun bassSmooth(): Float {
        val now = SystemClock.uptimeMillis()
        val b = bassLevel()
        smooth = maxOf(b, smooth * exp(-(now - smoothAt) / 450f))
        smoothAt = now
        return smooth
    }
    @Volatile private var smooth = 0f
    @Volatile private var smoothAt = 0L

    /** bass right now, 0..1; eases down between readings so it doesn't flicker */
    fun bassLevel(): Float = bass * exp(-(SystemClock.uptimeMillis() - bassAt) / 120f)

    @Volatile private var vocalBase = 0f
    @Volatile private var vocalPeak = 1f
    @Volatile private var vocalLevel = 0f
    /** 0 = no voice, 1 = loud singing (from the phone's own audio) */
    fun vocal(): Float = if (isHearing()) vocalLevel else 0f
    fun intervalMs(): Long = interval.toLong().coerceIn(250L, 1200L)
    fun lastBeatAt() = lastBeat
    fun lastKickAt() = lastKick

    fun isHearing() = running && SystemClock.uptimeMillis() - heard < 2000

    /** hearing sound AND finding beats in it lately (else the guessed tempo takes over) */
    fun hasBeat() = isHearing() && SystemClock.uptimeMillis() - lastBeat < 1500
    var running by mutableStateOf(false)
        private set
    /** true once real audio came through (some phones only give silence) */
    var hearing by mutableStateOf(false)
        private set

    @SuppressLint("MissingPermission")
    fun start() {
        if (viz != null) return
        runCatching {
            val v = Visualizer(0)
            v.enabled = false
            val range = Visualizer.getCaptureSizeRange()
            v.captureSize = 512.coerceIn(range[0], range[1])
            v.setDataCaptureListener(object : Visualizer.OnDataCaptureListener {
                override fun onWaveFormDataCapture(v: Visualizer?, w: ByteArray?, rate: Int) {}
                override fun onFftDataCapture(v: Visualizer?, fft: ByteArray?, rate: Int) { if (fft != null) analyze(fft) }
            }, Visualizer.getMaxCaptureRate(), false, true)
            v.enabled = true
            viz = v
            running = true
            DebugLog.log("Music: beat pulse listening")
        }.onFailure { DebugLog.log("Music: beat pulse unavailable (${it.javaClass.simpleName}: ${it.message})"); running = false }
    }

    fun stop() {
        viz?.let { runCatching { it.enabled = false; it.release() } }
        viz = null; running = false
    }

    private fun analyze(fft: ByteArray) {
        // bins 1..4 ≈ 40–200 Hz: kick drum and bass
        var e = 0f
        for (k in 1..4) {
            if (2 * k + 1 >= fft.size) break
            val re = fft[2 * k].toFloat(); val im = fft[2 * k + 1].toFloat()
            e += hypot(re, im)
        }
        val now = SystemClock.uptimeMillis()
        if (e > 1f) { heard = now; if (!hearing) hearing = true }
        // vocal range (~300 Hz – 3 kHz): how much singing there is right now, 0..1
        var v = 0f
        for (k in 4..35) {
            if (2 * k + 1 >= fft.size) break
            v += hypot(fft[2 * k].toFloat(), fft[2 * k + 1].toFloat())
        }
        vocalBase = if (v < vocalBase) vocalBase * 0.9f + v * 0.1f else vocalBase * 0.998f + v * 0.002f
        vocalPeak = maxOf(v, vocalPeak * 0.997f, vocalBase + 1f)
        val lvl = ((v - vocalBase) / (vocalPeak - vocalBase)).coerceIn(0f, 1f)
        vocalLevel = vocalLevel * 0.6f + lvl * 0.4f
        // bass level 0..1 for Extreme (instant attack, eased release in bassLevel())
        bassBase = if (e < bassBase) bassBase * 0.85f + e * 0.15f else bassBase * 0.997f + e * 0.003f
        bassPeak = maxOf(e, bassPeak * 0.995f, bassBase + 2f)
        bass = ((e - bassBase) / (bassPeak - bassBase)).coerceIn(0f, 1f)
        bassAt = now
        // Extreme's kicks: more sensitive than the beats High uses
        if (e > fastAvg * 1.2f && e > 3f && now - lastKick > 140) { lastKick = now; kicks++ }
        fastAvg = fastAvg * 0.8f + e * 0.2f
        if (e > avg * 1.4f && e > 4f && now - lastBeat > 180) {
            val iv = now - lastBeat
            if (iv in 250..1200) interval = interval * 0.8f + iv * 0.2f
            lastBeat = now; count++
        }
        avg = avg * 0.9f + e * 0.1f
    }

    /** 1 right on a beat, easing down between beats; more punch = deeper and snappier. */
    fun gain(punch: Int = 1): Float {
        if (!running || SystemClock.uptimeMillis() - heard > 2000) return 1f
        val dt = (SystemClock.uptimeMillis() - lastBeat).toFloat()
        val (floor, decay) = when (punch) { 0 -> 0.6f to 240f; 1 -> 0.35f to 190f; else -> 0.04f to 110f }
        return floor + (1 - floor) * exp(-dt / decay)
    }
}
