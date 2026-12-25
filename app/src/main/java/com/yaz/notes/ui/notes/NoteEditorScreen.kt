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
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.gestures.AnchoredDraggableDefaults
import androidx.compose.foundation.gestures.AnchoredDraggableState
import androidx.compose.foundation.gestures.DraggableAnchors
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.anchoredDraggable
import androidx.compose.foundation.gestures.animateTo
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Constraints
import com.yaz.notes.ui.component.rememberHaptics
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.drop
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import com.yaz.notes.model.FtsQuery
import com.yaz.notes.ui.component.FloatingSurface
import com.yaz.notes.ui.component.LocalLeftHanded
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.LocalContentColor
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.IntOffset
import com.yaz.notes.model.Folder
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
import com.yaz.notes.core.SharedNote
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
    // Where Archive and Trash leave their Undo, shown by the wall.
    moves: NoteMoves = retain { NoteMoves(AppGraph.appScope) },
    // The words of the wall's search this note was opened from: Find opens on them, without the keyboard, as
    // NotallyX's EXTRA_INITIAL_SEARCH_QUERY.
    // https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/activity/note/EditActivity.kt#L260-L270
    initialSearch: String = "",
    // What another app shared: the new note starts filled with it, once.
    shared: SharedNote? = null,
    /** The setting "Ticked lines last". */
    checkedLast: Boolean = true,
) {
    // The identifier is saved: a process killed under the screen reads the note again from it, never from 0 when an
    // identifier was given. Everything else about the note is retained, and is the state's: the body below reads it
    // by name (with).
    var savedId by rememberSaveable(noteId) { mutableStateOf(noteId) }
    val application = LocalContext.current.applicationContext
    val state = retain(noteId, newType, repository) {
        NoteEditorState(savedId, newType, repository, AttachmentStore(application), AppGraph.appScope, application)
            .also { made -> if (savedId == 0L && shared != null) made.handleSharedNote(shared) }
    }
    if (state.lines.autoSortByCheckedEnabled != checkedLast) state.lines.autoSortByCheckedEnabled = checkedLast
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
                // The field's own undo is kept empty: the note's history is the only one.
                bodyState.undoState.clearHistory()
                lastText = text
                lastSelection = selection
            }
        }
        // The locale read from LocalConfiguration, as the Compose platform locals do (https://github.com/androidx/androidx/blob/androidx-main/compose/ui/ui/src/androidMain/kotlin/androidx/compose/ui/platform/AndroidCompositionLocals.android.kt).
        val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]

        // Once: a pane closed stays closed after a turn of the screen.
        var opened by rememberSaveable(noteId) { mutableStateOf(false) }
        LaunchedEffect(state) {
            state.load()
            if (!opened && initialSearch.isNotBlank()) state.startSearch(initialSearch)
            opened = true
        }
        // The words or the note changed: what is found is read again, the last change winning.
        LaunchedEffect(state, loaded, searching) {
            if (!loaded || !searching) return@LaunchedEffect
            snapshotFlow { searchQuery to Triple(title, bodyState.text.toString(), items.toList()) }
                .collectLatest { updateSearchResults(it.first) }
        }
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
        // A share opens a second screen of the app: the one brought back to the front takes the pending write again.
        // Compose's LifecycleResumeEffect, called as it is:
        // https://developer.android.com/topic/libraries/architecture/compose
        androidx.lifecycle.compose.LifecycleResumeEffect(state) {
            AppGraph.onPendingWrite(state) { state.store(state.current()) }
            onPauseOrDispose {}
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
            // Ctrl+Z, Ctrl+Shift+Z and Ctrl+Y go to the note's history before any field: a field's own undo would
            // put its words back without their styles.
            modifier = Modifier.fillMaxSize().onPreviewKeyEvent { event ->
                if (!event.isCtrlPressed || (event.key != Key.Z && event.key != Key.Y)) {
                    false
                } else {
                    if (event.type == KeyEventType.KeyDown) {
                        if (event.key == Key.Y || event.isShiftPressed) state.redo() else state.undo()
                    }
                    true
                }
            },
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
                                highlightedSpans = { searchResults.filter { it.first == FIELD_BODY }.map { it.second to it.third } },
                                selectedIndex = { resultPos - searchResults.indexOfFirst { it.first == FIELD_BODY } },
                                resultStep = resultStep,
                                inputTransformation = state.spansFollowText,
                                placeholder = stringResource(R.string.editor_body),
                                // The user's text reads by its own first strong letter.
                                // https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/ui/ui-text/src/commonMain/kotlin/androidx/compose/ui/text/style/TextDirection.kt#TextDirection
                                style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
                                // The whole width: the styles left for the dock's Aa.
                                modifier = Modifier.fillMaxSize(),
                                removeLink = { run ->
                                    changeStyles(clearFormatting(spans, bodyState.text.length, run.first, run.last + 1, NoteStyle.LINK))
                                },
                            )
                        }
                        NoteType.LIST -> EditorZone(
                            color = background,
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            Checklist(
                                listManager = lines,
                                backgroundColor = background,
                                searchResults = searchResults,
                                selected = searchResults.getOrNull(resultPos),
                                resultStep = resultStep,
                                modifier = Modifier.fillMaxSize(),
                            )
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
                                    changeStyles(TextSpans.toggle(spans, bodyState.text.length, at.start, at.end, kind))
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
                                    changeStyles(clearFormatting(spans, bodyState.text.length, at.start, at.end))
                                }
                            },
                        )
                    }
                }
                EditorZone(background) {
                    EditorField(
                        value = title,
                        onValueChange = { changeText(FIELD_TITLE, it) },
                        placeholder = stringResource(R.string.editor_title),
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center,
                            textDirection = TextDirection.Content,
                        ),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        minHeight = 40.dp,
                        newOccurrences = searchResults.filter { it.first == FIELD_TITLE }.map { it.second to it.third },
                        selectedIndex = resultPos - searchResults.indexOfFirst { it.first == FIELD_TITLE },
                    )
                }
                // Find takes the dock's place, the same slot and the same crossfade as the wall's dock and
                // selection bar.
                Crossfade(searching, animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec()) { finding ->
                    if (finding) {
                        SearchPanel(
                            searchState = state,
                            onFindTextChanged = state::changeSearch,
                            onCloseSearchClicked = state::endSearch,
                            onPreviousMatchClicked = state::previousResult,
                            onNextMatchClicked = state::nextResult,
                        )
                    } else {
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
                            onFind = { state.startSearch() },
                            onColors = { picking = true },
                            type = type,
                            onConvert = state::convertTo,
                            listManager = lines,
                            onArchive = { state.archive { moves.offer(repository, listOf(it), Folder.ARCHIVED) } },
                            onTrash = { state.trash { moves.offer(repository, listOf(it), Folder.DELETED) } },
                            canUndo = state.changeHistory.canUndo,
                            canRedo = state.changeHistory.canRedo,
                            onUndo = state::undo,
                            onRedo = state::redo,
                        )
                    }
                }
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
 * NotallyX's highlightSearchResults: every place [search] is found in the note's [texts], each as the text's position
 * (title, body or line), its start and its end. When the whole of it is nowhere, each of its words is looked for.
 * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/activity/note/EditNoteActivity.kt#highlightSearchResults
 * (GPL-3.0, Philipp Kesseler and NotallyX's authors)
 * not ported: clearHighlights, highlight, EnterBody (in app/src/main/java/com/yaz/notes/ui/notes/NoteCard.kt#highlight)
 * not ported: searchResultIndices (platform: the list is returned)
 */
internal suspend fun highlightSearchResults(
    search: String,
    texts: List<Pair<Int, String>>,
    wordStart: Boolean,
): List<Triple<Int, Int, Int>> {
    if (search.isEmpty()) {
        return emptyList()
    }
    val occurrences = withContext(Dispatchers.Default) {
        val keyword = search.trim()
        val words = if (texts.any { it.second.findAllOccurrences(keyword, wordStart).isNotEmpty() }) {
            listOf(keyword)
        } else {
            FtsQuery.splitIntoFtsTokens(keyword)
        }
        texts.flatMap { (position, text) ->
            text.findAllOccurrences(words, wordStart).map { (startIdx, endIdx) -> Triple(position, startIdx, endIdx) }
        }
    }
    return occurrences
}

/**
 * NotallyX's selectSearchResult for a list: the line of the result shown brought into view.
 * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/activity/note/EditListActivity.kt#selectSearchResult
 * (GPL-3.0, Philipp Kesseler and NotallyX's authors)
 * not ported: selectHighlight (in app/src/main/java/com/yaz/notes/ui/notes/NoteCard.kt#highlight)
 * not ported: adapterChecked, CheckedListView (platform: one list here)
 */
private suspend fun selectSearchResult(mainListView: LazyListState, selectedItemPos: Int) {
    if (selectedItemPos != -1) {
        mainListView.scrollToItem(selectedItemPos)
    }
}

/**
 * Squircle CE's SearchPanel in the dock's place, with NotallyX's count between the field and the buttons: the field,
 * then previous, next and close, on a second line when the field would be left no room, at a large text too. Back
 * closes it first; previous and next are NotallyX's startSearch's.
 * https://raw.githubusercontent.com/massivemadness/Squircle-CE/master/feature-editor/impl/src/main/kotlin/com/blacksquircle/ui/feature/editor/ui/editor/compose/SearchPanel.kt#SearchPanel
 * (Apache-2.0, Squircle CE contributors)
 * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/activity/note/EditActivity.kt#startSearch
 * not ported: onReplaceTextChanged, onToggleReplaceClicked, onReplaceMatchClicked, onReplaceAllClicked (platform: find only, no replace)
 * not ported: onRegexClicked, onMatchCaseClicked, onWordsOnlyClicked, FindMenu (platform: plain words, no menu)
 */
@Composable
private fun SearchPanel(
    searchState: NoteEditorState,
    modifier: Modifier = Modifier,
    onFindTextChanged: (String) -> Unit = {},
    onCloseSearchClicked: () -> Unit = {},
    onPreviousMatchClicked: () -> Unit = {},
    onNextMatchClicked: () -> Unit = {},
) {
    val focusRequester = remember { FocusRequester() }
    val amount = searchState.searchResults.size
    val hasResults = amount > 0
    val results = if (hasResults) "${searchState.resultPos + 1}/$amount" else "0"
    val leftHanded = LocalLeftHanded.current

    BoxWithConstraints(
        modifier = modifier.fillMaxWidth().padding(vertical = 10.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        val field: @Composable (Modifier) -> Unit = { place ->
            GlassSearchField(
                value = searchState.searchQuery,
                onValueChange = onFindTextChanged,
                placeholder = stringResource(R.string.editor_menu_find),
                leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onNextMatchClicked() }),
                focusRequester = focusRequester,
                modifier = place,
            )
        }
        val buttons: @Composable () -> Unit = {
            FloatingSurface {
                Row(modifier = Modifier.padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = results,
                        style = MaterialTheme.typography.titleMedium,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 12.dp),
                    )
                    DockButton(
                        icon = R.drawable.arrow_upward,
                        label = R.string.editor_menu_find_prev,
                        onClick = onPreviousMatchClicked,
                        keepFocus = true,
                        enabled = hasResults,
                    )
                    DockButton(
                        icon = R.drawable.arrow_downward,
                        label = R.string.editor_menu_find_next,
                        onClick = onNextMatchClicked,
                        keepFocus = true,
                        enabled = hasResults,
                    )
                    DockButton(icon = R.drawable.ic_close, label = R.string.action_close, onClick = onCloseSearchClicked)
                }
            }
        }

        LaunchedEffect(searchState.askKeyboard) {
            if (searchState.askKeyboard) {
                focusRequester.requestFocus()
                searchState.askKeyboard = false
            }
        }

        if (maxWidth >= 480.dp * LocalDensity.current.fontScale) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (leftHanded) buttons()
                field(Modifier.weight(1f))
                if (!leftHanded) buttons()
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                field(Modifier.fillMaxWidth())
                buttons()
            }
        }
    }
    BackHandler(enabled = searchState.searching) {
        onCloseSearchClicked()
    }
}

