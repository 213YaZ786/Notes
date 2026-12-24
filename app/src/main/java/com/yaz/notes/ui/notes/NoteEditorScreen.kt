package com.yaz.notes.ui.notes

import androidx.compose.foundation.background
import com.yaz.notes.ui.component.PageGutter
import com.yaz.notes.ui.glass.LocalGlass
import com.yaz.notes.ui.glass.glassZone
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.ui.unit.IntSize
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldDecorator
import androidx.compose.foundation.text.input.TextFieldState
import com.yaz.notes.ui.component.GlassCheck
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import com.yaz.notes.ui.component.BoldIconButton
import androidx.compose.ui.semantics.contentDescription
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.SnapshotStateList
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
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.yaz.notes.AppGraph
import com.yaz.notes.R
import com.yaz.notes.model.Attachment
import com.yaz.notes.model.ListItem
import com.yaz.notes.model.NoteColor
import com.yaz.notes.model.NoteStyle
import com.yaz.notes.model.NoteTimestamp
import com.yaz.notes.model.NoteTimestamps
import com.yaz.notes.model.NoteType
import com.yaz.notes.model.TextSpan
import com.yaz.notes.model.TextSpans
import com.yaz.notes.ui.component.ZoneSurface
import com.yaz.notes.ui.theme.noteContainerColor
import com.yaz.notes.ui.theme.noteContentColor
import com.yaz.notes.ui.theme.zone
import java.time.ZoneId
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import com.yaz.notes.crypto.AttachmentStore

