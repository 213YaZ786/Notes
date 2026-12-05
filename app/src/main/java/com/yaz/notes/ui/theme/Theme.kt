package com.yaz.notes.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

// Fallback palette, used when dynamic color is switched off.
// minSdk is 31, so dynamic color needs no version check.
private val LightColors = lightColorScheme(
    primary = Color(0xFF2E6A4F),
    secondary = Color(0xFF4D6357),
    tertiary = Color(0xFF3C6472),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF95D4B3),
    secondary = Color(0xFFB4CCBD),
    tertiary = Color(0xFFA4CDDD),
)

/**
 * Material's own type scale with its small styles raised to the suite's floor (Suite U1, the kit's
 * ReadableMinSize, 14 sp): bodySmall takes bodyMedium's size, labelMedium and labelSmall take labelLarge's,
 * each read from Material's defaults rather than written as numbers, so a newer scale carries over.
 */
private val NotesTypography: Typography = Typography().let { base ->
    base.copy(
        bodySmall = base.bodySmall.copy(fontSize = base.bodyMedium.fontSize, lineHeight = base.bodyMedium.lineHeight),
        labelMedium = base.labelMedium.copy(fontSize = base.labelLarge.fontSize, lineHeight = base.labelLarge.lineHeight),
        labelSmall = base.labelSmall.copy(fontSize = base.labelLarge.fontSize, lineHeight = base.labelLarge.lineHeight),
    )
}

/**
 * Material 3 Expressive (Suite U19, 2026-12-03): the theme with its expressive springs, as Contacts' and Frontr's
 * Theme.kt, ported from androidx's MaterialExpressiveTheme and MotionScheme.expressive
 * https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/MaterialTheme.kt#MaterialExpressiveTheme
 * https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/MotionScheme.kt#expressive
 * Shapes left null: MaterialExpressiveTheme's own Shapes(), as MaterialTheme's before. Its expressiveLightColorScheme
 * default is not taken: Notes passes the wallpaper's colours or its own palette, by day and by night.
 * not ported: MotionScheme.standard (the app takes the expressive springs only).
 * Renamed from AmehrugTheme in 0.25.0.
 */
@Composable
fun NotesTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    pureBlack: Boolean = false,
    textScale: Float = 1f,
    content: @Composable () -> Unit,
) {
    // Pure black by night and the text size, as Frontr's FrontrTheme takes them from Settings:
    // https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/ui/theme/Theme.kt#FrontrTheme
    // Its Build.VERSION check is left out: minSdk is 31, so dynamic colour is always there (above).
    // not ported: display and LocalDisplayPrefs (Frontr's compact posts and square avatars)
    val context = LocalContext.current
    val colors = when {
        dynamicColor -> if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        darkTheme -> DarkColors
        else -> LightColors
    }.let { scheme ->
        if (darkTheme && pureBlack) {
            scheme.copy(
                background = Color.Black,
                surface = Color.Black,
                surfaceContainerLowest = Color.Black
            )
        } else {
            scheme
        }
    }

    val typography = remember(textScale) { NotesTypography.scaled(textScale) }

    MaterialExpressiveTheme(
        colorScheme = colors,
        motionScheme = MotionScheme.expressive(),
        typography = typography,
        content = content,
    )
}
