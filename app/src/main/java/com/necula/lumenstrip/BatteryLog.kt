package com.necula.lumenstrip

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.util.Calendar

/**
 * Phone battery level every few minutes while the app runs, kept for 7 days.
 * Android doesn't let apps read per-app battery use, so this is the whole phone.
 */
object BatteryLog {
    data class Sample(val timeSec: Long, val level: Int, val charging: Boolean)

    private const val EVERY_SEC = 5 * 60L
    private const val KEEP_SEC = 7 * 24 * 3600L
    private var file: File? = null
    private val _samples = MutableStateFlow<List<Sample>>(emptyList())
    val samples: StateFlow<List<Sample>> = _samples

    fun init(context: Context) {
        if (file != null) return
        val f = File(context.filesDir, "battery.log")
        file = f
        val cutoff = now() - KEEP_SEC
        _samples.value = runCatching {
            f.readLines().mapNotNull { line ->
                val p = line.split(',')
                if (p.size < 3) null else runCatching { Sample(p[0].toLong(), p[1].toInt(), p[2] == "1") }.getOrNull()
            }.filter { it.timeSec >= cutoff }
        }.getOrDefault(emptyList())
    }

    private fun now() = System.currentTimeMillis() / 1000

    /** Called from the app's 15 s loop; records at most every 5 min (or when charging starts/stops). */
    fun tick(context: Context) {
        val i = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        if (level < 0) return
        val pct = level * 100 / scale
        val st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
        val t = now()
        val last = _samples.value.lastOrNull()
        if (last != null && t - last.timeSec < EVERY_SEC && last.charging == charging) return
        val s = Sample(t, pct, charging)
        val cutoff = t - KEEP_SEC
        _samples.value = (_samples.value + s).filter { it.timeSec >= cutoff }
        runCatching {
            val f = file ?: return
            if (_samples.value.size % 50 == 0) f.writeText(_samples.value.joinToString("\n", postfix = "\n") { it.line() })
            else f.appendText(s.line() + "\n")
        }
    }

    private fun Sample.line() = "$timeSec,$level,${if (charging) 1 else 0}"

    /** % dropped while not charging between [from] and [to] (gaps over 1 h are skipped). */
    fun usedBetween(list: List<Sample>, from: Long, to: Long): Int {
        var used = 0
        list.zipWithNext().forEach { (a, b) ->
            if (b.timeSec <= from || a.timeSec >= to) return@forEach
            if (a.charging || b.charging) return@forEach
            if (b.timeSec - a.timeSec > 3600) return@forEach
            if (b.level < a.level) used += a.level - b.level
        }
        return used
    }

    /** % used per calendar day, oldest first, for the last [days] days (today included). */
    fun usedPerDay(list: List<Sample>, days: Int = 7): List<Pair<Long, Int>> {
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        val todayStart = cal.timeInMillis / 1000
        return (days - 1 downTo 0).map { back ->
            val start = todayStart - back * 86400L
            start to usedBetween(list, start, start + 86400L)
        }
    }

    fun hasDataFor(list: List<Sample>, start: Long, end: Long) = list.any { it.timeSec in start until end }
}
