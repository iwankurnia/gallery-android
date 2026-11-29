package com.iwankurnia.gallery.feature.editor

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Compare
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.FilterVintage
import androidx.compose.material.icons.rounded.LibraryAdd
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.SaveAs
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.exoplayer.ExoPlayer
import androidx.navigation.NavController
import coil3.SingletonImageLoader
import com.iwankurnia.gallery.appContainer
import com.iwankurnia.gallery.core.data.SaveMode
import com.iwankurnia.gallery.core.data.openOriginalStream
import com.iwankurnia.gallery.core.data.rememberMediaRequester
import com.iwankurnia.gallery.core.model.MediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min

/** The editor. Loads the item, then hands over to [EditorContent]. */
@Composable
fun EditorScreen(nav: NavController, mediaId: Long) {
    val container = appContainer()
    var item by remember { mutableStateOf<MediaItem?>(null) }
    LaunchedEffect(mediaId) {
        val found = container.media.byId(mediaId)
            ?: container.media.media.filterNotNull().first().firstOrNull { it.id == mediaId }
        if (found == null) nav.popBackStack() else item = found
    }
    val loaded = item
    if (loaded == null) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
    } else {
        EditorContent(nav, loaded)
    }
}

/** What the busy overlay says, with optional progress (0..100) and a cancel action. */
private data class Busy(val text: String, val progress: Int? = null, val onCancel: (() -> Unit)? = null)

