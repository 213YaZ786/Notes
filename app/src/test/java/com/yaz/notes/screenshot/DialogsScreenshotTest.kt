package com.yaz.notes.screenshot

import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.yaz.notes.R
import com.yaz.notes.model.Attachment
import com.yaz.notes.model.AttachmentKind
import com.yaz.notes.ui.PasswordDialog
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

    @Test
    fun colour() = captureAll("dialog_colour", window = true) { ColorDialog(onDismiss = {}, onPick = {}) }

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
        AttachmentStrip(
            attachments = listOf(
                Attachment(id = 1, kind = AttachmentKind.AUDIO, fileName = "rec", mimeType = "audio/mp4", durationMs = 65_000),
            ),
            onRemove = {},
        )
    }
}
