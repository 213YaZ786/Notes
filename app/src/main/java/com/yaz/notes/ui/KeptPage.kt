package com.yaz.notes.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.retain.RetainedValuesStoreRegistry
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.SaveableStateHolder

/**
 * A page that comes back as it was left: what it saves (SaveableStateProvider) and what it retains
 * (LocalRetainedValuesStoreProvider) are kept under one [key] while it is out of the composition, behind another page
 * or the lock. Once it leaves and [kept] says it is closed for good, both are removed.
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/runtime/runtime-retain/src/commonMain/kotlin/androidx/compose/runtime/retain/RetainedValuesStoreRegistry.kt#LocalRetainedValuesStoreProvider
 * https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/runtime/runtime-saveable/src/commonMain/kotlin/androidx/compose/runtime/saveable/SaveableStateHolder.kt#SaveableStateProvider
 * not ported: LocalRetainedValuesStoreProvider (platform: the library's own function, called here)
 * not ported: SaveableStateProvider (platform: the library's own function, called here)
 */
@Composable
internal fun KeptPage(
    states: SaveableStateHolder,
    values: RetainedValuesStoreRegistry,
    key: String,
    kept: () -> Boolean = { true },
    content: @Composable () -> Unit,
) {
    val isKept by rememberUpdatedState(kept)
    // First, so disposed last: after the providers below have put their state away.
    DisposableEffect(key) {
        onDispose {
            if (!isKept()) {
                states.removeState(key)
                values.clearChild(key)
            }
        }
    }
    states.SaveableStateProvider(key) {
        values.LocalRetainedValuesStoreProvider(key, content)
    }
}
