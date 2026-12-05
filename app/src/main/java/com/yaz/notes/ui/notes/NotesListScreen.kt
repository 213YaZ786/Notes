package com.yaz.notes.ui.notes

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import com.yaz.notes.ui.component.BlurBehind
import com.yaz.notes.ui.component.BoldButton
import com.yaz.notes.ui.component.DropdownMenuGroup
import com.yaz.notes.ui.component.DropdownMenuItem
import com.yaz.notes.ui.component.FloatingSurface
import com.yaz.notes.ui.component.GroupSpacing
import com.yaz.notes.ui.component.rememberCrossWindowBlur
import com.yaz.notes.ui.glass.LocalGlass
import com.yaz.notes.ui.glass.LocalGlassBackdrop
import com.yaz.notes.ui.glass.glassSource
import com.yaz.notes.ui.glass.rememberGlassBackdrop
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.foundation.clickable
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.yaz.notes.AppGraph
import com.yaz.notes.R
import com.yaz.notes.model.DockItem
import com.yaz.notes.model.Folder
import com.yaz.notes.model.Note
import com.yaz.notes.model.NoteTimestamp
import com.yaz.notes.model.NoteType
import com.yaz.notes.ui.topBarInsets
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * The wall of notes: a staggered grid of cards, pinned ones first, a search
 * field on top and two buttons to add a note or a list.
 *
 * Everything the screen shows comes from one Flow of the database, so a note
 * that changes anywhere appears here without a refresh.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotesListScreen(
    folder: Folder,
    label: String?,
    query: String,
    onQueryChange: (String) -> Unit,
    columns: Int,
    onColumnsChange: (Int) -> Unit,
    labels: List<String>,
    onFolder: (Folder) -> Unit,
    onLabel: (String) -> Unit,
    dockOrder: List<DockItem>,
    timestamp: NoteTimestamp,
    onDockReorder: (List<DockItem>) -> Unit,
    onHome: () -> Unit,
    onSettings: () -> Unit,
    onOpen: (Long) -> Unit,
    onCreate: (NoteType) -> Unit,
    // Where the notes come from: the app's encrypted database; a screenshot test hands in one over fixed notes,
    // as Contacts' ListScreen takes `all = store.contacts`.
    repository: com.yaz.notes.data.NoteRepository = AppGraph.notes,
) {
    val searchFocus = remember { FocusRequester() }
    // Port of Now in Android's Loading state (NewsFeedUiState.Loading, used by ForYouScreen):
    // https://github.com/android/nowinandroid/blob/main/core/ui/src/main/kotlin/com/google/samples/apps/nowinandroid/core/ui/NewsFeed.kt
    // null means "not loaded yet", so the empty message waits for the first list. The state
    // is kept across folder, query and label changes, so no empty flash between two lists.
    val loaded by produceState<List<Note>?>(
        initialValue = null,
        key1 = folder,
        key2 = query,
        key3 = label,
    ) {
        val flow = when {
            query.isNotBlank() -> repository.search(query)
            label != null -> repository.observeLabel(label)
            else -> repository.observeFolder(folder)
        }
        flow.collect { value = it }
    }
    val notes = loaded.orEmpty()
    val allLabels by produceState(initialValue = emptyList<String>()) {
        repository.observeLabels().collect { value = it }
    }
    val scope = rememberCoroutineScope()

    // Selection lives here: leaving the screen drops it, which is what
    // someone expects after opening a note.
    var selected by remember { mutableStateOf(emptySet<Long>()) }
    var asking by remember { mutableStateOf(Ask.NONE) }
    var exporting by remember { mutableStateOf(false) }
    val chosen = notes.filter { it.id in selected }
    val ids = chosen.map { it.id }
    // The note held still, kept whole, and its bounds: HoldMenu lifts it over the blurred wall while the card in place
    // is hidden, and is drawn from this copy until its own onDismiss clears it, whatever the list does meanwhile, as
    // Frontr's FolderZone keeps its menuOpen flag and its bounds with the item it holds.
    // https://raw.githubusercontent.com/213YaZ786/Frontr/main/app/src/main/java/com/frontr/app/feature/accounts/FoldersScreen.kt#FolderZone
    var held by remember { mutableStateOf<Pair<Note, Rect>?>(null) }
    // The note a dialog opened from that menu acts on; null while the dialogs act on the selection.
    var aimed by remember { mutableStateOf<List<Long>?>(null) }
    val targets = aimed ?: ids
    val targetNotes = aimed?.let { one -> notes.filter { it.id in one } } ?: chosen

    // A sweep in progress. The grid stops answering the finger while it
    // lasts, otherwise the wall scrolls under the selection.
    var sweeping by remember { mutableStateOf(false) }
    // -1, 0 or 1. Only the direction, so the scrolling effect below is not
    // restarted on every frame.
    var edge by remember { mutableStateOf(0f) }
    var finger by remember { mutableStateOf(Offset.Zero) }
    // Where the cards are. Plain objects, not state: they are written during
    // layout and read during a gesture, and making them observable would
    // start a layout that writes them again.
    val cards = remember { CardBounds() }
    val haptics = LocalHapticFeedback.current
    // The gesture block below is created once and outlives recomposition, so
    // it must not hold on to the first callback it was handed.
    val open by rememberUpdatedState(onOpen)

    fun clear() {
        selected = emptySet()
        asking = Ask.NONE
        aimed = null
    }

    fun act(block: suspend () -> Unit) {
        scope.launch { block() }
        clear()
    }

    val pinned = notes.filter { it.pinned }
    val others = notes.filterNot { it.pinned }
    val gridState = rememberLazyStaggeredGridState()

    // The width decides how many columns fit. The toggle in the bar stays
    // meaningful everywhere: it picks the density, the screen picks the
    // count. Measured rather than read from a window size class, so no extra
    // library is needed and a foldable that opens is handled the same way.
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val gridColumns = when {
            maxWidth >= 1200.dp -> columns * 3
            maxWidth >= 840.dp -> columns * 2
            maxWidth >= 600.dp -> columns + 1
            else -> columns
        }

        // What scrolls under the search pill, the dock and the selection bar,
        // recorded for them to bend when glass is on.
        val look = LocalGlass.current
        val backdrop = rememberGlassBackdrop()
        CompositionLocalProvider(LocalGlassBackdrop provides backdrop.takeIf { look != null }) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                NotesSearchBar(
                    query = query,
                    onQueryChange = onQueryChange,
                    folder = folder,
                    actions = {
                        FolderActions(folder, labels, label.orEmpty(), onFolder, onLabel, onSettings)
                    },
                    focusRequester = searchFocus,
                )
            },
        ) { insets ->
            Box(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (look != null) Modifier.glassSource(backdrop, look) else Modifier),
                ) {
                if (loaded == null) {
                    // Loading: nothing drawn in place of the grid or the empty message.
                } else if (notes.isEmpty()) {
                    EmptyState(folder = folder, searching = query.isNotBlank(), labelled = label != null, modifier = Modifier.padding(insets))
                } else {
                    // Selecting by hand: hold a card to start, then slide
                    // across the wall to take the neighbours. Reading the
                    // gesture once here rather than card by card is what
                    // makes the slide possible at all.
                    fun take(point: Offset) {
                        val id = cards.at(point) ?: return
                        if (id !in selected) {
                            selected = selected + id
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                    }

                    LazyVerticalStaggeredGrid(
                        columns = StaggeredGridCells.Fixed(gridColumns),
                        state = gridState,
                        userScrollEnabled = !sweeping,
                        modifier = Modifier
                            .fillMaxSize()
                            // Right before the gesture reader, with no layout
                            // modifier between them, so both speak of the
                            // same coordinates.
                            .onGloballyPositioned { cards.origin = it }
                            .pointerInput(Unit) {
                                detectSelectionGestures(
                                    onTap = { point ->
                                        val id = cards.at(point)
                                        if (id != null) {
                                            if (selected.isEmpty()) {
                                                open(id)
                                            } else {
                                                selected = toggle(selected, id)
                                            }
                                        }
                                    },
                                    // The long press reached on a card: the wall stops scrolling and the press is felt,
                                    // before the finger says hold or sweep.
                                    onHoldStart = { point ->
                                        if (cards.at(point) != null) {
                                            sweeping = true
                                            finger = point
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        }
                                    },
                                    // Held still: the note's menu, or with notes already selected the note taken or
                                    // left as a long press did before.
                                    onHold = { point ->
                                        val id = cards.at(point)
                                        if (id != null) {
                                            if (selected.isEmpty()) {
                                                // The note itself with its bounds, read from the list as it is now.
                                                val note = loaded?.firstOrNull { it.id == id }
                                                cards.boundsOf(id)?.let { bounds -> if (note != null) held = note to bounds }
                                            } else {
                                                selected = toggle(selected, id)
                                            }
                                        }
                                    },
                                    onSweepStart = { point ->
                                        val id = cards.at(point)
                                        if (id != null) {
                                            finger = point
                                            selected = toggle(selected, id)
                                        }
                                    },
                                    onSweepMove = { point ->
                                        if (sweeping) {
                                            finger = point
                                            take(point)
                                        }
                                    },
                                    onEdge = { direction ->
                                        if (sweeping) edge = direction
                                    },
                                    onSweepEnd = {
                                        sweeping = false
                                        edge = 0f
                                    },
                                )
                            },
                        contentPadding = PaddingValues(
                            start = 12.dp,
                            end = 12.dp,
                            top = insets.calculateTopPadding() + 4.dp,
                            bottom = insets.calculateBottomPadding() + 120.dp,
                        ),
                        verticalItemSpacing = 10.dp,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (pinned.isNotEmpty() && query.isBlank()) {
                            item(span = androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan.FullLine) {
                                SectionLabel(stringResource(R.string.section_pinned))
                            }
                            items(pinned, key = { "pinned-${it.id}" }) { note ->
                                DisposableEffect(note.id) {
                                    onDispose { cards.forget(note.id) }
                                }
                                NoteCard(
                                    note = note,
                                    timestamp = timestamp,
                                    selected = note.id in selected,
                                    modifier = Modifier
                                        .animateItem()
                                        .onGloballyPositioned { cards.put(note.id, it) }
                                        // Hidden in place while HoldMenu lifts its copy (HoldMenu.kt's caller).
                                        .graphicsLayer { alpha = if (held?.first?.id == note.id) 0f else 1f },
                                )
                            }
                            if (others.isNotEmpty()) {
                                item(span = androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan.FullLine) {
                                    SectionLabel(stringResource(R.string.section_others))
                                }
                            }
                        }
                        items(if (query.isBlank()) others else notes, key = { it.id }) { note ->
                            DisposableEffect(note.id) {
                                onDispose { cards.forget(note.id) }
                            }
                            NoteCard(
                                note = note,
                                timestamp = timestamp,
                                selected = note.id in selected,
                                modifier = Modifier
                                    .animateItem()
                                    .onGloballyPositioned { cards.put(note.id, it) }
                                    .graphicsLayer { alpha = if (held?.first?.id == note.id) 0f else 1f },
                            )
                        }
                    }
                }
                }

                // The dock floats over the wall, so the grid keeps its
                // full height and cards pass under the pill. While notes are
                // selected the same spot carries the actions instead, which
                // keeps every button under the thumb that just held a card.
                if (selected.isNotEmpty()) {
                    SelectionBar(
                        count = selected.size,
                        folder = folder,
                        onClose = { clear() },
                        onPin = {
                            val pin = chosen.any { !it.pinned }
                            act { repository.setPinned(ids, pin) }
                        },
                        onColor = { asking = Ask.COLOR },
                        onLabels = { asking = Ask.LABELS },
                        onArchive = { act { repository.archive(ids) } },
                        onTrash = { act { repository.moveToTrash(ids) } },
                        onRestore = { act { repository.restore(ids) } },
                        onDeleteForever = { asking = Ask.DELETE },
                        onExport = { exporting = true },
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                } else {
                    if (folder == Folder.DELETED && notes.isNotEmpty()) {
                        // On the right, clear of the dock, so emptying the
                        // bin is never a neighbour of a button pressed by
                        // habit.
                        // The kit's BoldButton, filled for the place's one main action.
                        BoldButton(
                            onClick = { asking = Ask.EMPTY },
                            filled = true,
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .windowInsetsPadding(
                                    WindowInsets.safeDrawing.only(
                                        WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom,
                                    ),
                                )
                                .padding(end = 16.dp, bottom = 88.dp),
                        ) {
                            Text(stringResource(R.string.action_empty_trash))
                        }
                    }
                    NoteDock(
                        // Settings and the search have their round panes at the top (the user, 2026-10-17).
                        order = dockOrder.filter { it != DockItem.SETTINGS && it != DockItem.SEARCH },
                        columns = columns,
                        selected = DockItem.HOME,
                        onAction = { item ->
                            when (item) {
                                DockItem.HOME -> onHome()
                                DockItem.SEARCH -> searchFocus.requestFocus()
                                DockItem.LAYOUT -> onColumnsChange(if (columns == 2) 1 else 2)
                                DockItem.LIST -> onCreate(NoteType.LIST)
                                DockItem.NOTE -> onCreate(NoteType.NOTE)
                                DockItem.SETTINGS -> onSettings()
                            }
                        },
                        onReorder = onDockReorder,
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }
            }
        }
        }
    }

    // The wall keeps moving while the finger rests against an edge, and
    // whatever arrives under it joins the selection.
    LaunchedEffect(edge) {
        if (edge != 0f) {
            while (true) {
                gridState.scrollBy(edge * 26f)
                val id = cards.at(finger)
                if (id != null && id !in selected) {
                    selected = selected + id
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
                withFrameNanos { }
            }
        }
    }

    // A note held still: its actions as HoldMenu's groups, the selection bar's own for the place on screen, in the
    // bar's order (Select first), the dangerous one last in red. Each runs the bar's handler of this screen
    // (onPin, onArchive, onTrash, onRestore, onDeleteForever, onColor, onLabels, onExport) on that note alone; Colour,
    // Labels, Export and Delete for good open the bar's own dialogs, aimed at it.
    // https://github.com/213YaZ786/Notes/blob/main/app/src/main/java/com/yaz/notes/ui/notes/SelectionBar.kt#SelectionBar
    // and HoldMenu's caller
    // https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/ui/component/HoldMenu.kt#L84-L88
    // not ported: SelectionBar's BarAction and its Clear the selection (the menu closes by a tap outside or Back)
    // As FolderZone composes HoldMenu while its menuOpen flag is set, from the item it holds, HoldMenu is composed from
    // the held copy, never looked up in the list: an action that takes the note out of the list (Archive, Move to
    // trash) cannot take the menu away before its close calls onDismiss.
    // https://raw.githubusercontent.com/213YaZ786/Frontr/main/app/src/main/java/com/frontr/app/feature/accounts/FoldersScreen.kt#FolderZone
    val holding = held
    if (holding != null) {
        val heldNote = holding.first
        val one = listOf(heldNote.id)
        val actions = buildList {
            add(HoldAction(ImageVector.vectorResource(R.drawable.ic_check), stringResource(R.string.action_select)) {
                selected = setOf(heldNote.id)
            })
            when (folder) {
                Folder.DELETED -> {
                    add(HoldAction(ImageVector.vectorResource(R.drawable.ic_restore), stringResource(R.string.action_restore)) {
                        scope.launch { repository.restore(one) }
                    })
                    add(HoldAction(ImageVector.vectorResource(R.drawable.ic_delete), stringResource(R.string.action_delete_forever), danger = true) {
                        aimed = one
                        asking = Ask.DELETE
                    })
                }
                Folder.ARCHIVED -> {
                    add(HoldAction(ImageVector.vectorResource(R.drawable.ic_unarchive), stringResource(R.string.action_unarchive)) {
                        scope.launch { repository.restore(one) }
                    })
                }
                Folder.NOTES -> {
                    val pin = !heldNote.pinned
                    add(
                        HoldAction(
                            ImageVector.vectorResource(if (pin) R.drawable.ic_pin else R.drawable.ic_pin_off),
                            stringResource(if (pin) R.string.action_pin else R.string.action_unpin),
                        ) { scope.launch { repository.setPinned(one, pin) } },
                    )
                    add(HoldAction(ImageVector.vectorResource(R.drawable.ic_archive), stringResource(R.string.action_archive)) {
                        scope.launch { repository.archive(one) }
                    })
                }
            }
            if (folder != Folder.DELETED) {
                add(HoldAction(ImageVector.vectorResource(R.drawable.ic_palette), stringResource(R.string.action_color)) {
                    aimed = one
                    asking = Ask.COLOR
                })
                add(HoldAction(ImageVector.vectorResource(R.drawable.ic_label), stringResource(R.string.action_labels)) {
                    aimed = one
                    asking = Ask.LABELS
                })
                add(HoldAction(ImageVector.vectorResource(R.drawable.ic_export), stringResource(R.string.action_export)) {
                    aimed = one
                    exporting = true
                })
                add(HoldAction(ImageVector.vectorResource(R.drawable.ic_delete), stringResource(R.string.action_delete), danger = true) {
                    scope.launch { repository.moveToTrash(one) }
                })
            }
        }
        HoldMenu(bounds = holding.second, actions = actions, onDismiss = { held = null }) {
            NoteCard(note = heldNote, timestamp = timestamp, selected = false)
        }
    }
    // A held note that is no longer in the list (taken out from elsewhere while it was held) is let go, so its card
    // never comes back hidden when the note returns (Unarchive, Put back). FolderZone's state goes with its item.
    LaunchedEffect(loaded) {
        val list = loaded ?: return@LaunchedEffect
        val kept = held ?: return@LaunchedEffect
        if (list.none { it.id == kept.first.id }) held = null
    }

    // The selection (or the note aimed at from the menu) is read when a format is picked, so it can be cleared
    // afterwards without the export losing its notes.
    ExportControl(
        visible = exporting,
        notes = { targetNotes },
        onDismiss = {
            exporting = false
            aimed = null
        },
    )

    Dialogs(
        asking = asking,
        labelsOfSelection = targetNotes.flatMap { it.labels }.toSet(),
        allLabels = allLabels,
        onClose = {
            asking = Ask.NONE
            aimed = null
        },
        onColor = { color ->
            val picked = targets
            act { repository.setColor(picked, color) }
        },
        onLabel = { name, on ->
            val picked = targets
            scope.launch { repository.setLabel(picked, name, on) }
        },
        onEmpty = {
            // Everything in the bin, not just what is selected.
            val binned = notes.map { it.id }
            act {
                val files = repository.deleteForever(binned)
                for (file in files) AppGraph.attachments.delete(file)
            }
        },
        onDelete = {
            val picked = targets
            act {
                val files = repository.deleteForever(picked)
                for (file in files) AppGraph.attachments.delete(file)
            }
        },
    )
}

