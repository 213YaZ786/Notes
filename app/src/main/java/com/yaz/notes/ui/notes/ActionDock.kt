package com.yaz.notes.ui.notes

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.MultiContentMeasurePolicy
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastForEach
import androidx.compose.ui.util.fastMap
import androidx.compose.ui.util.fastMaxOfOrNull
import com.yaz.notes.R
import com.yaz.notes.ui.component.DropdownMenuGroup
import com.yaz.notes.ui.component.DropdownMenuItem
import com.yaz.notes.ui.component.FloatingSurface
import com.yaz.notes.ui.component.GlassMenu
import com.yaz.notes.ui.component.LocalLeftHanded
import com.yaz.notes.ui.component.chosenTint
import com.yaz.notes.ui.glass.LocalGlass
import com.yaz.notes.ui.glass.LocalGlassBackdrop

/** The height of a dock's row: 48 dp on a window under 400 dp wide, 54 dp above. */
internal fun dockSlot(width: Dp): Dp = if (width < 400.dp) 48.dp else 54.dp

/**
 * One row of round buttons in a floating pane, used by the selection bar and the editor's dock. What does not fit the
 * width goes to a menu behind the last button, "More"; items from [maxItemCount] minus one on are always there.
 * Left-handed, the row is laid from the other end.
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/AppBarRow.kt#AppBarRow
 * (Apache-2.0, Copyright 2025 The Android Open Source Project)
 * not ported: AppBarRowScope, AppBarRowScopeImpl (platform: AppBarScope is the only scope)
 * The deprecated overload is for binary compatibility alone.
 */
@Composable
internal fun AppBarRow(
    modifier: Modifier = Modifier,
    /** A row that carries the accent, the selection bar. */
    accent: Boolean = false,
    maxItemCount: Int = Int.MAX_VALUE,
    slot: Dp = 48.dp,
    content: AppBarScope.() -> Unit,
) {
    val latestContent = rememberUpdatedState(content)
    val scope by remember { derivedStateOf { AppBarScopeImpl().apply(latestContent.value) } }
    val items = scope.items
    val menuState = remember { AppBarMenuState() }
    val overflowState = rememberAppBarOverflowState()
    val leftHanded = LocalLeftHanded.current
    val measurePolicy = remember(overflowState, maxItemCount, leftHanded) {
        OverflowMeasurePolicy(overflowState, maxItemCount, leftHanded)
    }
    FloatingSurface(
        modifier = modifier,
        color = if (accent) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = if (accent) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
        accent = accent,
    ) {
        val content = if (accent) LocalContentColor.current else MaterialTheme.colorScheme.onSurfaceVariant
        CompositionLocalProvider(LocalContentColor provides content) {
            Layout(
                contents = listOf(
                    { items.fastForEach { it.AppbarContent() } },
                    {
                        Box {
                            AppBarOverflowIndicator(menuState)
                            GlassMenu(expanded = menuState.isShowing, onDismissRequest = { menuState.dismiss() }) {
                                val overflow = items
                                    .subList(
                                        overflowState.visibleItemCount.coerceAtMost(items.size),
                                        items.size,
                                    )
                                    .filterIsInstance<ClickableAppBarItem>()
                                // The dangerous one last, in its own group, as the long press menu lays it.
                                val (danger, plain) = overflow.partition { it.danger }
                                val groups = listOf(plain, danger).filter { it.isNotEmpty() }
                                groups.forEachIndexed { index, group ->
                                    DropdownMenuGroup(index, groups.size) {
                                        group.fastForEach { item -> item.MenuContent(menuState) }
                                    }
                                }
                            }
                        }
                    },
                ),
                modifier = Modifier.padding(6.dp).heightIn(min = slot),
                measurePolicy = measurePolicy,
            )
        }
    }
}

/**
 * The button the menu opens from.
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/AppBarDsl.kt#AppBarOverflowIndicator
 * not ported: TooltipBox, IconButtonColors, shape, interactionSource (platform: the dock's own round button)
 */
@Composable
private fun AppBarOverflowIndicator(menuState: AppBarMenuState) {
    DockButton(R.drawable.ic_more, R.string.action_more, onClick = {
        if (menuState.isShowing) {
            menuState.dismiss()
        } else {
            menuState.show()
        }
    })
}

/**
 * What builds the row: its buttons, and anything else of it.
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/AppBarDsl.kt#AppBarScope
 * not ported: toggleableItem (platform: a button's checked state is drawn by clickableItem)
 */
internal interface AppBarScope {
    fun clickableItem(
        onClick: () -> Unit,
        icon: Int,
        label: Int,
        checked: Boolean = false,
        keepFocus: Boolean = false,
        danger: Boolean = false,
        enabled: Boolean = true,
    )

