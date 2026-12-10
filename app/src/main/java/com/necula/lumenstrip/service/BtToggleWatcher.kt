package com.necula.lumenstrip.service

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import com.necula.lumenstrip.LumenApplication

/**
 * Notices taps on the Bluetooth toggle (quick settings / notification bar) and switches the
 * strips to the Bluetooth-off color right away, before Android shuts Bluetooth down.
 * Only looks at clicks whose label mentions Bluetooth; nothing is stored or sent anywhere.
 */
class BtToggleWatcher : AccessibilityService() {
    override fun onServiceConnected() {
        super.onServiceConnected()
        com.necula.lumenstrip.DebugLog.log("Toggle helper: running")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val e = event ?: return
        if (e.eventType != AccessibilityEvent.TYPE_VIEW_CLICKED) return
        val pkg = e.packageName?.toString() ?: "?"
        val label = buildString {
            e.contentDescription?.let { append(it).append(' ') }
            e.text?.forEach { append(it).append(' ') }
        }.trim()
        val systemUi = pkg.contains("systemui", true) || pkg.contains("oplus", true) || pkg.contains("coloros", true)
        // log taps in the notification bar / control center only (to learn how the tile is labeled)
        if (systemUi) com.necula.lumenstrip.DebugLog.log("Toggle helper: tap in $pkg [${e.className}] \"${label.take(60)}\"")
        // ColorOS labels the Bluetooth tile with its state + connected devices ("Off 2 devices"),
        // not the word Bluetooth. A wrong guess is undone after 2.5 s if Bluetooth stays on.
        val isBt = label.contains("bluetooth", ignoreCase = true) ||
            (systemUi && BT_TILE.containsMatchIn(label))
        if (!isBt) return
        (application as LumenApplication).controller.onBluetoothToggleTapped(pkg)
    }

    override fun onInterrupt() = Unit

    companion object {
        /** "2 devices", "1 device", Romanian "2 dispozitive" */
        private val BT_TILE = Regex("""\b\d+\s+(device|devices|dispozitiv|dispozitive)\b""", RegexOption.IGNORE_CASE)

        fun isEnabled(context: Context): Boolean {
            val me = ComponentName(context, BtToggleWatcher::class.java).flattenToString()
            val on = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
            return on.split(':').any { it.equals(me, ignoreCase = true) }
        }
    }
}
