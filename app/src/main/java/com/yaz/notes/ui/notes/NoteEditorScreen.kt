package com.yaz.notes.ui.notes

import androidx.compose.foundation.background
import com.yaz.notes.ui.component.FloatingSurface
import com.yaz.notes.ui.glass.LocalGlass
import com.yaz.notes.ui.glass.glassZone
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.border
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldDecorator
import androidx.compose.foundation.text.input.TextFieldState
import com.yaz.notes.ui.component.GlassCheck
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.yaz.notes.AppGraph
import com.yaz.notes.R
import com.yaz.notes.diagnostics.Diagnostics
import com.yaz.notes.model.Attachment
import com.yaz.notes.model.AttachmentKind
import com.yaz.notes.model.ListItem
import com.yaz.notes.model.Note
import com.yaz.notes.model.NoteColor
import com.yaz.notes.model.NoteStyle
import com.yaz.notes.model.NoteTimestamp
import com.yaz.notes.model.NoteTimestamps
import com.yaz.notes.model.NoteType
import com.yaz.notes.model.TextSpan
import com.yaz.notes.model.TextSpans
import com.yaz.notes.ui.media.ImageLoader
import com.yaz.notes.ui.component.ZoneSurface
import com.yaz.notes.ui.theme.noteContainerColor
import com.yaz.notes.ui.theme.noteContentColor
import com.yaz.notes.ui.theme.zone
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * One note, open.
 *
 * Nothing typed here is ever only in memory for long. The note is written
 * a second after the last keystroke, again the moment the app goes to the
 * background, and again when the screen is left, by the arrow or by the back
 * gesture. Losing a note because the system reclaimed the app is the thing
 * this screen exists to prevent.
 */
