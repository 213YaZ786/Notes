package com.yaz.notes.ui.notes

import com.yaz.notes.ui.component.FloatingSurface
import com.yaz.notes.ui.glass.LocalGlass
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.yaz.notes.R
import com.yaz.notes.model.DockItem
import com.yaz.notes.ui.component.LocalLeftHanded
import com.yaz.notes.ui.component.PageGutter
import com.yaz.notes.ui.component.chosenTint
import kotlinx.coroutines.launch

/**
 * The dock: one pill holding every button, floating over the wall rather
 * than sitting on the edge, clear of the gesture bar.
 *
 * Hold a button and drag it sideways to move it. The order is written to the
 * settings table, so it survives a restart. Left-handed, the row is laid from
 * the other end, the order saved unchanged.
 */
@Composable
fun NoteDock(
    order: List<DockItem>,
    columns: Int,
    selected: DockItem?,
    onAction: (DockItem) -> Unit,
    onReorder: (List<DockItem>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    val glass = LocalGlass.current
    val live = remember { order.toMutableStateList() }
    // The stored order wins whenever it changes underneath, which happens
    // once at startup when the settings arrive.
    LaunchedEffect(order) {
        if (live.toList() != order) {
            live.clear()
            live.addAll(order)
        }
    }

    var dragging by remember { mutableStateOf<DockItem?>(null) }
    var dragOffset by remember { mutableStateOf(0f) }
    // The button let go travels back to its slot: androidx's DragDropState#onDragInterrupted, its previous item's
    // offset animated to 0, here on the theme's fast spatial spring.
    // https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/foundation/foundation/integration-tests/foundation-demos/src/main/java/androidx/compose/foundation/demos/LazyColumnDragAndDropDemo.kt#onDragInterrupted
    var previousItem by remember { mutableStateOf<DockItem?>(null) }
    val previousItemOffset = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val motion = MaterialTheme.motionScheme
    val settle = motion.fastSpatialSpec<Float>()
    // Laid from the right in Arabic or left-handed, not both: a drag to the right then goes down the list. The side
    // is read where the row is laid out, as FlorisBoard's ImeUi reads its one-handed side.
    // https://raw.githubusercontent.com/florisboard/florisboard/v0.5.2/app/src/main/kotlin/dev/patrickgold/florisboard/FlorisImeService.kt#ImeUi
    // not ported: ImeUi (platform: an app, no keyboard window)
    val leftHanded = LocalLeftHanded.current
    val direction = if ((LocalLayoutDirection.current == LayoutDirection.Rtl) != leftHanded) -1 else 1

    fun onDragInterrupted() {
        val item = dragging
        if (item != null) {
            previousItem = item
            val startOffset = dragOffset
            scope.launch {
                previousItemOffset.snapTo(startOffset)
                previousItemOffset.animateTo(0f, settle)
                previousItem = null
            }
        }
        dragging = null
        dragOffset = 0f
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(
                WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
            ),
        contentAlignment = Alignment.BottomCenter,
    ) {
        val slot = dockSlot(maxWidth)
        val slotPx = with(LocalDensity.current) { slot.toPx() }

        FloatingSurface(modifier = Modifier.padding(horizontal = PageGutter, vertical = 12.dp)) {
            LazyRow(
                contentPadding = PaddingValues(6.dp),
                reverseLayout = leftHanded,
                userScrollEnabled = false,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items(live, key = { it.name }) { item ->
                    val held = item == dragging
                    val on = item == selected && dragging == null
                    DraggableItem(
                        dragging = held,
                        draggingItemOffset = { dragOffset },
                        previous = item == previousItem,
                        previousItemOffset = { previousItemOffset.value },
                        // The whole slot is the target.
                        modifier = Modifier
                            .size(slot)
                            .clickable(
                                interactionSource = null,
                                indication = ripple(bounded = false, radius = slot / 2),
                                enabled = dragging == null,
                                role = Role.Button,
                            ) { onAction(item) }
                            // "Notes" says whether it is lit, to TalkBack and to the tests.
                            .semantics { if (item == DockItem.HOME) this.selected = on }
                            // Before the layer that moves and scales it: its distances stay the finger's.
                            .pointerInput(item, slotPx, direction) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = {
                                        dragging = item
                                        dragOffset = 0f
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    },
                                    onDrag = { change, amount ->
                                        change.consume()
                                        val from = live.indexOf(item)
                                        if (from >= 0) {
                                            dragOffset += amount.x
                                            // Half a slot of travel is one place moved.
                                            val step = when {
                                                dragOffset > slotPx / 2 -> 1
                                                dragOffset < -slotPx / 2 -> -1
                                                else -> 0
                                            }
                                            val target = from + step * direction
                                            if (step != 0 && target in live.indices) {
                                                live.add(target, live.removeAt(from))
                                                dragOffset -= step * slotPx
                                            } else if (step != 0) {
                                                // Already at the end, so it stops there.
                                                dragOffset = step * slotPx / 2
                                            }
                                        }
                                    },
                                    onDragEnd = {
                                        if (dragging != null) onReorder(live.toList())
                                        onDragInterrupted()
                                    },
                                    onDragCancel = { onDragInterrupted() },
                                )
                            },
                    ) {
                        Box(
                            modifier = Modifier
                                .size(slot - 6.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        !on -> Color.Transparent
                                        glass != null -> glass.accentTint
                                        else -> MaterialTheme.colorScheme.secondaryContainer
                                    },
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painter = painterResource(dockIcon(item, columns)),
                                contentDescription = stringResource(dockLabel(item)),
                                tint = if (on) {
                                    // Read against the drop over the dock's own tint, as the kit's FloatingDock.
                                    // https://raw.githubusercontent.com/213YaZ786/Dialer/main/app/src/main/java/com/yaz/dialer/ui/component/FloatingDock.kt#L113-L121
                                    if (glass != null) chosenTint(glass, MaterialTheme.colorScheme, glass.floatTint, glass.accentTint)
                                    else MaterialTheme.colorScheme.onSecondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * One button of the dock: the held one follows the finger above the others, the one let go travels back, the others
 * travel to their new places. The held one is larger, its scale on the theme's fast spatial spring.
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/foundation/foundation/integration-tests/foundation-demos/src/main/java/androidx/compose/foundation/demos/LazyColumnDragAndDropDemo.kt#DraggableItem
 * (Apache-2.0, Copyright 2021 The Android Open Source Project)
 * not ported: ColumnScope (platform: one icon, a Box)
 */
@Composable
private fun LazyItemScope.DraggableItem(
    dragging: Boolean,
    draggingItemOffset: () -> Float,
    previous: Boolean,
    previousItemOffset: () -> Float,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val motion = MaterialTheme.motionScheme
    val scale by animateFloatAsState(if (dragging) 1.18f else 1f, motion.fastSpatialSpec(), label = "held button")
    val draggingModifier =
        if (dragging) {
            Modifier.zIndex(1f).graphicsLayer {
                translationX = draggingItemOffset()
                scaleX = scale
                scaleY = scale
            }
        } else if (previous) {
            Modifier.zIndex(1f).graphicsLayer {
                translationX = previousItemOffset()
                scaleX = scale
                scaleY = scale
            }
        } else {
            Modifier.animateItem(fadeInSpec = null, placementSpec = motion.defaultSpatialSpec(), fadeOutSpec = null)
        }
    Box(modifier = modifier.then(draggingModifier), contentAlignment = Alignment.Center) { content() }
}

private fun dockIcon(item: DockItem, columns: Int): Int = when (item) {
    DockItem.HOME -> R.drawable.ic_note
    DockItem.SEARCH -> R.drawable.ic_search
    DockItem.LAYOUT -> if (columns == 2) R.drawable.ic_list else R.drawable.ic_grid
    DockItem.LIST -> R.drawable.ic_checklist
    DockItem.NOTE -> R.drawable.ic_add
    DockItem.SETTINGS -> R.drawable.ic_settings
}

private fun dockLabel(item: DockItem): Int = when (item) {
    DockItem.HOME -> R.string.folder_notes
    DockItem.SEARCH -> R.string.action_search
    DockItem.LAYOUT -> R.string.action_layout
    DockItem.LIST -> R.string.action_new_list
    DockItem.NOTE -> R.string.action_new_note
    DockItem.SETTINGS -> R.string.settings_title
}
