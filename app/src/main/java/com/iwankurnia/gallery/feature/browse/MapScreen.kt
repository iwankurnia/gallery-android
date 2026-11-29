package com.iwankurnia.gallery.feature.browse

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LocationOff
import androidx.compose.material.icons.rounded.ZoomOutMap
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.iwankurnia.gallery.appContainer
import com.iwankurnia.gallery.core.data.LatLon
import com.iwankurnia.gallery.core.model.MediaItem
import com.iwankurnia.gallery.core.model.MediaSource
import com.iwankurnia.gallery.core.ui.BackButton
import com.iwankurnia.gallery.core.ui.Cookie9
import com.iwankurnia.gallery.core.ui.RoundIconButton
import com.iwankurnia.gallery.nav.SettingsRoute
import com.iwankurnia.gallery.nav.ViewerRoute
import com.iwankurnia.gallery.nav.route
import java.time.ZoneId

/** Full-screen map of where photos were taken, with clustered pins and a place sheet. */
@Composable
fun MapScreen(nav: NavController, focusLat: Double?, focusLon: Double?) {
    val app = appContainer()
    val settings by app.settings.settings.collectAsState()
    val geo = rememberGeoPoints()
    val mapState = remember { PhotoMapState() }
    var selected by remember { mutableStateOf<Cluster?>(null) }
    var positioned by remember { mutableStateOf(false) }
    val preview = rememberPreviewState()

    Box(Modifier.fillMaxSize()) {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).previewBlur(preview)) {
        if (!settings.online) {
            MapsOff(Modifier.align(Alignment.Center).padding(28.dp)) { nav.navigate(SettingsRoute) }
        } else {
            val points = geo?.first.orEmpty()
            PhotoMap(
                points = points,
                itemsById = geo?.second.orEmpty(),
                state = mapState,
                modifier = Modifier.fillMaxSize(),
                selected = selected,
                onCluster = { selected = it },
            )
            LaunchedEffect(geo != null, points.isNotEmpty()) {
                if (geo == null || positioned) return@LaunchedEffect
                if (focusLat != null && focusLon != null) {
                    positioned = true
                    mapState.focus(LatLon(focusLat, focusLon))
                } else if (points.isNotEmpty()) {
                    // Locations may still be read in the background; fit once the first ones exist.
                    positioned = true
                    mapState.fitAll(points, animate = false)
                }
            }
            if (geo != null && points.isEmpty()) {
                val reading = app.media.media.collectAsState().value.orEmpty().isNotEmpty()
                Surface(
                    shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh, shadowElevation = 6.dp,
                    modifier = Modifier.align(Alignment.Center),
                ) {
                    Text(
                        if (reading) "No photos with a location yet" else "No photos yet",
                        style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                    )
                }
            }
        }

        // Top: Back, "Places", and fit-all.
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            BackButton({ nav.popBackStack() })
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh, shadowElevation = 4.dp, modifier = Modifier.height(44.dp)) {
                Box(Modifier.padding(horizontal = 18.dp), contentAlignment = Alignment.Center) {
                    Text("Places", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.weight(1f))
            if (settings.online && !geo?.first.isNullOrEmpty()) {
                RoundIconButton(Icons.Rounded.ZoomOutMap, "Show all places", { selected = null; mapState.fitAll(geo.first) })
            }
        }

        if (settings.online) {
            Text(
                "© OpenStreetMap contributors",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding()
                    .padding(8.dp).background(MaterialTheme.colorScheme.surface.copy(alpha = 0.7f), CircleShape)
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }

        val current = selected
        AnimatedVisibility(
            visible = current != null,
            enter = slideInVertically { it },
            exit = slideOutVertically { it },
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            if (current != null) {
                PlaceSheet(
                    cluster = current,
                    itemsById = geo?.second.orEmpty(),
                    onSeeAll = { name ->
                        nav.navigate(MediaSource.Place(name, current.lat, current.lon, current.radiusKm).route(name))
                    },
                    onOpen = { name, item ->
                        nav.navigate(ViewerRoute(MediaSource.Place(name, current.lat, current.lon, current.radiusKm).encode(), item.id))
                    },
                    onLongPress = { name, item -> preview.longPress(item, MediaSource.Place(name, current.lat, current.lon, current.radiusKm), 256) },
                )
            }
        }
    }
    BackHandler(enabled = selected != null && preview.item == null) { selected = null }
    PhotoPreviewOverlay(preview, nav)
    }
}

@Composable
private fun PlaceSheet(
    cluster: Cluster,
    itemsById: Map<Long, MediaItem>,
    onSeeAll: (String) -> Unit,
    onOpen: (String, MediaItem) -> Unit,
    onLongPress: (String, MediaItem) -> ((androidx.compose.ui.geometry.Rect) -> Unit),
) {
    val name = rememberPlaceName(LatLon(cluster.lat, cluster.lon)) ?: "%.3f, %.3f".format(java.util.Locale.UK, cluster.lat, cluster.lon)
    val zone = remember { ZoneId.systemDefault() }
    val photos = remember(cluster, itemsById) { cluster.ids.take(4).mapNotNull { itemsById[it] } }
    Surface(
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier.navigationBarsPadding().padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(Modifier.align(Alignment.CenterHorizontally).size(width = 36.dp, height = 4.dp).background(MaterialTheme.colorScheme.outlineVariant, CircleShape))
            Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(name, style = MaterialTheme.typography.headlineMedium, maxLines = 2)
                    Caption("${plural(cluster.count, "photo")} · ${yearSpan(cluster.minTime, cluster.maxTime, zone)}")
                }
                Spacer(Modifier.width(8.dp))
                PillButton("See all", { onSeeAll(name) })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                photos.forEachIndexed { i, m ->
                    val last = photos.size - 1
                    val shape = RoundedCornerShape(
                        topStart = if (i == 0) 16.dp else 4.dp, bottomStart = if (i == 0) 16.dp else 4.dp,
                        topEnd = if (i == last) 16.dp else 4.dp, bottomEnd = if (i == last) 16.dp else 4.dp,
                    )
                    PhotoTile(m, shape, Modifier.weight(1f), sizePx = 256, onClick = { onOpen(name, m) }, onLongPress = onLongPress(name, m))
                }
                repeat(4 - photos.size) { Spacer(Modifier.weight(1f).aspectRatio(1f)) }
            }
            Caption("Map © OpenStreetMap contributors · place names cached on this phone")
        }
    }
}

/** The calm state when Settings > Maps and place names is off. */
@Composable
internal fun MapsOff(modifier: Modifier = Modifier, compact: Boolean = false, onSettings: () -> Unit) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 16.dp)) {
        Box(
            Modifier.size(if (compact) 56.dp else 112.dp).background(MaterialTheme.colorScheme.secondaryContainer, Cookie9),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.LocationOff, null, Modifier.size(if (compact) 26.dp else 44.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
        }
        Text("Maps are off", style = if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineSmall)
        Text(
            "Turn on Maps and place names in Settings to see where your photos were taken. Only the location numbers are ever sent.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
        )
        PillButton("Open Settings", onSettings)
    }
}