// ExperimentalFoundationApi for TextFieldState.undoState (androidx text/input/TextFieldState.kt).
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun NoteEditorScreen(
    noteId: Long,
    newType: NoteType,
    timestamp: NoteTimestamp,
    onClose: () -> Unit,
    // Where the note comes from: the app's encrypted database; a screenshot test hands in one over fixed notes.
    repository: com.yaz.notes.data.NoteRepository = AppGraph.notes,
) {
    var loaded by remember(noteId) { mutableStateOf(noteId == 0L) }
    var original by remember(noteId) { mutableStateOf(Note(type = newType)) }

    var title by remember(noteId) { mutableStateOf("") }
    // The body state carries its selection, because styling applies to whatever is
    // selected and the field is the only place that knows. State-based text field:
    // https://developer.android.com/develop/ui/compose/text/migrate-state-based
    // (androidx compose foundation text/input/TextFieldState.kt)
    val bodyState = remember(noteId) { TextFieldState() }
    var spans by remember(noteId) { mutableStateOf(emptyList<TextSpan>()) }
    // A style asked for with nothing selected, waiting for the next
    // characters. -1 means nothing is waiting.
    var pending by remember(noteId) { mutableStateOf(-1) }

    // Spans follow the text in the same edit, as the field commits it.
    // Port of androidx text/input/InputTransformation.kt (originalText against
    // asCharSequence() in TextFieldBuffer), replacing the old onValueChange that
    // compared the previous and the next TextFieldValue.
    // https://android.googlesource.com/platform/frameworks/support/+/refs/heads/androidx-main/compose/foundation/foundation/src/commonMain/kotlin/androidx/compose/foundation/text/input/InputTransformation.kt
    // Edits made in code (loading the note) do not pass through it.
    val spansFollowText = remember(noteId) {
        InputTransformation {
            val before = originalText
            val after = asCharSequence()
            if (!before.contentEquals(after)) {
                spans = TextSpans.afterEdit(spans, before.toString(), after.toString(), pending)
                pending = -1
            }
        }
    }

    // Moving the cursor drops a style that was asked for and never used: a
    // selection change with the text unchanged, the old onValueChange's second
    // branch. snapshotFlow on the state's text and selection
    // (https://developer.android.com/develop/ui/compose/state#snapshotflow).
    LaunchedEffect(bodyState) {
        var lastText: CharSequence = bodyState.text
        var lastSelection = bodyState.selection
        snapshotFlow { bodyState.text to bodyState.selection }.collect { (text, selection) ->
            if (selection != lastSelection && text.contentEquals(lastText)) pending = -1
            lastText = text
            lastSelection = selection
        }
    }
    // The creation date is the note's own, editable in place. While the
    // field has the focus it holds whatever is being typed, which is often
    // not a date yet, so the moment itself only moves when the text parses.
    // A new note is dated the moment it is opened, so the date zone is never
    // empty and the note never starts flush against the top of the screen.
    var createdAt by remember(noteId) {
        mutableStateOf(if (noteId == 0L) System.currentTimeMillis() else 0L)
    }
    var dateText by remember(noteId) { mutableStateOf("") }
    var editingDate by remember(noteId) { mutableStateOf(false) }
    var color by remember(noteId) { mutableStateOf(NoteColor.DEFAULT) }
    var pinned by remember(noteId) { mutableStateOf(false) }
    var type by remember(noteId) { mutableStateOf(newType) }
    val items = remember(noteId) { mutableListOf<ListItem>().toMutableStateList() }
    var showColors by remember { mutableStateOf(false) }
    var showStyles by remember { mutableStateOf(false) }
    var showExport by remember { mutableStateOf(false) }
    val attachments = remember(noteId) { mutableListOf<Attachment>().toMutableStateList() }
    // The identifier the note ends up with. A picture cannot be attached to
    // a note that does not exist yet, so adding one saves it first.
    var savedId by remember(noteId) { mutableStateOf(noteId) }
    // What is already on disk, identifier stripped, so an autosave that would
    // rewrite the same thing is skipped.
    var lastWritten by remember(noteId) { mutableStateOf<Note?>(null) }
    val saveLock = remember(noteId) { Mutex() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    LaunchedEffect(noteId) {
        if (noteId != 0L) {
            val note = repository.getNote(noteId)
            if (note != null) {
                original = note
                title = note.title
                // The text goes in with the cursor at 0, as TextFieldValue(note.body) did.
                // TextFieldState.edit is a code edit: it bypasses the InputTransformation,
                // so the load is not a user edit. Undo history cleared so undo cannot
                // return to the empty field (androidx text/input/TextFieldState.kt, UndoState).
                bodyState.edit {
                    replace(0, length, note.body)
                    placeCursorBeforeCharAt(0)
                }
                bodyState.undoState.clearHistory()
                spans = note.spans
                color = note.color
                createdAt = note.createdAt
                pinned = note.pinned
                type = note.type
                items.clear()
                items.addAll(note.items)
                attachments.clear()
                attachments.addAll(note.attachments)
                savedId = note.id
                lastWritten = note.copy(id = 0L)
            }
            loaded = true
        }
    }

    // Read at the moment the screen leaves, never a stale copy.
    val current = rememberUpdatedState(
        Note(
            id = savedId,
            type = type,
            folder = original.folder,
            color = color,
            title = title,
            body = bodyState.text.toString(),
            spans = spans,
            items = items.toList(),
            labels = original.labels,
            attachments = attachments.toList(),
            reminders = original.reminders,
            pinned = pinned,
            createdAt = createdAt,
            modifiedAt = original.modifiedAt,
            deletedAt = original.deletedAt,
        ),
    )

    // Every write goes through this one function, under a lock. Without the
    // lock, two writes that overlap while the note still has no identifier
    // would each insert a row, and one note would become two.
    suspend fun store(note: Note) {
        saveLock.withLock {
            // A note opened and left as it was keeps its date and its place in
            // the list: written only when modified, as NotallyX's
            // EditActivity.checkSave (isModified) does (github.com/Crustack/NotallyX).
            if (note.copy(id = 0L) == lastWritten) return@withLock
            val target = if (savedId != 0L) note.copy(id = savedId) else note
            val id = repository.save(target)
            if (id > 0) {
                savedId = id
                lastWritten = target.copy(id = 0L)
            }
        }
    }

    fun save() {
        val note = current.value
        // appScope, not the screen's scope: the write must finish even though
        // the screen is already gone.
        AppGraph.appScope.launch { store(note) }
    }

    fun leave() {
        save()
        onClose()
    }

    // The back gesture used to be handled one level up, where it changed the
    // screen without writing anything. That is how a note was lost.
    BackHandler { leave() }

    // A pause of about a second after the last change is enough. It keeps the
    // database quiet while someone types and still means a sudden kill costs
    // a second of text rather than the whole note.
    LaunchedEffect(noteId, loaded) {
        if (!loaded) return@LaunchedEffect
        snapshotFlow { current.value }
            .distinctUntilChanged()
            .collectLatest { note ->
                if (note.copy(id = 0L) == lastWritten) return@collectLatest
                delay(AUTOSAVE_DELAY_MS)
                store(note)
            }
    }

    // Leaving the app is the case that has to work. onStop calls this back,
    // on a scope that outlives the screen, so the note is on disk before the
    // system is free to kill the process.
    DisposableEffect(noteId) {
        AppGraph.onPendingWrite { store(current.value) }
        onDispose { AppGraph.onPendingWrite(null) }
    }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                try {
                    // The note must exist before a file can point at it.
                    if (savedId == 0L) {
                        val id = repository.save(current.value, force = true)
                        if (id > 0) savedId = id
                    }
                    if (savedId == 0L) return@launch
                    val stored = context.contentResolver.openInputStream(uri)?.use { input ->
                        AppGraph.attachments.write(input)
                    } ?: return@launch
                    val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
                    val attachment = Attachment(
                        kind = AttachmentKind.IMAGE,
                        fileName = stored,
                        mimeType = mime,
                        sizeBytes = AppGraph.attachments.sizeOf(stored),
                        createdAt = System.currentTimeMillis(),
                    )
                    val rowId = repository.addAttachment(savedId, attachment, attachments.size)
                    attachments.add(attachment.copy(id = rowId))
                } catch (cancel: CancellationException) {
                    // Leaving the screen cancels the coroutine, and
                    // CancellationException is an Exception. Caught below it would
                    // be reported as a failure and would break the cancellation.
                    throw cancel
                } catch (e: Exception) {
                    Diagnostics.log.error("media", "adding a picture", e)
                    Toast.makeText(context, R.string.attachment_failed, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    fun removeAttachment(attachment: Attachment) {
        attachments.remove(attachment)
        scope.launch {
            val file = repository.removeAttachment(attachment.id) ?: return@launch
            ImageLoader.forget(file)
            AppGraph.attachments.delete(file)
        }
    }

    val background by animateColorAsState(
        targetValue = noteContainerColor(color),
        // A colour is an effect: Material 3 Expressive's default effects spring (MotionScheme).
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "note background",
    )

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        // The page behind is plain. The note's colour belongs to the zones,
        // the way it belongs to a card on the wall rather than to the wall.
        containerColor = Color.Transparent,
        // safeDrawing so the keyboard counts as an edge. Everything that is
        // reached by hand lives at the bottom of this screen, so it has to
        // ride above the keyboard rather than under it.
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { insets ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(insets)
                .padding(horizontal = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // The date sits above everything, centred, and the note starts
            // right under it.
            EditorZone(background) {
                DateField(
                    // The editor always shows a date. When the settings ask
                    // for no date on the cards, that choice is about the
                    // wall, and the plain form is used here instead.
                    shown = stampText(at = createdAt, format = timestamp)
                        ?: NoteTimestamps.editable(
                            at = if (createdAt > 0) createdAt else System.currentTimeMillis(),
                            zone = ZoneId.systemDefault(),
                            locale = context.resources.configuration.locales[0],
                        ),
                    editing = editingDate,
                    text = dateText,
                    onFocus = { focused ->
                        editingDate = focused
                        dateText = if (focused) {
                            NoteTimestamps.editable(
                                at = if (createdAt > 0) createdAt else System.currentTimeMillis(),
                                zone = ZoneId.systemDefault(),
                                locale = context.resources.configuration.locales[0],
                            )
                        } else {
                            ""
                        }
                    },
                    onTextChange = { typed ->
                        dateText = typed
                        val moment = NoteTimestamps.parse(
                            text = typed,
                            fallback = if (createdAt > 0) createdAt else System.currentTimeMillis(),
                            zone = ZoneId.systemDefault(),
                        )
                        if (moment != null) createdAt = moment
                    },
                )
            }
            AttachmentStrip(attachments = attachments, onRemove = { removeAttachment(it) })
            if (!loaded) Spacer(modifier = Modifier.weight(1f))
            // A box, not a row: the zone runs the full width and the style
            // buttons float over it, so the band does not stop short of
            // them the way it did when they sat beside it.
            if (loaded) Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                when (type) {
                    NoteType.NOTE -> EditorZone(
                        color = background,
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        // The field fills the zone and scrolls inside itself, keeping
                        // the cursor in view (androidx text/input/internal/
                        // TextFieldCoreModifier.kt, updateScrollState): no outer scroll.
                        StyledEditorField(
                            state = bodyState,
                            spans = { spans },
                            inputTransformation = spansFollowText,
                            placeholder = stringResource(R.string.editor_body),
                            style = MaterialTheme.typography.bodyLarge,
                            // The whole width: the styles left for the dock's Aa.
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    NoteType.LIST -> EditorZone(
                        color = background,
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        Checklist(items = items, modifier = Modifier.fillMaxSize())
                    }
                }
            }

            // Everything below here is within reach of one thumb, which is
            // the point of the layout: the styles, the colours, the title and
            // the actions all sit under the text rather than above it. The
            // styles unfold from the dock's Aa, as Apple Notes' Aa and Google
            // Keep's formatting button do, so the note keeps its whole width.
            if (type == NoteType.NOTE && showStyles) Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                    // The mask is worked out here rather than inside
                    // the bar. Handing the bar a function that reads
                    // state means the bar's own parameters never change,
                    // so Compose skips it and the buttons never light up.
                    val selection = bodyState.selection
                    val activeStyles = if (selection.collapsed) {
                        if (pending >= 0) {
                            pending
                        } else {
                            TextSpans.maskBefore(spans, bodyState.text.length, selection.start)
                        }
                    } else {
                        var mask = 0
                        for (kind in STYLE_BUTTONS) {
                            val covered = TextSpans.covers(
                                spans,
                                bodyState.text.length,
                                selection.start,
                                selection.end,
                                kind,
                            )
                            if (covered) mask = mask or kind.bit
                        }
                        mask
                    }
                    StyleBar(
                        active = activeStyles,
                        onToggle = { kind ->
                            val at = bodyState.selection
                            if (at.collapsed) {
                                val base = if (pending >= 0) {
                                    pending
                                } else {
                                    TextSpans.maskBefore(spans, bodyState.text.length, at.start)
                                }
                                pending = base xor kind.bit
                            } else {
                                spans = TextSpans.toggle(
                                    spans,
                                    bodyState.text.length,
                                    at.start,
                                    at.end,
                                    kind,
                                )
                            }
                        },
                        // TextFormattingAdapter's clearFormat: every style off the selection, then the toggles read
                        // again. At a cursor NotallyX has nothing to clear and what is typed next is plain (its spans
                        // stop at their end); Notes carries the style on, so the next characters are armed plain.
                        onClearFormat = {
                            val at = bodyState.selection
                            if (at.collapsed) {
                                pending = 0
                            } else {
                                spans = clearFormatting(spans, bodyState.text.length, at.start, at.end)
                            }
                        },
                    )
            }
            if (showColors) {
                ColorRow(selected = color, onSelect = { color = it })
            }
            EditorZone(background) {
                EditorField(
                    value = title,
                    onValueChange = { title = it },
                    placeholder = stringResource(R.string.editor_title),
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                    ),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    minHeight = 40.dp,
                )
            }
            EditorDock(
                pinned = pinned,
                colorsOpen = showColors,
                stylesOpen = if (type == NoteType.NOTE) showStyles else null,
                onStyles = { showStyles = !showStyles },
                onBack = { leave() },
                onPin = { pinned = !pinned },
                onImage = {
                    picker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                    )
                },
                onExport = { showExport = true },
                onColors = { showColors = !showColors },
                onArchive = {
                    val note = current.value
                    AppGraph.appScope.launch {
                        store(note)
                        if (savedId > 0) repository.archive(listOf(savedId))
                    }
                    onClose()
                },
                onTrash = {
                    val note = current.value
                    AppGraph.appScope.launch {
                        store(note)
                        if (savedId > 0) repository.moveToTrash(listOf(savedId))
                    }
                    onClose()
                },
            )
        }
    }

    // The note as it stands, saved or not. Exporting what is on screen is
    // what someone means by exporting this note.
    ExportControl(
        visible = showExport,
        notes = { listOf(current.value) },
        onDismiss = { showExport = false },
    )
}

/**
 * The actions, in one pill at the bottom, the same shape as the dock on the
 * wall of notes.
 *
 * They used to be a row of icons in the top bar, which on a tall phone is
 * the one place a thumb cannot reach. Buttons shrink rather than overflow
 * when there are more of them than a narrow screen has room for, the same
 * rule the selection pill follows.
 */
@Composable
private fun EditorDock(
    pinned: Boolean,
    colorsOpen: Boolean,
    /** Null for a list, which has no styles. */
    stylesOpen: Boolean?,
    onStyles: () -> Unit,
    onBack: () -> Unit,
    onPin: () -> Unit,
    onImage: () -> Unit,
    onExport: () -> Unit,
    onColors: () -> Unit,
    onArchive: () -> Unit,
    onTrash: () -> Unit,
) {
    val actions = listOfNotNull(
        DockAction(R.drawable.ic_back, R.string.action_back, false, onBack),
        DockAction(
            if (pinned) R.drawable.ic_pin else R.drawable.ic_pin_off,
            R.string.action_pin,
            pinned,
            onPin,
        ),
        DockAction(R.drawable.ic_add, R.string.attachment_add, false, onImage),
        // In the middle of the dock: Aa unfolds the styles above the title.
        stylesOpen?.let { open -> DockAction(R.drawable.ic_text_format, R.string.action_styles, open, onStyles, keepFocus = true) },
        DockAction(R.drawable.ic_palette, R.string.action_color, colorsOpen, onColors),
        DockAction(R.drawable.ic_export, R.string.action_export, false, onExport),
        DockAction(R.drawable.ic_archive, R.string.action_archive, false, onArchive),
        DockAction(R.drawable.ic_delete, R.string.action_delete, false, onTrash),
    )
    BoxWithConstraints(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        val slot = ((maxWidth - 36.dp) / actions.size).coerceIn(38.dp, 50.dp)
        FloatingSurface {
            Row(
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                for (action in actions) {
                    DockButton(action, slot)
                }
            }
        }
    }
}

private data class DockAction(
    val icon: Int,
    val label: Int,
    val on: Boolean,
    val onClick: () -> Unit,
    /** Touched without taking the focus, so a selection in the note stays as it is. */
    val keepFocus: Boolean = false,
)

@Composable
private fun DockButton(action: DockAction, slot: androidx.compose.ui.unit.Dp) {
    val haptics = LocalHapticFeedback.current
    Box(
        modifier = Modifier.size(slot),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = CircleShape,
            color = if (action.on) {
                LocalGlass.current?.accentTint ?: MaterialTheme.colorScheme.secondaryContainer
            } else {
                Color.Transparent
            },
            contentColor = if (action.on) {
                MaterialTheme.colorScheme.onSecondaryContainer
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier
                .size(slot - 4.dp)
                .then(
                    // The same raw tap as the style buttons (see StyleBar), named for TalkBack.
                    if (action.keepFocus) Modifier.pointerInput(action.icon) {
                        detectTapGestures {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            action.onClick()
                        }
                    } else Modifier.clickable {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        action.onClick()
                    },
                ),
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                Icon(
                    painter = painterResource(action.icon),
                    contentDescription = stringResource(action.label),
                )
            }
        }
    }
}

