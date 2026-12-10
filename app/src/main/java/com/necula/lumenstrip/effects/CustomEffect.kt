package com.necula.lumenstrip.effects

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class Transition(val label: String, val hint: String) {
    FADE("Fade", "Smoothly blends from color to color"),
    JUMP("Jump", "Snaps instantly to the next color"),
    STROBE("Strobe", "Flashes each color on and off"),
    BREATHE("Breathe", "Each color glows up and fades out"),
    FLICKER("Flicker", "Random candle-like flicker"),
}

data class CustomEffect(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val colors: List<Int>,
    val transition: Transition,
    val stepMs: Int,
    val icon: String,
    /** optional length per color (ms); null = every color uses [stepMs] */
    val durations: List<Int>? = null,
    /** playback speed multiplier (0.25x … 4x), adjustable while playing */
    val speed: Float = 1f,
    /** fades: give each step time in proportion to how far apart its colors are (off = equal time per color) */
    val evenPace: Boolean = false,
    /** Studio filter: [CAT_MINE], [CAT_GENERAL], [CAT_GAMES] or [CAT_ANIME] */
    val category: String = CAT_MINE,
    /** game / anime this is inspired by (Studio's series filter), null for none */
    val series: String? = null,
    /** when it was added (ms), for sorting */
    val createdAt: Long = System.currentTimeMillis(),
    /** starred: shows under Favorites and is used by "Surprise me" */
    val favorite: Boolean = false,
) {
    /** How long color [i] lasts (fade/jump/breathe/strobe step starting at that color). */
    fun lengthOf(i: Int): Int = durations?.getOrNull(i) ?: stepMs

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("colors", JSONArray(colors))
        put("transition", transition.name)
        put("stepMs", stepMs)
        durations?.let { d -> put("durations", JSONArray(d)) }
        put("speed", speed.toDouble())
        put("evenPaceV2", evenPace)
        put("icon", icon)
        put("cat", category)
        series?.let { put("series", it) }
        put("created", createdAt)
        put("fav", favorite)
    }

    companion object {
        fun fromJson(o: JSONObject): CustomEffect {
            val arr = o.getJSONArray("colors")
            return CustomEffect(
                id = o.getString("id"),
                name = o.getString("name"),
                colors = List(arr.length()) { arr.getInt(it) },
                transition = runCatching { Transition.valueOf(o.getString("transition")) }.getOrDefault(Transition.FADE),
                stepMs = o.optInt("stepMs", 1000),
                durations = o.optJSONArray("durations")?.let { d -> List(d.length()) { d.getInt(it) } },
                speed = o.optDouble("speed", 1.0).toFloat().coerceIn(0.25f, 4f),
                // the old "evenPace" (default on) is ignored: equal time per color is the new default
                evenPace = o.optBoolean("evenPaceV2", false),
                icon = o.optString("icon", "auto_awesome"),
                category = o.optString("cat", "").ifBlank { BUILTIN_TAGS[o.getString("name")]?.first ?: CAT_MINE },
                series = if (o.has("series")) o.getString("series") else BUILTIN_TAGS[o.getString("name")]?.second,
                createdAt = o.optLong("created", 0L),
                favorite = o.optBoolean("fav", false),
            )
        }

        const val CAT_MINE = "mine"
        const val CAT_GENERAL = "general"
        const val CAT_GAMES = "games"
        const val CAT_ANIME = "anime"

        fun blank() = CustomEffect(
            name = "",
            colors = listOf(0xFF0055, 0x7A00FF, 0x00D5FF),
            transition = Transition.FADE,
            stepMs = 1200,
            icon = "auto_awesome",
        )
    }
}

private const val BUILTIN_VERSION = 8

