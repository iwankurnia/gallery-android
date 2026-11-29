package com.iwankurnia.gallery.feature.photo

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.iwankurnia.gallery.appContainer
import com.iwankurnia.gallery.core.model.Bucket
import com.iwankurnia.gallery.core.model.MediaItem
import com.iwankurnia.gallery.core.ui.Cookie9
import com.iwankurnia.gallery.core.ui.MediaThumb
import com.iwankurnia.gallery.core.ui.formatCount

/** "Copy to folder": every device folder Android lets an app add this kind of file to. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CopyToFolderSheet(item: MediaItem, onPick: (Bucket) -> Unit, onDismiss: () -> Unit) {
    val container = appContainer()
    val buckets by remember { container.media.buckets }.collectAsState(initial = emptyList())
    val usable = buckets.filter { it.id != item.bucketId && canCopyInto(it.relativePath, item.isVideo) }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Copy to folder", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(start = 8.dp, bottom = 4.dp))
            Text(
                if (item.isVideo) "Android lets apps add videos to folders in DCIM, Movies and Pictures."
                else "Android lets apps add photos to folders in DCIM and Pictures.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 8.dp, bottom = 10.dp),
            )
            if (usable.isEmpty()) {
                Text("No other folders can take a copy.", modifier = Modifier.padding(8.dp))
            }
            LazyColumn(Modifier.heightIn(max = 440.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                items(usable, key = { it.id }) { bucket ->
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        modifier = Modifier.fillMaxWidth().clickable { onPick(bucket) },
                    ) {
                        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            MediaThumb(bucket.cover, Modifier.size(48.dp), Cookie9, showBadges = false, sizePx = 160)
                            Column(Modifier.weight(1f)) {
                                Text(bucket.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "${formatCount(bucket.count)} items · ${bucket.relativePath.trimEnd('/')}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Rename: edits the name, keeps the extension. [onRename] gets the full new file name. */
@Composable
internal fun RenameDialog(item: MediaItem, onRename: (String) -> Unit, onDismiss: () -> Unit) {
    val (base, ext) = remember(item.id) { PhotoText.splitName(item.displayName) }
    var value by remember(item.id) { mutableStateOf(TextFieldValue(base, TextRange(0, base.length))) }
    val cleaned = PhotoText.cleanFileName(value.text)
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val submit = { if (cleaned != null && cleaned != base) onRename(cleaned + ext) else onDismiss() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename") },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                singleLine = true,
                suffix = { if (ext.isNotEmpty()) Text(ext) },
                shape = RoundedCornerShape(20.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        },
        confirmButton = { TextButton(onClick = submit, enabled = cleaned != null) { Text("Rename") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** A message pill over the viewer: "Moved to Trash" with Open Trash and Undo, or a plain note. */
internal data class Banner(val text: String, val undo: MediaItem? = null, val openTrash: Boolean = false, val id: Long = System.nanoTime())

@Composable
internal fun BannerPill(banner: Banner, onUndo: () -> Unit, onOpenTrash: () -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        shape = CircleShape,
        color = scheme.inverseSurface,
        contentColor = scheme.inverseOnSurface,
        shadowElevation = 8.dp,
        modifier = modifier.fillMaxWidth().heightIn(min = 56.dp),
    ) {
        Row(Modifier.padding(start = 22.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(banner.text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f).padding(vertical = 10.dp))
            if (banner.openTrash) {
                TextButton(onClick = onOpenTrash, shape = CircleShape) { Text("Open Trash", color = scheme.inversePrimary) }
            }
            if (banner.undo != null) {
                TextButton(onClick = onUndo, shape = CircleShape) { Text("Undo", color = scheme.inversePrimary) }
            }
        }
    }
}

/** The BB10 peek: a hint card in the revealed space while the viewer is dragged aside. */
@Composable
internal fun PeekHint(title: String, body: String, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier,
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
