package com.yaz.notes.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.isSpecified

// Settings' text size, ported from Frontr's Display.kt (TEXT_SCALES, textScaleLabel, scaled):
// https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/ui/theme/Display.kt#TEXT_SCALES
// not ported: DisplayPrefs, LocalDisplayPrefs (Frontr's compact posts and square avatars: Notes draws neither)

/**
 * Text size steps offered in Settings. Applied on top of Android's own font size. Without Frontr's 0.9 "Small", as
 * our Contacts app's TEXT_SCALES: no text under 14 sp (Suite U1). A stored 0.9 reads as 1 (SettingsCodec).
 */
val TEXT_SCALES = listOf(1f, 1.15f, 1.3f)

fun textScaleLabel(scale: Float): String = when (scale) {
    1f -> "Default"
    1.15f -> "Large"
    1.3f -> "Largest"
    else -> "${(scale * 100).toInt()}%"
}

/**
 * Every style scaled by [factor], line height included so paragraphs keep
 * their rhythm. Scaling the typography rather than the density leaves icons,
 * padding and touch targets alone, only words grow.
 */
fun Typography.scaled(factor: Float): Typography {
    if (factor == 1f) return this
    fun TextStyle.s() = copy(
        fontSize = if (fontSize.isSpecified) fontSize * factor else fontSize,
        lineHeight = if (lineHeight.isSpecified) lineHeight * factor else lineHeight
    )
    return copy(
        displayLarge = displayLarge.s(),
        displayMedium = displayMedium.s(),
        displaySmall = displaySmall.s(),
        headlineLarge = headlineLarge.s(),
        headlineMedium = headlineMedium.s(),
        headlineSmall = headlineSmall.s(),
        titleLarge = titleLarge.s(),
        titleMedium = titleMedium.s(),
        titleSmall = titleSmall.s(),
        bodyLarge = bodyLarge.s(),
        bodyMedium = bodyMedium.s(),
        bodySmall = bodySmall.s(),
        labelLarge = labelLarge.s(),
        labelMedium = labelMedium.s(),
        labelSmall = labelSmall.s()
    )
}
