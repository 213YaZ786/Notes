package com.yaz.notes.ui.notes

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.yaz.notes.ui.component.FloatingPane
import com.yaz.notes.ui.component.LocalLeftHanded
import com.yaz.notes.ui.component.OneHandedMode
import com.yaz.notes.ui.component.PageGutter
import com.yaz.notes.ui.component.QuietButton
import com.yaz.notes.ui.component.rememberHaptics

/** What the pane offers: its line, its action's word, and what the action does. */
class UndoOffer(val text: String, val action: String, val undo: () -> Any?)

/**
 * Dialer's Undo pane, at the bottom of its box, its words kept while it slides out.
 * https://raw.githubusercontent.com/213YaZ786/Dialer/main/app/src/main/java/com/yaz/dialer/feature/recents/UndoDelete.kt#UndoPane
 */
@Composable
fun BoxScope.UndoPane(
    offer: UndoOffer?,
    bottom: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier,
    shape: androidx.compose.ui.graphics.Shape = CircleShape
) {
    val rememberedHaptics = rememberHaptics()
    val undoWords = remember { arrayOfNulls<UndoOffer>(1) }
    if (offer != null) undoWords[0] = offer
    // The bar slides on the theme's default spatial spring, its fades the effects specs (in on the default one, out on
    // the fast one).
    val motion = MaterialTheme.motionScheme
    AnimatedVisibility(
        visible = offer != null,
        enter = slideInVertically(motion.defaultSpatialSpec()) { it } + fadeIn(motion.defaultEffectsSpec()),
        exit = slideOutVertically(motion.defaultSpatialSpec()) { it } + fadeOut(motion.fastEffectsSpec()),
        modifier = modifier.align(Alignment.BottomCenter).padding(bottom = bottom, start = PageGutter, end = PageGutter)
    ) {
        FloatingPane(shape = shape) {
            // One row while the words and the action fit; else the action goes under the words, centred. Left-handed,
            // the action is laid before the words.
            val oneHandedMode = if (LocalLeftHanded.current) OneHandedMode.START else OneHandedMode.END
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                itemVerticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(
                    start = if (oneHandedMode == OneHandedMode.START) 6.dp else 20.dp,
                    end = if (oneHandedMode == OneHandedMode.START) 20.dp else 6.dp,
                    top = 4.dp,
                    bottom = 4.dp
                )
            ) {
                val words: @Composable () -> Unit = {
                    Text(
                        undoWords[0]?.text.orEmpty(),
                        style = MaterialTheme.typography.bodyLarge,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                }
                if (oneHandedMode == OneHandedMode.END) words()
                QuietButton(onClick = {
                    rememberedHaptics.done()
                    offer?.undo?.invoke()
                }) { Text(undoWords[0]?.action.orEmpty()) }
                if (oneHandedMode == OneHandedMode.START) words()
            }
        }
    }
}
