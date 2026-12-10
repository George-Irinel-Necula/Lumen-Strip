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
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val e = event ?: return
        if (e.eventType != AccessibilityEvent.TYPE_VIEW_CLICKED) return
        val label = buildString {
            e.contentDescription?.let { append(it).append(' ') }
            e.text?.forEach { append(it).append(' ') }
        }
        if (!label.contains("bluetooth", ignoreCase = true)) return
        (application as LumenApplication).controller.onBluetoothToggleTapped(e.packageName?.toString() ?: "?")
    }

    override fun onInterrupt() = Unit

    companion object {
        fun isEnabled(context: Context): Boolean {
            val me = ComponentName(context, BtToggleWatcher::class.java).flattenToString()
            val on = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
            return on.split(':').any { it.equals(me, ignoreCase = true) }
        }
    }
}
