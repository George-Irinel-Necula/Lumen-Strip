package com.necula.lumenstrip.automation

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Per-strip color correction so the strip matches the colors shown in the app.
 *
 * 1. [gamma] fixes the LED brightness curve (mid values look too bright on LEDs).
 * 2. [hueShift] = per-color tweaks: 12 anchors around the color wheel (every 30°), each
 *    leaning toward its neighbor (-1 = previous color, +1 = next color, up to 30°). Colors
 *    between anchors blend the two nearest, and the shift scales with saturation, so
 *    whites and pastels are barely touched.
 * 3. [r],[g],[b] = white balance gains (made from [temp]/[tint]).
 * Finally the result is rescaled so brightness stays the same: only the tint changes.
 */
data class Calibration(
    val r: Float = 1f,
    val g: Float = 1f,
    val b: Float = 1f,
    val gamma: Float = 1f,
    val temp: Float = 0f,
    val tint: Float = 0f,
    val hueShift: List<Float> = NO_SHIFT,
    /**
     * Lowest power (0..1) at which each LED color actually starts to glow. Cheap controllers
     * show nothing below it, which made fades pause on pure colors and then jump.
     */
    val lowR: Float = 0f,
    val lowG: Float = 0f,
    val lowB: Float = 0f,
    /**
     * Fade pacing, 12 hues around the wheel: >1 = that color gets more time in fades,
     * <1 = less. Tuned by eye in the wizard because every strip / eye sees it differently.
     */
    val pace: List<Float> = NO_PACE,
    /**
     * Fade timing measured by tapping along: timeWarp[k] = the app hue (degrees) at which the
     * strip LOOKS like wheel color k (k × 30°). Fades move evenly through these instead of
     * through raw hue, so every color gets an equal share of the time.
     */
    val timeWarp: List<Float> = NO_WARP,
    /**
     * Even brightness, 0..1. Green and blue LEDs are much stronger than red, so a rainbow
     * surges in yellow/green and dims in red/blue. 1 = every vivid color as bright as red.
     * (Uses the white balance to know how strong each LED is. Whites are left alone.)
     */
    val even: Float = 0f,
) {
    /** timeWarp[0] = where the strip really looks RED (a few degrees either side of 0), so the
     *  pink → red and red → orange ends of the wheel get calibrated too. */
    private val warpX: FloatArray by lazy {
        val w = normalizeWarp(timeWarp)
        val red = w[0].coerceIn(-RED_RANGE, RED_RANGE)
        FloatArray(25) { k -> if (k == 0) red else if (k == 24) red + 360f else w[k] }
    }

    /** Perceived position (0..360, in "wheel color" units) → app hue. */
    fun appOf(perceived: Float): Float {
        val p = ((perceived % 360f) + 360f) % 360f
        val k = floor(p / 15f).toInt().coerceIn(0, 23)
        val f = (p - k * 15f) / 15f
        val h = warpX[k] + (warpX[k + 1] - warpX[k]) * f
        return ((h % 360f) + 360f) % 360f
    }

    /** App hue → perceived position (inverse of [appOf]). */
    fun perceivedOf(appHue: Float): Float {
        var h = ((appHue % 360f) + 360f) % 360f
        if (h < warpX[0]) h += 360f
        if (h >= warpX[24]) h -= 360f
        var k = 0
        while (k < 23 && warpX[k + 1] <= h) k++
        val span = (warpX[k + 1] - warpX[k]).coerceAtLeast(1e-3f)
        return k * 15f + 15f * ((h - warpX[k]) / span).coerceIn(0f, 1f)
    }
    private val hasPace = pace.any { it != 1f }

    /**
     * Extra time for a fade step that starts at [from] (set per section in the wizard, e.g.
     * Blue → Magenta ×1.6). Only vivid colors; pale/white steps keep ×1.
     */
    fun stepWeight(from: Int): Float {
        if (!hasPace) return 1f
        val hsv = FloatArray(3)
        android.graphics.Color.colorToHSV(from or 0xFF000000.toInt(), hsv)
        if (hsv[1] < 0.4f) return 1f
        val k = (floor(hsv[0] / 30f + 0.5f).toInt()) % 12
        return 1f + (pace[k] - 1f) * hsv[1]
    }

    /** Pacing weight for a (LED) color: blends between the two nearest hues, fades to 1 for pale colors. */
    fun paceWeight(c: Int): Float {
        if (!hasPace) return 1f
        val r = ((c shr 16) and 0xff) / 255f
        val g = ((c shr 8) and 0xff) / 255f
        val b = (c and 0xff) / 255f
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        if (max <= 0f) return 1f
        val sat = (max - min) / max
        val h = hue(r, g, b, max, min)
        val pos = h / 30f
        val i0 = floor(pos).toInt() % 12
        val i1 = (i0 + 1) % 12
        val t = pos - floor(pos)
        val w = pace[i0] * (1 - t) + pace[i1] * t
        return 1f + (w - 1f) * sat
    }
    private val hasLow = lowR > 0f || lowG > 0f || lowB > 0f

    /**
     * Final step before sending: any channel that should be on is lifted out of the dead zone
     * (0 stays off, full stays full). Done after blending so fades never sit in the dead zone.
     */
    fun lift(c: Int): Int {
        if (!hasLow) return c
        fun ch(v: Int, low: Float): Int {
            if (v <= 0 || low <= 0f) return v
            val x = v / 255f
            // soft start: the tiniest values ramp up to the glow level instead of jumping straight to it
            val y = if (x < low) x * (2f - low) else low + x * (1f - low)
            return (y * 255f).roundToInt().coerceIn(1, 255)
        }
        return (ch((c shr 16) and 0xff, lowR) shl 16) or (ch((c shr 8) and 0xff, lowG) shl 8) or ch(c and 0xff, lowB)
    }
    private val hasShift = hueShift.any { it != 0f }

    /**
     * Where each anchor hue ends up. Kept strictly increasing (at least [MIN_GAP_DEG] apart),
     * so neighboring tweaks can never fold back on each other and make in-between hues wobble.
     */
    private val warpAnchors: FloatArray by lazy {
        val a = FloatArray(13)
        for (i in 0 until 12) a[i] = i * 30f + hueShift[i] * MAX_SHIFT_DEG
        for (i in 1 until 12) if (a[i] < a[i - 1] + MIN_GAP_DEG) a[i] = a[i - 1] + MIN_GAP_DEG
        a[12] = a[0] + 360f
        for (i in 11 downTo 1) if (a[i] > a[i + 1] - MIN_GAP_DEG) a[i] = a[i + 1] - MIN_GAP_DEG
        a
    }

    private fun warp(h: Float): Float {
        val pos = h / 30f
        val i = floor(pos).toInt().coerceIn(0, 11)
        val t = pos - i
        return warpAnchors[i] + (warpAnchors[i + 1] - warpAnchors[i]) * t
    }

    fun apply(rgb: Int): Int {
        var ir = ((rgb shr 16) and 0xff) / 255f
        var ig = ((rgb shr 8) and 0xff) / 255f
        var ib = (rgb and 0xff) / 255f

        if (hasShift) {
            val max = maxOf(ir, ig, ib)
            val min = minOf(ir, ig, ib)
            val sat = if (max == 0f) 0f else (max - min) / max
            if (sat > 0f) {
                val h = hue(ir, ig, ib, max, min)
                val shift = (warp(h) - h) * sat
                if (shift != 0f) {
                    val nh = ((h + shift) % 360f + 360f) % 360f
                    val out = hsvToRgb(nh, sat, max)
                    ir = out[0]; ig = out[1]; ib = out[2]
                }
            }
        }

        fun curve(n: Float) = if (gamma == 1f) n else n.toDouble().pow(gamma.toDouble()).toFloat()
        var cr = curve(ir)
        var cg = curve(ig)
        var cb = curve(ib)

        cr *= r
        cg *= g
        cb *= b

        // Calibration only changes the tint, never the brightness: scale the result so its
        // strongest channel is exactly as bright as the strongest channel of the input.
        val inMax = maxOf(ir, ig, ib)
        val outMax = maxOf(cr, cg, cb)
        val k = if (outMax > 0f) inMax / outMax else 0f

        var m = k
        if (even > 0f && outMax > 0f) {
            // how much light each LED gives at full power (white balance tells us the ratio)
            val lr = 0.2126f / r
            val lg = 0.7152f / g
            val lb = 0.0722f / b
            val y = (lr * cr + lg * cg + lb * cb) * k
            val target = minOf(lr, lg, lb) * inMax
            val sat = if (inMax > 0f) (inMax - minOf(ir, ig, ib)) / inMax else 0f
            if (y > target && target > 0f) m *= (target / y).toDouble().pow((even * sat).toDouble()).toFloat()
        }
        val rr = (cr * m * 255f).roundToInt().coerceIn(0, 255)
        val gg = (cg * m * 255f).roundToInt().coerceIn(0, 255)
        val bb = (cb * m * 255f).roundToInt().coerceIn(0, 255)
        return (rr shl 16) or (gg shl 8) or bb
    }

    private fun hsvToRgb(h: Float, s: Float, v: Float): FloatArray {
        val c = v * s
        val x = c * (1 - kotlin.math.abs((h / 60f) % 2f - 1))
        val m = v - c
        val (r, g, b) = when {
            h < 60f -> Triple(c, x, 0f)
            h < 120f -> Triple(x, c, 0f)
            h < 180f -> Triple(0f, c, x)
            h < 240f -> Triple(0f, x, c)
            h < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        return floatArrayOf(r + m, g + m, b + m)
    }

    private fun hue(r: Float, g: Float, b: Float, max: Float, min: Float): Float {
        val d = max - min
        if (d == 0f) return 0f
        val h = when (max) {
            r -> 60f * (((g - b) / d) % 6f)
            g -> 60f * (((b - r) / d) + 2f)
            else -> 60f * (((r - g) / d) + 4f)
        }
        return if (h < 0) h + 360f else h
    }

    val isDefault: Boolean get() = r == 1f && g == 1f && b == 1f && gamma == 1f && !hasShift && !hasLow && !hasPace && normalizeWarp(timeWarp) == NO_WARP && even == 0f

    fun toJson(): String = JSONObject()
        .put("r", r.toDouble()).put("g", g.toDouble()).put("b", b.toDouble())
        .put("gamma", gamma.toDouble()).put("temp", temp.toDouble()).put("tint", tint.toDouble())
        .put("shift", JSONArray().also { a -> hueShift.forEach { a.put(it.toDouble()) } })
        .put("lowR", lowR.toDouble()).put("lowG", lowG.toDouble()).put("lowB", lowB.toDouble())
        .put("pace", JSONArray().also { a -> pace.forEach { a.put(it.toDouble()) } })
        .put("twarp", JSONArray().also { a -> timeWarp.forEach { a.put(it.toDouble()) } })
        .put("even", even.toDouble())
        .toString()

    companion object {
        val NO_SHIFT: List<Float> = List(12) { 0f }
        val NO_PACE: List<Float> = List(12) { 1f }
        /** 24 timing points: every color and every halfway point (k × 15°) */
        val NO_WARP: List<Float> = List(24) { it * 15f }

        /** Older calibrations had 12 points (colors only): fill in the halfway points. */
        fun normalizeWarp(w: List<Float>): List<Float> = when (w.size) {
            24 -> w
            12 -> List(24) { i ->
                if (i % 2 == 0) w[i / 2] else {
                    val a = w[i / 2]
                    val b = if (i / 2 + 1 < 12) w[i / 2 + 1] else w[0] + 360f
                    (a + b) / 2f
                }
            }
            else -> NO_WARP
        }
        /** how far (degrees) the "really red" point may sit from hue 0 */
        const val RED_RANGE = 25f
        const val MAX_SHIFT_DEG = 40f
        const val MIN_GAP_DEG = 8f

        /** Anchor names + hue (degrees), every 30°. */
        val ANCHORS = listOf(
            "Red", "Orange", "Yellow", "Lime", "Green", "Spring",
            "Cyan", "Sky", "Blue", "Violet", "Magenta", "Rose",
        )

        /** Short, readable copy-paste text (values rounded), including the strip's wiring order. */
        fun exportText(cal: Calibration, order: String, stripName: String, appVersion: String): String {
            fun r(x: Double) = Math.round(x * 1000.0) / 1000.0
            val src = JSONObject(cal.toJson())
            val out = JSONObject().put("lumen", "calibration").put("app", appVersion).put("strip", stripName).put("order", order)
            for (k in src.keys()) {
                when (val v = src.get(k)) {
                    is JSONArray -> out.put(k, JSONArray().also { a -> for (i in 0 until v.length()) a.put(r(v.getDouble(i))) })
                    is Number -> out.put(k, r(v.toDouble()))
                    else -> out.put(k, v)
                }
            }
            return out.toString()
        }

        /** Parses pasted calibration text (anything around the {...} is ignored). Null if it isn't one. */
        fun importText(text: String): Pair<Calibration, String?>? = runCatching {
            val s = text.substring(text.indexOf('{'), text.lastIndexOf('}') + 1)
            val o = JSONObject(s)
            if (!o.has("r") || !o.has("twarp")) return null
            fromJson(s) to o.optString("order").takeIf { it.isNotBlank() }
        }.getOrNull()

        fun fromJson(s: String?): Calibration = if (s == null) Calibration() else runCatching {
            val o = JSONObject(s)
            val arr = o.optJSONArray("shift")
            val fix = if (arr != null && arr.length() == 12) List(12) { arr.getDouble(it).toFloat() } else NO_SHIFT
            Calibration(
                o.optDouble("r", 1.0).toFloat(), o.optDouble("g", 1.0).toFloat(),
                o.optDouble("b", 1.0).toFloat(), o.optDouble("gamma", 1.0).toFloat(),
                o.optDouble("temp", 0.0).toFloat(), o.optDouble("tint", 0.0).toFloat(),
                fix,
                o.optDouble("lowR", 0.0).toFloat(), o.optDouble("lowG", 0.0).toFloat(), o.optDouble("lowB", 0.0).toFloat(),
                o.optJSONArray("pace")?.takeIf { it.length() == 12 }?.let { p -> List(12) { p.getDouble(it).toFloat() } } ?: NO_PACE,
                o.optJSONArray("twarp")?.takeIf { it.length() == 12 || it.length() == 24 }
                    ?.let { p -> normalizeWarp(List(p.length()) { p.getDouble(it).toFloat() }) } ?: NO_WARP,
                o.optDouble("even", 0.0).toFloat().coerceIn(0f, 1f),
            )
        }.getOrDefault(Calibration())

        /**
         * Channel gains from two friendly controls.
         * @param temp -1 = cooler (less red) … +1 = warmer (less blue)
         * @param tint -1 = less pink (less red+blue) … +1 = less green
         */
        fun gainsFor(temp: Float, tint: Float): Triple<Float, Float, Float> {
            var r = 1f
            var g = 1f
            var b = 1f
            if (temp > 0) { b -= temp * 0.75f; g -= temp * 0.25f } else { r -= -temp * 0.6f; g -= -temp * 0.15f }
            if (tint > 0) g -= tint * 0.8f else { r -= -tint * 0.55f; b -= -tint * 0.55f }
            r = r.coerceIn(0.08f, 1f); g = g.coerceIn(0.08f, 1f); b = b.coerceIn(0.08f, 1f)
            val m = maxOf(r, g, b)
            return Triple(r / m, g / m, b / m)
        }
    }
}
