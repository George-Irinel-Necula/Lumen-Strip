package com.necula.lumenstrip.ui.components

import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.necula.lumenstrip.ui.theme.Surface1
import com.necula.lumenstrip.ui.theme.TextLo
import com.necula.lumenstrip.ui.theme.TextHi

/** Small ⓘ that opens a plain-language explanation. */
@Composable
fun InfoButton(help: Help, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    IconButton(onClick = { open = true }, modifier = modifier.size(32.dp)) {
        Icon(Icons.Outlined.Info, "What is this?", tint = TextLo, modifier = Modifier.size(18.dp))
    }
    if (open) {
        AlertDialog(
            onDismissRequest = { open = false },
            containerColor = Surface1,
            title = { Text(help.title) },
            text = { Text(help.text, style = MaterialTheme.typography.bodyMedium, color = TextHi) },
            confirmButton = { TextButton(onClick = { open = false }) { Text("Got it") } },
        )
    }
}

/** Plain-language help for the trickier settings. */
enum class Help(val title: String, val text: String) {
    MUSIC("Music mode",
        "When YouTube, YouTube Music, Spotify or another player is playing, NeoLumen reads the song's title and cover (Android shares this with apps that have notification access, the mic isn't used). " +
            "It takes up to 5 colors from the cover, accents included (a purple streak on a lime cover counts), never colors that aren't there. Colors that fill more of the cover get more time, and fades between very different colors dip through dark instead of sweeping through other hues. How fast it moves depends on the song: punchy, saturated covers and words like remix, phonk or nightcore go faster; lofi, slowed, piano or acoustic go slow.\n\n" +
            "Punch: Soft is slow, smooth fades. Punchy does quick fades with a soft pulse at the song's tempo. High is a hard blink and a new color on every beat. Intense is High plus a quick flicker on the kicks in between. Extreme switches color on every kick, soft ones too. For every mode, Brightness can be Steady (the same all song long), Balanced (a little louder/quieter with the music) or Follows bass (louder parts much brighter); the last two need Pulse to the beat. Intense and Extreme need Pulse to the beat to hear the kicks. Only the song's colors are used. With two strips you can keep them in sync or let them take turns.\n\n" +
            "Paused: the theme keeps going, just slowly. Nothing playing for a bit: it goes back to your schedule or whatever was on before. While music plays, the schedule waits.\n\n" +
            "Pulse to the beat brightens the strip on bass hits. It reads the sound your phone plays; Android files that under the microphone permission, but the mic is never opened."),
    SCHEDULE("24h schedule",
        "Split the day into slots. Each slot starts at its time and runs until the next one starts, and it can play a color, a preset or one of your effects, or turn the lights off.\n\n" +
            "Picking something by hand still works: it stays until the next slot starts."),
    SLOT_FADE("Fade between slots",
        "How long the strip takes to blend into the next slot. 0 switches instantly. Turning off fades to dark first."),
    SURPRISE("Surprise me",
        "Plays a random one of your favorite effects (tap the heart in Studio) and switches to another every 30 min, or every 1, 2 or 4 hours, or once a day if you prefer.\n\n" +
            "With the schedule on, every slot except \"off\" gets favorites (colors included) and the off hours still turn the lights off. Your own schedule is saved and comes back exactly as it was when you turn Surprise me off. With the schedule off, it just shuffles while the lights are on."),
    PRESENCE("Off when I leave",
        "Your phone measures how strong the strips' signal is. When it gets weak (you walked away with your phone), the lights turn off, and they come back on when you return.\n\n" +
            "If they turn off while you're still in the room, move the slider to a weaker signal (more negative number)."),
    BT_OFF("Bluetooth-off color",
        "Once Bluetooth is off the strip can't hear the app, so it would stay on whatever it was showing. This switches it to your color right before.\n\n" +
            "Needs the toggle helper (Accessibility): it spots your tap on the Bluetooth tile and sends the color first. It only reacts to that tile."),
    BACKGROUND("Background mode",
        "Keeps the app running when it's closed, so effects, the schedule and auto-off keep working. Android shows a small notification while it's on.\n\n" +
            "Your phone may still close it to save battery, so allow battery and background activity with the two buttons."),
    FPS("Updates per second",
        "Custom effects are played by your phone, which sends the next color several times a second. More updates look smoother but use more battery. Slow fades look the same at 10–15.\n\n" +
            "Screen-off saver drops to 10 while your screen is off. Built-in presets don't use this, the controller plays them itself."),
    DEBUG("Debug log",
        "A list of what happened: Bluetooth turning on and off, strips connecting, schedule slots, and so on. If something misbehaves, copy it and paste it in chat."),
    LINK("Link strips",
        "Linked: all strips do the same thing, perfectly in sync, and you control them together.\n\n" +
            "Separate: each strip has its own color and effect. Pick which one you're controlling at the top."),
    FLOW("Flow offset",
        "Only for linked strips playing a fade effect. The second strip runs a bit behind the first, so colors flow from one strip to the other, like an RGBIC strip.\n\n" +
            "20–40% gives a slightly different shade on each strip. 100% means the second strip is a whole color behind."),
    CAL_SHARE("Shared calibration",
        "Own: this strip has its own calibration.\n\n" +
            "Same as another strip: it uses that strip's calibration, so you only calibrate once. Only use it if both strips are the same kind."),
    WIRING("Wiring",
        "Some controllers have red, green and blue wired in a different order, so red shows as green and so on. This finds the right order by asking which color you see."),
    WHITE("White balance",
        "LED whites usually look blue-ish. Nudge until the strip looks like plain white, the way a white wall looks in daylight."),
    CURVE("Color curve",
        "LEDs look too bright at low power, so mixed colors come out wrong (orange looks yellow, pink looks white-ish). Pick the curve where the in-between colors look most like the phone."),
    MATCH("Match each color",
        "Fine-tunes one color at a time. If the strip's violet looks too blue, lean it toward magenta, and so on. Only that color and its neighbors change."),
    DIM("Dim levels",
        "Some controllers don't light up at all below a certain power, so colors pop in suddenly during fades. Set each one to the lowest level where it just starts to glow.\n\n" +
            "If the color glows right from the start, leave it at 0%. This isn't for matching brightness between colors, Even brightness does that."),
    TIMING("Fade timing",
        "During a fade some colors can seem to rush by while others linger, because LEDs don't change evenly. In the tap test you tap when the strip looks like each color, and the app spaces the fade so every color gets the same time."),
    FINE_TUNE("Fine-tune a section",
        "Redoes only part of the timing, twice as slow, and also asks for the halfway points (like halfway blue to violet). Use it when one stretch still feels off."),
    SECTION_TIME("Time for this section",
        "Gives the chosen stretch more (or less) time in every fade, and the rest of the loop gets a bit faster so the total stays the same.\n\n" +
            "Each color slows the fade that starts at it: to slow blue to violet, pick From Blue."),
    EVEN("Even brightness",
        "Your green and blue LEDs are much brighter than red, so yellow, green and cyan surge in brightness. This tones them down toward red's level. More evenness means a little less light overall."),
}
