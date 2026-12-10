package com.necula.lumenstrip.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Celebration
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Animation
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Nightlight
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Spa
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.necula.lumenstrip.ui.theme.SectionLabel
import com.necula.lumenstrip.ui.theme.Surface1
import com.necula.lumenstrip.ui.theme.Surface3

object EffectIcons {
    val all: List<Pair<String, ImageVector>> = listOf(
        "auto_awesome" to Icons.Rounded.AutoAwesome,
        "gradient" to Icons.Rounded.Animation,
        "waves" to Icons.Rounded.Waves,
        "sunny" to Icons.Rounded.WbSunny,
        "fire" to Icons.Rounded.LocalFireDepartment,
        "heart" to Icons.Rounded.Favorite,
        "bolt" to Icons.Rounded.Bolt,
        "game" to Icons.Rounded.SportsEsports,
        "music" to Icons.Rounded.MusicNote,
        "party" to Icons.Rounded.Celebration,
        "spa" to Icons.Rounded.Spa,
        "snow" to Icons.Rounded.AcUnit,
        "night" to Icons.Rounded.Nightlight,
        "star" to Icons.Rounded.Star,
        "water" to Icons.Rounded.WaterDrop,
        "palette" to Icons.Rounded.Palette,
    )
    private val map = all.toMap()
    fun get(key: String): ImageVector = map[key] ?: Icons.Rounded.AutoAwesome
}

/** Brush that always has at least two stops, black is lifted so dark segments still read. */
fun stripBrush(colors: List<Int>): Brush {
    val c = colors.ifEmpty { listOf(0xFFFFFF) }.map { if (it == 0) 0x15151F.toComposeColor() else it.toComposeColor() }
    return Brush.horizontalGradient(if (c.size == 1) listOf(c[0], c[0]) else c)
}

@Composable
fun GradientStrip(colors: List<Int>, modifier: Modifier = Modifier, height: Dp = 8.dp) {
    Spacer(
        modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(50))
            .background(stripBrush(colors))
    )
}

@Composable
fun SectionCard(
    title: String,
    modifier: Modifier = Modifier,
    trailing: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(Surface1)
            .padding(18.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(title.uppercase(), style = SectionLabel, modifier = Modifier.weight(1f))
            trailing()
        }
        Spacer(Modifier.height(12.dp))
        content()
    }
}

fun Modifier.softBorder(selected: Boolean, shape: RoundedCornerShape): Modifier =
    if (selected) this.border(1.5.dp, Color(0xFF8B5CF6), shape) else this