/**
 * The styles, in one line above the title, shown while the dock's Aa is on: NotallyX's formatting toggles in its
 * order, Link, Bold, Italic, Strikethrough, Monospace (its code icon) and Clear formatting, each with NotallyX's icon
 * and named for TalkBack by its title.
 * https://raw.githubusercontent.com/PhilKes/NotallyX/main/app/src/main/java/com/philkes/notallyx/presentation/view/note/TextFormattingAdapter.kt#TextFormattingAdapter
 * The bar itself is Notes' own, its letters given way to those toggles, its raw tap kept:
 * https://raw.githubusercontent.com/213YaZ786/Notes/main/app/src/main/java/com/yaz/notes/ui/notes/NoteEditorScreen.kt#StyleBar
 * A toggle on is the kit's chosen zone (ZoneSurface's accent over the glass, secondaryContainer without it), off a
 * plain zone; Clear formatting is never on. Pressed with text selected a toggle styles the selection, or takes the
 * style off when the whole selection carries it (the adapter's checked branch, clearFormatting of that type); pressed
 * with nothing selected it arms the style for whatever is typed next. Link makes the selected words a link: Notes'
 * link span keeps no address of its own (TextSpan.link), the words are the link.
 * For TalkBack each toggle is a checkbox with its state and a click action, as Compose's Modifier.toggleable gives
 * them, on semantics alone, so the raw tap below still asks for no focus:
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/foundation/foundation/src/commonMain/kotlin/androidx/compose/foundation/selection/Toggleable.kt#L336-L337
 * not ported: updateTextFormattingToggles (the states are read again from the spans at every change, above)
 * not ported: showAddLinkDialog, showEditDialog (no address to ask or edit: the words are the link)
 * not ported: notifyItemChanged (Compose redraws a toggle whose state changed)
 * not ported: applyAdditionalSemantics (the node's hook: its toggleableState line is in the semantics block below)
 */