/** category + series of built-in effects (also tags ones saved before categories existed) */
private val BUILTIN_TAGS: Map<String, Pair<String, String?>> = buildMap {
    listOf("Rainbow Flow", "Ocean", "Sunset", "Aurora", "Candle", "Heartbeat", "Police", "Cyberpunk",
        "Cyberpunk Neon", "Starry Night", "Vaporwave", "Northern Lights", "Lava Lamp", "Deep Sea", "Sakura",
        "Synthwave", "Galaxy", "Ice Cave", "Toxic", "Matrix", "Ember Glow", "Christmas",
    ).forEach { put(it, CustomEffect.CAT_GENERAL to null) }
    fun g(series: String, vararg names: String) = names.forEach { put(it, CustomEffect.CAT_GAMES to series) }
    fun a(series: String, vararg names: String) = names.forEach { put(it, CustomEffect.CAT_ANIME to series) }
    a("JoJo", "Golden Wind", "Mista's Six")
    a("Edgerunners", "Night City", "Lucy's Moon", "Arasaka")
    g("Overwatch", "Payload")
    g("Wuthering Waves", "Tacet Field", "Hiyuki", "Augusta", "Iuno", "Hsin", "Aemeath", "Lucilla", "Changli")
    g("Elden Ring", "Nightreign", "Grace at Dusk")
    a("Call of the Night", "Nazuna's Night")
    g("Street Fighter", "Hadoken", "Juri", "Manon", "Mai", "Cammy", "Chun-Li")
    a("Chainsaw Man", "Chainsaw Devil")
    a("Frieren", "Frieren")
    a("Darling in the Franxx", "Zero Two")
    a("JJK", "Hollow Purple", "Malevolent Shrine", "Black Flash")
    g("K/DA", "K/DA POP/STARS", "K/DA ALL OUT", "K/DA Firestarter")
    g("Ghost of Tsushima", "Golden Forest", "Maple Field", "Guiding Wind")
    g("Stellar Blade", "Eve", "Naytiba", "Vermillion Garden")
    g("Dark Souls 3", "Bonfire", "Abyss Watchers", "Soul of Cinder")
}

/** built-ins get their category/series from [BUILTIN_TAGS] */
private fun List<CustomEffect>.tagged(created: Long) = map { e ->
    val t = BUILTIN_TAGS[e.name]
    e.copy(category = t?.first ?: CustomEffect.CAT_GENERAL, series = t?.second, createdAt = created)
}

/** 12 evenly spaced wheel colors (red, orange, yellow, lime, green, spring, cyan, sky, blue, violet, magenta, rose) */
private val WHEEL_12 = List(12) { android.graphics.Color.HSVToColor(floatArrayOf(it * 30f, 1f, 1f)) and 0xFFFFFF }
private val OLD_RAINBOW = listOf(0xFF0000, 0xFF7A00, 0xFFE600, 0x00FF3C, 0x00D5FF, 0x2B00FF, 0xC800FF)

class EffectStore(context: Context) {
    private val prefs = context.getSharedPreferences("effects", Context.MODE_PRIVATE)

