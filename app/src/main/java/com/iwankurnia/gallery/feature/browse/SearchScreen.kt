package com.iwankurnia.gallery.feature.browse

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Gif
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.RawOn
import androidx.compose.material.icons.rounded.Screenshot
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.iwankurnia.gallery.core.ui.TitleBlock
import com.iwankurnia.gallery.core.ui.TitleSpace
import com.iwankurnia.gallery.core.ui.parallaxTitle
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.iwankurnia.gallery.appContainer
import com.iwankurnia.gallery.core.data.LatLon
import com.iwankurnia.gallery.core.data.MediaFilters
import com.iwankurnia.gallery.core.model.ColourFilter
import com.iwankurnia.gallery.core.model.MediaItem
import com.iwankurnia.gallery.core.model.MediaSource
import com.iwankurnia.gallery.core.model.MediaTypeFilter
import com.iwankurnia.gallery.core.model.SearchQuery
import com.iwankurnia.gallery.core.ui.BottomScrim
import com.iwankurnia.gallery.core.ui.formatCount
import com.iwankurnia.gallery.feature.browse.index.PlaceLookup
import com.iwankurnia.gallery.nav.MapRoute
import com.iwankurnia.gallery.nav.SettingsRoute
import com.iwankurnia.gallery.nav.ViewerRoute
import com.iwankurnia.gallery.nav.route
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt

/** Swatch shown for each Search colour. Content colours (what the photo looks like), not theme colours. */
private val swatches: List<Triple<ColourFilter, String, Brush>> = listOf(
    Triple(ColourFilter.RED, "Red", SolidColor(Color(0xFFD9483B))),
    Triple(ColourFilter.ORANGE, "Orange", SolidColor(Color(0xFFEE8A3C))),
    Triple(ColourFilter.YELLOW, "Yellow", SolidColor(Color(0xFFF2C94C))),
    Triple(ColourFilter.GREEN, "Green", SolidColor(Color(0xFF4F9A4A))),
    Triple(ColourFilter.BLUE, "Blue", SolidColor(Color(0xFF3F86C9))),
    Triple(ColourFilter.PURPLE, "Purple", SolidColor(Color(0xFF8A5BC4))),
    Triple(ColourFilter.MONO, "Black and white", Brush.linearGradient(0.5f to Color(0xFFF4F4F4), 0.5f to Color(0xFF222222))),
)