@Composable
private fun StyleBar(
    active: Int,
    onToggle: (NoteStyle) -> Unit,
    onClearFormat: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    // One line, unfolded from the dock's Aa, centred above the title. On a window too narrow for the six toggles the
    // line breaks into balanced rows (3 + 3, never 5 + 1), counted as BalancedFlow's perRowFor counts its tiles,
    // https://raw.githubusercontent.com/213YaZ786/Notes/main/app/src/main/java/com/yaz/notes/ui/component/BalancedFlow.kt#L86-L90
    // in Compose's FlowRow (https://developer.android.com/develop/ui/compose/layouts/flow).
    BoxWithConstraints(modifier = modifier) {
        val gap = 8.dp
        val available = maxWidth
        fun perRowFor(width: Dp): Int {
            val fit = ((available + gap) / (width + gap)).toInt().coerceIn(1, TOGGLES.size)
            val lines = (TOGGLES.size + fit - 1) / fit
            return (TOGGLES.size + lines - 1) / lines
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(gap, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(gap),
            maxItemsInEachRow = perRowFor(48.dp),
        ) {
            for (toggle in TOGGLES) {
                val style = toggle.style
                val checked = style != null && active and style.bit != 0
                val title = stringResource(toggle.titleResId)
                val onToggleNow = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    if (style != null) onToggle(style) else onClearFormat()
                }
                ZoneSurface(
                    shape = CircleShape,
                    color = if (checked) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.zone,
                    accent = checked,
                    modifier = Modifier
                        // fixed size: Material's 48 dp touch target, one icon inside and no text
                        .size(48.dp)
                        .semantics(mergeDescendants = true) {
                            role = if (style != null) Role.Checkbox else Role.Button
                            if (style != null) toggleableState = ToggleableState(checked)
                            onClick {
                                onToggleNow()
                                true
                            }
                        }
                        // Not clickable: a clickable takes the focus, the text
                        // field loses it, and a selection that is no longer
                        // focused collapses to a cursor. The button then had
                        // nothing to style. A raw tap detector asks for no
                        // focus, so the selection stays exactly as it was.
                        .pointerInput(toggle) {
                            detectTapGestures { onToggleNow() }
                        },
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                        Icon(painter = painterResource(toggle.drawable), contentDescription = title)
                    }
                }
            }
        }
    }
}

