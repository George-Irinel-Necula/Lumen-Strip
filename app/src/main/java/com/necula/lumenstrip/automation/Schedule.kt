package com.necula.lumenstrip.automation

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.UUID

/** What the strip should be doing. Used by the schedule and to restore after "away". */
sealed interface Mode {
    data object Off : Mode
    data class Solid(val rgb: Int) : Mode
    data class Preset(val code: Int) : Mode
    data class Custom(val effectId: String) : Mode
}

enum class SlotAction { OFF, COLOR, PRESET, CUSTOM }

/**
 * One block of the 24h cycle. A slot starts at [startMin] (minutes after midnight) and
 * lasts until the next slot starts, wrapping around midnight.
 */
data class ScheduleSlot(
    val id: String = UUID.randomUUID().toString(),
    val startMin: Int,
    val action: SlotAction,
    val color: Int = 0xFFB070,
    val presetCode: Int = 0x8a,
    val effectId: String? = null,
) {
    fun toMode(): Mode = when (action) {
        SlotAction.OFF -> Mode.Off
        SlotAction.COLOR -> Mode.Solid(color)
        SlotAction.PRESET -> Mode.Preset(presetCode)
        SlotAction.CUSTOM -> effectId?.let { Mode.Custom(it) } ?: Mode.Off
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("start", startMin)
        put("action", action.name)
        put("color", color)
        put("preset", presetCode)
        put("effect", effectId ?: "")
    }

    companion object {
        fun fromJson(o: JSONObject) = ScheduleSlot(
            id = o.getString("id"),
            startMin = o.getInt("start").coerceIn(0, 1439),
            action = runCatching { SlotAction.valueOf(o.getString("action")) }.getOrDefault(SlotAction.OFF),
            color = o.optInt("color", 0xFFB070),
            presetCode = o.optInt("preset", 0x8a),
            effectId = o.optString("effect", "").ifBlank { null },
        )
    }
}

fun formatTime(min: Int): String = "%02d:%02d".format(min / 60, min % 60)

fun nowMinutes(): Int {
    val c = Calendar.getInstance()
    return c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
}

/** The slot that is active at [minute]. [slots] must be sorted by start time. */
fun activeSlot(slots: List<ScheduleSlot>, minute: Int): ScheduleSlot? {
    if (slots.isEmpty()) return null
    return slots.lastOrNull { it.startMin <= minute } ?: slots.last()
}

/** Length of a slot in minutes (until the next one starts). */
fun slotLength(slots: List<ScheduleSlot>, index: Int): Int {
    if (slots.size == 1) return 1440
    val start = slots[index].startMin
    val next = slots[(index + 1) % slots.size].startMin
    return ((next - start) + 1440) % 1440
}

class ScheduleStore(context: Context) {
    private val prefs = context.getSharedPreferences("schedule", Context.MODE_PRIVATE)

    fun load(defaultEffectId: String?): List<ScheduleSlot> {
        val raw = prefs.getString("slots", null) ?: return defaults(defaultEffectId).also(::save)
        return runCatching {
            val arr = JSONArray(raw)
            List(arr.length()) { ScheduleSlot.fromJson(arr.getJSONObject(it)) }.sortedBy { it.startMin }
        }.getOrElse { defaults(defaultEffectId) }
    }

    fun save(list: List<ScheduleSlot>) {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        prefs.edit().putString("slots", arr.toString()).apply()
    }

    private fun defaults(effectId: String?) = listOf(
        ScheduleSlot(startMin = 7 * 60 + 30, action = SlotAction.COLOR, color = 0xFFB070),
        ScheduleSlot(startMin = 9 * 60, action = SlotAction.OFF),
        ScheduleSlot(startMin = 18 * 60, action = if (effectId != null) SlotAction.CUSTOM else SlotAction.PRESET, effectId = effectId),
        ScheduleSlot(startMin = 22 * 60, action = SlotAction.PRESET, presetCode = 0x8a),
        ScheduleSlot(startMin = 0 * 60 + 30, action = SlotAction.OFF),
    ).sortedBy { it.startMin }
}
