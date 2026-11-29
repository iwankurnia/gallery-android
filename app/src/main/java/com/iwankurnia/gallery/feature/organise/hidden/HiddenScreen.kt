package com.iwankurnia.gallery.feature.organise.hidden

import android.graphics.Bitmap
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import androidx.navigation.NavController
import com.iwankurnia.gallery.appContainer
import com.iwankurnia.gallery.core.model.MediaSource
import com.iwankurnia.gallery.core.ui.BackButton
import com.iwankurnia.gallery.core.ui.BottomScrim
import com.iwankurnia.gallery.core.ui.Cookie9
import com.iwankurnia.gallery.core.ui.FloatingPill
import com.iwankurnia.gallery.core.ui.formatDuration
import com.iwankurnia.gallery.feature.organise.BigPill
import com.iwankurnia.gallery.feature.organise.BusyOverlay
import com.iwankurnia.gallery.feature.organise.GridSelection
import com.iwankurnia.gallery.feature.organise.MessagePill
import com.iwankurnia.gallery.feature.organise.PillAction
import com.iwankurnia.gallery.feature.organise.PillButton
import com.iwankurnia.gallery.feature.organise.SelectHeader
import com.iwankurnia.gallery.feature.organise.SelectableGrid
import com.iwankurnia.gallery.feature.organise.SelectionLogic
import com.iwankurnia.gallery.feature.organise.TOO_MANY_TO_SHARE
import com.iwankurnia.gallery.feature.organise.TopScrim
import com.iwankurnia.gallery.feature.organise.canShare
import com.iwankurnia.gallery.feature.organise.findActivity
import com.iwankurnia.gallery.feature.organise.gridPadding
import com.iwankurnia.gallery.feature.organise.rememberSelectionHaptics
import com.iwankurnia.gallery.feature.organise.shareUris
import com.iwankurnia.gallery.feature.organise.vault.EncryptedVault
import com.iwankurnia.gallery.feature.organise.vault.VaultEntry
import com.iwankurnia.gallery.nav.SelectRoute
import kotlinx.coroutines.launch

@Composable
internal fun HiddenContent(nav: NavController) {
    val vault = appContainer().vault as EncryptedVault
    val unlocked by vault.unlocked.collectAsState()
    val unavailable by vault.unavailable.collectAsState()
    if (unlocked) {
        SecureWindow()
        if (unavailable) UnavailableVault(nav, vault) else UnlockedVault(nav, vault)
    } else {
        LockedVault(nav, vault)
    }
}

/** The index is there but couldn't be read just now; nothing is lost, and nothing can change until it reads. */
@Composable
private fun UnavailableVault(nav: NavController, vault: EncryptedVault) {
    val scope = rememberCoroutineScope()
    var trying by remember { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BackButton(onClick = { nav.popBackStack() })
            Spacer(Modifier.weight(1f))
            PillButton(
                "Lock now", icon = Icons.Outlined.Lock, onClick = { vault.lock() },
                container = scheme.primaryContainer, content = scheme.onPrimaryContainer,
            )
        }
        Column(
            Modifier.weight(1f).fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(22.dp, Alignment.CenterVertically),
        ) {
            Box(Modifier.size(132.dp).background(scheme.surfaceContainerHigh, Cookie9), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Shield, contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(56.dp))
            }
            Text(
                "Hidden can't open right now. Try again in a moment.",
                style = MaterialTheme.typography.bodyLarge, color = scheme.onSurfaceVariant, textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 24.dp),
            )
        }
        BigPill(
            if (trying) "Trying…" else "Try again",
            enabled = !trying,
            onClick = {
                trying = true
                scope.launch {
                    try { vault.retryLoad() } finally { trying = false }
                }
            },
            modifier = Modifier.padding(bottom = 12.dp),
        )
    }
}