/**
 * NotallyX's Toggle: its title for TalkBack and its icon, with the Notes style it turns on and off (none for Clear
 * formatting). Its checked and onToggle are the bar's: the state read from the spans, the handlers passed in.
 * https://raw.githubusercontent.com/PhilKes/NotallyX/main/app/src/main/java/com/philkes/notallyx/presentation/view/note/ToggleAdapter.kt#Toggle
 * The styles are Notes' own (NoteStyle and TextSpan's flags):
 * https://raw.githubusercontent.com/213YaZ786/Notes/main/app/src/main/java/com/yaz/notes/model/TextSpans.kt#NoteStyle
 */
private data class Toggle(
    @StringRes val titleResId: Int,
    @DrawableRes val drawable: Int,
    val style: NoteStyle?,
)

// TextFormattingAdapter's toggles, in its init's order: link, bold, italic, strikethrough, monospace, clearFormat.
private val TOGGLES = listOf(
    Toggle(R.string.link, R.drawable.ic_link, NoteStyle.LINK),
    Toggle(R.string.bold, R.drawable.ic_format_bold, NoteStyle.BOLD),
    Toggle(R.string.italic, R.drawable.ic_format_italic, NoteStyle.ITALIC),
    Toggle(R.string.strikethrough, R.drawable.ic_format_strikethrough, NoteStyle.STRIKETHROUGH),
    Toggle(R.string.monospace, R.drawable.ic_code, NoteStyle.MONOSPACE),
    Toggle(R.string.clear_formatting, R.drawable.ic_format_clear, null),
)