    fun customItem(
        appbarContent: @Composable () -> Unit,
        menuContent: @Composable (AppBarMenuState) -> Unit = {},
    )
}

/**
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/AppBarDsl.kt#AppBarScopeImpl
 * not ported: itemsCount (platform: the list's own size)
 */
private class AppBarScopeImpl : AppBarScope {
    val items = mutableListOf<AppBarItem>()

    override fun clickableItem(
        onClick: () -> Unit,
        icon: Int,
        label: Int,
        checked: Boolean,
        keepFocus: Boolean,
        danger: Boolean,
        enabled: Boolean,
    ) {
        items.add(ClickableAppBarItem(icon, label, onClick, checked, keepFocus, danger, enabled))
    }

    override fun customItem(
        appbarContent: @Composable () -> Unit,
        menuContent: @Composable (AppBarMenuState) -> Unit,
    ) {
        items.add(CustomAppBarItem(appbarContent, menuContent))
    }
}

/**
 * What the row holds.
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/AppBarDsl.kt#AppBarItem
 */
internal sealed interface AppBarItem {
    @Composable fun AppbarContent()

    @Composable fun MenuContent(state: AppBarMenuState)
}

/**
 * A button of the row, a row of the menu when it does not fit. [checked] draws it on; [keepFocus] is touched without
 * taking the focus, so a selection in the note stays as it is. Not [enabled], it is dimmed in the row, never gone.
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/AppBarDsl.kt#ClickableAppBarItem
 */
internal class ClickableAppBarItem(
    private val icon: Int,
    private val label: Int,
    private val onClick: () -> Unit,
    private val checked: Boolean = false,
    private val keepFocus: Boolean = false,
    val danger: Boolean = false,
    private val enabled: Boolean = true,
) : AppBarItem {
    @Composable
    override fun AppbarContent() {
        DockButton(icon, label, onClick, checked, keepFocus, enabled)
    }

    @Composable
    override fun MenuContent(state: AppBarMenuState) {
        val color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
        DropdownMenuItem(
            text = stringResource(label),
            color = color,
            leadingIcon = { Icon(painterResource(icon), contentDescription = null, tint = color) },
            onClick = {
                onClick()
                state.dismiss()
            },
        )
    }
}

/**
 * Something of the row that is no button, the selection's count.
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/AppBarDsl.kt#CustomAppBarItem
 */
internal class CustomAppBarItem(
    private val appbarContent: @Composable () -> Unit,
    private val menuContent: @Composable (AppBarMenuState) -> Unit = {},
) : AppBarItem {
    @Composable
    override fun AppbarContent() {
        appbarContent()
    }

    @Composable
    override fun MenuContent(state: AppBarMenuState) {
        menuContent(state)
    }
}

/**
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/AppBarDsl.kt#AppBarMenuState
 * not ported: isExpanded (platform: hidden binary compatibility only)
 */
internal class AppBarMenuState {
    var isShowing: Boolean by mutableStateOf(false)
        private set

    fun dismiss() {
        isShowing = false
    }

    fun show() {
        isShowing = true
    }
}

/**
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/AppBarDsl.kt#AppBarOverflowState
 */
internal interface AppBarOverflowState {
    var totalItemCount: Int
    var visibleItemCount: Int
}

/**
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/AppBarDsl.kt#rememberAppBarOverflowState
 */
@Composable
internal fun rememberAppBarOverflowState(): AppBarOverflowState =
    rememberSaveable(saver = AppBarOverflowStateImpl.Saver) { AppBarOverflowStateImpl() }

/**
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/AppBarDsl.kt#AppBarOverflowStateImpl
 */
private class AppBarOverflowStateImpl : AppBarOverflowState {
    override var totalItemCount: Int by mutableIntStateOf(0)
    override var visibleItemCount: Int by mutableIntStateOf(0)

    companion object {
        val Saver: Saver<AppBarOverflowStateImpl, *> =
            Saver(
                save = { listOf(it.totalItemCount, it.visibleItemCount) },
                restore = {
                    AppBarOverflowStateImpl().apply {
                        totalItemCount = it[0]
                        visibleItemCount = it[1]
                    }
                },
            )
    }
}

/**
 * The row's measure: the indicator's room kept first, the items measured until one does not fit, the rest left to
 * the menu. Children are centred in the row's height, and laid from the other end when [mirrored].
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/AppBarDsl.kt#OverflowMeasurePolicy
 * not ported: isVertical and its branches (platform: one horizontal row)
 */
