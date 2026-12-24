package com.yaz.notes.ui.notes

import com.yaz.notes.ui.component.BoldButton
import com.yaz.notes.ui.component.QuietButton
import com.yaz.notes.ui.component.ZoneAlertDialog
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.yaz.notes.AppGraph
import com.yaz.notes.R
import com.yaz.notes.model.Attachment
import com.yaz.notes.model.AttachmentKind
import com.yaz.notes.ui.media.ImageLoader

/** One decrypted picture, scaled for the space it is going into. */
@Composable
fun AttachmentImage(name: String, targetPx: Int, modifier: Modifier = Modifier, contentScale: ContentScale = ContentScale.Crop) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val bitmap by produceState<android.graphics.Bitmap?>(initialValue = null, key1 = name, key2 = targetPx) {
        value = ImageLoader.load(context, AppGraph.attachments, name, targetPx)
    }
    Box(
        modifier = modifier.background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        val picture = bitmap
        if (picture != null) {
            Image(
                bitmap = picture.asImageBitmap(),
                contentDescription = stringResource(R.string.attachment_image),
                contentScale = contentScale,
                // Cropped, it fills the place given; whole, it takes the width and the height its shape asks, within
                // what the place allows.
                modifier = if (contentScale == ContentScale.Crop) Modifier.fillMaxSize() else Modifier.fillMaxWidth(),
            )
        }
    }
}

/** The strip under the title in the editor, with a viewer on tap. */
@Composable
fun AttachmentStrip(
    attachments: List<Attachment>,
    onRemove: (Attachment) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (attachments.isEmpty()) return
    var opened by remember { mutableStateOf<Attachment?>(null) }
    LazyRow(
        modifier = modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(attachments, key = { it.id }) { attachment ->
            when (attachment.kind) {
                AttachmentKind.IMAGE -> AttachmentImage(
                    name = attachment.fileName,
                    targetPx = 320,
                    modifier = Modifier
                        .size(112.dp)
                        .clip(MaterialTheme.shapes.medium)
                        .clickable { opened = attachment },
                )
                else -> OtherFile(attachment = attachment, onClick = { opened = attachment })
            }
        }
    }

    val current = opened
    if (current != null) {
        ZoneAlertDialog(
            onDismissRequest = { opened = null },
            title = { Text(fileLabel(current)) },
            text = {
                if (current.kind == AttachmentKind.IMAGE) {
                    AttachmentImage(
                        name = current.fileName,
                        targetPx = 1280,
                        modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium),
                        contentScale = ContentScale.Fit,
                    )
                } else {
                    Text(stringResource(R.string.attachment_no_player))
                }
            },
            // The kit's buttons: Remove an outlined BoldButton in the error colour (it takes the picture away, so it
            // is not filled), Close a QuietButton, as Frontr's FolderDialog closes.
            confirmButton = {
                BoldButton(
                    onClick = {
                        onRemove(current)
                        opened = null
                    },
                ) {
                    Text(stringResource(R.string.attachment_remove), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                QuietButton(onClick = { opened = null }) { Text(stringResource(R.string.action_close)) }
            },
        )
    }
}

@Composable
private fun OtherFile(attachment: Attachment, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .sizeIn(minWidth = 160.dp, minHeight = 112.dp, maxWidth = 280.dp)
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_more),
            contentDescription = null,
            modifier = Modifier.padding(end = 10.dp),
        )
        Text(text = fileLabel(attachment), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun fileLabel(attachment: Attachment): String = when (attachment.kind) {
    AttachmentKind.IMAGE -> stringResource(R.string.attachment_image)
    AttachmentKind.AUDIO -> {
        val seconds = ((attachment.durationMs ?: 0) / 1000).toInt()
        stringResource(R.string.attachment_audio, seconds / 60, seconds % 60)
    }
    AttachmentKind.FILE -> stringResource(R.string.attachment_file)
}
