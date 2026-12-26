package com.yaz.notes.screenshot

import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.yaz.notes.NotesSurface
import com.yaz.notes.model.AppSettings
import com.yaz.notes.model.ThemeMode
import com.yaz.notes.ui.checkScreen
import com.yaz.notes.ui.glass.LocalGlass
import com.yaz.notes.ui.glass.glassGround
import com.yaz.notes.ui.glass.rememberGlassLook
import org.junit.Rule
import org.junit.rules.ExternalResource
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.TimeZone

// The one instant every screenshot test draws at: 2026-12-03T12:00:00Z, the day the pictures were first recorded.
// Ported from Frontr's ScreenshotBase
// https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/ScreenshotBase.kt#FIXED_NOW
const val FIXED_NOW = 1_796_299_200_000L

/**
 * What every screenshot test of Notes shares: a screen drawn on a phone and a tablet, by day and by night, with
 * Glass effects off, at 200 % text and on a 360 dp phone, and compared with the pictures kept in
 * src/test/screenshots. Ported from Frontr's ScreenshotBase
 * https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/ScreenshotBase.kt#ScreenshotBase
 * which takes it from Now in Android's captureMultiDevice and captureForDevice
 * https://github.com/android/nowinandroid/blob/main/core/screenshot-testing/src/main/kotlin/com/google/samples/apps/nowinandroid/core/testing/util/ScreenshotHelper.kt#captureMultiDevice
 * (the screen's size set through Robolectric's qualifiers, inspection mode on, one picture each, pixel for pixel).
 * The frame around the screen is NotesApp's own, NotesSurface in MainActivity (NotesTheme, the quiet glass look, the
 * ground, the page's text colour), so a picture shows what the phone shows; Notes has no readable column around its
 * routes, so none is added.
 * not ported: captureMultiTheme and generateDescription (Now in Android's dynamic colour and Android theme pairs;
 * Notes draws its own scheme here), DefaultTestDevices' foldable (none of the suite's variants), extractSpecs (the
 * qualifiers are written out), and captureForDevice's checkRoboAccessibility, accessibilitySuppressions and viewImage
 * files (in app/src/test/java/com/yaz/notes/ui/ScreenChecks.kt#checkScreen).
 */
// The clock, as Frontr's: Robolectric's ShadowSystem#currentTimeMillis answers SystemClock's time in the classes it
// instruments (com.yaz.notes here, so the cards' dates read FIXED_NOW), and SystemClock.setCurrentTimeMillis moves
// the paused looper's clock. Not intercepted: java.time's now() reads the JDK's own clock.
@OptIn(ExperimentalRoborazziApi::class)
@Config(instrumentedPackages = ["com.yaz.notes"])
abstract class ScreenshotBase {

    // Outer to the compose rule (order 0 runs first), so the clock and the zone are set before the activity starts.
    @get:Rule(order = 0)
    val fixedClock = object : ExternalResource() {
        private var zone: TimeZone? = null

        override fun before() {
            zone = TimeZone.getDefault()
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
            SystemClock.setCurrentTimeMillis(FIXED_NOW)
        }

        override fun after() {
            TimeZone.setDefault(zone)
        }
    }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<ComponentActivity>()

    // Now in Android's DefaultTestDevices, phone and tablet, as Frontr's.
    private val devices = listOf(
        "phone" to "w411dp-h914dp-420dpi",
        "tablet" to "w1280dp-h800dp-320dpi"
    )

    private var pictures = 0

