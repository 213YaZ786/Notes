package com.yaz.notes.ui.notes

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import com.yaz.notes.ui.component.FloatingSurface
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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.yaz.notes.AppGraph
import com.yaz.notes.R
import com.yaz.notes.model.DockItem
import com.yaz.notes.model.Folder
import com.yaz.notes.model.Note
import com.yaz.notes.model.NoteTimestamp
import com.yaz.notes.model.NoteType
import com.yaz.notes.ui.topBarInsets
import kotlinx.coroutines.launch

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
                                    onSweepStart = { point ->
                                        val id = cards.at(point)
                                        if (id != null) {
                                            sweeping = true
                                            finger = point
                                            selected = toggle(selected, id)
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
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
                                        .onGloballyPositioned { cards.put(note.id, it) },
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
                                    .onGloballyPositioned { cards.put(note.id, it) },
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
                        Button(
                            onClick = { asking = Ask.EMPTY },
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

    // The selection is read when a format is picked, so it can be cleared
    // afterwards without the export losing its notes.
    ExportControl(
        visible = exporting,
        notes = { chosen },
        onDismiss = { exporting = false },
    )

    Dialogs(
        asking = asking,
        labelsOfSelection = chosen.flatMap { it.labels }.toSet(),
        allLabels = allLabels,
        onClose = { asking = Ask.NONE },
        onColor = { color -> act { repository.setColor(ids, color) } },
        onLabel = { name, on -> scope.launch { repository.setLabel(ids, name, on) } },
        onEmpty = {
            // Everything in the bin, not just what is selected.
            val targets = notes.map { it.id }
            act {
                val files = repository.deleteForever(targets)
                for (file in files) AppGraph.attachments.delete(file)
            }
        },
        onDelete = {
            val targets = ids
            act {
                val files = repository.deleteForever(targets)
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
    // One line at the top, as the SMS app's list (Modules panes kit, FloatingTop):
    // the search pill, then the places of the notes as round panes of glass beside
    // it, where the side rail and the drawer were.
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(topBarInsets)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FloatingSurface(
            // Capped, so the pill stays a pill on a tablet instead of
            // stretching into a banner.
            modifier = Modifier.weight(1f, fill = false).widthIn(max = 720.dp).fillMaxWidth(),
            elevation = 0.dp,
            // Clearer and more strongly bent than the dock, so the pill
            // reads as glass even with nothing scrolled under it yet.
            lens = 1.7f,
            clarity = 0.55f,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Spacer(modifier = Modifier.width(12.dp))
                Box(
                    modifier = Modifier.weight(1f),
                    // Centred, empty and while typing alike (the user, 2026-10-17).
                    contentAlignment = Alignment.Center,
                ) {
                    if (query.isEmpty()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                painter = painterResource(R.drawable.ic_search),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(folderHint(folder)),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center,
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                        modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
                    )
                }
                // Close folds the field back into its magnifier, the words cleared.
                run {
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
                }
                Spacer(modifier = Modifier.width(4.dp))
            }
        }
        actions()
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
                // On the accent, light by night as Modules' FloatingPane (accent && dark -> onSurface).
                tint = when {
                    !on -> MaterialTheme.colorScheme.onSurfaceVariant
                    com.yaz.notes.ui.glass.LocalGlass.current?.dark ?: androidx.compose.foundation.isSystemInDarkTheme() ->MaterialTheme.colorScheme.onSurface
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