private const val PREVIEW_RESULTS = 90

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(nav: NavController) {
    val app = appContainer()
    val context = LocalContext.current
    val media by app.media.media.collectAsState()
    val colours by app.colours.colours.collectAsState()
    val settings by app.settings.settings.collectAsState()
    var text by rememberSaveable { mutableStateOf("") }
    val keyboard = LocalSoftwareKeyboardController.current
    val zone = remember { ZoneId.systemDefault() }
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val geo = rememberGeoPoints()
    val lookup = remember { PlaceLookup.get(context) }
    val preview = rememberPreviewState()

    // City-sized place groups (zoom 8 cells), biggest first: chips and text matches on place names.
    val cityClusters by produceState(emptyList<Cluster>(), geo) {
        val pts = geo?.first ?: return@produceState
        value = withContext(Dispatchers.Default) { clusterByGrid(pts, 8.0, 96.0) }
    }
    val yearCounts by produceState(emptyMap<Int, Int>(), media) {
        val l = media ?: return@produceState
        value = withContext(Dispatchers.Default) { l.groupingBy { localDate(it.dateTaken, zone).year }.eachCount() }
    }
    val query = text.trim()
    val results by produceState<List<MediaItem>?>(null, query, media, colours) {
        if (query.isEmpty()) { value = null; return@produceState }
        delay(200)
        val l = media ?: return@produceState
        value = withContext(Dispatchers.Default) { MediaFilters.search(l, SearchQuery(text = query), colours) }
    }
    val placeMatches = remember(query, cityClusters) {
        if (query.length < 2) emptyList()
        else cityClusters.mapNotNull { c -> lookup.cached(LatLon(c.lat, c.lon))?.takeIf { it.contains(query, ignoreCase = true) }?.let { it to c } }.take(4)
    }
    val openResults = {
        if (query.isNotEmpty()) {
            keyboard?.hide()
            nav.navigate(MediaSource.Search(SearchQuery(text = query)).route("“$query”", "search results"))
        }
    }

    Box(Modifier.fillMaxSize()) {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).previewBlur(preview)) {
        if (query.isEmpty()) {
            val scroll = rememberScrollState()
            Column(
                Modifier.fillMaxSize().verticalScroll(scroll)
                    .padding(top = statusTop, bottom = navBottom + 120.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp),
            ) {
                TitleBlock(Modifier.parallaxTitle(scroll).padding(horizontal = 20.dp), after = TitleSpace.CONTENT_GAP - 22.dp) { // column gap 22
                    Text("Search", style = MaterialTheme.typography.headlineLarge)
                    Text(
                        "Places, file names, folders, dates, colours and types.",
                        style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Suggestions(nav, media.orEmpty(), cityClusters, zone)
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SectionHeader("Places", action = if (settings.online) "Open map" else null, onAction = { nav.navigate(MapRoute()) })
                    PlacesCard(geo, settings.online, onOpen = { nav.navigate(MapRoute()) }, onSettings = { nav.navigate(SettingsRoute) })
                }
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SectionHeader("By colour", trailing = { Caption("read from each photo on this phone") })
                    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        swatches.forEach { (c, name, brush) ->
                            Box(
                                Modifier.size(40.dp).clip(CircleShape).background(brush)
                                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
                                    .clickable(onClickLabel = "$name photos") {
                                        nav.navigate(MediaSource.Search(SearchQuery(colour = c)).route(name, "by colour"))
                                    }
                                    .semantics { contentDescription = "$name photos" },
                            )
                        }
                    }
                }
                if (yearCounts.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        SectionHeader("Jump to a year")
                        val chips = remember(yearCounts) { yearChips(yearCounts) }
                        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            chips.forEachIndexed { i, y ->
                                val first = i == 0
                                Surface(
                                    onClick = { nav.goToLibrary(if (y.older) Zoom.YEARS else Zoom.MONTHS, y.year) },
                                    shape = CircleShape,
                                    color = if (first) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                                    contentColor = if (first) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f).height(56.dp),
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                                        Text(y.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                        Text(formatCount(y.count), fontSize = 11.sp, color = if (first) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                            repeat((4 - chips.size).coerceAtLeast(0)) { Box(Modifier.weight(1f)) }
                        }
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SectionHeader("Types")
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val m = Modifier.weight(1f)
                        TypeTile("Videos", Icons.Rounded.Videocam, true, m) { nav.navigate(MediaSource.Videos.route("Videos")) }
                        TypeTile("Screenshots", Icons.Rounded.Screenshot, false, m) { nav.navigate(MediaSource.Screenshots.route("Screenshots")) }
                        TypeTile("GIFs", Icons.Rounded.Gif, false, m) { nav.navigate(MediaSource.Search(SearchQuery(type = MediaTypeFilter.GIFS)).route("GIFs")) }
                        TypeTile("RAW", Icons.Rounded.RawOn, false, m) { nav.navigate(MediaSource.Search(SearchQuery(type = MediaTypeFilter.RAW)).route("RAW")) }
                    }
                }
            }
        } else {
            val list = results
            val source = remember(query) { MediaSource.Search(SearchQuery(text = query)) }
            val encoded = remember(source) { source.encode() }
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = statusTop + 20.dp, bottom = navBottom + 120.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (placeMatches.isNotEmpty()) {
                    item(key = "places", span = { GridItemSpan(maxLineSpan) }) {
                        FlowRow(Modifier.padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            placeMatches.forEach { (name, c) ->
                                PillButton("$name · ${formatCount(c.count)}", {
                                    nav.navigate(MediaSource.Place(name, c.lat, c.lon, c.radiusKm).route(name))
                                }, icon = Icons.Rounded.Place)
                            }
                        }
                    }
                }
                item(key = "head", span = { GridItemSpan(maxLineSpan) }) {
                    Row(Modifier.fillMaxWidth().padding(start = 8.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            when {
                                list == null -> "Searching…"
                                list.isEmpty() -> "No matches in file or folder names"
                                else -> plural(list.size, "match", "matches")
                            },
                            style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f),
                        )
                        if (!list.isNullOrEmpty()) PillButton("See all", openResults)
                    }
                }
                val shown = list.orEmpty().take(PREVIEW_RESULTS)
                itemsIndexed(shown, key = { _, m -> m.id }) { i, m ->
                    PhotoTile(
                        m, cornersFor(i, shown.size, 3).shape(),
                        onClick = { nav.navigate(ViewerRoute(encoded, m.id)) },
                        onLongPress = preview.longPress(m, source),
                    )
                }
            }
        }

        StatusBarScrim(Modifier.align(Alignment.TopCenter))
        BottomScrim(Modifier.align(Alignment.BottomCenter), height = 150 + navBottom.value.roundToInt())
        SearchBar(
            text = text,
            onText = { text = it },
            onBack = { nav.popBackStack() },
            onSearch = openResults,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }
    PhotoPreviewOverlay(preview, nav)
    }
}

