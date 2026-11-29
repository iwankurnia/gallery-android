package com.iwankurnia.gallery.feature.browse

import android.annotation.SuppressLint
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.iwankurnia.gallery.appContainer
import com.iwankurnia.gallery.core.data.LatLon
import com.iwankurnia.gallery.core.model.MediaItem
import com.iwankurnia.gallery.core.ui.LocalIsDark
import com.iwankurnia.gallery.core.ui.MediaThumb
import com.iwankurnia.gallery.core.ui.formatCount
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.TilesOverlay
import java.io.File
import kotlin.math.floor

/** Every photo with a location, newest first, as clustering input. */
@Composable
internal fun rememberGeoPoints(): Pair<List<GeoPt>, Map<Long, MediaItem>>? {
    val app = appContainer()
    val media by app.media.media.collectAsState()
    val locations by app.locations.locations.collectAsState()
    val state = produceState<Pair<List<GeoPt>, Map<Long, MediaItem>>?>(null, media, locations) {
        val list = media ?: return@produceState
        value = withContext(Dispatchers.Default) {
            val byId = HashMap<Long, MediaItem>()
            val pts = ArrayList<GeoPt>()
            for (m in list) {
                val p = locations[m.id] ?: continue
                pts += GeoPt(m.id, p.lat, p.lon, m.dateTaken)
                byId[m.id] = m
            }
            pts to byId
        }
    }
    return state.value
}

private var osmConfigured = false

/** osmdroid setup: our User-Agent (OSM tile policy) and the tile cache under the app's cache dir. */
internal fun configureOsm(context: Context) {
    if (osmConfigured) return
    val app = context.applicationContext
    val config = Configuration.getInstance()
    config.load(app, app.getSharedPreferences("osmdroid", Context.MODE_PRIVATE))
    config.userAgentValue = "com.iwankurnia.gallery"
    val base = File(app.cacheDir, "osmdroid")
    config.osmdroidBasePath = base
    config.osmdroidTileCache = File(base, "tiles")
    osmConfigured = true
}

/** Camera state the caller can steer. */
internal class PhotoMapState {
    var view: MapView? = null
        internal set

    fun fitAll(points: List<GeoPt>, animate: Boolean = true) {
        val v = view ?: return
        if (points.isEmpty()) return
        if (points.size == 1 || points.all { it.lat == points[0].lat && it.lon == points[0].lon }) {
            v.controller.setZoom(13.0)
            v.controller.setCenter(GeoPoint(points[0].lat, points[0].lon))
            return
        }
        val box = BoundingBox.fromGeoPointsSafe(points.map { GeoPoint(it.lat, it.lon) })
        val pad = (v.resources.displayMetrics.density * 56).toInt()
        val fit = {
            v.zoomToBoundingBox(box.increaseByScale(1.15f), animate, pad)
            if (v.zoomLevelDouble > 15.0) v.controller.setZoom(15.0)
        }
        if (v.width > 0 && v.height > 0) fit() else v.addOnFirstLayoutListener { _, _, _, _, _ -> fit() }
    }

    fun focus(p: LatLon, zoom: Double = 14.0) {
        val v = view ?: return
        v.controller.setZoom(zoom)
        v.controller.setCenter(GeoPoint(p.lat, p.lon))
    }
}

/**
 * An OpenStreetMap map (osmdroid in an AndroidView) with clustered photo pins drawn in Compose
 * on top. Pins are grouped by a grid at the current zoom. [interactive] false gives a still
 * preview (Search's Places card). Dark mode inverts the tiles so the map isn't a white slab.
 */