// The styles the toggles carry, in the bar's order: the mask of a selection is read over these.
val STYLE_BUTTONS = TOGGLES.mapNotNull { it.style }

/**
 * NotallyX's clearFormatting on Notes' spans: every style taken off the selected characters ([type] null), or that
 * one style. Its removeSelectionFromSpans becomes the selection's masks cleared, in TextSpans.toggle's steps (the
 * range clamped, the spans exploded into one mask per character, the masks changed, then imploded).
 * https://raw.githubusercontent.com/PhilKes/NotallyX/main/app/src/main/java/com/philkes/notallyx/presentation/view/misc/StylableEditTextWithHistory.kt#clearFormatting
 * https://raw.githubusercontent.com/213YaZ786/Notes/main/app/src/main/java/com/yaz/notes/model/TextSpans.kt#toggle
 * not ported: changeTextWithHistory (the spans are not in the field's undo, which holds the text alone)
 * not ported: toggle (its steps only: the selection's masks are cleared, never set)
 */
private fun clearFormatting(
    spans: List<TextSpan>,
    length: Int,
    start: Int,
    end: Int,
    type: NoteStyle? = null,
): List<TextSpan> {
    val from = minOf(start, end).coerceIn(0, length)
    val to = maxOf(start, end).coerceIn(0, length)
    val masks = TextSpans.explode(spans, length)
    var i = from
    while (i < to) {
        masks[i] = if (type == null) 0 else masks[i] and type.bit.inv()
        i++
    }
    return TextSpans.implode(masks)
}

/**
 * The body field. Same as [EditorField] but carrying a selection and the
 * styles, which the plain one does not need.
 *
 * State-based BasicTextField (androidx compose foundation text/BasicTextField.kt,
 * https://developer.android.com/develop/ui/compose/text/migrate-state-based): it
 * scrolls inside itself and keeps the cursor in view when it moves and when the
 * field is resized, the keyboard opening (text/input/internal/TextFieldCoreModifier.kt,
 * updateScrollState). The legacy field brought the stale cursor into view on focus,
 * which scrolled an outer verticalScroll to the top before the tap placed the cursor
 * (text/CoreTextField.kt, focus handler). [spans] is read when the text is drawn, not
 * handed down as a value, so the styles follow the text in the same frame.
 */