private enum class Ask { NONE, COLOR, LABELS, DELETE, EMPTY }

private fun toggle(selected: Set<Long>, id: Long): Set<Long> =
    if (id in selected) selected - id else selected + id

/**
 * The pill on top, floating over the wall rather than glued to the edges.
 *
 * Written from Material pieces rather than the M3 SearchBar, whose shape
 * moves from release to release and which brings a full screen mode this app
 * does not want. Unlike a TopAppBar it applies no window inset of its own,
 * which is why topBarInsets is here: without it the pill sits under the
 * status bar.
 */
@Composable
private fun NotesSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    folder: Folder,
    focusRequester: FocusRequester,
    actions: @Composable () -> Unit,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    // The search behind one magnifier that opens into the field, as the SMS app's list
    // (its ConversationsScreen) after Material 3's search from an app bar icon
    // (https://m3.material.io/components/search/guidelines); the dock has no search of
    // its own (the user, 2026-10-17).
    var open by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val shown = open || query.isNotEmpty()
    androidx.compose.runtime.LaunchedEffect(open) { if (open && query.isEmpty()) runCatching { focusRequester.requestFocus() } }
    if (!shown) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(topBarInsets)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RoundPane(R.drawable.ic_search, R.string.action_search, false) { open = true }
            actions()
        }
        return
    }
    // Open, the field takes the line, as Frontr's search page lays its GlassSearchField alone across the page, with the
    // folder's hint as the placeholder, the close as the trailing icon and the keyboard's search folding it away. The
    // places of the notes come back with the close: beside the field they left it no room for its words.
    // https://raw.githubusercontent.com/213YaZ786/Frontr/main/app/src/main/java/com/frontr/app/feature/search/SearchScreen.kt#L176-L202
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(topBarInsets)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GlassSearchField(
            value = query,
            onValueChange = onQueryChange,
            placeholder = stringResource(folderHint(folder)),
            leadingIcon = {
                Icon(painter = painterResource(R.drawable.ic_search), contentDescription = null)
            },
            trailingIcon = {
                // Close folds the field back into its magnifier, the words cleared.
                IconButton(onClick = {
                    onQueryChange("")
                    open = false
                    keyboard?.hide()
                }) {
                    Icon(
                        painter = painterResource(R.drawable.ic_close),
                        contentDescription = stringResource(R.string.action_clear_search),
                    )
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
            focusRequester = focusRequester,
            // Capped, so the pill stays a pill on a tablet instead of
            // stretching into a banner.
            modifier = Modifier.widthIn(max = 720.dp).fillMaxWidth(),
        )
    }
}