    fun load(): List<CustomEffect> {
        val raw = prefs.getString("list", null)
        if (raw == null) {
            val now = System.currentTimeMillis()
            val all = packFandom2().tagged(now) + packFandom().tagged(now - 1000) +
                (defaults() + packV2()).tagged(now - 2000)
            save(all)
            prefs.edit().putInt("builtin_version", BUILTIN_VERSION).apply()
            return all
        }
        var list = runCatching {
            val arr = JSONArray(raw)
            List(arr.length()) { CustomEffect.fromJson(arr.getJSONObject(it)) }
        }.getOrElse { defaults() }
        // add new built-in effects from app updates (without touching the user's own)
        val ver = prefs.getInt("builtin_version", 1)
        if (ver < 2) {
            val names = list.map { it.name }.toSet()
            list = list + packV2().tagged(System.currentTimeMillis() - 2000).filter { it.name !in names }
        }
        if (ver < 3) {
            // Rainbow Flow → 12 evenly spaced colors (only if the user never changed its colors)
            list = list.map { e ->
                if (e.name == "Rainbow Flow" && e.colors == OLD_RAINBOW && e.durations == null)
                    e.copy(colors = WHEEL_12, stepMs = (e.stepMs * 7 / 12).coerceAtLeast(200), transition = Transition.FADE)
                else e
            }
        }
        if (ver < 4) {
            val names = list.map { it.name }.toSet()
            list = packFandom().tagged(System.currentTimeMillis() - 1000).filter { it.name !in names } + list
        }
        if (ver < 5) {
            // effects saved before dates existed: keep their order (top = newest), a bit in the past
            val now = System.currentTimeMillis()
            list = list.mapIndexed { i, e -> if (e.createdAt == 0L) e.copy(createdAt = now - 60_000L * (i + 1)) else e }
            val names = list.map { it.name }.toSet()
            list = packFandom2().tagged(now).filter { it.name !in names } + list
        }
        if (ver < 6) {
            // palette fixes for built-ins (only if the user never changed their colors)
            val fixed = (packFandom() + packFandom2()).associateBy { it.name }
            val old = mapOf(
                "K/DA Firestarter" to listOf(0xFF4A00, 0xFF1A6A, 0xFFB000, 0xFF0030),
                "Hsin" to listOf(0xFFB347, 0x9A3CFF, 0xEAF0FF),
                "Manon" to listOf(0x1A2A9A, 0xFFC040, 0xF0F4FF),
                "Frieren" to listOf(0x40FFB0, 0xFFD27F, 0xA080FF),
            )
            list = list.map { e ->
                val f = fixed[e.name]
                if (f != null && old[e.name] == e.colors) e.copy(colors = f.colors, durations = f.durations) else e
            }
        }
        if (ver < 7) {
            // second round of palette fixes; renames keep the user's own copies untouched
            val all = (packFandom() + packFandom2() + packV2()).associateBy { it.name }
            val now = System.currentTimeMillis()
            val oldNightreign = listOf(0x2A1AFF, 0x8A2BFF, 0xFFB040)
            val oldShipGarden = listOf(0x40E070, 0xFFD890, 0x60C8FF, 0x20C060)
            val recolor = mapOf(
                "Aemeath" to listOf(0xFF5FB0, 0xFFE6B0, 0x8A50FF),
                "Juri" to listOf(0x9A00FF, 0xFF2DAA),
                "Manon" to listOf(0x60C8FF, 0xFF7AB0, 0xFFF0E0, 0xFFC040),
                "K/DA POP/STARS" to listOf(0x8A2BFF, 0xFF3FA4, 0xFFC040),
                "Vaporwave" to listOf(0xFF71CE, 0x01CDFE, 0x05FFA1, 0xB967FF, 0xFFFB96),
            )
            list = list.map { e ->
                when {
                    // old Nightreign lives on as "Grace at Dusk"; a new, deeper Nightreign is added below
                    e.name == "Nightreign" && e.colors == oldNightreign ->
                        e.copy(name = "Grace at Dusk", category = CustomEffect.CAT_GAMES, series = "Elden Ring")
                    e.name == "Ship Garden" && e.colors == oldShipGarden -> {
                        val f = all.getValue("Vermillion Garden")
                        e.copy(name = f.name, colors = f.colors, stepMs = f.stepMs, durations = f.durations)
                    }
                    recolor[e.name] == e.colors -> {
                        val f = all.getValue(e.name)
                        e.copy(colors = f.colors, transition = f.transition, stepMs = f.stepMs, durations = f.durations)
                    }
                    else -> e
                }
            }
            val names = list.map { it.name }.toSet()
            list = packFandom().filter { it.name == "Nightreign" && it.name !in names }.tagged(now) + list
        }
        if (ver < 8) {
            // Vermillion Garden from the in-game screenshot (only if never edited)
            val f = packFandom2().first { it.name == "Vermillion Garden" }
            list = list.map { e ->
                if (e.name == "Vermillion Garden" && e.colors == listOf(0xFF3A10, 0xFF7A30, 0x40D060, 0xFFB060))
                    e.copy(colors = f.colors, stepMs = f.stepMs, durations = f.durations) else e
            }
        }
        if (ver < BUILTIN_VERSION) {
            save(list)
            prefs.edit().putInt("builtin_version", BUILTIN_VERSION).apply()
        }
        return list
    }

