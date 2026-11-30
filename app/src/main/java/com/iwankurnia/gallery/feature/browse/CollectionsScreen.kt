package com.iwankurnia.gallery.feature.browse

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.iwankurnia.gallery.core.ui.TitleBlock
import com.iwankurnia.gallery.core.ui.TitleSpace
import com.iwankurnia.gallery.core.ui.parallaxTitle
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material3.LocalContentColor
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.iwankurnia.gallery.appContainer
import com.iwankurnia.gallery.core.data.HiddenStatus
import com.iwankurnia.gallery.core.model.Album
import com.iwankurnia.gallery.core.model.Bucket
import com.iwankurnia.gallery.core.model.MediaItem
import com.iwankurnia.gallery.core.model.MediaSource
import com.iwankurnia.gallery.core.ui.BottomScrim
import com.iwankurnia.gallery.core.ui.Cookie9
import com.iwankurnia.gallery.core.ui.MediaThumb
import com.iwankurnia.gallery.core.ui.formatCount
import com.iwankurnia.gallery.nav.FoldersRoute
import com.iwankurnia.gallery.nav.HiddenRoute
import com.iwankurnia.gallery.nav.SearchRoute
import com.iwankurnia.gallery.nav.SelectRoute
import com.iwankurnia.gallery.nav.TrashRoute
import com.iwankurnia.gallery.nav.route
import kotlin.math.roundToInt

@Composable
fun CollectionsScreen(nav: NavController) {
    val app = appContainer()
    val media by app.media.media.collectAsState()
    val trashed by app.media.trashed.collectAsState()
    val buckets by app.media.buckets.collectAsState()
    val albums by app.albums.albums.collectAsState()
    val settings by app.settings.settings.collectAsState()
    val hidden by app.vault.status.collectAsState()
    var newAlbum by rememberSaveable { mutableStateOf(false) }

    val list = media.orEmpty()
    val byId = remember(list) { list.associateBy { it.id } }
    val favourites = remember(list) { list.count { it.isFavorite } }
    val videos = remember(list) { list.count { it.isVideo } }
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    val grid = rememberLazyGridState()
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            state = grid,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = statusTop, bottom = navBottom + 124.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "head", span = { GridItemSpan(maxLineSpan) }) {
                // Its own page, not a continuation of the Library, so no strip of recent photos above the title.
                TitleBlock(Modifier.parallaxTitle(grid, 0).padding(horizontal = 8.dp), after = TitleSpace.CONTENT_GAP - 22.dp, topHint = 0.dp) { // grid 10 + tiles 12
                    Text("Collections", style = MaterialTheme.typography.headlineLarge)
                }
            }
            item(key = "tiles", span = { GridItemSpan(maxLineSpan) }) {
                Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val tile = Modifier.weight(1f)
                    TonalTile("Favourites", formatCount(favourites), Icons.Rounded.FavoriteBorder,
                        MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer, tile) {
                        nav.navigate(MediaSource.Favourites.route("Favourites"))
                    }
                    TonalTile("Videos", formatCount(videos), Icons.Rounded.Videocam,
                        MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer, tile) {
                        nav.navigate(MediaSource.Videos.route("Videos"))
                    }
                    if (settings.showHidden) {
                        val subtitle = when (val h = hidden) {
                            HiddenStatus.NeedsFiles -> "Needs Files"
                            HiddenStatus.FilesOff -> "Files off"
                            HiddenStatus.Locked -> "Locked"
                            is HiddenStatus.Open -> formatCount(h.count)
                        }
                        TonalTile("Hidden", subtitle, Icons.Rounded.Lock,
                            MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.colorScheme.onSurface, tile) {
                            nav.navigate(HiddenRoute)
                        }
                    }
                    TonalTile("Trash", formatCount(trashed.orEmpty().size), Icons.Rounded.Delete,
                        MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.colorScheme.onSurface, tile) {
                        nav.navigate(TrashRoute)
                    }
                }
            }
            item(key = "foldersHead", span = { GridItemSpan(maxLineSpan) }) {
                SectionHeader(
                    "Device folders", Modifier.padding(top = 16.dp),
                    action = if (buckets.isNotEmpty()) "See all ${buckets.size}" else null,
                    onAction = { nav.navigate(FoldersRoute) },
                )
            }
            item(key = "folders", span = { GridItemSpan(maxLineSpan) }) {
                if (buckets.isEmpty()) {
                    Caption("No folders yet", Modifier.padding(horizontal = 20.dp))
                } else {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        buckets.take(COLLECTIONS_FOLDERS).forEach { b ->
                            FolderCookie(b, Modifier.weight(1f), coverSize = 72) { nav.openBucket(b) }
                        }
                        repeat(COLLECTIONS_FOLDERS - buckets.take(COLLECTIONS_FOLDERS).size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            item(key = "albumsHead", span = { GridItemSpan(maxLineSpan) }) {
                SectionHeader("Albums", Modifier.padding(top = 16.dp), trailing = {
                    com.iwankurnia.gallery.core.ui.RoundIconButton(Icons.Rounded.Add, "New album", { newAlbum = true })
                })
            }
            if (albums.isEmpty()) {
                item(key = "noAlbums", span = { GridItemSpan(maxLineSpan) }) {
                    Caption("Albums live in this app. Tap + to make one.", Modifier.padding(horizontal = 20.dp))
                }
            }
            items(albums, key = { it.id }) { album ->
                AlbumCard(album, byId) { nav.navigate(MediaSource.InAlbum(album.id).route(album.name)) }
            }
        }

        StatusBarScrim(Modifier.align(Alignment.TopCenter))
        BottomScrim(Modifier.align(Alignment.BottomCenter), height = 150 + navBottom.value.roundToInt())
        LibraryBar(
            selection = BarSelection.Collections,
            onCollections = {},
            onZoom = { z -> nav.goToLibrary(z) },
            onSearch = { nav.navigate(SearchRoute) { launchSingleTop = true } },
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }

    if (newAlbum) {
        NewAlbumSheet(
            onDismiss = { newAlbum = false },
            onCreate = { name ->
                newAlbum = false
                val album = app.albums.create(name)
                nav.navigate(SelectRoute(MediaSource.All.encode(), mode = "pick", albumId = album.id))
            },
        )
    }
}

/** Opens a device folder as a list. */
internal fun NavController.openBucket(b: Bucket) {
    navigate(MediaSource.InBucket(b.id, b.name).route(b.name, b.relativePath.trimEnd('/')))
}

@Composable
private fun TonalTile(label: String, value: String, icon: ImageVector, container: Color, content: Color, modifier: Modifier, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(24.dp), color = container, contentColor = content, modifier = modifier.height(92.dp)) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 14.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Icon(icon, null, Modifier.size(22.dp))
            Column {
                // Four tiles share a phone's width: shrink a long label ("Favourites") rather than cut it.
                BasicText(
                    label,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold, color = LocalContentColor.current),
                    maxLines = 1,
                    autoSize = TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = 14.sp, stepSize = 0.5.sp),
                )
                Text(value, style = MaterialTheme.typography.labelMedium, modifier = Modifier.alpha(0.85f), maxLines = 1)
            }
        }
    }
}