/**
 * Frontr's search field in the pill's zone: Material's TextField, its containers and indicators clear so the glass of
 * the zone shows through, the words from the start with the cursor before the placeholder, as every Android field.
 * The zone is the pill's FloatingSurface in place of Frontr's ZoneSurface: it floats over the wall it bends, clearer
 * and more strongly bent than the dock, so it reads as glass even with nothing scrolled under it yet.
 * https://raw.githubusercontent.com/213YaZ786/Frontr/main/app/src/main/java/com/frontr/app/ui/component/GlassSearchField.kt#GlassSearchField
 */
@Composable
private fun GlassSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    focusRequester: FocusRequester? = null,
) {
    val shape = androidx.compose.material3.ShapeDefaults.ExtraLarge
    val clear = Color.Transparent
    FloatingSurface(shape = shape, modifier = modifier, elevation = 0.dp, lens = 1.7f, clarity = 0.55f) {
        TextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            shape = shape,
            placeholder = { Text(placeholder) },
            leadingIcon = leadingIcon,
            trailingIcon = trailingIcon,
            colors = TextFieldDefaults.colors(
                focusedContainerColor = clear,
                unfocusedContainerColor = clear,
                disabledContainerColor = clear,
                focusedIndicatorColor = clear,
                unfocusedIndicatorColor = clear,
                disabledIndicatorColor = clear,
                focusedTextColor = MaterialTheme.colorScheme.onSurface,
                unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
            ),
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            modifier = Modifier.fillMaxWidth().then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier),
        )
    }
}