/**
 * One note, open.
 *
 * Nothing typed here is ever only in memory for long. The note is written
 * a second after the last keystroke, again the moment the app goes to the
 * background, and again when the screen is left by Back. Losing a note because the system reclaimed the app is the thing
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
    // The identifier is saved: a process killed under the screen reads the note again from it, never from 0 when an
    // identifier was given. Everything else about the note is retained, and is the state's: the body below reads it
    // by name (with).
    var savedId by rememberSaveable(noteId) { mutableStateOf(noteId) }
    val application = LocalContext.current.applicationContext
    val state = retain(noteId, newType, repository) {
        NoteEditorState(savedId, newType, repository, AttachmentStore(application), AppGraph.appScope, application)
    }
    with(state) {
        var picking by rememberSaveable { mutableStateOf(false) }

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
        // The locale read from LocalConfiguration, as the Compose platform locals do (https://github.com/androidx/androidx/blob/androidx-main/compose/ui/ui/src/androidMain/kotlin/androidx/compose/ui/platform/AndroidCompositionLocals.android.kt).
        val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]

        LaunchedEffect(state) { state.load() }
        LaunchedEffect(state) { snapshotFlow { state.savedId }.collect { savedId = it } }
        val close by rememberUpdatedState(onClose)
        LaunchedEffect(state, state.closed) { if (state.closed) close() }

        // The back gesture used to be handled one level up, where it changed the
        // screen without writing anything. That is how a note was lost.
        BackHandler { state.leave() }

        // A pause of about a second after the last change is enough. It keeps the
        // database quiet while someone types and still means a sudden kill costs
        // a second of text rather than the whole note.
        LaunchedEffect(state, loaded) {
            if (!loaded) return@LaunchedEffect
            snapshotFlow { current() }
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
        DisposableEffect(state) {
            AppGraph.onPendingWrite(state) { store(current()) }
            onDispose { AppGraph.onPendingWrite(state, null) }
        }

        val picker = rememberLauncherForActivityResult(
            ActivityResultContracts.PickVisualMedia(),
        ) { uri -> if (uri != null) state.addPicture(uri) }

        if (state.unsaved) {
            ConfirmDialog(R.string.note_not_saved, R.string.note_changes_lost, onConfirm = state::giveUp, onDismiss = state::stay)
        }

        val background by animateColorAsState(
            targetValue = noteContainerColor(color),
            // A colour is an effect: Material 3 Expressive's default effects spring (MotionScheme).
            animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
            label = "note background",
        )

        // What opens over the foot of the note unfolds and folds away on the theme's springs, the zone above giving it
        // the room and keeping the line being written in view. ColumnScope's AnimatedVisibility, called as it is:
        // expandVertically + fadeIn to enter, shrinkVertically + fadeOut to exit, its own defaults' shape.
        // https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/animation/animation/src/commonMain/kotlin/androidx/compose/animation/AnimatedVisibility.kt#AnimatedVisibility
        // not ported: AnimatedVisibility (platform: Compose's own, called as it is)
        val enter = expandVertically(MaterialTheme.motionScheme.defaultSpatialSpec<IntSize>()) + fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec<Float>())
        val exit = shrinkVertically(MaterialTheme.motionScheme.defaultSpatialSpec<IntSize>()) + fadeOut(MaterialTheme.motionScheme.defaultEffectsSpec<Float>())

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
                    .padding(horizontal = PageGutter),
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
                                locale = locale,
                            ),
                        editing = editingDate,
                        text = dateText,
                        onFocus = { focused ->
                            editingDate = focused
                            dateText = if (focused) {
                                NoteTimestamps.editable(
                                    at = if (createdAt > 0) createdAt else System.currentTimeMillis(),
                                    zone = ZoneId.systemDefault(),
                                    locale = locale,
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
                // The first picture unfolds the strip, the last one folds it away (the same AnimatedVisibility, enter and
                // exit as above). Composed once the note is read, so the pictures a note already has are simply there.
                // The last ones are kept for the strip to fold away with.
                // https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/animation/animation/src/commonMain/kotlin/androidx/compose/animation/AnimatedVisibility.kt#AnimatedVisibility
                // not ported: AnimatedVisibility (platform: Compose's own, called as it is)
                if (loaded) {
                    val last = remember { arrayOf(attachments.toList()) }
                    val content = if (attachments.isEmpty()) last[0] else attachments.toList().also { last[0] = it }
                    AnimatedVisibility(visible = attachments.isNotEmpty(), enter = enter, exit = exit) {
                        AttachmentStrip(attachments = content, onRemove = state::removeAttachment)
                    }
                }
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
                                inputTransformation = state.spansFollowText,
                                placeholder = stringResource(R.string.editor_body),
                                // The user's text reads by its own first strong letter.
                                // https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/ui/ui-text/src/commonMain/kotlin/androidx/compose/ui/text/style/TextDirection.kt#TextDirection
                                style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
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
                // the point of the layout: the styles, the title and the actions
                // all sit under the text rather than above it. The styles unfold
                // from the dock's Aa, as Apple Notes' Aa and Google Keep's
                // formatting button do, so the note keeps its whole width.
                AnimatedVisibility(visible = type == NoteType.NOTE && showStyles, enter = enter, exit = exit) {
                    Box(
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
                            // again. At a cursor NotallyX has nothing to clear and what is typed next is plain (its
                            // spans stop at their end); Notes carries the style on, so the next characters are armed
                            // plain.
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
                }
                EditorZone(background) {
                    EditorField(
                        value = title,
                        onValueChange = { title = it },
                        placeholder = stringResource(R.string.editor_title),
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center,
                            textDirection = TextDirection.Content,
                        ),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        minHeight = 40.dp,
                    )
                }
                EditorDock(
                    pinned = pinned,
                    stylesOpen = if (type == NoteType.NOTE) showStyles else null,
                    onStyles = { showStyles = !showStyles },
                    onPin = { pinned = !pinned },
                    onImage = {
                        picker.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                        )
                    },
                    onExport = { showExport = true },
                    onColors = { picking = true },
                    onArchive = state::archive,
                    onTrash = state::trash,
                )
            }
        }

        if (picking) {
            ColorDialog(color, onDismiss = { picking = false }) {
                color = it
                picking = false
            }
        }

        // The note as it stands, saved or not. Exporting what is on screen is
        // what someone means by exporting this note.
        ExportControl(
            visible = showExport,
            notes = { listOf(current()) },
            onDismiss = { showExport = false },
        )
    }
}

/**
 * The actions, in one pill at the bottom, the same shape as the dock on the
 * wall of notes: the four of every day, the rest behind More.
 */
