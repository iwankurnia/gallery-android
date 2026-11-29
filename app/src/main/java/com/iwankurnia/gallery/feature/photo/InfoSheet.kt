package com.iwankurnia.gallery.feature.photo

import android.content.Context
import android.view.MotionEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.iwankurnia.gallery.appContainer
import com.iwankurnia.gallery.core.data.ExifDetails
import com.iwankurnia.gallery.core.data.ExifReader
import com.iwankurnia.gallery.core.data.LatLon
import com.iwankurnia.gallery.core.data.MediaRequester
import com.iwankurnia.gallery.core.model.MediaItem
import com.iwankurnia.gallery.core.ui.formatBytes
import com.iwankurnia.gallery.core.ui.formatDuration
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import java.time.ZoneId

/** The details sheet: date, caption, file, camera and location. Opens by swiping up or from Details. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun InfoSheet(
    item: MediaItem,
    requester: MediaRequester,
    onDismiss: () -> Unit,
    onMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    val container = appContainer()
    val scope = rememberCoroutineScope()
    val zone = remember { ZoneId.systemDefault() }
    val settings by container.settings.settings.collectAsState()

    var exif by remember(item.id) { mutableStateOf<ExifDetails?>(null) }
    LaunchedEffect(item.id) {
        exif = if (item.isVideo) null else ExifReader.read(context, item.uri)
    }
    val location: LatLon? = exif?.location ?: if (item.isVideo) container.locations.locations.value[item.id] else null
    var confirmRemove by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(PhotoText.fullDate(item.dateTaken, zone), style = MaterialTheme.typography.headlineSmall)
                Text(
                    "${PhotoText.time(item.dateTaken, zone, is24Hour(context))} · ${PhotoText.utcOffset(item.dateTaken, zone)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            CaptionField(item.id)

            InfoCard("File") {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(item.displayName, style = MaterialTheme.typography.titleMedium)
                    val parts = listOfNotNull(
                        formatBytes(item.sizeBytes).takeIf { item.sizeBytes > 0 },
                        PhotoText.resolution(item.width, item.height, item.orientation).ifEmpty { null },
                        formatDuration(item.durationMs).takeIf { item.isVideo && item.durationMs > 0 },
                        item.relativePath.trimEnd('/').ifEmpty { item.bucketName },
                    )
                    Text(parts.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            exif?.let { e -> CameraCard(e) }

            if (location != null) {
                LocationCard(
                    location = location,
                    online = settings.online,
                    canRemove = PhotoActions.canRemoveLocation(item) && exif?.location != null,
                    onOpenMaps = {
                        if (!PhotoActions.openInMaps(context, location.lat, location.lon)) onMessage("No maps app on this phone")
                    },
                    onRemove = { confirmRemove = true },
                )
            }
        }
    }

    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text("Remove location?") },
            text = { Text("The GPS position is deleted from this photo's file. It cannot be brought back.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmRemove = false
                    scope.launch {
                        if (!requester.write(listOf(item))) return@launch
                        if (PhotoActions.removeLocation(context, item)) {
                            exif = exif?.copy(location = null)
                            onMessage("Location removed")
                        } else onMessage("Couldn't remove the location")
                    }
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun CaptionField(id: Long) {
    val context = LocalContext.current
    val store = remember { CaptionStore.get(context) }
    var text by remember(id) { mutableStateOf(store.get(id)) }
    val latest by rememberUpdatedState(text)
    LaunchedEffect(id, text) {
        delay(600)
        if (text != store.get(id)) store.set(id, text)
    }
    DisposableEffect(id) { onDispose { if (latest != store.get(id)) store.set(id, latest) } }
    TextField(
        value = text,
        onValueChange = { text = it },
        placeholder = { Text("Add a caption") },
        shape = RoundedCornerShape(20.dp),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun InfoCard(label: String, modifier: Modifier = Modifier, padding: Int = 16, content: @Composable () -> Unit) {
    Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(padding.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (label.isNotEmpty()) {
                Text(
                    label.uppercase(),
                    style = MaterialTheme.typography.labelMedium,
                    letterSpacing = 0.8.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            content()
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CameraCard(e: ExifDetails) {
    val chips = listOfNotNull(
        e.fNumber?.let(PhotoText::aperture),
        e.exposureSeconds?.let(PhotoText::exposure),
        e.iso?.let(PhotoText::iso),
        e.focalLengthMm?.let(PhotoText::focalLength),
        e.exposureBias?.let(PhotoText::exposureBias),
    )
    val title = listOfNotNull(e.camera, e.lens?.takeIf { l -> e.camera?.contains(l, ignoreCase = true) != true }).joinToString(" · ")
    if (title.isEmpty() && chips.isEmpty()) return
    InfoCard("Camera") {
        if (title.isNotEmpty()) Text(title, style = MaterialTheme.typography.titleMedium)
        if (chips.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                chips.forEach { chip ->
                    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHighest) {
                        Text(
                            chip,
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LocationCard(
    location: LatLon,
    online: Boolean,
    canRemove: Boolean,
    onOpenMaps: () -> Unit,
    onRemove: () -> Unit,
) {
    val container = appContainer()
    var place by remember(location) { mutableStateOf(container.places.cached(location)) }
    LaunchedEffect(location, online) { if (place == null) place = container.places.name(location) }

    Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            MapPreview(location, online, onOpenMaps)
            Column(Modifier.padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(place ?: "Location", style = MaterialTheme.typography.titleMedium)
                Text(
                    PhotoText.coordinates(location.lat, location.lon),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(Modifier.padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onOpenMaps, shape = CircleShape) {
                    Icon(Icons.Rounded.LocationOn, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text("Open in maps app", modifier = Modifier.padding(start = 8.dp))
                }
                if (canRemove) {
                    FilledTonalButton(
                        onClick = onRemove,
                        shape = CircleShape,
                        colors = ButtonDefaults.filledTonalButtonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
                    ) { Text("Remove") }
                }
            }
        }
    }
}

private fun configureOsmdroid(context: Context) {
    val config = Configuration.getInstance()
    config.load(context, context.getSharedPreferences("osmdroid", Context.MODE_PRIVATE))
    config.userAgentValue = context.packageName
}

/** A small, still map with a pin. Only tiles are fetched (coordinates only); off when maps are off. */
@Composable
private fun MapPreview(location: LatLon, online: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier
            .fillMaxWidth()
            .height(112.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(scheme.surfaceContainerHighest),
    ) {
        if (online) {
            AndroidView(
                factory = { ctx ->
                    configureOsmdroid(ctx.applicationContext)
                    // Touches pass through to the sheet; the map itself never pans.
                    object : MapView(ctx) {
                        override fun dispatchTouchEvent(event: MotionEvent?): Boolean = false
                    }.apply {
                        setTileSource(TileSourceFactory.MAPNIK)
                        setMultiTouchControls(false)
                        zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
                        isTilesScaledToDpi = true
                        controller.setZoom(15.0)
                        controller.setCenter(GeoPoint(location.lat, location.lon))
                    }
                },
                update = { it.controller.setCenter(GeoPoint(location.lat, location.lon)) },
                onRelease = { it.onDetach() },
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                "Maps are off",
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.BottomStart).padding(10.dp),
            )
        }
        Box(Modifier.fillMaxSize().clickable(onClickLabel = "Open in maps app", onClick = onClick))
        Box(
            Modifier.align(Alignment.Center).size(26.dp).background(scheme.primary.copy(alpha = 0.3f), CircleShape),
            contentAlignment = Alignment.Center,
        ) { Box(Modifier.size(16.dp).background(scheme.primary, CircleShape)) }
        if (online) {
            Text(
                "© OpenStreetMap contributors",
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium,
                color = scheme.onSurface,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
                    .background(scheme.surface.copy(alpha = 0.7f), CircleShape)
                    .padding(horizontal = 6.dp, vertical = 1.dp),
            )
        }
    }
}