/** Ready-made searches from what's on the phone: this month, busiest places and folders. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Suggestions(nav: NavController, media: List<MediaItem>, cities: List<Cluster>, zone: ZoneId) {
    val today = remember { LocalDate.now(zone) }
    val folders = remember(media) {
        media.groupingBy { it.bucketId to it.bucketName }.eachCount().entries
            .filter { !it.key.second.equals("Camera", ignoreCase = true) }
            .sortedByDescending { it.value }.take(2).map { it.key }
    }
    FlowRow(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        cities.take(2).forEach { c ->
            val name = rememberPlaceName(LatLon(c.lat, c.lon))
            if (name != null) {
                val short = name.substringAfterLast(", ")
                PillButton(short, { nav.navigate(MediaSource.Place(short, c.lat, c.lon, c.radiusKm).route(short)) })
            }
        }
        PillButton("This month", {
            nav.navigate(MediaSource.Search(SearchQuery(year = today.year, month = today.monthValue)).route("This month"))
        })
        folders.forEach { (id, name) ->
            PillButton("$name folder", { nav.navigate(MediaSource.InBucket(id, name).route(name)) })
        }
    }
}

@Composable
private fun PlacesCard(geo: Pair<List<GeoPt>, Map<Long, MediaItem>>?, online: Boolean, onOpen: () -> Unit, onSettings: () -> Unit) {
    val shape = RoundedCornerShape(28.dp)
    Box(
        Modifier.padding(horizontal = 12.dp).fillMaxWidth().height(if (online) 168.dp else 260.dp).clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainer),
    ) {
        if (!online) {
            MapsOff(Modifier.align(Alignment.Center).padding(16.dp), compact = true, onSettings = onSettings)
            return@Box
        }
        val points = geo?.first.orEmpty()
        val state = remember { PhotoMapState() }
        PhotoMap(points, geo?.second.orEmpty(), state, Modifier.fillMaxSize(), interactive = false, maxPins = 4)
        LaunchedEffect(points.isNotEmpty()) { if (points.isNotEmpty()) state.fitAll(points, animate = false) }
        // The preview is a button: the whole card opens the full map.
        Box(Modifier.fillMaxSize().clickable(onClickLabel = "Open map", onClick = onOpen))
        if (geo != null && points.isEmpty()) {
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.align(Alignment.Center)) {
                Text("No photos with a location yet", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
            }
        }
        Text(
            "© OpenStreetMap", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.align(Alignment.BottomEnd).padding(horizontal = 14.dp, vertical = 8.dp),
        )
    }
}

@Composable
private fun TypeTile(label: String, icon: ImageVector, accent: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick, shape = RoundedCornerShape(24.dp), modifier = modifier.height(84.dp),
        color = if (accent) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = if (accent) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onSurface,
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Icon(icon, null, Modifier.size(22.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

/** Back circle and the search field, pinned at the bottom within thumb reach, above the keyboard. */
@Composable
private fun SearchBar(text: String, onText: (String) -> Unit, onBack: () -> Unit, onSearch: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
            .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        RoundButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onBack, size = 56.dp, elevation = 6.dp)
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary),
            shadowElevation = 6.dp,
            modifier = Modifier.weight(1f).height(56.dp),
        ) {
            Row(Modifier.padding(start = 18.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Rounded.Search, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (text.isEmpty()) {
                        Text("Search your photos", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    BasicTextField(
                        value = text,
                        onValueChange = onText,
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Search photos" },
                    )
                }
                if (text.isNotEmpty()) {
                    IconButton(onClick = { onText("") }) { Icon(Icons.Rounded.Close, "Clear") }
                }
            }
        }
    }
}