/** A device folder: cookie-shaped cover, name and (optionally) count. */
@Composable
internal fun FolderCookie(b: Bucket, modifier: Modifier = Modifier, coverSize: Int = 72, showCount: Boolean = false, onClick: () -> Unit) {
    Column(
        modifier.clickable(onClickLabel = "Open ${b.name}", onClick = onClick).padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        MediaThumb(b.cover, Modifier.size(coverSize.dp), shape = Cookie9, showBadges = false, sizePx = FOLDER_COVER_PX)
        Text(
            b.name, style = MaterialTheme.typography.bodyMedium, fontWeight = if (showCount) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, lineHeight = 17.sp,
        )
        if (showCount) Caption(formatCount(b.count))
    }
}

/** Folder covers Collections shows first, at the size it shows them (for [prefetchThumbs]). */
internal const val FOLDER_COVER_PX = 256
internal const val ALBUM_COVER_PX = 512
internal const val COLLECTIONS_FOLDERS = 4

/** An album's cover: the one chosen for it, else its newest photo. */
internal fun albumCover(album: Album, byId: Map<Long, MediaItem>): MediaItem? =
    album.coverId?.let { byId[it] } ?: album.itemIds.mapNotNull { byId[it] }.maxByOrNull { it.dateTaken }

@Composable
private fun AlbumCard(album: Album, byId: Map<Long, MediaItem>, onClick: () -> Unit) {
    val count = remember(album, byId) { album.itemIds.count { it in byId } }
    val cover = remember(album, byId) { albumCover(album, byId) }
    Column(Modifier.clickable(onClickLabel = "Open ${album.name}", onClick = onClick), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val shape = RoundedCornerShape(24.dp)
        if (cover != null) {
            MediaThumb(cover, Modifier.fillMaxWidth().height(150.dp), shape = shape, showBadges = false, sizePx = ALBUM_COVER_PX)
        } else {
            Box(Modifier.fillMaxWidth().height(150.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh, shape), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.PhotoLibrary, null, Modifier.size(36.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Column(Modifier.padding(horizontal = 6.dp)) {
            Text(album.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Caption(formatCount(count))
        }
    }
}

/** "New album": asks a name, then the caller opens the picker for it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NewAlbumSheet(onDismiss: () -> Unit, onCreate: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(Modifier.fillMaxWidth().imePadding().padding(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("New album", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(horizontal = 6.dp))
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Name") },
                singleLine = true,
                shape = RoundedCornerShape(28.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surface,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                ),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (name.isNotBlank()) onCreate(name) }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
            Text(
                "Albums live in this app. Your photos stay where they are, so one photo can be in many albums.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 6.dp),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
                TextButton(onClick = onDismiss, shape = CircleShape, modifier = Modifier.height(48.dp)) { Text("Cancel") }
                Button(onClick = { onCreate(name) }, enabled = name.isNotBlank(), shape = CircleShape, modifier = Modifier.height(48.dp)) {
                    Text("Choose photos", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}