/**
 * Notally's places of the notes (Notes, Archived, Deleted, Labels) as round
 * panes of glass, the one on screen in the accent; touched again it leads
 * back to the notes. The look of Apple's Liquid Glass buttons over the
 * content (https://developer.apple.com/design/human-interface-guidelines/materials).
 */
@Composable
private fun FolderActions(
    folder: Folder,
    labels: List<String>,
    activeLabel: String,
    onFolder: (Folder) -> Unit,
    onLabel: (String) -> Unit,
    onSettings: () -> Unit,
) {
    RoundPane(R.drawable.ic_archive, R.string.folder_archive, folder == Folder.ARCHIVED) {
        onFolder(if (folder == Folder.ARCHIVED) Folder.NOTES else Folder.ARCHIVED)
    }
    RoundPane(R.drawable.ic_delete, R.string.folder_trash, folder == Folder.DELETED) {
        onFolder(if (folder == Folder.DELETED) Folder.NOTES else Folder.DELETED)
    }
    if (labels.isNotEmpty()) {
        var open by remember { mutableStateOf(false) }
        Box {
            RoundPane(R.drawable.ic_label, R.string.drawer_labels, activeLabel.isNotEmpty()) { open = true }
            com.yaz.notes.ui.LabelMenu(open, labels, activeLabel, onDismiss = { open = false }) { picked ->
                open = false
                onLabel(if (picked == activeLabel) "" else picked)
            }
        }
    }
    RoundPane(R.drawable.ic_settings, R.string.settings_title, false, onSettings)
}