    private val options = RoborazziOptions(
        // Pixel-perfect, as Now in Android's DefaultRoborazziOptions: a word changed is a change.
        compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0f),
        recordOptions = RoborazziOptions.RecordOptions(resizeScale = 0.5)
    )

    // The frame of every picture: the app's own, NotesSurface, as NotesApp draws every screen in it (theme, look,
    // ground and the page's text colour), from the settings a picture shows: [night] as Settings' Theme Dark or Light,
    // [plain] as "Glass effects" off, [pureBlack] and [textScale] as Pure black and Text size. Notes' own palette, not
    // the wallpaper's, so the pictures stay fixed.
    @Composable
    private fun Frame(
        night: Boolean,
        plain: Boolean,
        picture: Int,
        pureBlack: Boolean = false,
        textScale: Float = 1f,
        body: @Composable () -> Unit
    ) {
        val settings = AppSettings(
            themeMode = if (night) ThemeMode.DARK else ThemeMode.LIGHT,
            glass = !plain,
            pureBlack = pureBlack,
            textScale = textScale,
        )
        CompositionLocalProvider(LocalInspectionMode provides true) {
            NotesSurface(settings, dynamicColor = false) {
                key(picture) {
                    body()
                }
            }
        }
    }

    // As captureForDevice: the qualifiers first, then the content set on the activity again; [interact] taps what the
    // picture should show opened, once the screen has settled. The screen of each picture is then checked
    // (checkScreen, ui/ScreenChecks.kt), a finding failing the test once its picture is taken, as captureForDevice
    // rethrows the accessibility exception once the screenshot has passed.
    // https://raw.githubusercontent.com/android/nowinandroid/main/core/screenshot-testing/src/main/kotlin/com/google/samples/apps/nowinandroid/core/testing/util/ScreenshotHelper.kt#captureForDevice
    // [window] takes the picture with Roborazzi's captureScreenRoboImage, which draws a dialog's window too.
    // [plain] draws the phone only, as `<name>_plain_phone_*`.
    // [held] stops the test clock for a page whose mark or field never rests (an infinite animation keeps
    // waitForIdle busy for ever): the clock is moved by hand, half a second, so the page is drawn once settled.
    // [nights] are the looks drawn (day, night), [pureBlack] and [textScale] Settings' Appearance.
    protected fun capture(
        name: String,
        interact: () -> Unit = {},
        window: Boolean = false,
        plain: Boolean = false,
        held: Boolean = false,
        nights: List<Boolean> = listOf(false, true),
        pureBlack: Boolean = false,
        textScale: Float = 1f,
        body: @Composable () -> Unit
    ) {
        (if (plain) devices.take(1) else devices).forEach { (device, qualifiers) ->
            RuntimeEnvironment.setQualifiers(qualifiers)
            nights.forEach { night ->
                // By night the configuration is night too (Robolectric's "+night" qualifier on top of the device's), so
                // the system's night agrees with the theme drawn, as with Same as the system.
                RuntimeEnvironment.setQualifiers(qualifiers)
                if (night) RuntimeEnvironment.setQualifiers("+night")
                // The activity keeps the saved state of the screen drawn before (a section opened, a scroll): a key per
                // picture gives each its own, so a tap in one does not decide the next.
                val picture = pictures++
                compose.mainClock.autoAdvance = !held
                compose.activity.setContent { Frame(night, plain, picture, pureBlack, textScale, body) }
                settle(held)
                interact()
                settle(held)
                val path = "src/test/screenshots/${name}${if (plain) "_plain" else ""}_${device}_${if (night) "dark" else "light"}.png"
                if (window) {
                    captureScreenRoboImage(path, roborazziOptions = options)
                } else {
                    compose.onRoot().captureRoboImage(path, roborazziOptions = options)
                }
                checkScreen(path)
            }
        }
    }

    // capture's own steps for one picture on the phone at [night], under [scheme] (the phone's own, PhoneSchemes), laid
    // by MaterialTheme inside NotesSurface so its type and motion stay the app's, with the look and ground of it.
    // https://raw.githubusercontent.com/213YaZ786/Dialer/main/app/src/test/java/com/yaz/dialer/screenshot/ScreenshotBase.kt#captureScheme
    protected fun captureScheme(
        name: String,
        scheme: ColorScheme,
        night: Boolean,
        interact: () -> Unit = {},
        body: @Composable () -> Unit
    ) {
        val (device, qualifiers) = devices.first()
        check(device == "phone")
        RuntimeEnvironment.setQualifiers(qualifiers)
        if (night) RuntimeEnvironment.setQualifiers("+night")
        val picture = pictures++
        compose.mainClock.autoAdvance = true
        compose.activity.setContent {
            Frame(night, plain = false, picture = picture) {
                MaterialExpressiveTheme(colorScheme = scheme, motionScheme = MotionScheme.expressive(), typography = MaterialTheme.typography) {
                    val look = rememberGlassLook(MaterialTheme.colorScheme, true, quiet = true)
                    CompositionLocalProvider(LocalGlass provides look, LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
                        Box(Modifier.fillMaxSize().glassGround(look, MaterialTheme.colorScheme.background)) { body() }
                    }
                }
            }
        }
        settle(false)
        interact()
        settle(false)
        val path = "src/test/screenshots/$name.png"
        compose.onRoot().captureRoboImage(path, roborazziOptions = options)
        checkScreen(path)
    }

    // Edge pictures, phone and day only: the screen at 200 % text and on a 360 dp phone. The font scale is set
    // before the content and put back after, as Frontr's captureEdge.
    // https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/ScreenshotBase.kt#captureEdge
    protected fun captureEdge(
        name: String,
        interact: () -> Unit = {},
        window: Boolean = false,
        held: Boolean = false,
        // [small]: the narrowest phone, 320 dp, at 200 % text, in place of the two others.
        small: Boolean = false,
        body: @Composable () -> Unit
    ) {
        val savedQualifiers = RuntimeEnvironment.getQualifiers()
        val savedFontScale = RuntimeEnvironment.getFontScale()
        try {
            (if (small) listOf(Triple("small", "w320dp-h640dp-xhdpi", 2f)) else listOf(
                Triple("font200", "w411dp-h914dp-420dpi", 2f),
                Triple("narrow", "w360dp-h760dp-xhdpi", 1f)
            )).forEach { (edge, qualifiers, fontScale) ->
                RuntimeEnvironment.setQualifiers(qualifiers)
                RuntimeEnvironment.setFontScale(fontScale)
                val picture = pictures++
                compose.mainClock.autoAdvance = !held
                compose.activity.setContent { Frame(night = false, plain = false, picture = picture, body = body) }
                settle(held)
                interact()
                settle(held)
                val path = "src/test/screenshots/${name}_edge_${edge}.png"
                if (window) {
                    captureScreenRoboImage(path, roborazziOptions = options)
                } else {
                    compose.onRoot().captureRoboImage(path, roborazziOptions = options)
                }
                checkScreen(path)
            }
        } finally {
            RuntimeEnvironment.setQualifiers(savedQualifiers)
            if (RuntimeEnvironment.getFontScale() != savedFontScale) RuntimeEnvironment.setFontScale(savedFontScale)
        }
    }

    // Right to left, phone and tablet by day: the screen in Arabic (Robolectric's "ar" locale and "ldrtl" layout
    // direction qualifiers before the device's, https://robolectric.org/device-configuration/), set and put back as
    // Frontr's captureEdge sets its font scale.
    // https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/ScreenshotBase.kt#captureEdge
    protected fun captureArabic(
        name: String,
        interact: () -> Unit = {},
        window: Boolean = false,
        held: Boolean = false,
        body: @Composable () -> Unit
    ) {
        val savedQualifiers = RuntimeEnvironment.getQualifiers()
        try {
            devices.forEach { (device, qualifiers) ->
                RuntimeEnvironment.setQualifiers("ar-ldrtl-$qualifiers")
                val picture = pictures++
                compose.mainClock.autoAdvance = !held
                compose.activity.setContent { Frame(night = false, plain = false, picture = picture, body = body) }
                settle(held)
                interact()
                settle(held)
                val path = "src/test/screenshots/${name}_arabic_${device}_light.png"
                if (window) {
                    captureScreenRoboImage(path, roborazziOptions = options)
                } else {
                    compose.onRoot().captureRoboImage(path, roborazziOptions = options)
                }
                checkScreen(path)
            }
        } finally {
            RuntimeEnvironment.setQualifiers(savedQualifiers)
        }
    }

    // Every variant of one page in one call: phone and tablet by day and night, Glass effects off, 200 % text and
    // 360 dp. Contacts' tests call capture, capture(plain = true) and captureEdge in turn; one name keeps them together.
    protected fun captureAll(
        name: String,
        interact: () -> Unit = {},
        window: Boolean = false,
        held: Boolean = false,
        body: @Composable () -> Unit
    ) {
        capture(name, interact, window, plain = false, held = held, body = body)
        capture(name, interact, window, plain = true, held = held, body = body)
        captureEdge(name, interact, window, held, body = body)
    }

    private fun settle(held: Boolean) {
        if (held) compose.mainClock.advanceTimeBy(500L) else compose.waitForIdle()
    }
}
