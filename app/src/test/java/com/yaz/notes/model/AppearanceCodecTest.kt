package com.yaz.notes.model

import com.yaz.notes.ui.theme.TEXT_SCALES
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Theme, Pure black and Text size as settings rows (requests.md point 7): each one written, read back, and turned the
 * other way; a missing or damaged row reads as the default, so an install from before them opens as it did. The rows
 * are SettingsCodec's, as the other rows of
 * https://github.com/213YaZ786/Notes/blob/main/app/src/main/java/com/yaz/notes/model/AppSettings.kt#SettingsCodec
 * with Frontr's fields and defaults
 * https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/data/settings/SettingsStore.kt#Settings
 */
class AppearanceCodecTest {

    private fun read(vararg rows: Pair<String, String>) = SettingsCodec.decode(rows.toMap())

    /** An install from before these settings: only its own rows, every new one at its default. */
    @Test
    fun `an older install reads the defaults`() {
        val settings = read(SettingsCodec.GLASS to "false", SettingsCodec.LOCK_ENABLED to "true")
        assertEquals(ThemeMode.SYSTEM, settings.themeMode)
        assertFalse(settings.pureBlack)
        assertEquals(1f, settings.textScale)
        assertFalse(settings.glass)
        assertTrue(settings.lockEnabled)
    }

    @Test
    fun `each theme is written and read back`() {
        for (mode in ThemeMode.entries) {
            assertEquals(mode, read(SettingsCodec.encodeThemeMode(mode)).themeMode)
        }
        // And back to the system's after a forced one.
        assertEquals(ThemeMode.DARK, read(SettingsCodec.encodeThemeMode(ThemeMode.DARK)).themeMode)
        assertEquals(ThemeMode.SYSTEM, read(SettingsCodec.encodeThemeMode(ThemeMode.SYSTEM)).themeMode)
    }

    @Test
    fun `pure black turns on and off`() {
        assertTrue(read(SettingsCodec.encodePureBlack(true)).pureBlack)
        assertFalse(read(SettingsCodec.encodePureBlack(false)).pureBlack)
    }

    // https://github.com/213YaZ786/Notes/blob/main/app/src/main/java/com/yaz/notes/model/AppSettings.kt#SettingsCodec
    @Test
    fun `ticked lines last is on by default, turns off and on`() {
        assertTrue(read().autoSortByChecked)
        assertFalse(read(SettingsCodec.encodeAutoSortByChecked(false)).autoSortByChecked)
        assertTrue(read(SettingsCodec.encodeAutoSortByChecked(true)).autoSortByChecked)
        assertTrue(read(SettingsCodec.AUTO_SORT_BY_CHECKED to "maybe").autoSortByChecked)
    }

    @Test
    fun `each text size is written and read back`() {
        for (scale in TEXT_SCALES) {
            assertEquals(scale, read(SettingsCodec.encodeTextScale(scale)).textScale)
        }
        assertEquals(1.3f, read(SettingsCodec.encodeTextScale(1.3f)).textScale)
        assertEquals(1f, read(SettingsCodec.encodeTextScale(1f)).textScale)
    }

    /** A damaged row, or a value of another version, never stops the app nor sets a size it does not offer. */
    @Test
    fun `damaged rows read as the defaults`() {
        assertEquals(ThemeMode.SYSTEM, read(SettingsCodec.THEME_MODE to "PURPLE").themeMode)
        assertEquals(ThemeMode.SYSTEM, read(SettingsCodec.THEME_MODE to "").themeMode)
        assertEquals(ThemeMode.DARK, read(SettingsCodec.THEME_MODE to " DARK ").themeMode)
        assertFalse(read(SettingsCodec.PURE_BLACK to "yes").pureBlack)
        assertEquals(1f, read(SettingsCodec.TEXT_SCALE to "2.5").textScale)
        assertEquals(1f, read(SettingsCodec.TEXT_SCALE to "NaN").textScale)
        assertEquals(1f, read(SettingsCodec.TEXT_SCALE to "large").textScale)
        assertEquals(1f, read(SettingsCodec.TEXT_SCALE to "-1").textScale)
    }

    /**
     * Frontr's 0.9 "Small" is not offered (no text under 14 sp): a stored 0.9 reads as the normal size.
     * https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/ui/theme/Display.kt#TEXT_SCALES
     */
    @Test
    fun `a stored small size reads as the default`() {
        assertEquals(1f, read(SettingsCodec.TEXT_SCALE to "0.9").textScale)
        assertEquals(SettingsCodec.TEXT_SCALE to "1.0", SettingsCodec.encodeTextScale(0.9f))
    }

    /** A size Settings does not offer is never written: the row holds the default. */
    @Test
    fun `an unknown size is written as the default`() {
        assertEquals(SettingsCodec.TEXT_SCALE to "1.0", SettingsCodec.encodeTextScale(5f))
    }
}