/**
 * One round pane of glass with its icon, as tall as the search pill: Material 3's
 * IconButton (a clipped circle, clickable, one centred icon; AndroidX
 * https://android.googlesource.com/platform/frameworks/support/+/refs/heads/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/IconButton.kt)
 * inside the app's FloatingSurface glass.
 */
@Composable
private fun RoundPane(icon: Int, label: Int, on: Boolean, onClick: () -> Unit) {
    FloatingSurface(shape = CircleShape, accent = on, elevation = 0.dp, lens = 1.7f, clarity = 0.55f) {
        Box(
            modifier = Modifier.size(52.dp).clip(CircleShape).clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(icon),
                contentDescription = stringResource(label),
                // On the accent, light by night as Modules' FloatingPane (accent && dark -> onSurface). Without glass,
                // the night of the theme chosen in Settings, read from the scheme as Frontr's ZoneColors' isDark:
                // https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/ui/theme/ZoneColors.kt#isDark
                tint = when {
                    !on -> MaterialTheme.colorScheme.onSurfaceVariant
                    com.yaz.notes.ui.glass.LocalGlass.current?.dark
                        ?: (MaterialTheme.colorScheme.background.luminance() < 0.5f) -> MaterialTheme.colorScheme.onSurface
                    else -> MaterialTheme.colorScheme.onPrimaryContainer
                },
            )
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        // Every title in the accent (the user, 2026-10-31), as Modules' SettingsSectionTitle.
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 6.dp, top = 10.dp, bottom = 2.dp),
    )
}

@Composable
private fun EmptyState(folder: Folder, searching: Boolean, labelled: Boolean, modifier: Modifier = Modifier) {
    // The shared empty zone (Modules base EmptyZone), as every app's empty screens: icon on Sunny and one line,
    // each view its own (Suite U2), no hint telling how to use the app; an empty message draws nothing.
    val (title, icon) = when {
        searching -> R.string.empty_search_title to R.drawable.ic_search
        folder == Folder.ARCHIVED -> R.string.empty_archive_title to R.drawable.ic_archive
        folder == Folder.DELETED -> R.string.empty_trash_title to R.drawable.ic_delete
        labelled -> R.string.empty_label_title to R.drawable.ic_label
        else -> R.string.empty_notes_title to R.drawable.ic_note
    }
    com.yaz.notes.ui.component.EmptyZone(
        title = stringResource(title),
        message = "",
        icon = androidx.compose.ui.graphics.vector.ImageVector.vectorResource(icon),
        modifier = modifier.fillMaxSize(),
    )
}

