package com.yaz.notes.screenshot

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import com.yaz.notes.ui.component.PageGutter
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.onNodeWithContentDescription
import com.yaz.notes.model.NoteColor
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.yaz.notes.R
import com.yaz.notes.model.AppSettings
import com.yaz.notes.ui.SettingsScreen
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performScrollTo
import com.yaz.notes.model.Attachment
import com.yaz.notes.model.AttachmentKind
import android.content.Intent
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import com.yaz.notes.ui.ImportFromOtherApp
import com.yaz.notes.ui.PasswordDialog
import org.junit.Assert.assertEquals
import com.yaz.notes.ui.notes.AttachmentStrip
import com.yaz.notes.ui.notes.ColorDialog
import com.yaz.notes.ui.notes.ConfirmDialog
import com.yaz.notes.ui.notes.ExportControl
import com.yaz.notes.ui.notes.LabelDialog
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Every dialog of Notes drawn by the app's own composables, on ScreenshotBase's variants (phone and tablet, by day and
 * by night, Glass effects off, 200 % text and 360 dp): the colour grid, the labels with a new label's field, the
 * confirm before deleting for good, the export formats, the backup's password (a new one, with its second field, and
 * the one of a backup), and the attachment viewer opened by a tap on a recording. A ZoneAlertDialog is a window of its
 * own, so each picture is the window's (captureScreenRoboImage), as Frontr's PostMenuScreenshotTest takes its menu.
 * https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/PostMenuScreenshotTest.kt#PostMenuScreenshotTest
 * not ported: PostMenuScreenshotTest's menu, menuFont200 and holdPost (a dialog opens without a long press)
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [36])
class DialogsScreenshotTest : ScreenshotBase() {

    // Settings' "Sort notes" tile tapped: the seven orders. As colour() below, from Frontr's PostMenuScreenshotTest
    // https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/PostMenuScreenshotTest.kt#PostMenuScreenshotTest
    // not ported: PostMenuScreenshotTest (the class above is this file's port)
    @Test
    fun sort() {
        val shelf = Shelf.empty(compose.activity.applicationContext)
        try {
            val interact = {
                // On a phone the section is folded; on a wide window another one is the page.
                if (compose.onAllNodesWithText("Sort notes").fetchSemanticsNodes().isEmpty()) {
                    compose.onAllNodesWithText("Notes").onFirst().performClick()
                    compose.waitForIdle()
                }
                compose.onAllNodesWithText("Sort notes").onFirst().performScrollTo().performClick()
                Unit
            }
            captureAll("dialogs_sort", interact = interact, window = true) {
                SettingsScreen(settings = AppSettings(), onDiagnostics = {}, repository = shelf.settings)
            }
        } finally {
            shelf.close()
        }
    }

    // Settings' "Empty the trash" tile tapped: the four delays. As sort() above, from Frontr's
    // PostMenuScreenshotTest
    // https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/PostMenuScreenshotTest.kt#PostMenuScreenshotTest
    // not ported: PostMenuScreenshotTest (the class above is this file's port)
    @Test
    fun trashDelay() {
        val shelf = Shelf.empty(compose.activity.applicationContext)
        try {
            val interact = {
                if (compose.onAllNodesWithText("Empty the trash").fetchSemanticsNodes().isEmpty()) {
                    compose.onAllNodesWithText("Notes").onFirst().performClick()
                    compose.waitForIdle()
                }
                compose.onAllNodesWithText("Empty the trash").onFirst().performScrollTo().performClick()
                Unit
            }
            captureAll("dialogs_trash_delay", interact = interact, window = true) {
                SettingsScreen(settings = AppSettings(), onDiagnostics = {}, repository = shelf.settings)
            }
        } finally {
            shelf.close()
        }
    }

    @Test
    fun colour() = captureAll("dialog_colour", window = true) { ColorDialog(selected = null, onDismiss = {}, onPick = {}) }

    // A note's own colour chosen: its check, as colour() above, from Frontr's PostMenuScreenshotTest
    // https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/PostMenuScreenshotTest.kt#PostMenuScreenshotTest
    // not ported: PostMenuScreenshotTest (the class above is this file's port)
    @Test
    fun colourChosen() = captureAll("dialog_colour_chosen", window = true) {
        ColorDialog(selected = NoteColor.MINT, onDismiss = {}, onPick = {})
    }

    // Each colour a radio button with its name, the note's own selected and no other. As Compose's tests read a
    // selectable node (https://developer.android.com/develop/ui/compose/testing/apis).
    @Test
    fun coloursAreNamedAndTheChosenOneSelected() {
        compose.activity.setContent { ColorDialog(selected = NoteColor.MINT, onDismiss = {}, onPick = {}) }
        compose.waitForIdle()
        val names = listOf("No colour", "Coral", "Orange", "Sand", "Storm", "Fog", "Sage", "Mint", "Dusk", "Flower", "Blossom", "Clay")
        for (name in names) {
            val node = compose.onNodeWithContentDescription(name)
            node.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
            if (name == "Mint") node.assertIsSelected() else node.assertIsNotSelected()
        }
    }