private fun clearImageCaches(context: Context) {
    runCatching { SingletonImageLoader.get(context).memoryCache?.clear() }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditorContent(nav: NavController, item: MediaItem) {
    val context = LocalContext.current
    val container = appContainer()
    val store = remember { EditStore(context.applicationContext) }
    val holder: EditorHolder = androidx.lifecycle.viewmodel.compose.viewModel()
    val c = remember(item.id) { holder.controllerFor(item) }
    val scope = rememberCoroutineScope()
    val requester = rememberMediaRequester()
    val settings by container.settings.settings.collectAsState()
    val player = rememberEditorPlayer(item)
    val previewSide = remember {
        val dm = context.resources.displayMetrics
        min(2048, max(dm.widthPixels, dm.heightPixels))
    }

    var busy by remember { mutableStateOf<Busy?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var showSaveSheet by remember { mutableStateOf(false) }
    var showDiscard by remember { mutableStateOf(false) }
    var showRevert by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }

    suspend fun loadPreview() {
        val kept = store.hasOriginal(item.id)
        val bmp = withContext(Dispatchers.IO) {
            runCatching { EditSaver.decode(context, item, if (kept) store.originalFile(item.id) else null, previewSide) }.getOrNull()
        }
        c.hasKeptOriginal = kept
        if (bmp == null) {
            c.loadFailed = true
            return
        }
        c.reset(if (kept) withContext(Dispatchers.IO) { store.loadState(item.id) } ?: EditState() else EditState())
        c.preview = bmp
    }

    LaunchedEffect(item.id) {
        if (c.loaded) return@LaunchedEffect
        if (item.isVideo) c.reset(EditState()) else loadPreview()
        c.loaded = true // only after a finished load: a rotation mid-load simply loads again
    }

    fun close() { nav.popBackStack() }
    fun onCancel() { if (c.isDirty) showDiscard = true else close() }
    BackHandler { if (busy == null) onCancel() }

    val replaceFormat = EditSaver.replaceFormat(item.mimeType)

    fun saveReplace() {
        val state = c.state
        val format = replaceFormat ?: return
        scope.launch {
            busy = Busy("Saving…")
            val newlyKept = !store.hasOriginal(item.id)
            val kept = withContext(Dispatchers.IO) { store.keepOriginal(context, item) }
            if (!kept) {
                busy = null
                error = "The original couldn't be kept in the app, so the photo was not changed."
                return@launch
            }
            val granted = runCatching { requester.write(listOf(item)) }.getOrDefault(false)
            if (!granted) {
                if (newlyKept) store.discard(item.id)
                busy = null
                return@launch
            }
            val ok = withContext(Dispatchers.Default) {
                runCatching {
                    val original = store.originalFile(item.id)
                    val src = EditSaver.decode(context, item, original, null)
                    val out = EditRenderer.renderFull(src, state)
                    src.recycle()
                    val written = EditSaver.overwrite(context, item, out, format) { original.inputStream() }
                    out.recycle()
                    if (written) store.saveState(item.id, state)
                    written
                }.getOrDefault(false)
            }
            busy = null
            if (ok) {
                clearImageCaches(context)
                container.media.refresh()
                close()
            } else {
                error = "The photo couldn't be saved. The original is still kept, so Revert to original can bring it back."
                c.hasKeptOriginal = store.hasOriginal(item.id)
            }
        }
    }

    fun saveCopy() {
        val state = c.state
        scope.launch {
            busy = Busy("Saving a copy…")
            val uri = withContext(Dispatchers.Default) {
                runCatching {
                    val kept = if (store.hasOriginal(item.id)) store.originalFile(item.id) else null
                    val src = EditSaver.decode(context, item, kept, null)
                    val out = EditRenderer.renderFull(src, state)
                    src.recycle()
                    val u = EditSaver.saveAsCopy(context, item, out) { kept?.inputStream() ?: openOriginalStream(context.contentResolver, item.uri) }
                    out.recycle()
                    u
                }.getOrNull()
            }
            busy = null
            if (uri != null) {
                container.media.refresh()
                close()
            } else {
                error = "The copy couldn't be saved."
            }
        }
    }

    fun revertToOriginal() {
        scope.launch {
            busy = Busy("Restoring the original…")
            val granted = runCatching { requester.write(listOf(item)) }.getOrDefault(false)
            if (!granted) {
                busy = null
                return@launch
            }
            val ok = withContext(Dispatchers.IO) { EditSaver.writeInto(context, item.uri, store.originalFile(item.id)) }
            if (ok) {
                store.discard(item.id)
                clearImageCaches(context)
                container.media.refresh()
                c.preview = null
                loadPreview()
                notice = "The original is back."
            } else {
                error = "The original couldn't be restored. It is still kept in the app; try again."
            }
            busy = null
        }
    }

    fun exportVideo(p: ExoPlayer) {
        val edit = c.state.video
        if (edit.isIdentity(c.durationMs(p))) {
            close()
            return
        }
        p.pause()
        val job = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            val result = runCatching {
                VideoTools.export(context, item, edit) { pct -> busy = busy?.copy(progress = pct) }
            }
            busy = null
            result.onSuccess {
                container.media.refresh()
                close()
            }.onFailure { e ->
                if (e !is kotlinx.coroutines.CancellationException) {
                    error = "The video couldn't be exported. " + (e.message?.let { "($it)" } ?: "")
                }
            }
        }
        busy = Busy("Exporting video…", 0) { job.cancel() }
        job.start()
    }

    fun saveFrame(p: ExoPlayer) {
        val pos = p.currentPosition
        p.pause()
        scope.launch {
            busy = Busy("Saving the frame…")
            val uri = withContext(Dispatchers.IO) {
                runCatching {
                    val frame = VideoTools.frameAt(context, item.uri, pos) ?: return@runCatching null
                    EditSaver.saveFrame(context, item, frame, pos).also { frame.recycle() }
                }.getOrNull()
            }
            busy = null
            if (uri != null) {
                container.media.refresh()
                notice = "Frame saved as a photo next to the video."
            } else {
                error = "The frame couldn't be saved."
            }
        }
    }

    fun onSave() {
        if (item.isVideo) {
            player?.let { exportVideo(it) }
            return
        }
        if (c.preview == null) return
        if (!c.isDirty) {
            close()
            return
        }
        if (c.state.isOriginal && c.hasKeptOriginal) {
            showRevert = true
            return
        }
        when (settings.saveMode) {
            SaveMode.ASK -> showSaveSheet = true
            SaveMode.SAVE -> if (replaceFormat != null) saveReplace() else saveCopy()
            SaveMode.COPY -> saveCopy()
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        Column(Modifier.fillMaxSize()) {
            // Top bar
            Row(
                Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                TextButton(onClick = ::onCancel, shape = CircleShape) {
                    Text("Cancel", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = c::undo, enabled = c.history.canUndo) { Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = "Undo") }
                IconButton(onClick = c::redo, enabled = c.history.canRedo) { Icon(Icons.AutoMirrored.Rounded.Redo, contentDescription = "Redo") }
                if (!item.isVideo) {
                    Box(
                        Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(if (c.comparing) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface)
                            .semantics {
                                contentDescription = "Hold to compare with the original"
                                role = Role.Button
                            }
                            .pointerInput(Unit) {
                                detectTapGestures(onPress = {
                                    c.comparing = true
                                    tryAwaitRelease()
                                    c.comparing = false
                                })
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Rounded.Compare,
                            contentDescription = null,
                            tint = if (c.comparing) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
                Box {
                    IconButton(onClick = { menuOpen = true }) { Icon(Icons.Rounded.MoreVert, contentDescription = "More editing options") }
                    DropdownMenu(
                        expanded = menuOpen,
                        onDismissRequest = { menuOpen = false },
                        shape = RoundedCornerShape(20.dp),
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        if (!item.isVideo) {
                            DropdownMenuItem(
                                text = { Text("Copy edits") },
                                leadingIcon = { Icon(Icons.Rounded.ContentCopy, null) },
                                onClick = {
                                    menuOpen = false
                                    EditClipboard.copied = c.state
                                    notice = "Edits copied. Open another photo and choose Paste edits."
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Paste edits") },
                                leadingIcon = { Icon(Icons.Rounded.ContentPaste, null) },
                                enabled = EditClipboard.copied != null,
                                onClick = {
                                    menuOpen = false
                                    EditClipboard.copied?.let { c.apply(c.state.pasteLookFrom(it)) }
                                },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("Revert to original") },
                            leadingIcon = { Icon(Icons.Rounded.Restore, null) },
                            enabled = c.hasKeptOriginal || !c.state.isOriginal,
                            onClick = {
                                menuOpen = false
                                if (c.hasKeptOriginal) showRevert = true else c.apply(EditState())
                            },
                        )
                    }
                }
                // Save lives top-right (like iOS's Done) so the tabs pill below can sit in the true centre.
                Button(
                    onClick = ::onSave,
                    shape = CircleShape,
                    modifier = Modifier.padding(start = 4.dp).height(44.dp),
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    enabled = busy == null && (item.isVideo || c.preview != null),
                    colors = ButtonDefaults.buttonColors(),
                ) { Text("Save", fontSize = 15.sp, fontWeight = FontWeight.Bold) }
            }

            // Preview
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (item.isVideo && player != null) VideoPreview(c, player, Modifier.fillMaxSize())
                else EditorPreview(c, Modifier.fillMaxSize())
            }

            // Tool panel
            Box(Modifier.fillMaxWidth().height(if (item.isVideo) 150.dp else 200.dp).padding(top = 8.dp)) {
                if (c.preview != null || item.isVideo) {
                    when (c.tab) {
                        EditorTab.ADJUST -> AdjustPanel(c)
                        EditorTab.FILTERS -> FiltersPanel(c)
                        EditorTab.CROP -> CropPanel(c)
                        EditorTab.MARKUP -> MarkupPanel(c)
                        EditorTab.VIDEO -> if (player != null) VideoPanel(c, player) { saveFrame(player) }
                    }
                }
            }

            // Tabs: one pill in the true centre.
            Box(
                Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    Modifier
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .padding(5.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    c.tabs.forEach { t -> TabPill(t, c.tab == t) { c.tab = t } }
                }
            }
        }

        notice?.let { text ->
            LaunchedEffect(text) {
                kotlinx.coroutines.delay(2600)
                notice = null
            }
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.inverseSurface,
                contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 64.dp, start = 16.dp, end = 16.dp),
            ) { Text(text, modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp), style = MaterialTheme.typography.bodyMedium) }
        }

        busy?.let { b -> BusyOverlay(b) }
    }

    if (showSaveSheet) {
        SaveSheet(
            canReplace = replaceFormat != null,
            onDismiss = { showSaveSheet = false },
            onSave = { showSaveSheet = false; saveReplace() },
            onCopy = { showSaveSheet = false; saveCopy() },
        )
    }
    if (showDiscard) {
        AlertDialog(
            onDismissRequest = { showDiscard = false },
            title = { Text("Discard your edits?") },
            text = { Text("The changes you made in this session will be lost.") },
            confirmButton = { TextButton(onClick = { showDiscard = false; close() }, shape = CircleShape) { Text("Discard") } },
            dismissButton = { TextButton(onClick = { showDiscard = false }, shape = CircleShape) { Text("Keep editing") } },
            shape = RoundedCornerShape(28.dp),
        )
    }
    if (showRevert) {
        AlertDialog(
            onDismissRequest = { showRevert = false },
            title = { Text("Revert to original?") },
            text = { Text("The saved edits are removed and the photo goes back to how it was before you edited it.") },
            confirmButton = { TextButton(onClick = { showRevert = false; revertToOriginal() }, shape = CircleShape) { Text("Revert") } },
            dismissButton = { TextButton(onClick = { showRevert = false }, shape = CircleShape) { Text("Cancel") } },
            shape = RoundedCornerShape(28.dp),
        )
    }
    error?.let { text ->
        AlertDialog(
            onDismissRequest = { error = null },
            title = { Text("Something went wrong") },
            text = { Text(text) },
            confirmButton = { TextButton(onClick = { error = null }, shape = CircleShape) { Text("OK") } },
            shape = RoundedCornerShape(28.dp),
        )
    }
    c.pendingText?.let { (x, y) -> TextDialog(onDismiss = { c.pendingText = null }) { words ->
        c.pendingText = null
        c.apply(c.state.copy(strokes = c.state.strokes + Stroke(Pen.TEXT, c.colour, c.strokeWidth(), listOf(x, y), words)))
    } }
}

/** Markup text: type the words, then they are placed where the photo was tapped. */
@Composable
private fun TextDialog(onDismiss: () -> Unit, onAdd: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add text") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text("Type here") },
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        },
        confirmButton = { TextButton(onClick = { onAdd(text.trim()) }, enabled = text.isNotBlank(), shape = CircleShape) { Text("Add") } },
        dismissButton = { TextButton(onClick = onDismiss, shape = CircleShape) { Text("Cancel") } },
        shape = RoundedCornerShape(28.dp),
    )
}