/**
 * The actions, in one pill at the bottom, the same shape as the dock on the
 * wall of notes: Undo and Redo first, then what the width holds, the rest behind More.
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
    onFind: () -> Unit,
    onColors: () -> Unit,
    type: NoteType,
    onConvert: (NoteType) -> Unit,
    listManager: ListManager,
    onArchive: () -> Unit,
    onTrash: () -> Unit,
    canUndo: Boolean,
    canRedo: Boolean,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
) {
    BoxWithConstraints(
        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        // What follows Archive is always behind More: the note made a list or back, the ticks of a list all at once,
        // each only when it changes something, then the trash.
        AppBarRow(maxItemCount = if (stylesOpen != null) 10 else 9, slot = dockSlot(maxWidth + PageGutter * 2)) {
            // Undo and Redo take no focus, as Aa: the cursor stays where it is.
            clickableItem(onUndo, R.drawable.ic_undo, R.string.action_undo, keepFocus = true, enabled = canUndo)
            clickableItem(onRedo, R.drawable.ic_redo, R.string.action_redo, keepFocus = true, enabled = canRedo)
            // Aa takes no focus: a selection in the note stays as it is.
            if (stylesOpen != null) clickableItem(onStyles, R.drawable.ic_text_format, R.string.action_styles, checked = stylesOpen, keepFocus = true)
            clickableItem(onImage, R.drawable.ic_add, R.string.attachment_add)
            clickableItem(onColors, R.drawable.ic_palette, R.string.action_color)
            clickableItem(onPin, if (pinned) R.drawable.ic_pin else R.drawable.ic_pin_off, R.string.action_pin, checked = pinned)
            clickableItem(onExport, R.drawable.ic_export, R.string.action_export)
            clickableItem(onFind, R.drawable.ic_search, R.string.editor_menu_find)
            clickableItem(onArchive, R.drawable.ic_archive, R.string.action_archive)
            if (type == NoteType.LIST) {
                val items = listManager.cloneList()
                if (items.any { !it.checked }) clickableItem({ listManager.changeCheckedForAll(true) }, R.drawable.ic_check_box, R.string.action_check_all)
                if (items.any { it.checked }) {
                    clickableItem({ listManager.changeCheckedForAll(false) }, R.drawable.ic_check_box_outline_blank, R.string.action_uncheck_all)
                    clickableItem(listManager::deleteCheckedItems, R.drawable.ic_delete_sweep, R.string.action_delete_checked)
                }
                clickableItem({ onConvert(NoteType.NOTE) }, R.drawable.ic_note, R.string.action_make_note)
            } else {
                clickableItem({ onConvert(NoteType.LIST) }, R.drawable.ic_checklist, R.string.action_make_list)
            }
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
    removeLink: (IntRange) -> Unit = {},
    // NotallyX's highlightedSpans and selectedIndex: the places found in this text and the one shown.
    // https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/view/misc/highlightableview/HighlightableEditText.kt#highlight
    highlightedSpans: () -> List<Pair<Int, Int>> = { emptyList() },
    selectedIndex: () -> Int = { -1 },
    resultStep: Int = 0,
) {
    // A word found on the theme's tertiary pair, the one shown stronger.
    val nonSelectedColor by rememberUpdatedState(
        SpanStyle(
            background = MaterialTheme.colorScheme.tertiaryContainer,
            color = MaterialTheme.colorScheme.onTertiaryContainer,
        ),
    )
    val selectedColor by rememberUpdatedState(
        SpanStyle(background = MaterialTheme.colorScheme.tertiary, color = MaterialTheme.colorScheme.onTertiary),
    )
    // A link touched: its characters and where the finger was, for the menu.
    var touchedLink by remember { mutableStateOf<Pair<IntRange, Offset>?>(null) }
    var expanded by remember { mutableStateOf(false) }
    var layout by remember { mutableStateOf<(() -> TextLayoutResult?)?>(null) }
    val scrollY = rememberScrollState()
    var height by remember { mutableIntStateOf(0) }
    // NotallyX's selectSearchResult: the body scrolls to the line of the result shown, also once the zone has
    // changed height (the keyboard).
    // https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/activity/note/EditNoteActivity.kt#selectSearchResult
    // not ported: unselectHighlight (platform: the transformation redraws all)
    val resultPos = selectedIndex()
    val searchResultIndices = highlightedSpans()
    LaunchedEffect(resultPos, resultStep, searchResultIndices, height) {
        searchResultIndices.getOrNull(resultPos)?.let { (startIdx, endIdx) ->
            val layoutResult = snapshotFlow { layout?.invoke() }.first { it != null && it.layoutInput.text.length >= endIdx }
            val selectedLineTop = layoutResult?.let {
                val line = it.getLineForOffset(startIdx)
                it.getLineTop(line)
            }
            selectedLineTop?.let { scrollY.scrollTo(it.toInt()) }
        }
    }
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
            // NotallyX's highlight: every occurrence lit, the selected one stronger, the same limit.
            // https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/view/misc/highlightableview/HighlightableEditText.kt#highlight
            // not ported: clearHighlights (platform: the transformation redraws all), applySpan (platform: addStyle of the buffer)
            highlightedSpans().take(SEARCH_HIGHLIGHT_LIMIT).forEachIndexed { index, (start, end) ->
                if (start >= 0 && end <= length && start < end) {
                    val isSelected = (index == selectedIndex())
                    addStyle(if (isSelected) selectedColor else nonSelectedColor, start, end)
                }
            }
        }
    }
    Box(modifier = modifier.onSizeChanged { height = it.height }) {
    BasicTextField(
        state = state,
        modifier = Modifier.fillMaxSize(),
        onTextLayout = { result -> layout = result },
        scrollState = scrollY,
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
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = BodyPaddingHorizontal, vertical = BodyPaddingVertical)
                    // A tap on a link, found in the text's own layout, the field's scroll counted: NotallyX's movement
                    // method on its text view.
                    // https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/utils/LinkMovementMethod.kt#onTouchEvent
                    .pointerInput(Unit) {
                        onTouchEvent(
                            findLinkSpanUnderTouch = { event ->
                                layout?.invoke()?.let {
                                    findLinkSpanUnderTouch(it, spansNow(), event.copy(y = event.y + scrollY.value))
                                }
                            },
                            dispatchUrlClick = { urlSpan, event ->
                                touchedLink = urlSpan to event
                                expanded = true
                            },
                        )
                    },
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
    // The choices on the link touched, anchored where the finger was, kept while the menu closes: NotallyX's
    // LinkMovementMethod hands the URLSpan under the touch to the activity.
    // https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/utils/LinkMovementMethod.kt#onTouchEvent
    touchedLink?.let { (urlSpan, event) ->
        if (urlSpan.last < state.text.length) {
            val anchor = with(LocalDensity.current) { Offset(BodyPaddingHorizontal.toPx(), BodyPaddingVertical.toPx()) } + event
            Box(Modifier.align(AbsoluteAlignment.TopLeft).absoluteOffset { IntOffset(anchor.x.toInt(), anchor.y.toInt()) }) {
                setupMovementMethod(
                    span = state.text.substring(urlSpan.first, urlSpan.last + 1),
                    expanded = expanded,
                    onDismiss = { expanded = false },
                    removeLink = { removeLink(urlSpan) },
                )
            }
        }
    }
    }
}

// https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/view/misc/highlightableview/HighlightableEditText.kt#L13
private const val SEARCH_HIGHLIGHT_LIMIT = 1_000

private val BodyPaddingHorizontal = 16.dp
private val BodyPaddingVertical = 12.dp

/**
 * The field of a plain text, the title: its cursor kept as Compose's own text field over a String keeps it.
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/foundation/foundation/src/commonMain/kotlin/androidx/compose/foundation/text/BasicTextField.kt#L779-L846
 * not ported: BasicTextField, CoreTextField (platform: Compose's own, called below)
 */