@Composable
private fun StyledEditorField(
    state: TextFieldState,
    spans: () -> List<TextSpan>,
    inputTransformation: InputTransformation,
    placeholder: String,
    style: androidx.compose.ui.text.TextStyle,
    modifier: Modifier = Modifier,
) {
    // Links, text, cursor and placeholder take the zone's text colour (EditorZone), the one that stands out
    // from the note's ground.
    val font = androidx.compose.material3.LocalContentColor.current
    val linkColor by rememberUpdatedState(font)
    val spansNow by rememberUpdatedState(spans)
    // One object for the field's life: BasicTextField rebuilds its transformed state when the
    // OutputTransformation changes. It reads the snapshot state above and the spans, so it
    // reruns by itself when they change.
    // Port of androidx text/input/OutputTransformation.kt (TextFieldBuffer.addStyle) and
    // the BasicTextFieldAnnotatedOutputTransformationSample:
    // https://android.googlesource.com/platform/frameworks/support/+/refs/heads/androidx-main/compose/foundation/foundation/src/commonMain/kotlin/androidx/compose/foundation/text/input/OutputTransformation.kt
    // not ported: transformOutput (the interface's one method, which the OutputTransformation lambda below implements).
    // Replaces SpanTransformation (a VisualTransformation of the legacy field); the ranges
    // come from StyledText.kt's annotate and are clamped to the buffer.
    val outputTransformation = remember {
        OutputTransformation {
            val drawn = annotate(asCharSequence().toString(), spansNow(), linkColor)
            for (run in drawn.spanStyles) {
                val start = run.start.coerceIn(0, length)
                val end = run.end.coerceIn(0, length)
                if (start < end) addStyle(run.item, start, end)
            }
        }
    }
    BasicTextField(
        state = state,
        modifier = modifier,
        inputTransformation = inputTransformation,
        textStyle = style.copy(color = font),
        cursorBrush = SolidColor(font),
        outputTransformation = outputTransformation,
        // The decorator takes the padding and the placeholder (BasicTextField decorator,
        // https://developer.android.com/develop/ui/compose/text/user-input). Min constraints
        // pass down so the inner field fills the zone, even for an empty note: writing
        // starts wherever the finger lands.
        // not ported: alities, ality, ally, s_1 (words and anchors of the guide's page, no code of it is left out).
        decorator = TextFieldDecorator { innerTextField ->
            Box(
                modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp),
                propagateMinConstraints = true,
            ) {
                if (state.text.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = style,
                        color = font,
                    )
                }
                innerTextField()
            }
        },
    )
}

@Composable
private fun EditorField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    style: androidx.compose.ui.text.TextStyle,
    modifier: Modifier = Modifier,
    minHeight: Dp = 0.dp,
) {
    // A field is only as tall as its text, so an empty note left most of its
    // zone dead to the touch. A minimum height makes the whole zone the field,
    // and the decoration box keeps the text and its placeholder in the middle
    // of that height (BasicTextField decorationBox,
    // https://developer.android.com/develop/ui/compose/text/user-input).
    //
    // The placeholder leaves the field once it is focused, so the cursor never sits over it: Material 3's
    // rule, the in-field label is shown only while the field is empty and not focused (CommonDecorationBox's
    // isFocused, interactionSource.collectIsFocusedAsState()),
    // https://android.googlesource.com/platform/frameworks/support/+/refs/heads/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/internal/TextFieldImpl.kt#CommonDecorationBox
    // not ported: CommonDecorationBox (its label, prefix, suffix, icons and supporting text; only its focused
    // placeholder rule is taken, the field draws its own plain decoration).
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val font = androidx.compose.material3.LocalContentColor.current
    // The text wraps between words and is never cut; its one word too long for the line shrinks, last, never
    // under 14 sp, as the wall's titles (WrappedName in NoteCard.kt, the kit's rememberGroupLabelSize).
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val size = com.yaz.notes.ui.component.rememberGroupLabelSize(listOf(value.ifEmpty { placeholder }), style, maxWidth)
        val lineHeight = if (style.lineHeight.isSp && style.fontSize.isSp && size.isSp) style.lineHeight * (size.value / style.fontSize.value) else style.lineHeight
        val sized = style.copy(fontSize = size, lineHeight = lineHeight)
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            textStyle = sized.copy(color = font),
            cursorBrush = SolidColor(font),
            modifier = Modifier.fillMaxWidth(),
            interactionSource = interactionSource,
            decorationBox = { inner ->
                Box(
                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = minHeight),
                    // The inner field is as wide as its text: a centred style is centred by the box.
                    contentAlignment = if (style.textAlign == TextAlign.Center) Alignment.Center else Alignment.CenterStart,
                ) {
                    if (value.isEmpty() && !focused) {
                        Text(
                            text = placeholder,
                            style = sized,
                            color = font,
                            // Full width, so an alignment carried by the style reaches
                            // the placeholder as well as the text.
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    inner()
                }
            },
        )
    }
}

/**
 * One of the three areas of the editor: the date, the note itself, the
 * title. Same rounded container as a card on the wall, and it carries the
 * note's colour, which is why the page behind them is plain. Its words take
 * the theme's text colour that stands out from the ground it really paints
 * (getContrastFontColor in NoteCard.kt, from NotallyX's).
 */
@Composable
private fun EditorZone(
    color: Color,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val glass = LocalGlass.current
    val shape = RoundedCornerShape(22.dp)
    val plain = color == MaterialTheme.colorScheme.surfaceContainerLow
    // In glass the zone is clear glass, washed with the note's colour when
    // it has one, like its card on the wall.
    val pane = when {
        glass == null -> modifier
        plain -> modifier.glassZone(shape, glass)
        else -> modifier.glassZone(shape, glass).background(color.copy(alpha = NOTE_WASH), shape)
    }
    val font = getContrastFontColor(noteGround(color, plain = plain, look = glass), MaterialTheme.colorScheme)
    Surface(
        modifier = pane.fillMaxWidth(),
        shape = shape,
        color = if (glass == null) color else Color.Transparent,
        contentColor = font,
    ) {
        content()
    }
}