/** Keeps the vault out of screenshots and the recent-apps preview while it is open. */
@Composable
private fun SecureWindow() {
    val activity = LocalContext.current.findActivity()
    DisposableEffect(activity) {
        // Testing only: `adb shell setprop debug.gallery.allow_screenshots 1` lets screenshots through
        // so the vault can be checked on an emulator. Apps can't set debug.* properties; only adb can.
        if (screenshotsAllowedForTesting()) return@DisposableEffect onDispose { }
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
}

@Composable
private fun LockedVault(nav: NavController, vault: EncryptedVault) {
    val context = LocalContext.current
    val settings by appContainer().settings.settings.collectAsState()
    val hasPin by vault.hasPin.collectAsState()
    var pinMode by remember { mutableStateOf<PinMode?>(null) }
    var autoTried by rememberSaveable { mutableStateOf(false) }
    val activity = context.findActivity() as? FragmentActivity
    val canFingerprint = hasPin && settings.fingerprint && activity != null && remember { biometricAvailable(context) }
    fun fingerprint() {
        activity?.let { promptBiometric(it, onSuccess = { vault.unlockWithBiometric() }, onUsePin = { pinMode = PinMode.UNLOCK }) }
    }
    LaunchedEffect(canFingerprint) {
        if (canFingerprint && !autoTried) { autoTried = true; fingerprint() }
    }

    pinMode?.let { mode ->
        PinFlow(mode, vault, onDone = { pinMode = null }, onCancel = { pinMode = null })
        return
    }

    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
        BackButton(onClick = { nav.popBackStack() })
        Column(
            Modifier.weight(1f).fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(22.dp, Alignment.CenterVertically),
        ) {
            Box(Modifier.size(132.dp).background(scheme.primaryContainer, Cookie9), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Lock, contentDescription = null, tint = scheme.onPrimaryContainer, modifier = Modifier.size(56.dp))
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Hidden", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold, color = scheme.onSurface)
                Text(
                    "Encrypted on this phone. File managers, other apps and your photo library cannot see these.",
                    style = MaterialTheme.typography.bodyLarge, color = scheme.onSurfaceVariant, textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 24.dp),
                )
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(bottom = 12.dp)) {
            if (!hasPin) {
                BigPill("Set a PIN to start", icon = Icons.Outlined.Lock, onClick = { pinMode = PinMode.CREATE })
            } else {
                if (canFingerprint) BigPill("Unlock with fingerprint", icon = Icons.Rounded.Fingerprint, onClick = { fingerprint() })
                if (canFingerprint) {
                    TextButton(onClick = { pinMode = PinMode.UNLOCK }, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                        Text("Use PIN instead", style = MaterialTheme.typography.titleSmall)
                    }
                } else {
                    BigPill("Unlock with PIN", icon = Icons.Outlined.LockOpen, onClick = { pinMode = PinMode.UNLOCK })
                }
            }
        }
    }
}

