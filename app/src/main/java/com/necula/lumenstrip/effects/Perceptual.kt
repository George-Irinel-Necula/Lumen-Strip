package com.necula.lumenstrip.effects

import kotlin.math.cbrt
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * OKLab: a color space where equal distances look like equal changes to the eye. LED power
 * levels are real light (linear), so they go straight in; app colors are sRGB and get
 * linearized first. Used to pace fades so the visible change is steady.
 */
object Perceptual {

    fun oklabLinear(r: Float, g: Float, b: Float): FloatArray {
        val l = cbrt(0.4122214708f * r + 0.5363325363f * g + 0.0514459929f * b)
        val m = cbrt(0.2119034982f * r + 0.6806995451f * g + 0.1073969566f * b)
        val s = cbrt(0.0883024619f * r + 0.2817188376f * g + 0.6299787005f * b)
        return floatArrayOf(
            0.2104542553f * l + 0.7936177850f * m - 0.0040720468f * s,
            1.9779984951f * l - 2.4285922050f * m + 0.4505937099f * s,
            0.0259040371f * l + 0.7827717662f * m - 0.8086757660f * s,
        )
    }

    /**
     * Point on the HSV cone (saturation × hue angle, plus value). Moving around the wheel at a
     * constant angle per second is exactly how the controller's own smooth rainbow behaves,
     * so this is the yardstick for pacing.
     */
    fun cone(c: Int): FloatArray {
        val hsv = FloatArray(3)
        android.graphics.Color.colorToHSV(c or 0xFF000000.toInt(), hsv)
        val a = Math.toRadians(hsv[0].toDouble())
        return floatArrayOf(
            (hsv[1] * kotlin.math.cos(a)).toFloat(),
            (hsv[1] * kotlin.math.sin(a)).toFloat(),
            hsv[2] * 0.6f,
        )
    }

    /** An LED output color (power levels 0..255 per channel). */
    fun oklabLed(c: Int): FloatArray =
        oklabLinear(((c shr 16) and 0xff) / 255f, ((c shr 8) and 0xff) / 255f, (c and 0xff) / 255f)

    private fun lin(v: Int): Float {
        val x = v / 255f
        return if (x <= 0.04045f) x / 12.92f else ((x + 0.055f) / 1.055f).toDouble().pow(2.4).toFloat()
    }

    /** An app (sRGB) color. */
    fun oklabApp(c: Int): FloatArray = oklabLinear(lin((c shr 16) and 0xff), lin((c shr 8) and 0xff), lin(c and 0xff))

    fun dist(a: FloatArray, b: FloatArray): Float {
        val d0 = a[0] - b[0]
        val d1 = a[1] - b[1]
        val d2 = a[2] - b[2]
        return sqrt(d0 * d0 + d1 * d1 + d2 * d2)
    }

    private const val N = 48

    /**
     * Build a lookup that turns "fraction of the time" into "fraction of the path" so that
     * equal time steps produce equal visible change. [colorAt] gives the color at path
     * position u (0..1); [space] converts it to OKLab.
     */
    fun paceTable(colorAt: (Float) -> Int, space: (Int) -> FloatArray): FloatArray {
        val pts = Array(N + 1) { space(colorAt(it / N.toFloat())) }
        val cum = FloatArray(N + 1)
        for (i in 1..N) cum[i] = cum[i - 1] + dist(pts[i - 1], pts[i])
        return cum
    }

    /** Like [paceTable], but each bit of the path counts [weight]× (user-tuned pacing). */
    fun paceTableWeighted(colorAt: (Float) -> Int, space: (Int) -> FloatArray, weight: (Int) -> Float): FloatArray {
        val cols = IntArray(N + 1) { colorAt(it / N.toFloat()) }
        val pts = Array(N + 1) { space(cols[it]) }
        val cum = FloatArray(N + 1)
        for (i in 1..N) cum[i] = cum[i - 1] + dist(pts[i - 1], pts[i]) * weight(cols[i])
        return cum
    }

    /** Path length of a table (for sharing time between steps). */
    fun length(table: FloatArray): Float = table[N]

    /** Time fraction t → path position u. */
    fun remap(table: FloatArray, t: Float): Float {
        val total = table[N]
        if (total <= 1e-6f) return t
        val target = t.coerceIn(0f, 1f) * total
        var i = 0
        while (i < N && table[i + 1] < target) i++
        if (i >= N) return 1f
        val seg = table[i + 1] - table[i]
        val f = if (seg > 0f) (target - table[i]) / seg else 0f
        return (i + f) / N
    }
}