    /** Crossfade pack added in 1.15. */
    /** Second games & anime pack: palettes only (names are just nods). */
    private fun packFandom2() = listOf(
        CustomEffect(name = "Hiyuki", colors = listOf(0xE6F2FF, 0x60C8FF, 0xFF1F3A),
            transition = Transition.FADE, stepMs = 6000, icon = "snow"),
        CustomEffect(name = "Augusta", colors = listOf(0xFFB000, 0xFF2A10, 0xFF7A00),
            transition = Transition.FADE, stepMs = 4000, icon = "sunny"),
        CustomEffect(name = "Iuno", colors = listOf(0xA8C8FF, 0x40FFB0, 0x7A40FF),
            transition = Transition.FADE, stepMs = 6000, icon = "night"),
        CustomEffect(name = "Hsin", colors = listOf(0xEAF0FF, 0xE0102A, 0xFFA030, 0x8A3CFF),
            transition = Transition.FADE, stepMs = 6000, icon = "night"),
        CustomEffect(name = "Aemeath", colors = listOf(0xFF2D90, 0xFFC860, 0x7A2DFF),
            transition = Transition.FADE, stepMs = 5000, icon = "star"),
        CustomEffect(name = "Lucilla", colors = listOf(0x00E0FF, 0xE8FAFF, 0x1050FF),
            transition = Transition.FADE, stepMs = 6000, icon = "snow"),
        CustomEffect(name = "Changli", colors = listOf(0xFF1A00, 0xFFA000),
            transition = Transition.FLICKER, stepMs = 220, icon = "fire"),
        CustomEffect(name = "Juri", colors = listOf(0x7000FF, 0xFF1A8C, 0xB000FF, 0x3A0090),
            transition = Transition.FADE, stepMs = 3000, icon = "bolt",
            durations = listOf(2500, 2000, 2500, 1500)),
        CustomEffect(name = "Manon", colors = listOf(0x30B0FF, 0xFF3D8C, 0xFFE8D0, 0xFFB000),
            transition = Transition.FADE, stepMs = 5000, icon = "star"),
        CustomEffect(name = "Mai", colors = listOf(0xFF0020, 0xFF6A00),
            transition = Transition.FLICKER, stepMs = 200, icon = "fire"),
        CustomEffect(name = "Cammy", colors = listOf(0x00C040, 0xFF0A1A),
            transition = Transition.FADE, stepMs = 4000, icon = "game"),
        CustomEffect(name = "Chun-Li", colors = listOf(0x1050FF, 0xFFC040),
            transition = Transition.FADE, stepMs = 4000, icon = "game"),
        CustomEffect(name = "Hollow Purple", colors = listOf(0x0050FF, 0xFF0020, 0x9A00FF),
            transition = Transition.FADE, stepMs = 3000, icon = "bolt",
            durations = listOf(2500, 2500, 4000)),
        CustomEffect(name = "Malevolent Shrine", colors = listOf(0xD00010, 0x900018),
            transition = Transition.BREATHE, stepMs = 3500, icon = "fire"),
        CustomEffect(name = "Black Flash", colors = listOf(0xFF0010, 0xFF2040),
            transition = Transition.STROBE, stepMs = 900, icon = "bolt"),
        CustomEffect(name = "K/DA POP/STARS", colors = listOf(0x7A00FF, 0xFF1FA0, 0x0080FF, 0xFFC040),
            transition = Transition.FADE, stepMs = 3500, icon = "star"),
        CustomEffect(name = "K/DA ALL OUT", colors = listOf(0xFF4FC0, 0x00E5FF, 0x8A40FF),
            transition = Transition.FADE, stepMs = 3500, icon = "palette"),
        CustomEffect(name = "Golden Forest", colors = listOf(0xFFB000, 0xFF8A00, 0xFFD040),
            transition = Transition.FADE, stepMs = 5000, icon = "spa"),
        CustomEffect(name = "Maple Field", colors = listOf(0xFF1020, 0xFF4A10),
            transition = Transition.FADE, stepMs = 5000, icon = "spa"),
        CustomEffect(name = "Guiding Wind", colors = listOf(0xE0FAFF, 0x80E8FF),
            transition = Transition.BREATHE, stepMs = 4000, icon = "waves"),
        CustomEffect(name = "Eve", colors = listOf(0x00D8C8, 0x40E8FF, 0xE8F8FF),
            transition = Transition.FADE, stepMs = 5000, icon = "star"),
        CustomEffect(name = "Naytiba", colors = listOf(0xFF0020, 0x8A00FF),
            transition = Transition.FLICKER, stepMs = 200, icon = "bolt"),
        CustomEffect(name = "Vermillion Garden", colors = listOf(0xFF5A4A, 0xFF8A50, 0xFF2A0A, 0xD0001A, 0xFF2DA0),
            transition = Transition.FADE, stepMs = 5000, icon = "spa",
            durations = listOf(6000, 5000, 6000, 4000, 2000)),
        CustomEffect(name = "K/DA Firestarter", colors = listOf(0x3A00B0, 0xFF0090, 0xFF1A00, 0xFF7A00, 0xFFC800),
            transition = Transition.FADE, stepMs = 2500, icon = "fire",
            durations = listOf(2200, 1800, 2200, 1800, 1400)),
        CustomEffect(name = "Bonfire", colors = listOf(0xFF4A00, 0xFF8A10),
            transition = Transition.FLICKER, stepMs = 180, icon = "fire"),
        CustomEffect(name = "Abyss Watchers", colors = listOf(0xA00018, 0x1030C0),
            transition = Transition.FADE, stepMs = 5000, icon = "night"),
        CustomEffect(name = "Soul of Cinder", colors = listOf(0xFF5A00, 0xFFB040, 0xFFF0D0),
            transition = Transition.FADE, stepMs = 4000, icon = "fire",
            durations = listOf(3000, 3000, 700)),
    )