    // Shelf's labels, one long and one in Arabic, the note's own ticked.
    @Test
    fun labels() = captureAll("dialog_labels", window = true) {
        LabelDialog(
            labels = listOf("Family", "Ideas", "Travel", "Work", "Appointments and paperwork for the move", "عمل"),
            checked = setOf("Work", "عمل"),
            onToggle = { _, _ -> },
            onCreate = {},
            onDismiss = {},
        )
    }

    // New label tapped: the step of its own, the name field, Add this label and Back, taken as PostMenuScreenshotTest
    // takes its menu (a tap, then the window).
    // https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/PostMenuScreenshotTest.kt#PostMenuScreenshotTest
    // not ported: PostMenuScreenshotTest (the class above is this file's port), menuFont200 and holdPost (a tap here)
    @Test
    fun labelNew() = captureAll(
        "dialog_label_new",
        interact = { compose.onNodeWithText("New label").performClick() },
        window = true,
    ) {
        LabelDialog(labels = listOf("Family", "Work"), checked = setOf("Work"), onToggle = { _, _ -> }, onCreate = {}, onDismiss = {})
    }

    @Test
    fun confirmDelete() = captureAll("dialog_delete", window = true) {
        ConfirmDialog(
            title = R.string.action_delete_forever,
            message = R.string.delete_forever_message,
            onConfirm = {},
            onDismiss = {},
        )
    }

    // Where notes come from, then a text's choice of a folder or files; a row opens Android's picker for what it takes.
    // As labelNew above, from Frontr's PostMenuScreenshotTest
    // https://github.com/213YaZ786/Frontr/blob/main/app/src/test/java/com/frontr/app/screenshot/PostMenuScreenshotTest.kt#PostMenuScreenshotTest
    // not ported: PostMenuScreenshotTest (the class above is this file's port)
    @Test
    fun importNotes() = captureAll("dialog_import", window = true) {
        ImportFromOtherApp(onNotally = {}, onDismiss = {}, onLaunch = { _, _ -> })
    }

    @Test
    fun importTextFiles() = captureAll(
        "dialog_import_text",
        interact = { compose.onNodeWithText("Text or Markdown files").performClick() },
        window = true,
    ) {
        ImportFromOtherApp(onNotally = {}, onDismiss = {}, onLaunch = { _, _ -> })
    }

    @Test
    fun eachRowOfTheImportOpensItsPicker() {
        val asked = mutableListOf<String>()
        val shown = mutableIntStateOf(0)
        compose.activity.setContent {
            key(shown.intValue) {
                ImportFromOtherApp(
                    onNotally = { asked += "notally" },
                    onDismiss = { asked += "closed" },
                    onLaunch = { source, intent ->
                        asked += "$source ${intent.action} ${intent.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false)}"
                    },
                )
            }
        }
        val open = "android.intent.action.OPEN_DOCUMENT"
        for (row in listOf(listOf("Notally backup"), listOf("Google Keep (Takeout zip)"), listOf("Quillpad backup"), listOf("Text or Markdown files", "Files"), listOf("Text or Markdown files", "Folder"))) {
            for (words in row) {
                compose.waitForIdle()
                compose.onNodeWithText(words).performClick()
            }
            compose.waitForIdle()
            shown.intValue += 1
        }
        assertEquals(
            listOf("notally", "GOOGLE_KEEP $open false", "QUILLPAD $open false", "PLAIN_TEXT $open true", "PLAIN_TEXT ${open}_TREE false"),
            asked.filter { it != "closed" },
        )
        assertEquals(5, asked.count { it == "closed" })
    }

    @Test
    fun export() = captureAll("dialog_export", window = true) {
        ExportControl(visible = true, notes = { emptyList() }, onDismiss = {})
    }

    @Test
    fun passwordNew() = captureAll("dialog_password_new", window = true) {
        PasswordDialog(
            title = stringResource(R.string.backup_export),
            description = stringResource(R.string.backup_password_new),
            confirmField = true,
            onDismiss = {},
            onConfirm = {},
        )
    }

    @Test
    fun passwordEnter() = captureAll("dialog_password_enter", window = true) {
        PasswordDialog(
            title = stringResource(R.string.backup_restore),
            description = stringResource(R.string.backup_password_open),
            confirmField = false,
            onDismiss = {},
            onConfirm = {},
        )
    }

    // A recording in the editor's strip, tapped: the viewer opens with its Remove and Close. A recording, not a
    // picture: a picture is decoded by the isolated DecoderService, which a JVM test does not run.
    @Test
    fun attachment() = captureAll(
        "dialog_attachment",
        interact = { compose.onNodeWithText("Recording, 1 min 5 s").performClick() },
        window = true,
    ) {
        // At the page's gutter, as the editor's column holds it.
        Box(Modifier.padding(horizontal = PageGutter)) {
            AttachmentStrip(
                attachments = listOf(
                    Attachment(id = 1, kind = AttachmentKind.AUDIO, fileName = "rec", mimeType = "audio/mp4", durationMs = 65_000),
                ),
                onRemove = {},
            )
        }
    }
}