/**
 * The creation date, centred at the top of the note.
 *
 * Resting, it shows the date in whatever format the settings ask for.
 * Touched, it swaps to a plain day, month and year, because two of those
 * formats cannot be read back from their own text. Typing a real date moves
 * the note's date. Typing anything else changes nothing, which is what has
 * to happen while a date is still half typed.
 */
@Composable
private fun DateField(
    shown: String?,
    editing: Boolean,
    text: String,
    onFocus: (Boolean) -> Unit,
    onTextChange: (String) -> Unit,
) {
    if (shown == null && !editing) return
    val font = androidx.compose.material3.LocalContentColor.current
    val value = if (editing) text else shown.orEmpty()
    // The same size as the title. The two read as a pair at the two
    // ends of the note.
    val style = MaterialTheme.typography.titleLarge.copy(textAlign = TextAlign.Center)
    // A date is never cut: it wraps on as many lines as it needs, its one word too long for the line shrinking
    // last, never under 14 sp (the kit's rememberGroupLabelSize, as the wall's dates). A line break typed or
    // pasted is dropped, so the date stays one piece of text the parser reads.
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        val size = com.yaz.notes.ui.component.rememberGroupLabelSize(listOf(value), style, maxWidth)
        val lineHeight = if (style.lineHeight.isSp && style.fontSize.isSp && size.isSp) style.lineHeight * (size.value / style.fontSize.value) else style.lineHeight
        BasicTextField(
            value = value,
            onValueChange = { typed -> onTextChange(typed.replace("\n", " ")) },
            textStyle = style.copy(color = font, fontSize = size, lineHeight = lineHeight),
            cursorBrush = SolidColor(font),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done),
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { state -> onFocus(state.isFocused) },
            // Centred in its height, as the title (BasicTextField decorationBox,
            // https://developer.android.com/develop/ui/compose/text/user-input).
            // not ported: alities, ality, ally, s_1 (words and anchors of the guide's page, no code of it is left out).
            decorationBox = { inner ->
                Box(
                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 40.dp),
                    contentAlignment = Alignment.Center,
                ) { inner() }
            },
        )
    }
}

@Composable
private fun Checklist(items: SnapshotStateList<ListItem>, modifier: Modifier = Modifier) {
    // The boxes take the zone's text colour (EditorZone) and their tick the theme colour that stands out from it.
    val font = androidx.compose.material3.LocalContentColor.current
    val tick = getContrastFontColor(font, MaterialTheme.colorScheme)
    LazyColumn(modifier = modifier.fillMaxWidth()) {
        items(items.size) { index ->
            val item = items[index]
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // The kit's GlassCheck draws its box in the scheme's primary and onSurfaceVariant and its tick in
                // onPrimary (Material's Checkbox defaults, glass off): a nested MaterialTheme gives it the zone's text
                // colour and the tick colour as Checkbox's colors did.
                // https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/MaterialTheme.kt#MaterialTheme
                MaterialTheme(colorScheme = MaterialTheme.colorScheme.copy(primary = font, onSurfaceVariant = font, onPrimary = tick)) {
                    GlassCheck(
                        checked = item.checked,
                        onCheckedChange = { checked -> items[index] = item.copy(checked = checked) },
                    )
                }
                EditorField(
                    value = item.body,
                    onValueChange = { text -> items[index] = item.copy(body = text) },
                    placeholder = stringResource(R.string.editor_item),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { items.removeAt(index) }) {
                    Icon(
                        painter = painterResource(R.drawable.ic_close),
                        contentDescription = stringResource(R.string.action_remove_item),
                    )
                }
            }
        }
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { items.add(ListItem("")) }
                    .padding(horizontal = 12.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_add),
                    contentDescription = null,
                    modifier = Modifier.padding(start = 12.dp, end = 20.dp),
                )
                Text(
                    text = stringResource(R.string.editor_add_item),
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        }
    }
}

@Composable
private fun ColorRow(selected: NoteColor, onSelect: (NoteColor) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (option in NoteColor.entries) {
            val chosen = option == selected
            val swatch = noteContainerColor(option)
            Surface(
                shape = CircleShape,
                color = swatch,
                // The check on the chosen colour stands out from that colour (getContrastFontColor in NoteCard.kt).
                contentColor = getContrastFontColor(swatch, MaterialTheme.colorScheme),
                // No ring: the chosen colour carries its check. Only the default colour, the page's own tone,
                // keeps Material's 1 dp outline (outlineVariant, as an outlined card's), or it would vanish.
                border = if (option == NoteColor.DEFAULT) {
                    BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                } else {
                    null
                },
                modifier = Modifier
                    .size(38.dp)
                    .clickable { onSelect(option) },
            ) {
                if (chosen) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                        Icon(
                            painter = painterResource(R.drawable.ic_check),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = androidx.compose.material3.LocalContentColor.current,
                        )
                    }
                }
            }
        }
    }
}

/** How long typing has to stop before the note is written. */
private const val AUTOSAVE_DELAY_MS = 1_000L