@Composable
private fun UnlockedVault(nav: NavController, vault: EncryptedVault) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = rememberSelectionHaptics()
    val entries by vault.entries.collectAsState()
    val selection = remember { GridSelection<String>() }
    var selecting by rememberSaveable { mutableStateOf(false) }
    var viewerId by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf<List<VaultEntry>?>(null) }
    var confirmUnhideAll by remember { mutableStateOf(false) }
    val picked = selection.selected
    val count = picked.size
    val scheme = MaterialTheme.colorScheme

    LaunchedEffect(entries) { selection.retain(entries.map { it.id }) }
    fun chosen() = entries.filter { it.id in picked }
    fun endSelecting() { selecting = false; selection.clear() }

    fun share(list: List<VaultEntry>) {
        if (list.isEmpty()) return
        if (!canShare(list.size)) { message = TOO_MANY_TO_SHARE; return }
        scope.launch {
            busy = "Getting ${SelectionLogic.items(list.size)} ready…"
            val uris = runCatching { vault.prepareShare(list) }.getOrDefault(emptyList())
            busy = null
            if (uris.isEmpty()) { message = "Could not share these."; return@launch }
            vault.keepOpenWhileSharing()
            shareUris(context, uris, list.map { it.mimeType })
        }
    }

    fun unhide(list: List<VaultEntry>) {
        if (list.isEmpty()) return
        scope.launch {
            busy = "Unhiding…"
            val n = runCatching { vault.unhide(list) { done, total -> busy = "Unhiding $done of $total…" } }.getOrNull()
            busy = null
            endSelecting()
            message = when (n) {
                null -> "Couldn't finish unhiding. Anything not back in your library is still here."
                list.size -> "${SelectionLogic.items(n)} back in your library."
                else -> "Unhid $n of ${list.size}. The rest are still here."
            }
        }
    }

    BackHandler(enabled = selecting && viewerId == null) { endSelecting() }

    Box(Modifier.fillMaxSize()) {
        SelectableGrid(
            items = entries,
            key = { it.id },
            selection = selection,
            selecting = selecting,
            onOpen = { viewerId = it.id },
            onStartSelecting = { selecting = true },
            spacing = 2.dp,
            contentPadding = gridPadding(top = 60.dp, bottom = 120.dp),
            modifier = Modifier.fillMaxSize(),
            header = {
                item(key = "header", span = { GridItemSpan(maxLineSpan) }, contentType = "header") {
                    if (selecting) {
                        SelectHeader(count, "Select", "Tap, or drag across to select many", Modifier.padding(bottom = 10.dp))
                    } else {
                        Column(Modifier.padding(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Hidden", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold, color = scheme.onSurface)
                            Text("${SelectionLogic.items(entries.size)} · locks when you leave the app", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                        }
                    }
                }
            },
            footer = {
                if (entries.isEmpty()) {
                    item(key = "empty", span = { GridItemSpan(maxLineSpan) }, contentType = "empty") {
                        Column(Modifier.fillMaxWidth().padding(vertical = 48.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(Icons.Outlined.Lock, null, Modifier.size(48.dp), tint = scheme.onSurfaceVariant)
                            Text("Nothing hidden yet", style = MaterialTheme.typography.titleMedium, color = scheme.onSurface)
                            Text("Tap + to choose photos to hide.", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                        }
                    }
                }
                if (!selecting) {
                    item(key = "info", span = { GridItemSpan(maxLineSpan) }, contentType = "info") {
                        Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            InfoRow(Icons.Outlined.Shield, "Moved out of the shared photo folders and encrypted with a key kept in this phone's secure hardware.", RoundedCornerShape(20.dp, 20.dp, 6.dp, 6.dp))
                            InfoRow(Icons.Outlined.WarningAmber, "Uninstalling the app or clearing its data deletes these. Unhide anything you want to keep first.", RoundedCornerShape(6.dp, 6.dp, 20.dp, 20.dp))
                        }
                    }
                }
            },
        ) { entry, _, shape -> HiddenThumb(vault, entry, shape) }

        TopScrim(Modifier.align(Alignment.TopCenter), height = 120.dp)
        Row(
            Modifier.align(Alignment.TopCenter).fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (selecting) {
                PillButton("Cancel", onClick = { endSelecting() })
                Spacer(Modifier.weight(1f))
                if (entries.isNotEmpty()) {
                    val all = count == entries.size
                    PillButton(if (all) "Select none" else "Select all", onClick = {
                        haptics.confirm()
                        if (all) selection.clear() else selection.set(entries.map { it.id }.toSet())
                    })
                }
            } else {
                BackButton(onClick = { nav.popBackStack() })
                Spacer(Modifier.weight(1f))
                PillButton(
                    "Lock now", icon = Icons.Outlined.Lock, onClick = { vault.lock() },
                    container = scheme.primaryContainer, content = scheme.onPrimaryContainer,
                )
            }
        }

        BottomScrim(Modifier.align(Alignment.BottomCenter))
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 20.dp)) {
            MessagePill(message, onGone = { message = null }, Modifier.align(Alignment.BottomCenter).padding(bottom = 76.dp))
            if (selecting) {
                val any = count > 0
                FloatingPill(Modifier.fillMaxWidth()) {
                    PillAction(Icons.Rounded.IosShare, "Share", enabled = any, onClick = { share(chosen()) })
                    PillAction(Icons.Outlined.LockOpen, "Unhide", enabled = any, onClick = { unhide(chosen()) })
                    PillAction(
                        Icons.Rounded.DeleteForever, "Delete", enabled = any,
                        container = scheme.error, content = scheme.onError,
                        onClick = { confirmDelete = chosen() },
                    )
                }
            } else {
                // The pill sits in the true centre; + hangs on the right edge (alone, it centres).
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    if (entries.isNotEmpty()) {
                        FloatingPill {
                            PillAction(Icons.Rounded.CheckCircle, "Select", onClick = { haptics.tick(); selecting = true }, fill = false)
                            PillAction(Icons.Outlined.LockOpen, "Unhide", onClick = { confirmUnhideAll = true }, fill = false)
                        }
                    }
                    IconButton(
                        onClick = { nav.navigate(SelectRoute(MediaSource.All.encode(), mode = "pick", hide = true)) },
                        modifier = Modifier.align(if (entries.isNotEmpty()) Alignment.CenterEnd else Alignment.Center).size(60.dp),
                        colors = IconButtonDefaults.iconButtonColors(containerColor = scheme.primary, contentColor = scheme.onPrimary),
                    ) { Icon(Icons.Rounded.Add, "Hide more photos", Modifier.size(28.dp)) }
                }
            }
        }

        viewerId?.let { id ->
            HiddenViewer(
                vault = vault,
                entries = entries,
                startId = id,
                onClose = { viewerId = null },
                onShare = { share(listOf(it)) },
                onUnhide = { unhide(listOf(it)) },
                onDelete = { confirmDelete = listOf(it) },
            )
        }

        busy?.let {
            // Back must not cancel an unhide or delete half-way. Composed only while busy, so it is
            // the newest handler and wins over the viewer's and the selection's.
            BackHandler {}
            BusyOverlay(it)
        }
    }

    confirmDelete?.let { list ->
        ConfirmDialog(
            title = "Delete ${SelectionLogic.items(list.size)} for good?",
            body = "They are removed from this phone and cannot be brought back.",
            confirm = "Delete for good",
            destructive = true,
            onConfirm = {
                confirmDelete = null
                scope.launch {
                    busy = "Deleting…"
                    val n = runCatching { vault.deleteForGood(list) }.getOrNull()
                    busy = null
                    endSelecting()
                    message = if (n != null) "Deleted ${SelectionLogic.items(n)} for good." else "Couldn't delete these. They are still here; try again in a moment."
                }
            },
            onDismiss = { confirmDelete = null },
        )
    }
    if (confirmUnhideAll) {
        ConfirmDialog(
            title = "Unhide all ${SelectionLogic.items(entries.size)}?",
            body = "They go back to your photo library, in the folders they came from. To unhide only some, tap Select first.",
            confirm = "Unhide all",
            destructive = false,
            onConfirm = { confirmUnhideAll = false; unhide(entries) },
            onDismiss = { confirmUnhideAll = false },
        )
    }
}

