package com.yaz.notes.ui.notes

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.zIndex
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

/**
 * androidx's drag and drop in a lazy column, a line taken by its handle: [canMove] keeps it among the places it may
 * take, [onDragStopped] is told when it is put down, or when the list leaves the page with it.
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/foundation/foundation/integration-tests/foundation-demos/src/main/java/androidx/compose/foundation/demos/LazyColumnDragAndDropDemo.kt#rememberDragDropState
 * (Apache-2.0, Copyright 2021 The Android Open Source Project)
 */
@Composable
internal fun rememberDragDropState(
    lazyListState: LazyListState,
    canMove: (Int) -> Boolean,
    onMove: (Int, Int) -> Unit,
    onDragStopped: () -> Unit,
): DragDropState {
    val scope = rememberCoroutineScope()
    // The way back is the theme's, in place of the demo's own spring.
    val settle = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
    val stopped by rememberUpdatedState(onDragStopped)
    val state =
        remember(lazyListState) {
            DragDropState(state = lazyListState, canMove = canMove, onMove = onMove, onDragStopped = { stopped() }, settle = settle, scope = scope)
        }
    LaunchedEffect(state) {
        while (true) {
            val diff = state.scrollChannel.receive()
            lazyListState.scrollBy(diff)
        }
    }
    DisposableEffect(state) { onDispose { if (state.draggingItemIndex != null) stopped() } }
    return state
}

/**
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/foundation/foundation/integration-tests/foundation-demos/src/main/java/androidx/compose/foundation/demos/LazyColumnDragAndDropDemo.kt#DragDropState
 */
internal class DragDropState(
    private val state: LazyListState,
    private val scope: CoroutineScope,
    private val canMove: (Int) -> Boolean,
    private val onMove: (Int, Int) -> Unit,
    private val onDragStopped: () -> Unit,
    private val settle: FiniteAnimationSpec<Float>,
) {
    var draggingItemIndex by mutableStateOf<Int?>(null)
        private set

    val scrollChannel = Channel<Float>()

    private var draggingItemDraggedDelta by mutableFloatStateOf(0f)
    private var draggingItemInitialOffset by mutableIntStateOf(0)
    val draggingItemOffset: Float
        get() =
            draggingItemLayoutInfo?.let { item ->
                draggingItemInitialOffset + draggingItemDraggedDelta - item.offset
            } ?: 0f

    private val draggingItemLayoutInfo: LazyListItemInfo?
        get() = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == draggingItemIndex }

    var previousIndexOfDraggedItem by mutableStateOf<Int?>(null)
        private set

    // https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/foundation/foundation/integration-tests/foundation-demos/src/main/java/androidx/compose/foundation/demos/LazyColumnDragAndDropDemo.kt#DragDropState
    var previousItemOffset = Animatable(0f)
        private set

    /** The line is known by its place, its handle being touched, in place of the demo's touch anywhere in the list. */
    fun onDragStart(index: Int) {
        state.layoutInfo.visibleItemsInfo
            .firstOrNull { item -> item.index == index }
            ?.also {
                draggingItemIndex = it.index
                draggingItemInitialOffset = it.offset
            }
    }

    fun onDragInterrupted() {
        if (draggingItemIndex != null) {
            previousIndexOfDraggedItem = draggingItemIndex
            val startOffset = draggingItemOffset
            scope.launch {
                previousItemOffset.snapTo(startOffset)
                previousItemOffset.animateTo(0f, settle)
                previousIndexOfDraggedItem = null
            }
            onDragStopped()
        }
        draggingItemDraggedDelta = 0f
        draggingItemIndex = null
        draggingItemInitialOffset = 0
    }

    fun onDrag(offset: Offset) {
        draggingItemDraggedDelta += offset.y

        val draggingItem = draggingItemLayoutInfo ?: return
        val startOffset = draggingItem.offset + draggingItemOffset
        val endOffset = startOffset + draggingItem.size
        val middleOffset = startOffset + (endOffset - startOffset) / 2f

        val targetItem =
            state.layoutInfo.visibleItemsInfo.find { item ->
                middleOffset.toInt() in item.offset..item.offsetEnd &&
                    draggingItem.index != item.index &&
                    canMove(item.index) &&
                    // Lines are not all as tall: the place is changed once the middle would still be in it after the
                    // change, so a short line never goes back and forth over a tall one.
                    if (item.index > draggingItem.index) {
                        middleOffset >= item.offsetEnd - draggingItem.size
                    } else {
                        middleOffset <= item.offset + draggingItem.size
                    }
            }
        if (targetItem != null) {
            if (
                draggingItem.index == state.firstVisibleItemIndex ||
                    targetItem.index == state.firstVisibleItemIndex
            ) {
                state.requestScrollToItem(
                    state.firstVisibleItemIndex,
                    state.firstVisibleItemScrollOffset,
                )
            }
            onMove.invoke(draggingItem.index, targetItem.index)
            draggingItemIndex = targetItem.index
        } else {
            val overscroll =
                when {
                    draggingItemDraggedDelta > 0 ->
                        (endOffset - state.layoutInfo.viewportEndOffset).coerceAtLeast(0f)
                    draggingItemDraggedDelta < 0 ->
                        (startOffset - state.layoutInfo.viewportStartOffset).coerceAtMost(0f)
                    else -> 0f
                }
            if (overscroll != 0f) {
                scrollChannel.trySend(overscroll)
            }
        }
    }

    private val LazyListItemInfo.offsetEnd: Int
        get() = this.offset + this.size
}

/**
 * The handle's own gesture: the line follows from the first movement, without the demo's long press, as NotallyX's
 * DragHandle. [onDragStarted] tells the line it is of, and gives its place.
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/foundation/foundation/integration-tests/foundation-demos/src/main/java/androidx/compose/foundation/demos/LazyColumnDragAndDropDemo.kt#dragContainer
 */
internal fun Modifier.dragContainer(dragDropState: DragDropState, key: Any, onDragStarted: () -> Int): Modifier {
    return pointerInput(dragDropState, key) {
        detectDragGestures(
            onDrag = { change, offset ->
                change.consume()
                dragDropState.onDrag(offset = offset)
            },
            onDragStart = { dragDropState.onDragStart(onDragStarted()) },
            onDragEnd = { dragDropState.onDragInterrupted() },
            onDragCancel = { dragDropState.onDragInterrupted() },
        )
    }
}

/**
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/foundation/foundation/integration-tests/foundation-demos/src/main/java/androidx/compose/foundation/demos/LazyColumnDragAndDropDemo.kt#DraggableItem
 */
@Composable
internal fun LazyItemScope.DraggableItem(
    dragDropState: DragDropState,
    index: Int,
    modifier: Modifier = Modifier,
    content: @Composable (isDragging: Boolean) -> Unit,
) {
    val dragging = index == dragDropState.draggingItemIndex
    val draggingModifier =
        if (dragging) {
            Modifier.zIndex(1f).graphicsLayer { translationY = dragDropState.draggingItemOffset }
        } else if (index == dragDropState.previousIndexOfDraggedItem) {
            Modifier.zIndex(1f).graphicsLayer {
                translationY = dragDropState.previousItemOffset.value
            }
        } else {
            // Lines come, go and change place on the theme's motion.
            Modifier.animateItem(
                fadeInSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
                placementSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
                fadeOutSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
            )
        }
    Box(modifier = modifier.then(draggingModifier)) { content(dragging) }
}
