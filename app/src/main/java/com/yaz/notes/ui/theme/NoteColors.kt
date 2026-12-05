package com.yaz.notes.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import com.yaz.notes.model.NoteColor

/**
 * A note colour is a tint over the theme, not a fixed paint.
 *
 * DEFAULT takes the wallpaper palette of the phone, so most notes belong to
 * the Material You scheme. The eleven named colours keep Notally's names, so
 * its backups map one to one, but their values are muted tones that sit next
 * to a dynamic palette without fighting it, with a darker set for dark mode.
 */
private val lightTints = mapOf(
    NoteColor.CORAL to Color(0xFFFFDAD6),
    NoteColor.ORANGE to Color(0xFFFFDCC2),
    NoteColor.SAND to Color(0xFFF6E3BE),
    NoteColor.STORM to Color(0xFFD7E3F7),
    NoteColor.FOG to Color(0xFFE1E3E8),
    NoteColor.SAGE to Color(0xFFD8E8D5),
    NoteColor.MINT to Color(0xFFC9EBE1),
    NoteColor.DUSK to Color(0xFFDDDCF5),
    NoteColor.FLOWER to Color(0xFFF2D9F2),
    NoteColor.BLOSSOM to Color(0xFFFAD8E4),
    NoteColor.CLAY to Color(0xFFE8DDD3),
)

private val darkTints = mapOf(
    NoteColor.CORAL to Color(0xFF5B3A36),
    NoteColor.ORANGE to Color(0xFF5A3D27),
    NoteColor.SAND to Color(0xFF524524),
    NoteColor.STORM to Color(0xFF2F4258),
    NoteColor.FOG to Color(0xFF3B3E43),
    NoteColor.SAGE to Color(0xFF344734),
    NoteColor.MINT to Color(0xFF204840),
    NoteColor.DUSK to Color(0xFF3A3A55),
    NoteColor.FLOWER to Color(0xFF4D3550),
    NoteColor.BLOSSOM to Color(0xFF53303E),
    NoteColor.CLAY to Color(0xFF453B32),
)

/**
 * The night of the theme the user chose in Settings (Same as the system, Light or Dark), read from the scheme as the
 * zones read it, not the system's own night. Frontr's ZoneColors' isDark, as it is:
 * https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/ui/theme/ZoneColors.kt#isDark
 * Private, as there: the shared ZoneColors.kt of this package keeps its own.
 */
private val ColorScheme.isDark: Boolean get() = background.luminance() < 0.5f

@Composable
@ReadOnlyComposable
fun noteContainerColor(color: NoteColor): Color {
    if (color == NoteColor.DEFAULT) return MaterialTheme.colorScheme.surfaceContainerLow
    val tints = if (MaterialTheme.colorScheme.isDark) darkTints else lightTints
    return tints[color] ?: MaterialTheme.colorScheme.surfaceContainerLow
}

/** Text stays readable on every tint, so it follows the surface, not the tint. */
@Composable
@ReadOnlyComposable
fun noteContentColor(): Color = MaterialTheme.colorScheme.onSurface

/**
 * The permanent outline of a card.
 *
 * It comes from the dynamic palette, never from a fixed paint, and it is
 * always a different colour from the fill it surrounds. A default note takes
 * the scheme outline as is. A tinted note takes that same outline pulled part
 * of the way back towards its own tint, so the card keeps its hue while the
 * edge stays clearly darker in light mode and clearly lighter in dark mode.
 */
@Composable
@ReadOnlyComposable
fun noteOutlineColor(color: NoteColor): Color {
    val outline = MaterialTheme.colorScheme.outline
    if (color == NoteColor.DEFAULT) return outline
    val tints = if (MaterialTheme.colorScheme.isDark) darkTints else lightTints
    val tint = tints[color] ?: return outline
    return lerp(tint, outline, 0.55f)
}