@Composable
private fun Dialogs(
    asking: Ask,
    labelsOfSelection: Set<String>,
    allLabels: List<String>,
    onClose: () -> Unit,
    onColor: (com.yaz.notes.model.NoteColor) -> Unit,
    onLabel: (String, Boolean) -> Unit,
    onDelete: () -> Unit,
    onEmpty: () -> Unit,
) {
    when (asking) {
        Ask.NONE -> Unit
        Ask.COLOR -> ColorDialog(onDismiss = onClose, onPick = onColor)
        Ask.LABELS -> LabelDialog(
            labels = allLabels,
            checked = labelsOfSelection,
            onToggle = onLabel,
            onCreate = { name -> onLabel(name, true) },
            onDismiss = onClose,
        )
        Ask.DELETE -> ConfirmDialog(
            title = R.string.action_delete_forever,
            message = R.string.delete_forever_message,
            onConfirm = onDelete,
            onDismiss = onClose,
        )
        Ask.EMPTY -> ConfirmDialog(
            title = R.string.action_empty_trash,
            message = R.string.empty_trash_message,
            onConfirm = onEmpty,
            onDismiss = onClose,
        )
    }
}

private fun folderHint(folder: Folder): Int = when (folder) {
    Folder.NOTES -> R.string.search_notes
    Folder.ARCHIVED -> R.string.search_archive
    Folder.DELETED -> R.string.search_trash
}

/**
 * The suite's long press menu for a held note, Frontr's HoldMenu (the panes kit's, which Notes keeps out of its sync,
 * apps.conf skip): the note lifts out of its place, crisp, over the wall blurred 24 dp under the dim (BlurBehind), and
 * travels to the middle of the screen; under it the actions are GlassMenu's grouped menu, every row centred, the
 * dangerous ones last in a group of their own in the error colour ([HoldPalette]). The whole block is centred both ways.
 * A tap outside or Back closes it, the note travelling back to its place first.
 * https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/ui/component/HoldMenu.kt#HoldMenu
 * [bounds] are the card's in the root's coordinates (CardBounds), so the view's own place on the screen is added as is.
 * not ported: reactions, chosen, onReact, onMoreReactions, moreIcon, rowSize, rowY (the bar of emoji over the item:
 * notes have no reactions), haptics (it ticks only for a reaction; the wall gives the long press its own),
 * LocalReadableInset (the wall has no readable column: the window is the column)
 */
