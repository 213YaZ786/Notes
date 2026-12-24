package com.yaz.notes.ui

import android.app.Application
import android.app.KeyguardManager
import android.hardware.biometrics.BiometricManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.yaz.notes.NotesSurface
import com.yaz.notes.model.AppSettings
import com.yaz.notes.screenshot.Shelf
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Settings' Security on a phone with and without a screen lock (requests.md point 26), the real SettingsScreen. The
 * lock is set as Robolectric's own test of isDeviceSecure sets it,
 * https://raw.githubusercontent.com/robolectric/robolectric/master/robolectric/src/test/java/org/robolectric/shadows/ShadowKeyguardManagerTest.java#isDeviceSecure
 * and the screen set up and its section opened by a tap as SettingsBothWaysTest does, from Frontr's
 * https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/SettingsScreenshotTest.kt
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [36], qualifiers = "w411dp-h914dp-420dpi")
class ScreenLockTileTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var manager: KeyguardManager
    private lateinit var shelf: Shelf

    @Before
    fun setUp() {
        manager = compose.activity.getSystemService(KeyguardManager::class.java)
        shelf = Shelf.empty(compose.activity.applicationContext)
    }

    @After
    fun tearDown() = shelf.close()

    private fun openSecurity() {
        compose.setContent {
            NotesSurface(AppSettings(), dynamicColor = false) {
                SettingsScreen(settings = AppSettings(), onDiagnostics = {}, repository = shelf.settings)
            }
        }
        compose.onNodeWithText("Security").performClick()
        compose.waitForIdle()
    }

    @Test
    fun withoutAScreenLockTheTileOpensAndroidsPageAndTheSwitchComesOnTheReturn() {
        shadowOf(manager).setIsDeviceSecure(false)
        openSecurity()
        // A tile is told to TalkBack by its title, its second line as its state (the kit's ActionTileView).
        compose.onNode(hasStateDescription("Needs a screen lock")).assertExists()
        compose.onNodeWithContentDescription("Lock the app").performClick()
        val sent = shadowOf(compose.activity).nextStartedActivity
        assertEquals(Settings.ACTION_BIOMETRIC_ENROLL, sent.action)
        assertEquals(
            BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL,
            sent.getIntExtra(Settings.EXTRA_BIOMETRIC_AUTHENTICATORS_ALLOWED, 0),
        )
        shadowOf(manager).setIsDeviceSecure(true)
        compose.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitForIdle()
        compose.onNode(hasStateDescription("Needs a screen lock")).assertDoesNotExist()
        compose.onNodeWithText("App lock").assertExists()
    }

    @Test
    fun withAScreenLockTheSwitchIsThereAndNothingOpens() {
        shadowOf(manager).setIsDeviceSecure(true)
        openSecurity()
        compose.onNode(hasStateDescription("Needs a screen lock")).assertDoesNotExist()
        compose.onNodeWithText("App lock").performClick()
        compose.waitForIdle()
        assertNull(shadowOf(compose.activity).nextStartedActivity)
    }
}