private fun EditorTab.icon(): ImageVector = when (this) {
    EditorTab.ADJUST -> Icons.Rounded.Tune
    EditorTab.FILTERS -> Icons.Rounded.FilterVintage
    EditorTab.CROP -> Icons.Rounded.Crop
    EditorTab.MARKUP -> Icons.Rounded.Draw
    EditorTab.VIDEO -> Icons.Rounded.Movie
}

@Composable
private fun TabPill(tab: EditorTab, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .height(46.dp)
            .clip(CircleShape)
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(onClickLabel = tab.label, role = Role.Tab, onClick = onClick)
            .padding(horizontal = 12.dp)
            .semantics { contentDescription = tab.label },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val tint = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
        Icon(tab.icon(), contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
        AnimatedVisibility(selected) {
            Text(tab.label, color = tint, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

@Composable
private fun BusyOverlay(b: Busy) {
    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.45f))
            .pointerInput(Unit) { detectTapGestures { } },
        contentAlignment = Alignment.Center,
    ) {
        Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.padding(32.dp)) {
            Column(Modifier.padding(24.dp).width(260.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(b.text, style = MaterialTheme.typography.titleMedium)
                if (b.progress != null) {
                    LinearProgressIndicator(progress = { b.progress / 100f }, modifier = Modifier.fillMaxWidth())
                    Text("${b.progress}%", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    CircularProgressIndicator()
                }
                b.onCancel?.let { cancel -> TextButton(onClick = cancel, shape = CircleShape) { Text("Cancel") } }
            }
        }
    }
}

/** "When I tap Save" = Ask: the two big choices. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SaveSheet(canReplace: Boolean, onDismiss: () -> Unit, onSave: () -> Unit, onCopy: () -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                "Save your edits",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 10.dp, bottom = 14.dp),
            )
            SaveOption(
                icon = Icons.Rounded.SaveAs,
                title = "Save",
                body = if (canReplace) "Replaces this photo. The original stays in the app, so you can revert at any time."
                else "This file type can't be written back. Save a copy instead.",
                shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp, bottomStart = 8.dp, bottomEnd = 8.dp),
                primary = true,
                enabled = canReplace,
                onClick = onSave,
            )
            SaveOption(
                icon = Icons.Rounded.LibraryAdd,
                title = "Save as copy",
                body = "Adds the edited photo next to the original. The original is not changed.",
                shape = RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp, bottomStart = 24.dp, bottomEnd = 24.dp),
                primary = false,
                enabled = true,
                onClick = onCopy,
            )
            TextButton(onClick = onDismiss, shape = CircleShape, modifier = Modifier.fillMaxWidth().padding(top = 8.dp).height(48.dp)) {
                Text("Keep editing", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun SaveOption(icon: ImageVector, title: String, body: String, shape: RoundedCornerShape, primary: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = shape,
        color = if (primary) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
        contentColor = if (primary) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(24.dp))
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text(body, fontSize = 14.sp, lineHeight = 19.sp, modifier = Modifier.then(if (enabled) Modifier else Modifier))
            }
        }
    }
}
