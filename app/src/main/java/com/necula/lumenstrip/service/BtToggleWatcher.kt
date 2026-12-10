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
        // not the word Bluetooth. The device count must cover your connected strips.
        val vm = (application as LumenApplication).controller
        val strips = vm.ble.connectedAddresses().size
        val count = BT_TILE.find(label)?.groupValues?.get(1)?.toIntOrNull()
        val candidate = label.contains("bluetooth", ignoreCase = true) ||
            (systemUi && strips > 0 && count != null && count >= strips)
        if (!candidate) return
        // double-check with the tile itself (its internal id / labels around it), so the
        // Hotspot or Wi-Fi tile never counts even when it also says "2 devices"
        val ids = describeTile(e)
        val saysBt = ids.contains("bluetooth", true) || Regex("""(^|[^a-z])bt([^a-z]|$)""", RegexOption.IGNORE_CASE).containsMatchIn(ids)
        val saysOther = OTHER_TILE.containsMatchIn(ids)
        com.necula.lumenstrip.DebugLog.log("Toggle helper: tile [${ids.take(120)}] bt=$saysBt other=$saysOther")
        // your phone names the tile "Bluetooth." internally: when the tile can be read, require it
        if (ids.isNotBlank() && !saysBt) return
        if (saysOther && !saysBt) return
        (application as LumenApplication).controller.onBluetoothToggleTapped(pkg)
    }

    /** Resource ids and labels of the tapped view and a few parents (System UI only). */
    private fun describeTile(e: AccessibilityEvent): String {
        val parts = mutableListOf<String>()
        var n = try { e.source } catch (_: Exception) { null }
        var depth = 0
        while (n != null && depth < 4) {
            n.viewIdResourceName?.let { parts += it.substringAfter(":id/") }
            n.contentDescription?.let { parts += it.toString() }
            n.text?.let { parts += it.toString() }
            n = try { n.parent } catch (_: Exception) { null }
            depth++
        }
        return parts.joinToString(" | ")
    }

    override fun onInterrupt() = Unit

    companion object {
        /** "2 devices", "1 device", Romanian "2 dispozitive" */
        private val BT_TILE = Regex("""\b(\d+)\s+(device|devices|dispozitiv|dispozitive)\b""", RegexOption.IGNORE_CASE)
        private val OTHER_TILE = Regex("hotspot|wifi|wi-fi|wlan|internet|tethering|nfc|data", RegexOption.IGNORE_CASE)

        fun isEnabled(context: Context): Boolean {
            val me = ComponentName(context, BtToggleWatcher::class.java).flattenToString()
            val on = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
            return on.split(':').any { it.equals(me, ignoreCase = true) }
        }
    }
}
