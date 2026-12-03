package com.yaz.notes.screenshot

import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.yaz.notes.model.AppSettings
import com.yaz.notes.ui.SettingsScreen
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Settings drawn by the app's own SettingsScreen at its defaults, folded, then each section opened as the user opens
 * it, by a tap on its name (on a tablet the same tap picks it in the list): Appearance, Security, Backup and
 * Troubleshooting. Written as Frontr's SettingsScreenshotTest (a section reached by a tap)
 * https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/SettingsScreenshotTest.kt
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [36])
class SettingsScreenshotTest : ScreenshotBase() {

    private fun open(section: String?) = {
        if (section != null) compose.onAllNodesWithText(section).onFirst().performClick()
    }

    private fun settings(name: String, section: String?) {
        val shelf = Shelf.empty(compose.activity.applicationContext)
        try {
            captureAll(name, interact = open(section)) {
                SettingsScreen(
                    settings = AppSettings(),
                    onBack = {},
                    onDiagnostics = {},
                    repository = shelf.settings,
                )
            }
        } finally {
            shelf.close()
        }
    }

    @Test
    fun folded() = settings("settings", null)

    @Test
    fun appearance() = settings("settings_appearance", "Appearance")

    @Test
    fun security() = settings("settings_security", "Security")

    @Test
    fun backup() = settings("settings_backup", "Backup")

    @Test
    fun troubleshooting() = settings("settings_troubleshooting", "Troubleshooting")
}