private class OverflowMeasurePolicy(
    private val overflowState: AppBarOverflowState,
    private val maxItemCount: Int,
    private val mirrored: Boolean,
) : MultiContentMeasurePolicy {
    override fun MeasureScope.measure(
        measurables: List<List<Measurable>>,
        constraints: Constraints,
    ): MeasureResult {
        val looseConstraints = constraints.copy(minWidth = 0, minHeight = 0)
        val (contentMeasurables, overflowMeasurables) = measurables

        overflowState.totalItemCount = contentMeasurables.size

        val reservedOverflowSpace =
            overflowMeasurables.fastMaxOfOrNull { it.maxIntrinsicWidth(constraints.maxHeight) } ?: 0
        var remainingSpace = constraints.maxWidth
        remainingSpace = (remainingSpace - reservedOverflowSpace).coerceAtLeast(0)

        var currentSpace = 0
        val contentPlaceables = mutableListOf<Placeable>()

        for (i in contentMeasurables.indices) {
            val placeable = contentMeasurables[i].measure(looseConstraints)
            val isLastContent = i == contentMeasurables.lastIndex
            if (!isLastContent && (i == maxItemCount - 1)) {
                break
            }
            val placeableSpace = placeable.width
            val hasSufficientSpace =
                placeableSpace <= remainingSpace ||
                    (isLastContent && placeableSpace <= remainingSpace + reservedOverflowSpace)

            if (hasSufficientSpace) {
                contentPlaceables.add(placeable)
                currentSpace += placeableSpace
                remainingSpace = (remainingSpace - placeableSpace).coerceAtLeast(0)
            } else {
                break
            }
        }

        overflowState.visibleItemCount = contentPlaceables.size

        val overflowPlaceables =
            if (contentPlaceables.size != contentMeasurables.size) {
                val overflowConstraints = looseConstraints.copy(maxWidth = remainingSpace + reservedOverflowSpace)
                overflowMeasurables.fastMap { it.measure(overflowConstraints) }
            } else {
                null
            }

        val overflowSpace = overflowPlaceables?.fastMaxOfOrNull { it.width } ?: 0
        currentSpace += overflowSpace

        val childrenMaxSpace = maxOf(
            contentPlaceables.fastMaxOfOrNull { it.height } ?: 0,
            overflowPlaceables?.fastMaxOfOrNull { it.height } ?: 0,
        )

        val width = constraints.constrainWidth(currentSpace)
        val height = constraints.constrainHeight(childrenMaxSpace)

        return layout(width, height) {
            var currentX = 0
            fun place(it: Placeable) {
                val x = if (mirrored) width - currentX - it.width else currentX
                it.placeRelative(x = x, y = (height - it.height) / 2)
                currentX += it.width
            }
            contentPlaceables.fastForEach { place(it) }
            overflowPlaceables?.fastForEach { place(it) }
        }
    }
}

/** A round button of a dock, 48 dp wide and high, its ripple a circle. */
@Composable
internal fun DockButton(
    icon: Int,
    label: Int,
    onClick: () -> Unit,
    checked: Boolean = false,
    keepFocus: Boolean = false,
    enabled: Boolean = true,
) {
    val haptics = LocalHapticFeedback.current
    val press by rememberUpdatedState {
        if (enabled) {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onClick()
        }
    }
    val look = LocalGlass.current
    val container = when {
        !checked -> Color.Transparent
        else -> look?.accentTint ?: MaterialTheme.colorScheme.secondaryContainer
    }
    Box(
        modifier = Modifier
            // fixed size: Material's 48 dp touch target, one icon inside and no text
            .size(48.dp)
            .clip(CircleShape)
            .background(container)
            .then(
                // The same raw tap as the style buttons (see StyleBar), named for TalkBack.
                if (keepFocus) {
                    Modifier
                        .semantics(mergeDescendants = true) {
                            role = Role.Button
                            if (!enabled) disabled()
                            onClick {
                                press()
                                true
                            }
                        }
                        .pointerInput(Unit) { detectTapGestures { press() } }
                } else {
                    Modifier.clickable(enabled = enabled, role = Role.Button) { press() }
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = stringResource(label),
            // Material's disabled content: the icon button's colour at 38 percent.
            // Checked in glass, read against the accent over the dock's own tint (floating over the page, else a zone).
            tint = when {
                checked && look != null -> chosenTint(
                    look, MaterialTheme.colorScheme, if (LocalGlassBackdrop.current != null) look.floatTint else look.zoneTint, look.accentTint,
                )
                checked && look == null -> MaterialTheme.colorScheme.onSecondaryContainer
                !enabled -> LocalContentColor.current.copy(alpha = 0.38f)
                else -> LocalContentColor.current
            },
        )
    }
}