@Composable
private fun HoldMenu(
    bounds: Rect,
    actions: List<HoldAction>,
    onDismiss: () -> Unit,
    held: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val gap = with(density) { 10.dp.roundToPx() }
    val edge = with(density) { 12.dp.roundToPx() }
    var listSize by remember { mutableStateOf(IntSize.Zero) }
    // The pane's height with all its rows, reported by HoldPalette, whatever room it is given.
    var naturalPane by remember { mutableIntStateOf(0) }
    // The item's own window: the bounds are in its coordinates, the dialog's window may sit elsewhere.
    val host = LocalView.current
    val heldBounds = bounds
    // The item's lift (0 at rest, 1 lifted) and the veil and panes' fade. Closing runs the lift back to 0 while the
    // veil and panes fade, then calls onDismiss, so nothing drops in one frame.
    val rise = remember { Animatable(0f) }
    val fade = remember { Animatable(1f) }
    // The item's way from its own place (0) to its centred one (1).
    val travel = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var closing by remember { mutableStateOf(false) }
    var dialogWindow by remember { mutableStateOf<android.view.Window?>(null) }
    // [after] runs once the menu is gone: an action starts on an item that is back in place.
    fun close(after: () -> Unit = {}) {
        if (closing) return
        closing = true
        scope.launch {
            // One progress, 250 ms accelerating (SystemUI's STANDARD_ACCELERATE, PathInterpolator(0.3, 0, 1, 1)),
            // fades the veil, the panes, the blur and the dim while the copy springs back; whichever ends last.
            val fading = launch { fade.animateTo(0f, tween(250, easing = CubicBezierEasing(0.3f, 0f, 1f, 1f))) }
            // The item travels back to its own place on the spring it came by.
            val back = launch { travel.animateTo(0f, spring(SpringDefaultSpatialDamping, SpringDefaultSpatialStiffness)) }
            rise.animateTo(0f, spring(dampingRatio = 1f, stiffness = 500f))
            fading.join()
            back.join()
            // Hide the window, then dismiss: the original card shows in this same frame.
            dialogWindow?.decorView?.visibility = android.view.View.INVISIBLE
            onDismiss()
            after()
        }
    }
    // A window of its own over the screen, which the app blurs behind it: Dialog with usePlatformDefaultWidth = false
    // and decorFitsSystemWindows = false, BlurBehind and rememberCrossWindowBlur from ZoneDialog.kt.
    Dialog(
        onDismissRequest = { close() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        // The activity's own screen blurred 24 dp (Android 12 and later); below, BlurBehind gives a stronger dim.
        val blur = rememberCrossWindowBlur()
        val dialogView = LocalView.current
        LaunchedEffect(dialogView) { dialogWindow = (dialogView.parent as? DialogWindowProvider)?.window }
        // Blur and dim rise with the lift and fall with the close, the window's own animations off.
        BlurBehind(
            radiusDp = 24,
            blur = blur,
            strength = { minOf(rise.value.coerceIn(0f, 1f), fade.value) },
            noWindowAnimation = true,
        )
        // Where the dialog's window starts on the screen, against the item's.
        var origin by remember { mutableStateOf<Offset?>(null) }
        val bounds = origin?.let { at ->
            val hostAt = IntArray(2).also { host.getLocationOnScreen(it) }
            heldBounds.translate(Offset(hostAt[0].toFloat(), hostAt[1].toFloat()) - at)
        } ?: heldBounds
        Box(
            Modifier
                .fillMaxSize()
                .onGloballyPositioned { origin = it.positionOnScreen() }
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = { close() }),
        ) {
            var window by remember { mutableStateOf(IntSize.Zero) }
            Box(Modifier.fillMaxSize().onSizeChanged { window = it })
            // The actions are centred in the window: Alignment.CenterHorizontally aligns their width in the window's,
            // (space - size) / 2 rounded, the same in both directions. The item keeps its own x.
            val layoutDirection = LocalLayoutDirection.current
            fun xFor(width: Int): Int = Alignment.CenterHorizontally.align(width, window.width, layoutDirection)
            // The item itself, above the veil, lifted a little.
            LaunchedEffect(Unit) { rise.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = 500f)) }
            // Nothing is drawn until the window's origin and every size are measured: no frame at a guessed place.
            val ready = origin != null && window.width > 0 && listSize != IntSize.Zero
            // Once measured, the item travels from its own place to its centred one on Material 3 Expressive's default
            // spatial spring, the defaultSpatialSpec of MotionScheme.expressive().
            LaunchedEffect(ready) {
                if (ready && !closing) travel.animateTo(1f, spring(SpringDefaultSpatialDamping, SpringDefaultSpatialStiffness))
            }
            // The room is the window less the system bars (WindowInsets.safeDrawing) and the edge margin. The block (the
            // lifted item, the gap and the groups) is centred in it, always. Taller than the room (the 200 % font, a
            // tall note), the item stays whole if it fits with a first part of the pane, else it is clipped to a
            // quarter of the window with a soft fade at the cut, then the pane takes the rest and its groups scroll.
            val bars = WindowInsets.safeDrawing
            val top = bars.getTop(density) + edge
            val bottomLimit = window.height - bars.getBottom(density) - edge
            val msgTop = bounds.top.roundToInt()
            val msgH = bounds.height.roundToInt()
            // The lift below (scale up to 1.05 around the centre, 4 dp up) draws the item beyond its bounds: its top
            // edge rises by half the growth plus 4 dp, its bottom edge drops by half the growth less 4 dp; the gaps
            // are kept beyond those edges.
            val rise4 = with(density) { 4.dp.roundToPx() }
            // The lift's scale is capped so the copy is never wider than the window less a 16 dp gutter on each side.
            val gutter = with(density) { 16.dp.toPx() }
            val liftScale = if (window.width > 0 && bounds.width > 0f) minOf(1.05f, (window.width - 2 * gutter) / bounds.width) else 1.05f
            val growth = (msgH * (liftScale - 1f) / 2f).roundToInt()
            val liftTop = growth + rise4
            val liftBottom = (growth - rise4).coerceAtLeast(0)
            // Lifted, the copy's edges are brought inside the gutter when they would cross it, the shift growing with
            // the lift so the copy still starts exactly on the original.
            val liftedLeft = bounds.center.x - bounds.width * liftScale / 2f
            val liftedRight = bounds.center.x + bounds.width * liftScale / 2f
            val inward = (gutter - liftedLeft).coerceAtLeast(0f) - (liftedRight - (window.width - gutter)).coerceAtLeast(0f)
            // What goes above the item's lifted top: only the lift (no reactions bar).
            val headH = liftTop
            val total = bottomLimit - top
            val stacked = window.height > 0 && headH + msgH + liftBottom + gap + naturalPane > total
            val paneMin = minOf(naturalPane, with(density) { 220.dp.roundToPx() })
            val shownH = if (!stacked || total - headH - gap - liftBottom - msgH >= paneMin) msgH else minOf(msgH, window.height / 4)
            val paneRoom = total - headH - shownH - liftBottom - gap
            val stackH = headH + shownH + liftBottom + gap + minOf(naturalPane, paneRoom).coerceAtLeast(0)
            val stackTop = top + Alignment.CenterVertically.align(stackH, total).coerceAtLeast(0)
            val msgY = stackTop + headH
            val listY = msgY + shownH + liftBottom + gap
            val paneMax = if (window.height <= 0) Dp.Unspecified else with(density) { paneRoom.coerceAtLeast(0).toDp() }
            // The item itself, above the veil, lifted a little; clipped with a fade when only part of it fits. It is
            // drawn from its own place to its centred one as [travel] goes from 0 to 1.
            val clipped = shownH < msgH
            Box(
                Modifier
                    .offset { IntOffset(bounds.left.roundToInt(), msgTop + ((msgY - msgTop) * travel.value).roundToInt()) }
                    // fixed size: the held item's own measured bounds, so the copy lands exactly on the original
                    .size(with(density) { bounds.width.toDp() }, with(density) { shownH.toDp() })
                    .graphicsLayer {
                        alpha = if (ready) 1f else 0f
                        val s = 1f + (liftScale - 1f) * rise.value
                        scaleX = s
                        scaleY = s
                        translationX = if (window.width > 0) inward * rise.value else 0f
                        translationY = -4.dp.toPx() * rise.value
                    }
                    // Cut short, the end fades out instead of ending on a hard line: the layer is drawn offscreen and a
                    // gradient from opaque to transparent is drawn over its last 48 dp with BlendMode.DstIn.
                    .then(
                        if (clipped) {
                            Modifier
                                .clipToBounds()
                                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                                .drawWithContent {
                                    drawContent()
                                    drawRect(
                                        brush = Brush.verticalGradient(
                                            colors = listOf(Color.Black, Color.Transparent),
                                            startY = size.height - 48.dp.toPx(),
                                            endY = size.height,
                                        ),
                                        blendMode = BlendMode.DstIn,
                                    )
                                }
                        } else {
                            Modifier
                        },
                    ),
            ) {
                if (clipped) {
                    // fixed size: the item laid out at its whole measured bounds, then cut by the box above
                    Box(Modifier.wrapContentSize(Alignment.TopStart, unbounded = true).size(with(density) { bounds.width.toDp() }, with(density) { msgH.toDp() })) { held() }
                } else {
                    held()
                }
            }

            HoldPalette(
                actions,
                { after -> close(after) },
                Modifier
                    .offset { IntOffset(xFor(listSize.width), listY) }
                    .onSizeChanged { listSize = it }
                    .graphicsLayer { alpha = if (ready) fade.value else 0f },
                maxHeight = paneMax,
                onNatural = { naturalPane = it },
            )
        }
    }
}