@SuppressLint("ClickableViewAccessibility")
@Composable
internal fun PhotoMap(
    points: List<GeoPt>,
    itemsById: Map<Long, MediaItem>,
    state: PhotoMapState,
    modifier: Modifier = Modifier,
    interactive: Boolean = true,
    selected: Cluster? = null,
    maxPins: Int = 60,
    showNames: Boolean = true,
    onCluster: (Cluster) -> Unit = {},
    onReady: (MapView) -> Unit = {},
) {
    val context = LocalContext.current
    val dark = LocalIsDark.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var frame by remember { mutableIntStateOf(0) }
    var zoom by remember { mutableDoubleStateOf(3.0) }
    var size by remember { mutableStateOf(IntSize.Zero) }

    val mapView = remember {
        configureOsm(context)
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(interactive)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            isTilesScaledToDpi = true
            minZoomLevel = 2.0
            maxZoomLevel = 19.0
            isVerticalMapRepetitionEnabled = false
            setScrollableAreaLimitLatitude(MapView.getTileSystem().maxLatitude, MapView.getTileSystem().minLatitude, 0)
            if (!interactive) setOnTouchListener { _, _ -> true }
            addMapListener(object : MapListener {
                override fun onScroll(event: ScrollEvent?): Boolean { frame++; return false }
                override fun onZoom(event: ZoomEvent?): Boolean { zoom = zoomLevelDouble; frame++; return false }
            })
            addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> frame++ }
        }
    }
    LaunchedEffect(dark) {
        mapView.overlayManager.tilesOverlay.setColorFilter(if (dark) TilesOverlay.INVERT_COLORS else null)
        mapView.invalidate()
    }
    DisposableEffect(lifecycle, mapView) {
        state.view = mapView
        onReady(mapView)
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                else -> Unit
            }
        }
        lifecycle.addObserver(obs)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) mapView.onResume()
        onDispose {
            lifecycle.removeObserver(obs)
            mapView.onPause()
            mapView.onDetach()
            if (state.view === mapView) state.view = null
        }
    }

    val density = LocalDensity.current
    // Tiles are scaled to dpi, so one world pixel is one dp on screen: cells of ~84 dp.
    val cellPx = 84.0
    // Re-cluster only per half zoom step, not on every animation frame.
    val zoomBucket = floor(zoom * 2) / 2
    val clusters by produceState(emptyList<Cluster>(), points, zoomBucket) {
        value = withContext(Dispatchers.Default) { clusterByGrid(points, zoomBucket, cellPx) }
    }

    Box(modifier.onSizeChanged { size = it }) {
        AndroidView(factory = { mapView }, modifier = Modifier.fillMaxSize())
        // Read frame so pins follow the map; positions come from the live projection.
        @Suppress("UNUSED_VARIABLE") val f = frame
        val proj = mapView.projection
        val box = mapView.boundingBox
        val visible = remember(clusters, f, size) {
            clusters.asSequence()
                .filter { c -> box.contains(c.lat, c.lon) || (box.lonEast < box.lonWest) }
                .take(maxPins)
                .toList()
        }
        visible.forEach { c ->
            val cover = itemsById[c.coverId] ?: return@forEach
            val pt = proj.toPixels(GeoPoint(c.lat, c.lon), null)
            ClusterPin(
                cluster = c, cover = cover, selected = selected?.coverId == c.coverId, showName = showNames,
                modifier = Modifier.offset { IntOffset(pt.x - with(density) { 22.dp.roundToPx() }, pt.y - with(density) { 22.dp.roundToPx() }) },
                onClick = { if (interactive) onCluster(c) },
            )
        }
    }
}

@Composable
private fun ClusterPin(cluster: Cluster, cover: MediaItem, selected: Boolean, showName: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val name = if (showName) rememberPlaceName(LatLon(cluster.lat, cluster.lon)) else null
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
        shadowElevation = 6.dp,
        modifier = modifier,
    ) {
        Row(Modifier.padding(start = 4.dp, end = 12.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MediaThumb(cover, Modifier.size(36.dp), shape = CircleShape, showBadges = false, sizePx = 128)
            Text(
                listOfNotNull(name?.substringBefore(","), formatCount(cluster.count)).joinToString(" "),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = 1,
            )
        }
    }
}
