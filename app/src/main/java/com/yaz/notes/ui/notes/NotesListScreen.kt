package com.yaz.notes.ui.notes

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import com.yaz.notes.ui.component.BoldButton
import com.yaz.notes.ui.component.FloatingSurface
import com.yaz.notes.ui.component.HoldAction
import com.yaz.notes.ui.component.HoldMenu
import com.yaz.notes.ui.glass.LocalGlass
import com.yaz.notes.ui.glass.LocalGlassBackdrop
import com.yaz.notes.ui.glass.glassSource
import com.yaz.notes.ui.glass.rememberGlassBackdrop
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import com.yaz.notes.ui.component.BoldIconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.foundation.clickable
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.yaz.notes.AppGraph
import com.yaz.notes.R
import com.yaz.notes.model.DockItem
import com.yaz.notes.model.Folder
import com.yaz.notes.model.Note
import com.yaz.notes.model.NoteTimestamp
import com.yaz.notes.model.NoteType
import com.yaz.notes.ui.topBarInsets
import androidx.compose.runtime.retain.retain
import androidx.compose.ui.platform.LocalContext
import com.yaz.notes.ui.userWrite
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.pluralStringResource
import com.yaz.notes.model.NoteRules
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import androidx.compose.ui.platform.LocalConfiguration
import com.yaz.notes.crypto.AttachmentStore
import com.yaz.notes.data.NoteRepository
import com.yaz.notes.model.NotesSort
import com.yaz.notes.model.comparator
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import com.yaz.notes.ui.component.LocalLeftHanded
import androidx.compose.ui.platform.LocalDensity
import com.yaz.notes.ui.component.PageGutter
import com.yaz.notes.ui.component.softTopEdge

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
    repository: NoteRepository = AppGraph.notes,
    // The last move, offered back: the app's one, shared with the editor.
    moves: NoteMoves = retain { NoteMoves(AppGraph.appScope) },
    // The order Settings keeps.
    sort: NotesSort = NotesSort(),
    // Where a duplicate's files are written; asked for when one is made.
    attachments: () -> AttachmentStore = { AppGraph.attachments },
    // The days Settings keeps a note in the trash, 0 for ever.
    autoRemoveDeletedNotesAfterDays: Int = NoteRules.TRASH_DAYS,
) {
    val searchFocus = remember { FocusRequester() }
    // Port of Now in Android's Loading state (NewsFeedUiState.Loading, used by ForYouScreen):
    // https://github.com/android/nowinandroid/blob/main/core/ui/src/main/kotlin/com/google/samples/apps/nowinandroid/core/ui/NewsFeed.kt
    // null means "not loaded yet", so the empty message waits for the first list. The state
    // is kept across folder, query and label changes, so no empty flash between two lists.
    // Retained: the list is there in the first frame on coming back from a note, Settings or the lock, so the grid
    // finds its place again.
    val kept = retain { mutableStateOf<Pair<List<Note>, Map<Long, NoteFound>>?>(null) }
    val loaded = kept.value?.first
    // What the search lit in each note, of the same list as [loaded].
    val found = kept.value?.second.orEmpty()
    val locale = LocalConfiguration.current.locales[0]
    LaunchedEffect(folder, query, label, sort, locale) {
        val flow = when {
            // The search stays in the place shown (NotallyX's BaseNoteDao.getByKeyword takes the folder and label).
            query.isNotBlank() -> repository.search(query, folder, label)
            label != null -> repository.observeLabel(label)
            else -> repository.observeFolder(folder)
        }
        // Sorted, and in a search what is lit worked out, off the main thread.
        flow.map { list ->
            val sorted = list.sortedWith(sort.comparator(locale))
            sorted to if (query.isBlank()) emptyMap() else sorted.associate { it.id to it.bind(query) }
        }.flowOn(Dispatchers.Default).collect { kept.value = it }
    }
    val notes = loaded.orEmpty()
    val allLabels by produceState(initialValue = emptyList<String>()) {
        repository.observeLabels().collect { value = it }
    }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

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
        scope.userWrite(context) { block() }
        clear()
    }

    // NotallyX's duplicateSelectedBaseNotes, on the app's scope so that leaving the screen does not cut a copy.
    // https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/viewmodel/main/fragment/NotesFragmentViewModel.kt#duplicateSelectedBaseNotes
    // not ported: showToast, getQuantityString (platform: the copies show on the wall)
    fun duplicateSelectedBaseNotes(selected: List<Note>) {
        if (selected.isEmpty()) return
        AppGraph.appScope.userWrite(context) { repository.duplicateNotes(selected, context.applicationContext, attachments()) }
    }

    val pinned = notes.filter { it.pinned }
    val others = notes.filterNot { it.pinned }
    val gridState = rememberLazyStaggeredGridState()
    var lastCount by remember { mutableStateOf(0) }
    if (selected.isNotEmpty()) lastCount = selected.size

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
                    actions = { search ->
                        FolderActions(search, folder, labels, label.orEmpty(), onFolder, onLabel, onSettings)
                    },
                    focusRequester = searchFocus,
                )
            },
            // What floats over the wall's foot, in the Scaffold's bottom bar: it measures it and hands the wall that
            // room, so the last card clears it at any height.
            bottomBar = {
                Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    // What was just moved, with Undo: over the dock, under nothing that empties the trash.
                    val waiting = moves.waiting
                    val offer = waiting?.let { moved ->
                        val ids = moved.notes.size
                        UndoOffer(pluralStringResource(moved.folderTo.movedToResId(), ids, ids), stringResource(R.string.action_undo)) {
                            scope.userWrite(context) { moves.undo() }
                        }
                    }
                    // Not while a query is typed: the screen then shows a part of the trash, the button would take all.
                    if (selected.isEmpty() && folder == Folder.DELETED && label == null && query.isBlank() && notes.isNotEmpty()) {
                        // The kit's BoldButton, filled for the place's one main action.
                        BoldButton(
                            onClick = { asking = Ask.EMPTY },
                            filled = true,
                            modifier = Modifier
                                .padding(horizontal = PageGutter),
                        ) {
                            Text(stringResource(R.string.action_empty_trash))
                        }
                    }
                    Box(modifier = Modifier.fillMaxWidth()) {
                        UndoPane(
                            offer = offer,
                            bottom = 8.dp,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    }
                    Crossfade(selected.isNotEmpty(), animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec()) { selecting ->
                        if (selecting) {
                            SelectionBar(
                                count = lastCount,
                                folder = folder,
                                onClose = { clear() },
                                onPin = {
                                    val pin = chosen.any { !it.pinned }
                                    act { repository.setPinned(ids, pin) }
                                },
                                onColor = { asking = Ask.COLOR },
                                onLabels = { asking = Ask.LABELS },
                                onArchive = { val picked = chosen; act { moves.moveNotes(repository, picked, Folder.ARCHIVED) } },
                                onTrash = { val picked = chosen; act { moves.moveNotes(repository, picked, Folder.DELETED) } },
                                onRestore = { val picked = chosen; act { moves.moveNotes(repository, picked, Folder.NOTES) } },
                                onDeleteForever = { asking = Ask.DELETE },
                                onExport = { exporting = true },
                                onDuplicate = { duplicateSelectedBaseNotes(chosen); clear() },
                            )
                        } else {
                            NoteDock(
                                // Settings and the search have their round panes at the top (the user, 2026-10-17).
                                order = dockOrder.filter { it != DockItem.SETTINGS && it != DockItem.SEARCH },
                                columns = columns,
                                selected = DockItem.HOME.takeIf { folder == Folder.NOTES && label == null },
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
                            )
                        }
                    }
                }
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

                    // Cards fade on the theme's effects spec and move on its spatial spec, never on animateItem's own.
                    val motion = MaterialTheme.motionScheme
                    LazyVerticalStaggeredGrid(
                        columns = StaggeredGridCells.Fixed(gridColumns),
                        state = gridState,
                        userScrollEnabled = !sweeping,
                        modifier = Modifier
                            // The wall fades under the top row, as the other apps' pages (the kit's softTopEdge).
                            .softTopEdge({ insets.calculateTopPadding() }, { if (gridState.canScrollBackward) 1f else 0f })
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
                            start = PageGutter,
                            end = PageGutter,
                            top = insets.calculateTopPadding() + 4.dp,
                            // What floats at the bottom, as the Scaffold measures its bottom bar.
                            bottom = insets.calculateBottomPadding(),
                        ),
                        verticalItemSpacing = 10.dp,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        // A label chosen: its name over its notes, "Pinned" and "Others" under it; a search shows none.
                        // NotallyX's label page takes the label's name as its title.
                        if (label != null && query.isBlank()) {
                            item(key = "chosen label", span = StaggeredGridItemSpan.FullLine) {
                                SectionLabel(label, TextDirection.Content, Modifier.fillMaxWidth())
                            }
                        }
                        // How long the trash keeps them, in the place of a label's name; nothing when for ever.
                        if (folder == Folder.DELETED && label == null && query.isBlank() && autoRemoveDeletedNotesAfterDays > 0) {
                            item(key = "trash delay", span = StaggeredGridItemSpan.FullLine) {
                                SectionLabel(
                                    pluralStringResource(
                                        R.plurals.trash_deleted_after,
                                        autoRemoveDeletedNotesAfterDays,
                                        autoRemoveDeletedNotesAfterDays,
                                    ),
                                )
                            }
                        }
                        items(
                            if (query.isBlank()) createItemsFromNotes(pinned + others) else notes,
                            key = { if (it is Header) "header ${it.label}" else (it as Note).id },
                            span = { if (it is Header) StaggeredGridItemSpan.FullLine else StaggeredGridItemSpan.SingleLane },
                        ) { item ->
                            if (item is Header) {
                                SectionLabel(stringResource(item.label))
                                return@items
                            }
                            val note = item as Note
                            DisposableEffect(note.id) {
                                onDispose { cards.forget(note.id) }
                            }
                            NoteCard(
                                note = note,
                                timestamp = timestamp,
                                selected = note.id in selected,
                                found = found[note.id],
                                modifier = Modifier
                                    .animateItem(motion.defaultEffectsSpec(), motion.defaultSpatialSpec(), motion.defaultEffectsSpec())
                                    .onGloballyPositioned { cards.put(note.id, it) }
                                    // Hidden in place while HoldMenu lifts its copy (HoldMenu.kt's caller).
                                    .graphicsLayer { alpha = if (held?.first?.id == note.id) 0f else 1f },
                            )
                        }
                    }
                }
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

    // A note held still opens the kit's menu (ui/component/HoldMenu.kt), no longer a port of this screen's own:
    // its actions as HoldMenu's groups, the selection's own for the place on screen, Select first, the dangerous
    // one last in red. Each does on that note alone what the selection bar does; Colour, Labels, Export and Delete
    // for good open the same dialogs, aimed at it. As HoldMenu's caller
    // https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/ui/component/HoldMenu.kt#L84-L88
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
                        scope.userWrite(context) { moves.moveNotes(repository, listOf(heldNote), Folder.NOTES) }
                    })
                    add(HoldAction(ImageVector.vectorResource(R.drawable.ic_delete), stringResource(R.string.action_delete_forever), danger = true) {
                        aimed = one
                        asking = Ask.DELETE
                    })
                }
                Folder.ARCHIVED -> {
                    add(HoldAction(ImageVector.vectorResource(R.drawable.ic_unarchive), stringResource(R.string.action_unarchive)) {
                        scope.userWrite(context) { moves.moveNotes(repository, listOf(heldNote), Folder.NOTES) }
                    })
                }
                Folder.NOTES -> {
                    val pin = !heldNote.pinned
                    add(
                        HoldAction(
                            ImageVector.vectorResource(if (pin) R.drawable.ic_pin else R.drawable.ic_pin_off),
                            stringResource(if (pin) R.string.action_pin else R.string.action_unpin),
                        ) { scope.userWrite(context) { repository.setPinned(one, pin) } },
                    )
                    add(HoldAction(ImageVector.vectorResource(R.drawable.ic_archive), stringResource(R.string.action_archive)) {
                        scope.userWrite(context) { moves.moveNotes(repository, listOf(heldNote), Folder.ARCHIVED) }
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
                add(HoldAction(ImageVector.vectorResource(R.drawable.ic_content_copy), stringResource(R.string.action_duplicate)) {
                    duplicateSelectedBaseNotes(listOf(heldNote))
                })
                add(HoldAction(ImageVector.vectorResource(R.drawable.ic_delete), stringResource(R.string.action_delete), danger = true) {
                    scope.userWrite(context) { moves.moveNotes(repository, listOf(heldNote), Folder.DELETED) }
                })
            }
        }
        HoldMenu(bounds = holding.second, actions = actions, onDismiss = { held = null }) {
            NoteCard(note = heldNote, timestamp = timestamp, selected = false, found = found[heldNote.id])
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
        colorOfSelection = targetNotes.map { it.color }.distinct().singleOrNull(),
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
            scope.userWrite(context) { repository.setLabel(picked, name, on) }
        },
        onEmpty = {
            // Everything in the bin as the database has it, never the list shown, which may be another place's.
            act {
                val files = repository.emptyTrash()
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

/** A part of the wall, its title over it. https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/data/model/Header.kt#Header */
private class Header(val label: Int)

/**
 * The wall as one list, its titles among the notes (given pinned first), so a note keeps its key when it is pinned.
 * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/UiExtensions.kt#createItemsFromNotes
 * (GPL-3.0, Philipp Kesseler and NotallyX's authors)
 * not ported: firstArchivedNote, archived (platform: the archive is its own page)
 */
private fun createItemsFromNotes(list: List<Note>): List<Any> {
    val pinned = Header(R.string.section_pinned)
    val others = Header(R.string.section_others)
    if (list.isEmpty()) {
        return list
    } else {
        val firstPinnedNote = list.indexOfFirst { baseNote -> baseNote.pinned }
        val firstUnpinnedNote = list.indexOfFirst { baseNote -> !baseNote.pinned }
        val mutableList: MutableList<Any> = list.toMutableList()
        if (firstPinnedNote != -1) {
            mutableList.add(firstPinnedNote, pinned)
            if (firstUnpinnedNote != -1) {
                mutableList.add(firstUnpinnedNote + 1, others)
            }
        }
        return mutableList
    }
}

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
    actions: @Composable (@Composable () -> Unit) -> Unit,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    // One height for the panes' row and the open field: Material's TextField, a line of text and 16 dp above and
    // below, 56 dp at least.
    val barHeight = with(LocalDensity.current) { maxOf(56.dp, MaterialTheme.typography.bodyLarge.lineHeight.toDp() + 32.dp) }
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
                .padding(horizontal = PageGutter, vertical = 8.dp)
                .heightIn(min = barHeight),
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            actions { RoundPane(R.drawable.ic_search, R.string.action_search, false) { open = true } }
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
            .padding(horizontal = PageGutter, vertical = 8.dp)
            .heightIn(min = barHeight),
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
                BoldIconButton(onClick = {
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
internal fun GlassSearchField(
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
            // Left-handed, the cross is on the other side, the magnifier taking its place.
            leadingIcon = if (LocalLeftHanded.current) trailingIcon else leadingIcon,
            trailingIcon = if (LocalLeftHanded.current) leadingIcon else trailingIcon,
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
    search: @Composable () -> Unit,
    folder: Folder,
    labels: List<String>,
    activeLabel: String,
    onFolder: (Folder) -> Unit,
    onLabel: (String) -> Unit,
    onSettings: () -> Unit,
) {
    val panes = listOf<@Composable () -> Unit>(search, {
    RoundPane(R.drawable.ic_archive, R.string.folder_archive, folder == Folder.ARCHIVED) {
        onFolder(if (folder == Folder.ARCHIVED) Folder.NOTES else Folder.ARCHIVED)
    }
    }, {
    RoundPane(R.drawable.ic_delete, R.string.folder_trash, folder == Folder.DELETED) {
        onFolder(if (folder == Folder.DELETED) Folder.NOTES else Folder.DELETED)
    }
    }, {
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
    }, {
    RoundPane(R.drawable.ic_settings, R.string.settings_title, false, onSettings)
    })
    // Left-handed, the panes are laid from the other end.
    (if (LocalLeftHanded.current) panes.asReversed() else panes).forEach { it() }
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
private fun SectionLabel(text: String, direction: TextDirection = TextDirection.Unspecified, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge.copy(textDirection = direction),
        // Every title in the accent (the user, 2026-10-31), as Modules' SettingsSectionTitle.
        color = LocalGlass.current?.headingTint ?: MaterialTheme.colorScheme.primary,
        // At the grid's gutter, with the cards.
        modifier = modifier.padding(top = 10.dp, bottom = 2.dp),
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
    // The colour the notes aimed at all share, null when they differ.
    colorOfSelection: com.yaz.notes.model.NoteColor?,
    allLabels: List<String>,
    onClose: () -> Unit,
    onColor: (com.yaz.notes.model.NoteColor) -> Unit,
    onLabel: (String, Boolean) -> Unit,
    onDelete: () -> Unit,
    onEmpty: () -> Unit,
) {
    when (asking) {
        Ask.NONE -> Unit
        Ask.COLOR -> ColorDialog(selected = colorOfSelection, onDismiss = onClose, onPick = onColor)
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