/**
 * One action of a held note's menu: its icon, its word, red when it takes something away.
 * https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/ui/component/HoldMenu.kt#HoldAction
 */
private data class HoldAction(val icon: ImageVector, val label: String, val danger: Boolean = false, val run: () -> Unit)

/**
 * The actions as Material 3 Expressive's grouped menu, in the kit's glass: GlassMenu.kt's DropdownMenuGroup and
 * DropdownMenuItem, the groups spaced by GroupSpacing. Every action that takes nothing away in a first group, in the
 * caller's order; the dangerous ones in a last group of their own, word and icon in the error colour. The column is
 * GlassMenu's width, 280 dp at most, never wider than the window less 16 dp on each side; each group grows in a beat
 * after the one above it ([popIn]) and each row rises into it, one after the other. Taller than [maxHeight], the groups
 * scroll and the column stays on screen.
 * https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/ui/component/HoldMenu.kt#HoldPalette
 */
@Composable
private fun HoldPalette(
    actions: List<HoldAction>,
    onClose: (after: () -> Unit) -> Unit,
    modifier: Modifier,
    maxHeight: Dp = Dp.Unspecified,
    onNatural: (Int) -> Unit = {},
) {
    val density = LocalDensity.current
    val width = minOf(HoldMenuWidth, (LocalConfiguration.current.screenWidthDp - 2 * 16).dp.coerceAtLeast(0.dp))
    val groups = listOf(actions.filterNot { it.danger }, actions.filter { it.danger }).filter { it.isNotEmpty() }
    // The groups' whole height, whatever room they are given; past [maxHeight] the column scrolls.
    var natural by remember { mutableIntStateOf(0) }
    val scrolls = maxHeight.isSpecified && natural > with(density) { maxHeight.roundToPx() }
    val scrollState = rememberScrollState()
    // Over the dimmed screen in a window of its own the groups float on no backdrop, as GlassMenu provides it.
    CompositionLocalProvider(LocalGlassBackdrop provides null) {
        Column(
            modifier
                .widthIn(max = width)
                .then(if (scrolls) Modifier.heightIn(max = maxHeight).verticalScroll(scrollState) else Modifier),
        ) {
            Column(
                Modifier.onSizeChanged {
                    natural = it.height
                    onNatural(it.height)
                },
                verticalArrangement = Arrangement.spacedBy(GroupSpacing),
            ) {
                groups.forEachIndexed { index, group ->
                    Box(Modifier.popIn(index + 1)) {
                        DropdownMenuGroup(index = index, count = groups.size) {
                            group.forEachIndexed { i, action ->
                                val order = groups.take(index).sumOf { it.size } + i
                                val rise = remember { Animatable(1f) }
                                LaunchedEffect(Unit) {
                                    delay(30L * order)
                                    rise.animateTo(0f, spring(dampingRatio = 0.5f, stiffness = 500f))
                                }
                                val color = if (action.danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                                Box(
                                    Modifier.graphicsLayer {
                                        translationY = rise.value * 8.dp.toPx()
                                        alpha = 1f - rise.value
                                    },
                                ) {
                                    DropdownMenuItem(
                                        text = action.label,
                                        onClick = { onClose(action.run) },
                                        color = color,
                                        leadingIcon = {
                                            Icon(
                                                action.icon,
                                                contentDescription = null,
                                                modifier = Modifier.size(24.dp),
                                                tint = if (action.danger) color else LocalContentColor.current,
                                            )
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// GlassMenu.kt's MenuWidth (private there): the grouped menu's width.
private val HoldMenuWidth = 280.dp

// Material 3 Expressive's default spatial spring, the tokens MotionScheme.expressive() builds its defaultSpatialSpec from
// (ExpressiveMotionTokens is internal to material3).
// https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/tokens/ExpressiveMotionTokens.kt#SpringDefaultSpatialDamping
private const val SpringDefaultSpatialDamping = 0.8f
private const val SpringDefaultSpatialStiffness = 380.0f

/**
 * Grows from small with a spring, the second part a beat after the first.
 * https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/ui/component/HoldMenu.kt#popIn
 */
@Composable
private fun Modifier.popIn(order: Int): Modifier {
    val grow = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(30L * order)
        grow.animateTo(1f, spring(dampingRatio = 0.6f, stiffness = 600f))
    }
    return graphicsLayer {
        val s = 0.6f + 0.4f * grow.value
        scaleX = s
        scaleY = s
        alpha = grow.value.coerceIn(0f, 1f)
    }
}