@Composable
private fun EditorField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    style: androidx.compose.ui.text.TextStyle,
    modifier: Modifier = Modifier,
    minHeight: Dp = 0.dp,
    newOccurrences: List<Pair<Int, Int>> = emptyList(),
    selectedIndex: Int = -1,
) {
    var textFieldValueState by remember { mutableStateOf(TextFieldValue(text = value)) }
    val textFieldValue = textFieldValueState.copy(text = value)
    var lastTextValue by remember(value) { mutableStateOf(value) }
    EditorField(
        value = textFieldValue,
        onValueChange = { newTextFieldValueState ->
            textFieldValueState = newTextFieldValueState
            val stringChangedSinceLastInvocation = lastTextValue != newTextFieldValueState.text
            lastTextValue = newTextFieldValueState.text
            if (stringChangedSinceLastInvocation) onValueChange(newTextFieldValueState.text)
        },
        placeholder = placeholder,
        style = style,
        modifier = modifier,
        minHeight = minHeight,
        newOccurrences = newOccurrences,
        selectedIndex = selectedIndex,
    )
}

@Composable
private fun EditorField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    placeholder: String,
    style: androidx.compose.ui.text.TextStyle,
    modifier: Modifier = Modifier,
    fieldModifier: Modifier = Modifier,
    minHeight: Dp = 0.dp,
    readOnly: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
    // NotallyX's highlight on this field: the places found in it and the one shown.
    // https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/view/misc/highlightableview/HighlightableEditText.kt#highlight
    // not ported: clearHighlights (platform: the transformation redraws all), applySpan (platform: annotated string styles)
    newOccurrences: List<Pair<Int, Int>> = emptyList(),
    selectedIndex: Int = -1,
) {
    val nonSelectedColor = SpanStyle(
        background = MaterialTheme.colorScheme.tertiaryContainer,
        color = MaterialTheme.colorScheme.onTertiaryContainer,
    )
    val selectedColor = SpanStyle(background = MaterialTheme.colorScheme.tertiary, color = MaterialTheme.colorScheme.onTertiary)
    val highlightedSpans = if (newOccurrences.isEmpty()) {
        VisualTransformation.None
    } else {
        VisualTransformation { editable ->
            val selected = listOfNotNull(newOccurrences.getOrNull(selectedIndex))
            TransformedText(
                editable.highlight(newOccurrences, nonSelectedColor).highlight(selected, selectedColor),
                OffsetMapping.Identity,
            )
        }
    }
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
    val focused by interactionSource.collectIsFocusedAsState()
    val font = androidx.compose.material3.LocalContentColor.current
    // The text wraps between words and is never cut; its one word too long for the line shrinks, last, never
    // under 14 sp, as the wall's titles (WrappedName in NoteCard.kt, the kit's rememberGroupLabelSize).
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val size = com.yaz.notes.ui.component.rememberGroupLabelSize(listOf(value.text.ifEmpty { placeholder }), style, maxWidth)
        val lineHeight = if (style.lineHeight.isSp && style.fontSize.isSp && size.isSp) style.lineHeight * (size.value / style.fontSize.value) else style.lineHeight
        val sized = style.copy(fontSize = size, lineHeight = lineHeight)
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            textStyle = sized.copy(color = font),
            cursorBrush = SolidColor(font),
            modifier = fieldModifier.fillMaxWidth(),
            readOnly = readOnly,
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            interactionSource = interactionSource,
            visualTransformation = highlightedSpans,
            decorationBox = { inner ->
                Box(
                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = minHeight),
                    // The inner field is as wide as its text: a centred style is centred by the box. A line that
                    // starts takes the whole width, so a right-to-left one starts at the right.
                    contentAlignment = if (style.textAlign == TextAlign.Center) Alignment.Center else Alignment.CenterStart,
                    propagateMinConstraints = style.textAlign != TextAlign.Center,
                ) {
                    if (value.text.isEmpty() && !focused) {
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

/**
 * The list, its lines each with a key of its own and moved as androidx's demo moves them: those to do, "Add a line",
 * then the ticked ones when they go last.
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/foundation/foundation/integration-tests/foundation-demos/src/main/java/androidx/compose/foundation/demos/LazyColumnDragAndDropDemo.kt#LazyColumnDragAndDropDemo
 * (Apache-2.0, Copyright 2021 The Android Open Source Project)
 * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/view/note/listitem/ListManager.kt#focusItem
 * (GPL-3.0, Philipp Kesseler and NotallyX's authors)
 * not ported: LazyColumnDragAndDropDemo (platform: a demo's own screen)
 * not ported: focusItem (in app/src/main/java/com/yaz/notes/ui/notes/ListManager.kt#focusRequest)
 */
@Composable
private fun Checklist(
    listManager: ListManager,
    backgroundColor: Color,
    modifier: Modifier = Modifier,
    searchResults: List<Triple<Int, Int, Int>> = emptyList(),
    selected: Triple<Int, Int, Int>? = null,
    resultStep: Int = 0,
) {
    val haptics = rememberHaptics()
    val listState = rememberLazyListState()
    val (items, checkedItems) = listManager.shown
    // A line's place in the list drawn: "Add a line" stands between the two parts.
    val positions = rememberUpdatedState(items.map { it.id } + null + checkedItems.map { it.id })
    val selectedNow by rememberUpdatedState(selected)
    LaunchedEffect(resultStep, selected != null) {
        val item = selectedNow?.first?.let { listManager.cloneList().getOrNull(it) }
        selectSearchResult(listState, if (item == null) -1 else positions.value.indexOf(item.id))
    }
    // The line to be written in next is brought into view when it is out of it; its row then takes the focus.
    val focusedItem = listManager.focusRequest
    LaunchedEffect(focusedItem) {
        if (focusedItem == null) return@LaunchedEffect
        withFrameNanos {}
        val itemPos = positions.value.indexOf(focusedItem.id)
        if (itemPos == -1) {
            listManager.focusRequest = null
        } else if (listState.layoutInfo.visibleItemsInfo.none { it.index == itemPos }) {
            listState.scrollToItem(itemPos, -listState.layoutInfo.viewportSize.height / 2)
        }
    }
    val dragDropState = rememberDragDropState(
        listState,
        canMove = listManager::canMove,
        onMove = { _, toIndex ->
            haptics.tick()
            listManager.move(toIndex)
        },
        onDragStopped = listManager::finishMove,
    )
    LazyColumn(modifier = modifier.fillMaxWidth(), state = listState) {
        itemsIndexed(items, key = { _, item -> item.id }) { index, item ->
            DraggableItem(dragDropState, index) { isDragging ->
                ListItemRow(item, index, listManager, listState, backgroundColor, searchResults, selected, dragDropState, isDragging)
            }
        }
        item(key = "add") {
            Row(
                modifier = Modifier
                    .animateItem(
                        fadeInSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
                        placementSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
                        fadeOutSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
                    )
                    .fillMaxWidth()
                    .clickable { listManager.add() }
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
        itemsIndexed(checkedItems, key = { _, item -> item.id }) { index, item ->
            DraggableItem(dragDropState, items.size + 1 + index) { isDragging ->
                ListItemRow(item, items.size + 1 + index, listManager, listState, backgroundColor, searchResults, selected, dragDropState, isDragging)
            }
        }
    }
}

/**
 * NotallyX's row of a list: the box, the words, the cross, the handle at its end. A swipe across it hangs it under the
 * line above or brings it back. The rooms of the cross and of the handle are always kept.
 * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/view/note/listitem/adapter/ListItemVH.kt#updateCheckBox
 * (GPL-3.0, Philipp Kesseler and NotallyX's authors)
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/foundation/foundation/integration-tests/foundation-demos/src/main/java/androidx/compose/foundation/demos/LazyColumnDragAndDropDemo.kt#LazyColumnDragAndDropDemo
 * (Apache-2.0, Copyright 2021 The Android Open Source Project)
 * not ported: updateCheckBox, LazyColumnDragAndDropDemo (platform: one composable draws the row)
 * not ported: MaterialTheme (platform: Compose's own, called as it is)
 */
@Composable
private fun ListItemRow(
    item: EditorItem,
    position: Int,
    listManager: ListManager,
    listState: LazyListState,
    backgroundColor: Color,
    searchResults: List<Triple<Int, Int, Int>>,
    selected: Triple<Int, Int, Int>?,
    dragDropState: DragDropState,
    isDragging: Boolean,
) {
    // The boxes take the zone's text colour (EditorZone) and their tick the theme colour that stands out from it.
    val font = LocalContentColor.current
    val tick = getContrastFontColor(font, MaterialTheme.colorScheme)
    val adapterPosition by rememberUpdatedState(position)
    val state = updateSwipe(item, listManager)
    val spec = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
    // The line held by its handle passes over the others: it has the zone's own ground and a shadow.
    val background = noteGround(backgroundColor, plain = backgroundColor == MaterialTheme.colorScheme.surfaceContainerLow, look = LocalGlass.current)
    val elevation by animateDpAsState(if (isDragging) 4.dp else 0.dp, MaterialTheme.motionScheme.fastSpatialSpec())
    val shape = MaterialTheme.shapes.large
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (isDragging) Modifier.shadow(elevation.coerceAtLeast(0.dp), shape).background(background, shape) else Modifier)
            .anchoredDraggable(
                state = state,
                orientation = Orientation.Horizontal,
                enabled = listManager.canSwipe(item.id) && !isDragging,
                flingBehavior = AnchoredDraggableDefaults.flingBehavior(state, animationSpec = spec),
            )
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The room before a hung line, which follows the finger.
        Spacer(
            Modifier.layout { measurable, _ ->
                val width = state.offset.takeUnless { it.isNaN() }?.roundToInt()?.coerceAtLeast(0) ?: 0
                val placeable = measurable.measure(Constraints.fixed(width, 0))
                layout(width, 0) { placeable.place(0, 0) }
            },
        )
        // The kit's GlassCheck draws its box in the scheme's primary and onSurfaceVariant and its tick in
        // onPrimary (Material's Checkbox defaults, glass off): a nested MaterialTheme gives it the zone's text
        // colour and the tick colour as Checkbox's colors did.
        // https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/MaterialTheme.kt#MaterialTheme
        MaterialTheme(colorScheme = MaterialTheme.colorScheme.copy(primary = font, onSurfaceVariant = font, onPrimary = tick)) {
            // Named for TalkBack by its line's words.
            val name = item.body.ifBlank { stringResource(R.string.item_empty) }
            GlassCheck(
                checked = item.checked,
                onCheckedChange = { isChecked ->
                    // The first line in view may go last: the list stays where it is, it does not follow it.
                    if (listState.firstVisibleItemIndex == adapterPosition) {
                        listState.requestScrollToItem(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
                    }
                    listManager.changeChecked(listManager.getPosition(item.id), isChecked)
                },
                modifier = Modifier.customActions(item, listManager).semantics { contentDescription = name },
            )
        }
        val interactionSource = remember { MutableInteractionSource() }
        val hasFocus by interactionSource.collectIsFocusedAsState()
        CompositionLocalProvider(LocalContentColor provides if (item.checked) font.copy(alpha = CHECKED_ALPHA) else font) {
            val highlights = searchResults.filter { it.first == listManager.getPosition(item.id) }
            UpdateEditText(item, listManager, hasFocus, interactionSource, highlights, highlights.indexOf(selected), Modifier.weight(1f))
        }
        UpdateDeleteButton(item, listManager, hasFocus)
        DragHandle(item, listManager, dragDropState, position)
    }
}

/**
 * The words of a line. A ticked one is struck through, dimmed and not written in. Next takes what follows the cursor
 * to a line below, Backspace removes an empty line. The words are the list's own; the field keeps their cursor.
 * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/view/note/listitem/adapter/ListItemVH.kt#updateEditText
 * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/view/note/listitem/ListManager.kt#focusItem
 * (GPL-3.0, Philipp Kesseler and NotallyX's authors)
 * not ported: focusItem (in app/src/main/java/com/yaz/notes/ui/notes/ListManager.kt#focusRequest)
 */
@Composable
private fun UpdateEditText(
    item: EditorItem,
    listManager: ListManager,
    hasFocus: Boolean,
    interactionSource: MutableInteractionSource,
    highlights: List<Triple<Int, Int, Int>>,
    selected: Int,
    modifier: Modifier,
) {
    val focusRequester = remember { FocusRequester() }
    var editText by remember { mutableStateOf(TextFieldValue(item.body)) }
    val text = if (editText.text == item.body) editText else editText.copy(text = item.body)
    val state = listManager.focusRequest
    LaunchedEffect(state) {
        if (state?.id != item.id) return@LaunchedEffect
        editText = TextFieldValue(item.body, TextRange(state.cursorPos.coerceIn(0, item.body.length)))
        if (!item.checked) focusRequester.requestFocus()
        listManager.focusRequest = null
    }
    EditorField(
        value = text,
        onValueChange = { after ->
            editText = after
            val position = listManager.getPosition(item.id)
            if (position != -1 && listManager.getItem(position).body != after.text) {
                listManager.changeText(position, after.text, after.selection.end)
            } else if (hasFocus) {
                listManager.focusedItem = FocusedItem(item.id, after.selection.end)
            }
        },
        placeholder = stringResource(R.string.editor_item),
        style = MaterialTheme.typography.bodyLarge.copy(
            textDirection = TextDirection.Content,
            textDecoration = if (item.checked) TextDecoration.LineThrough else TextDecoration.None,
        ),
        modifier = modifier,
        fieldModifier = Modifier
            .customActions(item, listManager)
            .focusRequester(focusRequester)
            .onFocusChanged {
                if (it.isFocused) {
                    listManager.focusedItem = FocusedItem(item.id, text.selection.end)
                } else if (listManager.focusedItem?.id == item.id) {
                    listManager.focusedItem = null
                }
            }
            .onPreviewKeyEvent { event ->
                event.type == KeyEventType.KeyDown && event.key == Key.Backspace && item.body.isEmpty() &&
                    listManager.delete(listManager.getPosition(item.id), force = false)
            },
        readOnly = item.checked,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
        keyboardActions = KeyboardActions(
            onNext = {
                val cursorPos = text.selection.end
                if (!item.checked) {
                    listManager.add(listManager.getPosition(item.id) + 1, item.body.substring(cursorPos), item.body.substring(0, cursorPos))
                }
            },
        ),
        interactionSource = interactionSource,
        newOccurrences = highlights.map { it.second to it.third },
        selectedIndex = selected,
    )
}

/**
 * The cross on the ticked lines and on the line being written.
 * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/view/note/listitem/adapter/ListItemVH.kt#updateDeleteButton
 */
@Composable
private fun UpdateDeleteButton(item: EditorItem, listManager: ListManager, hasFocus: Boolean) {
    Box(modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)) {
        if (item.checked || hasFocus) {
            BoldIconButton(onClick = { listManager.delete(listManager.getPosition(item.id)) }) {
                Icon(
                    painter = painterResource(R.drawable.ic_close),
                    contentDescription = stringResource(R.string.action_remove_item),
                )
            }
        }
    }
}

/**
 * The handle: a gesture, not a button, so it stays where the reading ends, Left-handed too, and TalkBack has the
 * line's own actions in its place.
 * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/view/note/listitem/adapter/ListItemVH.kt#bind
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/foundation/foundation/integration-tests/foundation-demos/src/main/java/androidx/compose/foundation/demos/LazyColumnDragAndDropDemo.kt#dragContainer
 * not ported: bind (in app/src/main/java/com/yaz/notes/ui/notes/NoteEditorScreen.kt#ListItemRow)
 * not ported: dragContainer (in app/src/main/java/com/yaz/notes/ui/notes/DragDropState.kt#dragContainer)
 */
@Composable
private fun DragHandle(item: EditorItem, listManager: ListManager, dragDropState: DragDropState, position: Int) {
    val haptics = rememberHaptics()
    val adapterPosition by rememberUpdatedState(position)
    val visible = canDrag(item, listManager)
    Box(
        modifier = Modifier
            .then(
                if (!visible) {
                    Modifier
                } else {
                    Modifier.dragContainer(dragDropState, item.id) {
                        haptics.firm()
                        listManager.onDragStart(item.id)
                        adapterPosition
                    }
                },
            )
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (visible) Icon(painter = painterResource(R.drawable.ic_drag_indicator), contentDescription = null)
    }
}

/**
 * NotallyX's swipe of a row, on Compose's own draggable with two anchors, the row's place and the hung one. The list is
 * told once the row has settled there; the row follows when the line changes otherwise (undo, TalkBack, a line put
 * down).
 * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/view/note/listitem/adapter/ListItemVH.kt#updateSwipe
 * (GPL-3.0, Philipp Kesseler and NotallyX's authors)
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/foundation/foundation/samples/src/main/java/androidx/compose/foundation/samples/AnchoredDraggableSample.kt#AnchoredDraggableAnchorsFromCompositionSample
 * (Apache-2.0, Copyright 2023 The Android Open Source Project)
 * not ported: AnchoredDraggableAnchorsFromCompositionSample (platform: a sample's own screen)
 */
@Composable
private fun updateSwipe(item: EditorItem, listManager: ListManager): AnchoredDraggableState<Boolean> {
    val haptics = rememberHaptics()
    val density = LocalDensity.current
    val anchors = remember(density) {
        DraggableAnchors {
            false at 0f
            true at with(density) { IndentWidth.toPx() }
        }
    }
    val state = remember(item.id) { AnchoredDraggableState(initialValue = item.isChild, anchors = anchors) }
    SideEffect { state.updateAnchors(anchors) }
    val isChild by rememberUpdatedState(item.isChild)
    LaunchedEffect(state) {
        snapshotFlow { state.settledValue }.drop(1).collect { open ->
            if (open != isChild) {
                haptics.toggle(open)
                listManager.changeIsChild(listManager.getPosition(item.id), open)
            }
        }
    }
    val spec = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
    LaunchedEffect(state, item.isChild) { if (state.settledValue != item.isChild) state.animateTo(item.isChild, spec) }
    return state
}

/** How far a hung line stands from the start. */
private val IndentWidth = 32.dp

/**
 * What TalkBack offers on a line in place of its handle, its swipe and its cross: moved up or down, hung or brought
 * back, removed, each only when it can be done.
 * https://raw.githubusercontent.com/Calvin-LL/Reorderable/main/demoApp/composeApp/src/commonMain/kotlin/sh/calvin/reorderable/demo/ui/ComplexReorderableLazyColumnScreen.kt#ComplexReorderableLazyColumnScreen
 * (Apache-2.0, Calvin Liang)
 * not ported: ComplexReorderableLazyColumnScreen (platform: a sample's own screen)
 * not ported: bind (in app/src/main/java/com/yaz/notes/ui/notes/NoteEditorScreen.kt#Checklist)
 */
@Composable
private fun Modifier.customActions(item: EditorItem, list: ListManager): Modifier {
    val actions = buildList {
        for ((label, up) in listOf(R.string.item_move_up to true, R.string.item_move_down to false)) {
            val index = if (canDrag(item, list)) list.getPositionTo(item.id, up) else null
            if (index != null) {
                add(
                    CustomAccessibilityAction(
                        label = stringResource(label),
                        action = {
                            list.onDragEnd(item.id, index)
                            true
                        },
                    ),
                )
            }
        }
        if (list.canSwipe(item.id)) {
            add(
                CustomAccessibilityAction(
                    label = stringResource(if (item.isChild) R.string.item_outdent else R.string.item_indent),
                    action = {
                        list.changeIsChild(list.getPosition(item.id), !item.isChild)
                        true
                    },
                ),
            )
        }
        add(
            CustomAccessibilityAction(
                label = stringResource(R.string.action_remove_item),
                action = { list.delete(list.getPosition(item.id)) },
            ),
        )
    }
    return semantics { customActions = actions }
}

// A ticked line has no handle when the ticked ones go last.
// https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/view/note/listitem/adapter/ListItemVH.kt#bind
private fun canDrag(item: EditorItem, listManager: ListManager): Boolean =
    !(item.checked && listManager.autoSortByCheckedEnabled)

/**
 * How much of the zone's text colour a ticked line keeps: NotallyX dims to 0.5, raised until the words still read at
 * 4.5:1 on every note colour (NoteContrastTest).
 */
internal const val CHECKED_ALPHA = 0.7f

/** How long typing has to stop before the note is written. */
private const val AUTOSAVE_DELAY_MS = 1_000L
