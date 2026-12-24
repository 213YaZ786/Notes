package com.yaz.notes.ui.notes

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.yaz.notes.NotesSurface
import com.yaz.notes.model.AppSettings
import com.yaz.notes.model.DockItem
import com.yaz.notes.model.ThemeMode
import com.yaz.notes.ui.component.LocalLeftHanded
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * A dock button held and dragged one place lands there, left to right, in Arabic and left-handed, and the order
 * saved is the same list. The drag written with Compose's touch injection (down, advanceEventTime, moveBy, up), as
 * NoteHoldTest's sweep
 * https://developer.android.com/develop/ui/compose/testing/apis
 */
@RunWith(AndroidJUnit4::class)
@Config(application = android.app.Application::class, sdk = [36], qualifiers = "w411dp-h914dp-420dpi")
class NoteDockTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var saved: List<DockItem>? = null

    // "Notes", first of the four, held and dragged most of a slot towards [way]: one place down the list.
    private fun drag(way: Float, direction: LayoutDirection, leftHanded: Boolean) {
        compose.setContent {
            NotesSurface(AppSettings(themeMode = ThemeMode.LIGHT), dynamicColor = false) {
                CompositionLocalProvider(LocalLayoutDirection provides direction, LocalLeftHanded provides leftHanded) {
                    NoteDock(
                        order = listOf(DockItem.HOME, DockItem.LAYOUT, DockItem.LIST, DockItem.NOTE),
                        columns = 2,
                        selected = DockItem.HOME,
                        onAction = {},
                        onReorder = { saved = it },
                    )
                }
            }
        }
        compose.onNodeWithContentDescription("Notes").performTouchInput {
            down(center)
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100)
            moveBy(Offset(way * width * 0.75f, 0f))
            up()
        }
        compose.waitForIdle()
        assertEquals(listOf(DockItem.LAYOUT, DockItem.HOME, DockItem.LIST, DockItem.NOTE), saved)
    }

    @Test
    fun leftToRight() = drag(1f, LayoutDirection.Ltr, leftHanded = false)

    @Test
    fun arabic() = drag(-1f, LayoutDirection.Rtl, leftHanded = false)

    @Test
    fun leftHanded() = drag(-1f, LayoutDirection.Ltr, leftHanded = true)
}
