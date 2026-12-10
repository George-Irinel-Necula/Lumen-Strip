package com.necula.lumenstrip.ble

/**
 * Byte commands for ELK-BLEDOM style controllers (the ones used by the "duoCo Strip" /
 * "Lotus Lantern" apps). Every packet is 9 bytes: 0x7E ... 0xEF.
 */
enum class ProtocolVariant(val label: String) {
    STANDARD("ELK-BLEDOM"),
    ALTERNATE("ELK-BLEDOB / MELK");

    companion object {
        /** Guess the protocol from the Bluetooth name the controller advertises. */
        fun forName(name: String?): ProtocolVariant {
            val n = name?.uppercase() ?: return STANDARD
            return if (n.contains("BLEDOB") || n.startsWith("MELK")) ALTERNATE else STANDARD
        }
    }
}

/** Cheap strips often have their R/G/B wires in a different order. */
enum class ColorOrder { RGB, RBG, GRB, GBR, BRG, BGR }

object LedProtocol {

    private fun b(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    fun power(on: Boolean, v: ProtocolVariant): ByteArray = when (v) {
        ProtocolVariant.STANDARD ->
            if (on) b(0x7e, 0x00, 0x04, 0xf0, 0x00, 0x01, 0xff, 0x00, 0xef)
            else b(0x7e, 0x00, 0x04, 0x00, 0x00, 0x00, 0xff, 0x00, 0xef)
        ProtocolVariant.ALTERNATE ->
            if (on) b(0x7e, 0x07, 0x04, 0xff, 0x00, 0x01, 0x02, 0x01, 0xef)
            else b(0x7e, 0x07, 0x04, 0x00, 0x00, 0x00, 0x02, 0x01, 0xef)
    }

    fun color(rgb: Int, v: ProtocolVariant, order: ColorOrder): ByteArray {
        val r = (rgb shr 16) and 0xff
        val g = (rgb shr 8) and 0xff
        val bl = rgb and 0xff
        val (c1, c2, c3) = when (order) {
            ColorOrder.RGB -> Triple(r, g, bl)
            ColorOrder.RBG -> Triple(r, bl, g)
            ColorOrder.GRB -> Triple(g, r, bl)
            ColorOrder.GBR -> Triple(g, bl, r)
            ColorOrder.BRG -> Triple(bl, r, g)
            ColorOrder.BGR -> Triple(bl, g, r)
        }
        return when (v) {
            ProtocolVariant.STANDARD -> b(0x7e, 0x00, 0x05, 0x03, c1, c2, c3, 0x00, 0xef)
            ProtocolVariant.ALTERNATE -> b(0x7e, 0x07, 0x05, 0x03, c1, c2, c3, 0x10, 0xef)
        }
    }

    /** Sent once right after connecting (BLEDOB expects it, BLEDOM doesn't need anything). */
    fun handshake(v: ProtocolVariant): ByteArray? = when (v) {
        ProtocolVariant.STANDARD -> null
        ProtocolVariant.ALTERNATE -> b(0x7e, 0x06, 0x83, 0x0f, 0x20, 0x0c, 0x06, 0x00, 0xef)
    }

    /** 0..100 */
    fun brightness(pct: Int, v: ProtocolVariant): ByteArray {
        val p = pct.coerceIn(0, 100)
        return when (v) {
            ProtocolVariant.STANDARD -> b(0x7e, 0x00, 0x01, p, 0x00, 0x00, 0x00, 0x00, 0xef)
            ProtocolVariant.ALTERNATE -> b(0x7e, 0x04, 0x01, p, 0x01, 0xff, 0x02, 0x01, 0xef)
        }
    }

    /** Built-in hardware animation, see [HwEffects]. */
    fun effect(code: Int, v: ProtocolVariant): ByteArray = when (v) {
        ProtocolVariant.STANDARD -> b(0x7e, 0x00, 0x03, code, 0x03, 0x00, 0x00, 0x00, 0xef)
        ProtocolVariant.ALTERNATE -> b(0x7e, 0x07, 0x03, code, 0x03, 0xff, 0xff, 0x00, 0xef)
    }

    /** 0..100 – speed of the built-in animations */
    fun speed(pct: Int, v: ProtocolVariant): ByteArray {
        val p = pct.coerceIn(0, 100)
        return when (v) {
            ProtocolVariant.STANDARD -> b(0x7e, 0x00, 0x02, p, 0x00, 0x00, 0x00, 0x00, 0xef)
            ProtocolVariant.ALTERNATE -> b(0x7e, 0x07, 0x02, p, 0xff, 0xff, 0xff, 0x00, 0xef)
        }
    }
}

enum class HwGroup(val title: String) { JUMP("Jump & crossfade"), PULSE("Pulse"), STROBE("Strobe") }

data class HwEffect(val code: Int, val name: String, val group: HwGroup, val colors: List<Int>)

object HwEffects {
    private const val R = 0xFF0000
    private const val G = 0x00FF00
    private const val B = 0x0000FF
    private const val Y = 0xFFFF00
    private const val C = 0x00FFFF
    private const val M = 0xFF00FF
    private const val W = 0xFFFFFF
    private const val K = 0x000000
    private val SEVEN = listOf(R, Y, G, C, B, M, W)

    val all = listOf(
        HwEffect(0x87, "Jump RGB", HwGroup.JUMP, listOf(R, G, B)),
        HwEffect(0x88, "Jump rainbow", HwGroup.JUMP, SEVEN),
        HwEffect(0x89, "Crossfade RGB", HwGroup.JUMP, listOf(R, G, B)),
        HwEffect(0x8a, "Crossfade rainbow", HwGroup.JUMP, SEVEN),
        HwEffect(0x92, "Red ↔ Green", HwGroup.JUMP, listOf(R, G)),
        HwEffect(0x93, "Red ↔ Blue", HwGroup.JUMP, listOf(R, B)),
        HwEffect(0x94, "Green ↔ Blue", HwGroup.JUMP, listOf(G, B)),

        HwEffect(0x8b, "Pulse red", HwGroup.PULSE, listOf(R, K)),
        HwEffect(0x8c, "Pulse green", HwGroup.PULSE, listOf(G, K)),
        HwEffect(0x8d, "Pulse blue", HwGroup.PULSE, listOf(B, K)),
        HwEffect(0x8e, "Pulse yellow", HwGroup.PULSE, listOf(Y, K)),
        HwEffect(0x8f, "Pulse cyan", HwGroup.PULSE, listOf(C, K)),
        HwEffect(0x90, "Pulse magenta", HwGroup.PULSE, listOf(M, K)),
        HwEffect(0x91, "Pulse white", HwGroup.PULSE, listOf(W, K)),

        HwEffect(0x95, "Strobe rainbow", HwGroup.STROBE, SEVEN),
        HwEffect(0x96, "Strobe red", HwGroup.STROBE, listOf(R, K)),
        HwEffect(0x97, "Strobe green", HwGroup.STROBE, listOf(G, K)),
        HwEffect(0x98, "Strobe blue", HwGroup.STROBE, listOf(B, K)),
        HwEffect(0x99, "Strobe yellow", HwGroup.STROBE, listOf(Y, K)),
        HwEffect(0x9a, "Strobe cyan", HwGroup.STROBE, listOf(C, K)),
        HwEffect(0x9b, "Strobe magenta", HwGroup.STROBE, listOf(M, K)),
        HwEffect(0x9c, "Strobe white", HwGroup.STROBE, listOf(W, K)),
    )
}
