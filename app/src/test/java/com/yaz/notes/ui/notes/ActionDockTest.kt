package com.yaz.notes.ui.notes

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.yaz.notes.NotesSurface
import com.yaz.notes.R
import com.yaz.notes.model.AppSettings
import com.yaz.notes.model.ThemeMode
import com.yaz.notes.ui.component.LocalLeftHanded
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The dock's row on narrow phones and at 200 %: every button 48 dp and inside the window, what does not fit behind
 * More, the order reversed when left-handed. As AndroidX tests its row's overflow and the tap on a menu item:
 * https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/androidDeviceTest/kotlin/androidx/compose/material3/AppBarRowTest.kt#AppBarRowTest
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [36])
class ActionDockTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val tapped = mutableListOf<Int>()

    private fun bar(qualifiers: String, fontScale: Float = 1f, leftHanded: Boolean = false) {
        RuntimeEnvironment.setQualifiers(qualifiers)
        RuntimeEnvironment.setFontScale(fontScale)
        compose.activity.setContent {
            NotesSurface(AppSettings(themeMode = ThemeMode.LIGHT), dynamicColor = false) {
                CompositionLocalProvider(LocalLeftHanded provides leftHanded) {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                        AppBarRow(maxItemCount = 5) {
                            for ((name, icon) in ACTIONS) clickableItem({ tapped.add(name) }, icon, name)
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun bounds(label: String): DpRect = compose.onNodeWithContentDescription(label).getBoundsInRoot()

    private fun assertFits() {
        val width = compose.onRoot().getBoundsInRoot().right
        for (label in ROW) {
            val button = bounds(label)
            assertTrue("$label is ${button.width} by ${button.height}", button.width >= 48.dp && button.height >= 48.dp)
            assertTrue("$label is out of the window: $button", button.left >= 0.dp && button.right <= width)
        }
    }

    @Test
    fun at320EveryButtonIs48AndInside() {
        bar("w320dp-h640dp-xhdpi")
        assertFits()
    }

    @Test
    fun at360EveryButtonIs48AndInside() {
        bar("w360dp-h760dp-xhdpi")
        assertFits()
    }

    @Test
    fun at200PercentEveryButtonIs48AndInside() {
        bar("w360dp-h760dp-xhdpi", fontScale = 2f)
        assertFits()
    }

    @Test
    fun moreHoldsTheRestAndTheyWork() {
        bar("w360dp-h760dp-xhdpi")
        compose.onNodeWithContentDescription("More").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Export").performClick()
        compose.waitForIdle()
        assertEquals(listOf(R.string.action_export), tapped)
    }

    @Test
    fun leftHandedReversesTheRow() {
        bar("w411dp-h914dp-420dpi")
        val right = ROW.map { bounds(it).left.value }
        assertEquals(right.sorted(), right)
        bar("w411dp-h914dp-420dpi", leftHanded = true)
        val left = ROW.map { bounds(it).left.value }
        assertEquals(left.sortedDescending(), left)
    }

    private companion object {
        val ROW = listOf("Pin", "Archive", "Move to trash", "Colour", "More")

        val ACTIONS = listOf(
            R.string.action_pin to R.drawable.ic_pin_off,
            R.string.action_archive to R.drawable.ic_archive,
            R.string.action_delete to R.drawable.ic_delete,
            R.string.action_color to R.drawable.ic_palette,
            R.string.action_labels to R.drawable.ic_label,
            R.string.action_export to R.drawable.ic_export,
        )
    }
}
