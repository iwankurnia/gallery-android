package com.iwankurnia.gallery.feature.organise

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import com.iwankurnia.gallery.core.ui.GRID_SIDE
import com.iwankurnia.gallery.core.ui.parallaxTitle
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.iwankurnia.gallery.appContainer
import com.iwankurnia.gallery.core.data.rememberMediaRequester
import com.iwankurnia.gallery.core.model.MediaItem
import com.iwankurnia.gallery.core.model.MediaSource
import com.iwankurnia.gallery.core.ui.AlbumChooserSheet
import com.iwankurnia.gallery.core.ui.BottomScrim
import com.iwankurnia.gallery.core.ui.FloatingPill
import com.iwankurnia.gallery.core.ui.MediaThumb
import com.iwankurnia.gallery.feature.organise.vault.FilesVaultClient
import kotlinx.coroutines.launch

/**
 * Selection over any list. mode "select": act on many (Share, Album, Hide, Trash).
 * mode "pick": choose photos for an album ([albumId]) or to hide ([hide]); one big pill.
 */
@Composable
internal fun SelectContent(nav: NavController, source: MediaSource, mode: String, albumId: String?, hide: Boolean) {
    val container = appContainer()
    val context = LocalContext.current
    val requester = rememberMediaRequester()
    val hider = container.vault.rememberHider(requester)
    val haptics = rememberSelectionHaptics()
    val scope = rememberCoroutineScope()
    val items by remember(source) { container.resolver.observe(source) }.collectAsState(initial = null)
    val list = items.orEmpty()
    val selection = remember { GridSelection<Long>() }
    val picked = selection.selected
    val count = picked.size
    var chooser by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    val pick = mode == "pick"
    val album = albumId?.let { container.albums.byId(it) }
    // Choosing more to hide from an open Hidden: keep Files' vault open meanwhile.
    if (pick && hide) (container.vault as? FilesVaultClient)?.let { KeepVaultOpenWhileShown(it) }

    LaunchedEffect(list) { selection.retain(list.map { it.id }) }
    fun chosen(): List<MediaItem> = list.filter { it.id in picked }

    fun hideChosen() {
        val chosen = chosen()
        if (chosen.isEmpty()) return
        scope.launch {
            busy = "Hiding ${SelectionLogic.items(chosen.size)}…"
            val result = hider.hide(chosen) { done, total -> busy = "Hiding $done of $total…" }
            busy = null
            // All hidden: back to where the selection started. Otherwise stay and say why.
            if (result.hidden > 0 && result.message == null) {
                nav.popBackStack()
                return@launch
            }
            message = result.message
            if (result.hidden > 0) selection.clear()
        }
    }

    fun shareChosen() {
        val c = chosen()
        if (!canShare(c.size)) { message = TOO_MANY_TO_SHARE; return }
        shareUris(context, c.map { it.uri }, c.map { it.mimeType })
    }

    val title = when {
        pick && albumId != null -> "Add to ${album?.name ?: "album"}"
        pick && hide -> "Choose photos to hide"
        else -> "Select"
    }
    val grid = rememberLazyGridState()

    Box(Modifier.fillMaxSize()) {
        if (items == null) {
            CircularProgressIndicator(Modifier.align(Alignment.Center))
        } else {
            SelectableGrid(
                state = grid,
                items = list,
                key = { it.id },
                selection = selection,
                selecting = true,
                contentPadding = gridPadding(top = 60.dp, bottom = 120.dp),
                modifier = Modifier.fillMaxSize(),
                header = {
                    item(key = "header", span = { GridItemSpan(maxLineSpan) }, contentType = "header") {
                        SelectHeader(count, title, "Tap, or drag across photos to select many", Modifier.parallaxTitle(grid, 0).padding(start = GRID_SIDE, end = GRID_SIDE, bottom = 10.dp))
                    }
                },
            ) { item, _, shape -> MediaThumb(item, Modifier.fillMaxSize(), shape) }
        }

        TopScrim(Modifier.align(Alignment.TopCenter), height = 120.dp)
        Row(
            Modifier.align(Alignment.TopCenter).fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PillButton("Cancel", onClick = { nav.popBackStack() })
            Spacer(Modifier.weight(1f))
            if (list.isNotEmpty()) {
                val all = count == list.size
                PillButton(if (all) "Select none" else "Select all", onClick = {
                    haptics.confirm()
                    if (all) selection.clear() else selection.set(list.map { it.id }.toSet())
                })
            }
        }

        BottomScrim(Modifier.align(Alignment.BottomCenter))
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(start = 12.dp, end = 12.dp, bottom = 20.dp)) {
            MessagePill(message, onGone = { message = null }, Modifier.align(Alignment.BottomCenter).padding(bottom = 76.dp))
            if (pick) {
                val label = if (hide && albumId == null) "Hide" else "Add"
                BigPill(
                    text = if (count > 0) "$label ${"%,d".format(count)}" else label,
                    enabled = count > 0,
                    onClick = {
                        if (albumId != null) {
                            container.albums.add(albumId, chosen().map { it.id })
                            nav.popBackStack()
                        } else if (hide) hideChosen()
                    },
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
            } else {
                val any = count > 0
                FloatingPill(Modifier.fillMaxWidth()) {
                    PillAction(Icons.Rounded.IosShare, "Share", enabled = any, onClick = { shareChosen() })
                    PillAction(Icons.Rounded.AddPhotoAlternate, "Album", enabled = any, onClick = { chooser = true })
                    PillAction(Icons.Outlined.Lock, "Hide", enabled = any, onClick = { hideChosen() })
                    PillAction(
                        Icons.Rounded.Delete, "Trash", enabled = any,
                        container = MaterialTheme.colorScheme.error, content = MaterialTheme.colorScheme.onError,
                        onClick = {
                            scope.launch { if (requester.trash(chosen())) nav.popBackStack() }
                        },
                    )
                }
            }
        }

        busy?.let {
            // Back must not cancel a hide half-way. Composed only while busy, so it is the newest handler.
            BackHandler {}
            BusyOverlay(it)
        }
    }

    if (chooser) {
        AlbumChooserSheet(chosen().map { it.id }) { added ->
            chooser = false
            if (added != null) nav.popBackStack()
        }
    }
}