    /** Inspired by games & anime: palettes only (names are just nods). */
    private fun packFandom() = listOf(
        CustomEffect(name = "Golden Wind", colors = listOf(0xFFB000, 0xFF2D9B, 0x00C8B4),
            transition = Transition.FADE, stepMs = 6000, icon = "sunny"),
        CustomEffect(name = "Mista's Six", colors = listOf(0x3AA0FF, 0xFFE0A8, 0xFFB000, 0x2050FF, 0xFF1A1A, 0xFF7A00),
            transition = Transition.FADE, stepMs = 3000, icon = "star"),
        CustomEffect(name = "Night City", colors = listOf(0xFFE600, 0xFF0080, 0x00E5FF),
            transition = Transition.FADE, stepMs = 4000, icon = "game"),
        CustomEffect(name = "Lucy's Moon", colors = listOf(0x00D8C8, 0xA080FF, 0xFF7AC8),
            transition = Transition.FADE, stepMs = 8000, icon = "night"),
        CustomEffect(name = "Arasaka", colors = listOf(0xFF0010, 0xD00018),
            transition = Transition.BREATHE, stepMs = 4500, icon = "bolt"),
        CustomEffect(name = "Payload", colors = listOf(0xFF8A00, 0x1FA2FF),
            transition = Transition.FADE, stepMs = 5000, icon = "game"),
        CustomEffect(name = "Tacet Field", colors = listOf(0x00E0C8, 0x2060FF, 0xFFC040),
            transition = Transition.FADE, stepMs = 5000, icon = "water"),
        CustomEffect(name = "Nightreign", colors = listOf(0x1500FF, 0x6A00FF, 0x0040FF, 0xFF9A00),
            transition = Transition.FADE, stepMs = 6000, icon = "night",
            durations = listOf(7000, 6000, 6000, 4000)),
        CustomEffect(name = "Grace at Dusk", colors = listOf(0x2A1AFF, 0x8A2BFF, 0xFFB040),
            transition = Transition.FADE, stepMs = 7000, icon = "night",
            durations = listOf(8000, 7000, 5000)),
        CustomEffect(name = "Nazuna's Night", colors = listOf(0x6B2CFF, 0xFF3FA4, 0xFFA040),
            transition = Transition.FADE, stepMs = 7000, icon = "night"),
        CustomEffect(name = "Hadoken", colors = listOf(0x0090FF, 0x00D8FF),
            transition = Transition.BREATHE, stepMs = 2500, icon = "bolt"),
        CustomEffect(name = "Chainsaw Devil", colors = listOf(0xFF0000, 0xFF5A00),
            transition = Transition.FLICKER, stepMs = 180, icon = "fire"),
        CustomEffect(name = "Frieren", colors = listOf(0x00FF90, 0xFFB000, 0x7A30FF),
            transition = Transition.FADE, stepMs = 9000, icon = "spa"),
        CustomEffect(name = "Zero Two", colors = listOf(0xFF2D78, 0xFF0030, 0x00C8FF),
            transition = Transition.FADE, stepMs = 5000, icon = "palette"),
    )

