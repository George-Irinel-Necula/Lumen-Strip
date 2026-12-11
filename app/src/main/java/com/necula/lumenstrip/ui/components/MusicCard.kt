package com.necula.lumenstrip.ui.components

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.necula.lumenstrip.LedController
import com.necula.lumenstrip.service.MediaListener
import com.necula.lumenstrip.ui.screens.lumenSwitchColors
import com.necula.lumenstrip.ui.theme.Ok
import com.necula.lumenstrip.ui.theme.Surface1
import com.necula.lumenstrip.ui.theme.Surface2
import com.necula.lumenstrip.ui.theme.TextLo
import com.necula.lumenstrip.ui.theme.Violet
import com.necula.lumenstrip.ui.theme.VioletSoft

/** Music mode card (Studio): song → album colors → theme. */
@Composable
fun MusicCard(vm: LedController) {
    val context = LocalContext.current
    val m = vm.music
    var access by remember { mutableStateOf(m.hasAccess()) }
    var saved by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        access = m.hasAccess()
        if (access) m.refresh()
        onPauseOrDispose { }
    }
    val audioPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) m.setPulse(true)
    }
    val t = m.track
    LaunchedEffect(t?.title) { saved = false }

    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
            .background(if (m.controlling) VioletSoft else Surface1)
            .padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.MusicNote, null, tint = if (m.enabled) Violet else TextLo, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Music mode", style = MaterialTheme.typography.titleSmall)
                    InfoButton(Help.MUSIC)
                }
                Text(
                    if (m.enabled) "Lights match the song's cover on YouTube, Spotify & co."
                    else "Match the lights to the song you're playing",
                    style = MaterialTheme.typography.bodySmall, color = TextLo,
                )
            }
            Switch(checked = m.enabled, onCheckedChange = { m.setOn(it) }, colors = lumenSwitchColors())
        }

        AnimatedVisibility(m.enabled) {
            Column(Modifier.padding(top = 12.dp)) {
                if (!access) {
                    Text(
                        "One-time step: allow NeoLumen in Notification access so it can see what's playing. It only reads the song info.",
                        style = MaterialTheme.typography.bodySmall, color = TextLo,
                    )
                    Button(
                        onClick = {
                            val i = if (Build.VERSION.SDK_INT >= 30)
                                Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                                    .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                                        ComponentName(context, MediaListener::class.java).flattenToString())
                            else Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                            runCatching { context.startActivity(i) }
                                .onFailure { runCatching { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) } }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Violet),
                        modifier = Modifier.padding(top = 8.dp),
                    ) { Text("Allow notification access") }
                } else if (t == null) {
                    Text(
                        "Play something on YouTube, YouTube Music or Spotify and the theme shows up here.",
                        style = MaterialTheme.typography.bodySmall, color = TextLo,
                    )
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(56.dp).clip(RoundedCornerShape(12.dp)).background(Surface2)) {
                            t.cover?.let {
                                Image(it.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.size(56.dp))
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(t.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                listOf(t.artist, t.app).filter { it.isNotBlank() }.joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall, color = TextLo, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(4.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(7.dp).clip(CircleShape).background(if (m.playing) Ok else TextLo))
                                Text(
                                    " ${if (m.playing) "Playing" else "Paused"} · ${t.mood} · " + if (m.punch >= 2) "${60_000 / m.beatMs()} BPM show" else "${"%.1f".format((m.effect?.stepMs ?: 0) / 1000f)} s per color",
                                    style = MaterialTheme.typography.labelSmall, color = TextLo,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    GradientStrip(t.colors, modifier = Modifier.clip(RoundedCornerShape(50)), height = 14.dp)
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { saved = vm.saveMusicTheme() }, enabled = !saved) {
                            Text(if (saved) "Saved to Mine" else "Save as effect")
                        }
                        if (m.controlling) OutlinedButton(onClick = { m.release() }) { Text("Give lights back") }
                    }
                }

                Spacer(Modifier.height(12.dp))
                Text("Punch", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(6.dp))
                Row(
                    Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf("Soft", "Punchy", "High", "Intense", "Extreme").forEachIndexed { i, label ->
                        val sel = m.punch == i
                        Text(
                            label,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (sel) androidx.compose.ui.graphics.Color.White else TextLo,
                            modifier = Modifier.clip(RoundedCornerShape(50)).background(if (sel) Violet else Surface2)
                                .clickable { m.setPunchLevel(i) }.padding(horizontal = 12.dp, vertical = 7.dp),
                        )
                    }
                }
                Text(
                    when (m.punch) {
                        0 -> "Smooth fades in the cover's colors."
                        1 -> "Full color, quick fades (about 1–2 s) with a soft pulse to the tempo."
                        2 -> "Hard blink + new color on every beat."
                        3 -> if (m.pulseOn) "New color on every beat, plus a quick flicker on the kicks in between."
                            else "Like High, a bit snappier. Turn on Pulse to the beat below for the kick flickers."
                        else -> if (m.pulseOn) "Every kick, even soft ones, switches the color."
                            else "Like High, snappiest. Turn on Pulse to the beat below so it can follow every kick."
                    },
                    style = MaterialTheme.typography.bodySmall, color = TextLo, modifier = Modifier.padding(top = 4.dp),
                )
                run {
                    Spacer(Modifier.height(12.dp))
                    Text("Brightness", style = MaterialTheme.typography.labelLarge)
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(0 to "Steady", 1 to "Balanced", 2 to "Follows bass").forEach { (v, label) ->
                            val sel = m.brightMode == v
                            Text(
                                label,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (sel) androidx.compose.ui.graphics.Color.White else TextLo,
                                modifier = Modifier.clip(RoundedCornerShape(50)).background(if (sel) Violet else Surface2)
                                    .clickable { m.chooseBrightMode(v) }.padding(horizontal = 12.dp, vertical = 7.dp),
                            )
                        }
                    }
                    Text(
                        when {
                            m.brightMode == 0 -> "Same brightness all song long, every hit equally bright."
                            !m.pulseOn -> "Needs Pulse to the beat below so it can hear the music."
                            m.brightMode == 1 -> "Mostly steady, a bit brighter on loud parts and a bit dimmer on quiet ones."
                            else -> "Louder parts and hits are brighter, quiet parts dimmer."
                        },
                        style = MaterialTheme.typography.bodySmall, color = TextLo, modifier = Modifier.padding(top = 4.dp),
                    )
                }
                if (vm.stripCount >= 2) {
                    Spacer(Modifier.height(12.dp))
                    Text("Strips", style = MaterialTheme.typography.labelLarge)
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(false to "In sync", true to "Take turns").forEach { (v, label) ->
                            val sel = m.takeTurns == v
                            Text(
                                label,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (sel) androidx.compose.ui.graphics.Color.White else TextLo,
                                modifier = Modifier.clip(RoundedCornerShape(50)).background(if (sel) Violet else Surface2)
                                    .clickable { m.setTurns(v) }.padding(horizontal = 12.dp, vertical = 7.dp),
                            )
                        }
                    }
                    Text(
                        if (m.takeTurns) "High/Extreme: strips show different colors and hit half a beat apart."
                        else "Both strips flash the same color at the same moment, linked or not.",
                        style = MaterialTheme.typography.bodySmall, color = TextLo, modifier = Modifier.padding(top = 4.dp),
                    )
                }
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Pulse to the beat", style = MaterialTheme.typography.labelLarge)
                        Text(
                            when {
                                m.pulseOn && m.beat.running && !m.beat.hearing && m.playing -> "Waiting for sound… some phones don't share it."
                                else -> "Follows the real bass hits. Uses the phone's own sound, not the mic."
                            },
                            style = MaterialTheme.typography.bodySmall, color = TextLo,
                        )
                    }
                    Switch(
                        checked = m.pulseOn,
                        onCheckedChange = { on ->
                            if (on && !m.hasAudioPermission()) audioPerm.launch(Manifest.permission.RECORD_AUDIO) else m.setPulse(on)
                        },
                        colors = lumenSwitchColors(),
                    )
                }
            }
        }
    }
}