// AppBarRow's samples: the actions that do not stay in the row are its last items.
// https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/samples/src/main/java/androidx/compose/material3/samples/AppBarSamples.kt#BottomAppBarWithOverflow
@Composable
private fun EditorDock(
    pinned: Boolean,
    /** Null for a list, which has no styles. */
    stylesOpen: Boolean?,
    onStyles: () -> Unit,
    onPin: () -> Unit,
    onImage: () -> Unit,
    onExport: () -> Unit,
    onColors: () -> Unit,
    onArchive: () -> Unit,
    onTrash: () -> Unit,
) {
    BoxWithConstraints(
        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        AppBarRow(
            // Aa, when there is one, the picture, the colour, the pin, then More.
            maxItemCount = if (stylesOpen == null) 4 else 5,
            slot = dockSlot(maxWidth + PageGutter * 2),
        ) {
            // Aa takes no focus: a selection in the note stays as it is.
            if (stylesOpen != null) clickableItem(onStyles, R.drawable.ic_text_format, R.string.action_styles, checked = stylesOpen, keepFocus = true)
            clickableItem(onImage, R.drawable.ic_add, R.string.attachment_add)
            clickableItem(onColors, R.drawable.ic_palette, R.string.action_color)
            clickableItem(onPin, if (pinned) R.drawable.ic_pin else R.drawable.ic_pin_off, R.string.action_pin, checked = pinned)
            clickableItem(onExport, R.drawable.ic_export, R.string.action_export)
            clickableItem(onArchive, R.drawable.ic_archive, R.string.action_archive)
            clickableItem(onTrash, R.drawable.ic_delete, R.string.action_delete, danger = true)
        }
    }
}

/**
 * The styles, in one line above the title, shown while the dock's Aa is on: NotallyX's formatting toggles in its
 * order, Link, Bold, Italic, Strikethrough, Monospace (its code icon) and Clear formatting, each with NotallyX's icon
 * and named for TalkBack by its title.
 * https://raw.githubusercontent.com/PhilKes/NotallyX/main/app/src/main/java/com/philkes/notallyx/presentation/view/note/TextFormattingAdapter.kt#TextFormattingAdapter
 * The bar itself is Notes' own, its letters given way to those toggles, its raw tap kept.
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
 * The styles are Notes' own (NoteStyle and TextSpan's flags).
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
                    // The inner field is as wide as its text: a centred style is centred by the box. A line that
                    // starts takes the whole width, so a right-to-left one starts at the right.
                    contentAlignment = if (style.textAlign == TextAlign.Center) Alignment.Center else Alignment.CenterStart,
                    propagateMinConstraints = style.textAlign != TextAlign.Center,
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
    val shape = MaterialTheme.shapes.largeIncreased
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
                    // Named for TalkBack by its line's words.
                    val name = item.body.ifBlank { stringResource(R.string.item_empty) }
                    GlassCheck(
                        checked = item.checked,
                        onCheckedChange = { checked -> items[index] = item.copy(checked = checked) },
                        modifier = Modifier.semantics { contentDescription = name },
                    )
                }
                EditorField(
                    value = item.body,
                    onValueChange = { text -> items[index] = item.copy(body = text) },
                    placeholder = stringResource(R.string.editor_item),
                    style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
                    modifier = Modifier.weight(1f),
                )
                BoldIconButton(onClick = { items.removeAt(index) }) {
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
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // In the width of the lines' boxes, so the words start where the lines' words do.
                Box(
                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(painter = painterResource(R.drawable.ic_add), contentDescription = null)
                }
                Text(
                    text = stringResource(R.string.editor_add_item),
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        }
    }
}

/** How long typing has to stop before the note is written. */
private const val AUTOSAVE_DELAY_MS = 1_000L
