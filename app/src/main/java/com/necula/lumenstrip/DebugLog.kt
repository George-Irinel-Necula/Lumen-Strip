package com.necula.lumenstrip

import android.content.Context
import android.os.Build
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Small event log for debugging (Bluetooth, connections, schedule, Bluetooth-off color…).
 * Kept in a file so it survives the app being killed; the last [MAX_LINES] lines are kept.
 */
object DebugLog {
    private const val MAX_LINES = 400
    private val lines = ArrayDeque<String>()
    private var file: File? = null
    private val fmt = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)

    fun init(context: Context) {
        if (file != null) return
        val f = File(context.filesDir, "debug.log")
        file = f
        runCatching { if (f.exists()) f.readLines().takeLast(MAX_LINES).forEach { lines.addLast(it) } }
        log("---- app started (${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}) ----")
    }

    fun log(msg: String) {
        val line = "${fmt.format(Date())}  $msg"
        synchronized(lines) {
            lines.addLast(line)
            while (lines.size > MAX_LINES) lines.removeFirst()
            runCatching {
                val f = file ?: return@runCatching
                if (lines.size >= MAX_LINES && f.length() > 120_000) f.writeText(lines.joinToString("\n") + "\n")
                else f.appendText(line + "\n")
            }
        }
    }

    fun text(appVersion: String): String = synchronized(lines) {
        "Lumen Strip $appVersion debug log\n" + lines.joinToString("\n")
    }

    fun clear() = synchronized(lines) {
        lines.clear()
        runCatching { file?.writeText("") }
    }
}