    private fun packV2() = listOf(
        CustomEffect(name = "Cyberpunk Neon", colors = listOf(0xFF00C8, 0x00F0FF, 0x7A00FF, 0xFF2A6D),
            transition = Transition.FADE, stepMs = 1500, icon = "game"),
        CustomEffect(name = "Starry Night", colors = listOf(0x0B1D6B, 0xD8E4FF, 0x2541FF, 0x0B1D6B, 0xFFF4C8),
            transition = Transition.FADE, stepMs = 2000, icon = "star",
            durations = listOf(3500, 450, 3000, 2500, 450)),
        CustomEffect(name = "Vaporwave", colors = listOf(0xFF2DB8, 0x00C8FF, 0x00FF8A, 0x9A2DFF, 0xFFF04A),
            transition = Transition.FADE, stepMs = 2000, icon = "palette"),
        CustomEffect(name = "Northern Lights", colors = listOf(0x00FF9F, 0x00B8FF, 0x8000FF, 0x00FF5A),
            transition = Transition.FADE, stepMs = 3000, icon = "night",
            durations = listOf(3500, 2500, 2000, 3500)),
        CustomEffect(name = "Lava Lamp", colors = listOf(0xFF2000, 0xFF6A00, 0xFF0040, 0xFF9000),
            transition = Transition.FADE, stepMs = 3500, icon = "fire"),
        CustomEffect(name = "Deep Sea", colors = listOf(0x001A66, 0x0050FF, 0x00C8C8, 0x002A80),
            transition = Transition.FADE, stepMs = 3000, icon = "water"),
        CustomEffect(name = "Sakura", colors = listOf(0xFF7AB6, 0xFFC0DA, 0xFF4F9A, 0xFFE4F0),
            transition = Transition.FADE, stepMs = 2500, icon = "spa"),
        CustomEffect(name = "Synthwave", colors = listOf(0xFF2E63, 0x7A00FF, 0xFF8C00, 0x2B00FF),
            transition = Transition.FADE, stepMs = 2200, icon = "sunny"),
        CustomEffect(name = "Galaxy", colors = listOf(0x2B00FF, 0x8A00FF, 0xFF00E5, 0x00C8FF),
            transition = Transition.FADE, stepMs = 2800, icon = "star"),
        CustomEffect(name = "Ice Cave", colors = listOf(0x00E5FF, 0xE8F8FF, 0x6EC8FF, 0x0090FF),
            transition = Transition.FADE, stepMs = 3000, icon = "snow"),
        CustomEffect(name = "Toxic", colors = listOf(0x39FF14, 0x00FFB0, 0xB0FF00),
            transition = Transition.FADE, stepMs = 1400, icon = "bolt"),
        CustomEffect(name = "Matrix", colors = listOf(0x00FF41, 0x003B00, 0x008F11, 0x00FF41),
            transition = Transition.FADE, stepMs = 900, icon = "game",
            durations = listOf(400, 1200, 600, 300)),
        CustomEffect(name = "Ember Glow", colors = listOf(0xFF3000, 0xFF7000, 0xC01000),
            transition = Transition.FADE, stepMs = 2500, icon = "fire",
            durations = listOf(3000, 1500, 3500)),
        CustomEffect(name = "Christmas", colors = listOf(0xFF0000, 0x00FF00, 0xFFB070),
            transition = Transition.FADE, stepMs = 2000, icon = "party"),
    )

    fun save(list: List<CustomEffect>) {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        prefs.edit().putString("list", arr.toString()).apply()
    }

    private fun defaults() = listOf(
        CustomEffect(name = "Rainbow Flow", colors = WHEEL_12,
            transition = Transition.FADE, stepMs = 525, icon = "gradient"),
        CustomEffect(name = "Ocean", colors = listOf(0x0030FF, 0x00B4FF, 0x00FFD0, 0x0060FF),
            transition = Transition.FADE, stepMs = 2200, icon = "waves"),
        CustomEffect(name = "Sunset", colors = listOf(0xFF3000, 0xFF0060, 0x9000FF, 0xFF8000),
            transition = Transition.FADE, stepMs = 2500, icon = "sunny"),
        CustomEffect(name = "Aurora", colors = listOf(0x00FF80, 0x00FFE0, 0x6A00FF, 0x00FF40),
            transition = Transition.FADE, stepMs = 2000, icon = "auto_awesome"),
        CustomEffect(name = "Candle", colors = listOf(0xFF6A00, 0xFF8C10),
            transition = Transition.FLICKER, stepMs = 180, icon = "fire"),
        CustomEffect(name = "Heartbeat", colors = listOf(0xFF0030),
            transition = Transition.BREATHE, stepMs = 1400, icon = "heart"),
        CustomEffect(name = "Police", colors = listOf(0xFF0000, 0x0020FF),
            transition = Transition.STROBE, stepMs = 220, icon = "bolt"),
        CustomEffect(name = "Cyberpunk", colors = listOf(0xFF00C8, 0x00F0FF),
            transition = Transition.JUMP, stepMs = 600, icon = "game"),
    )
}
