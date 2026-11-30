package com.iwankurnia.gallery.feature.organise

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.iwankurnia.gallery.core.ui.GRID_SIDE
import com.iwankurnia.gallery.core.ui.TitleBlock
import com.iwankurnia.gallery.core.ui.TitleSpace
import com.iwankurnia.gallery.core.ui.parallaxTitle
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.iwankurnia.gallery.appContainer
import com.iwankurnia.gallery.core.data.EditOriginals
import com.iwankurnia.gallery.core.data.rememberMediaRequester
import com.iwankurnia.gallery.core.model.MediaItem
import com.iwankurnia.gallery.core.ui.BackButton
import com.iwankurnia.gallery.core.ui.BottomScrim
import com.iwankurnia.gallery.core.ui.MediaThumb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** MediaStore trash: restore or delete for good; Android removes each item 30 days after it was trashed. */
@Composable
internal fun TrashContent(nav: NavController) {
    val container = appContainer()
    val context = LocalContext.current
    val requester = rememberMediaRequester()
    val haptics = rememberSelectionHaptics()
    val scope = rememberCoroutineScope()
    val trashed by container.media.trashed.collectAsState()
    val list = trashed.orEmpty()
    val selection = remember { GridSelection<Long>() }
    val picked = selection.selected
    val n = picked.size
    val any = n > 0
    var confirm by remember { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(Unit) { while (true) { delay(60 * 60 * 1000L); now = System.currentTimeMillis() } }
    LaunchedEffect(list) { selection.retain(list.map { it.id }) }
    fun targets(): List<MediaItem> = if (any) list.filter { it.id in picked } else list

    val countText = when {
        list.isEmpty() -> "Nothing here."
        any -> "${"%,d".format(n)} selected."
        else -> "${SelectionLogic.items(list.size)}."
    }
    val grid = rememberLazyGridState()

    Box(Modifier.fillMaxSize()) {
        when {
            trashed == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
            else -> SelectableGrid(
                state = grid,
                items = list,
                key = { it.id },
                selection = selection,
                selecting = true,
                contentPadding = gridPadding(top = 60.dp, bottom = 120.dp),
                modifier = Modifier.fillMaxSize(),
                header = {
                    item(key = "header", span = { GridItemSpan(maxLineSpan) }, contentType = "header") {
                        TitleBlock(Modifier.parallaxTitle(grid, 0).padding(horizontal = GRID_SIDE + 8.dp), after = TitleSpace.CONTENT_GAP - 2.dp) { // grid spacing 2
                            Text("Trash", style = MaterialTheme.typography.headlineLarge, color = MaterialTheme.colorScheme.onSurface)
                            Text(
                                if (list.isEmpty()) "Things you delete stay here for 30 days, then are deleted for good." else "$countText Each is deleted for good 30 days after you moved it here.",
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                footer = if (list.isEmpty()) {
                    {
                        item(key = "empty", span = { GridItemSpan(maxLineSpan) }, contentType = "empty") {
                            Column(
                                Modifier.fillMaxWidth().padding(top = 120.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                Icon(Icons.Outlined.Delete, contentDescription = null, modifier = Modifier.size(56.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("Trash is empty", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                } else null,
            ) { item, _, shape ->
                Box(Modifier.fillMaxSize()) {
                    MediaThumb(item, Modifier.fillMaxSize(), shape)
                    if (item.expiresAt > 0) DaysBadge(SelectionLogic.daysLeft(item.expiresAt, now), Modifier.align(Alignment.BottomStart).padding(6.dp))
                }
            }
        }

        TopScrim(Modifier.align(Alignment.TopCenter), height = 120.dp)
        Row(
            Modifier.align(Alignment.TopCenter).fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BackButton(onClick = { nav.popBackStack() })
            Spacer(Modifier.weight(1f))
            if (list.isNotEmpty()) {
                PillButton(if (any) "Clear" else "Select all", onClick = {
                    haptics.confirm()
                    if (any) selection.clear() else selection.set(list.map { it.id }.toSet())
                })
            }
        }

        if (list.isNotEmpty()) {
            BottomScrim(Modifier.align(Alignment.BottomCenter))
            Row(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                BigPill(
                    text = if (any) "Restore ${"%,d".format(n)}" else "Restore all",
                    icon = Icons.Rounded.Restore,
                    container = MaterialTheme.colorScheme.surfaceContainerHigh,
                    content = MaterialTheme.colorScheme.onSurface,
                    height = 56.dp,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        val t = targets()
                        scope.launch { if (requester.trash(t, trash = false)) selection.clear() }
                    },
                )
                BigPill(
                    text = if (any) "Delete ${"%,d".format(n)}" else "Empty trash",
                    icon = Icons.Rounded.DeleteForever,
                    container = MaterialTheme.colorScheme.error,
                    content = MaterialTheme.colorScheme.onError,
                    height = 56.dp,
                    modifier = Modifier.weight(1f),
                    onClick = { confirm = true },
                )
            }
        }
    }

    if (confirm) {
        val t = targets()
        AlertDialog(
            onDismissRequest = { confirm = false },
            icon = { Icon(Icons.Outlined.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
            title = { Text("Delete ${SelectionLogic.items(t.size)} for good?") },
            text = { Text((if (t.size == 1) "It is" else "They are") + " removed from this phone and cannot be brought back.") },
            confirmButton = {
                Button(
                    onClick = {
                        haptics.reject()
                        confirm = false
                        scope.launch {
                            if (requester.deleteForGood(t)) {
                                selection.clear()
                                // The editor's kept original of an edited photo goes with it.
                                withContext(Dispatchers.IO) { runCatching { EditOriginals.discard(context, t.map { it.id }) } }
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError),
                ) { Text("Delete for good") }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text(if (t.size == 1) "Keep it" else "Keep them") } },
            shape = RoundedCornerShape(32.dp),
        )
    }
}

@Composable
private fun DaysBadge(days: Int, modifier: Modifier = Modifier) {
    val soon = SelectionLogic.isSoon(days)
    val scheme = MaterialTheme.colorScheme
    Text(
        SelectionLogic.daysLeftLabel(days),
        color = if (soon) scheme.onError else scheme.inverseOnSurface,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = modifier
            .background(if (soon) scheme.error else scheme.inverseSurface.copy(alpha = 0.78f), RoundedCornerShape(10.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}
