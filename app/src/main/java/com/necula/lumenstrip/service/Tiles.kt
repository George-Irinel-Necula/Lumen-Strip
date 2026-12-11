package com.necula.lumenstrip.service

import android.content.ComponentName
import android.content.Context
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.necula.lumenstrip.LedController
import com.necula.lumenstrip.LumenApplication

/** Quick Settings tiles (pull down the notification shade → edit → drag them in). */
abstract class LumenTile : TileService() {
    protected val vm: LedController get() = (application as LumenApplication).controller

    override fun onStartListening() = refresh()

    override fun onClick() {
        act()
        refresh()
        LumenService.refresh(this)
    }

    abstract fun act()
    abstract fun isOn(): Boolean
    open fun subtitle(): String? = null

    protected fun refresh() {
        val t = qsTile ?: return
        t.state = if (isOn()) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (android.os.Build.VERSION.SDK_INT >= 29) t.subtitle = subtitle()
        t.updateTile()
    }

    companion object {
        /** ask Android to redraw our tiles (after a change made in the app or notification) */
        fun refreshAll(c: Context) {
            listOf(PowerTile::class.java, MusicTile::class.java, SurpriseTile::class.java).forEach {
                runCatching { requestListeningState(c, ComponentName(c, it)) }
            }
        }
    }
}

class PowerTile : LumenTile() {
    override fun act() = vm.setPowerState(!vm.power)
    override fun isOn() = vm.power
    override fun subtitle() = if (vm.power) "On" else "Off"
}

class MusicTile : LumenTile() {
    override fun act() {
        val m = vm.music
        if (!m.enabled && !m.hasAccess()) {
            // needs notification access first: open the app where the button for it is
            val i = android.content.Intent(this, com.necula.lumenstrip.MainActivity::class.java)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            if (android.os.Build.VERSION.SDK_INT >= 34) {
                startActivityAndCollapse(android.app.PendingIntent.getActivity(this, 0, i, android.app.PendingIntent.FLAG_IMMUTABLE))
            } else legacyOpen(i)
            return
        }
        m.setOn(!m.enabled)
    }
    @android.annotation.SuppressLint("StartActivityAndCollapseDeprecated")
    @Suppress("DEPRECATION")
    private fun legacyOpen(i: android.content.Intent) = startActivityAndCollapse(i)

    override fun isOn() = vm.music.enabled
    override fun subtitle() = vm.music.track?.title?.take(24) ?: if (vm.music.enabled) "Waiting for music" else "Off"
}

class SurpriseTile : LumenTile() {
    override fun act() { vm.surpriseOrAny() }
    override fun isOn() = false
    override fun subtitle() = vm.nowPlayingName()
}