@Composable
private fun HiddenThumb(vault: EncryptedVault, entry: VaultEntry, shape: Shape) {
    val bitmap by produceState<Bitmap?>(vault.cachedThumbnail(entry), entry.id) {
        if (value == null) value = vault.thumbnail(entry)
    }
    Box(Modifier.fillMaxSize().clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
        bitmap?.let { Image(it.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        if (entry.isVideo) {
            Text(
                formatDuration(entry.durationMs),
                color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.BottomEnd).padding(5.dp)
                    .background(Color.Black.copy(alpha = 0.35f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 4.dp, vertical = 1.dp),
            )
        }
    }
}

@Composable
private fun InfoRow(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, shape: Shape) {
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer, shape).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun ConfirmDialog(
    title: String,
    body: String,
    confirm: String,
    destructive: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val haptics = rememberSelectionHaptics()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = {
            Button(
                onClick = { if (destructive) haptics.reject() else haptics.confirm(); onConfirm() },
                shape = CircleShape,
                colors = if (destructive) ButtonDefaults.buttonColors(containerColor = scheme.error, contentColor = scheme.onError) else ButtonDefaults.buttonColors(),
            ) { Text(confirm) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Keep them") } },
        shape = RoundedCornerShape(32.dp),
    )
}

@android.annotation.SuppressLint("PrivateApi")
private fun screenshotsAllowedForTesting(): Boolean = runCatching {
    val get = Class.forName("android.os.SystemProperties").getMethod("get", String::class.java, String::class.java)
    get.invoke(null, "debug.gallery.allow_screenshots", "0") == "1"
}.getOrDefault(false)
