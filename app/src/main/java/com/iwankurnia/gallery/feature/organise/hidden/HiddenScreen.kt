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
import androidx.compose.material.icons.outlined.MoveToInbox
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import com.iwankurnia.gallery.core.ui.GRID_SIDE
import com.iwankurnia.gallery.core.ui.TitleBlock
import com.iwankurnia.gallery.core.ui.TitleSpace
import com.iwankurnia.gallery.core.ui.parallaxTitle
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import com.iwankurnia.gallery.appContainer
import com.iwankurnia.gallery.core.model.MediaSource
import com.iwankurnia.gallery.core.ui.BackButton
import com.iwankurnia.gallery.core.ui.BottomScrim
import com.iwankurnia.gallery.core.ui.Cookie9
import com.iwankurnia.gallery.core.ui.FloatingPill
import com.iwankurnia.gallery.core.ui.formatDuration
import com.iwankurnia.gallery.feature.organise.AddOutcome
import com.iwankurnia.gallery.feature.organise.BigPill
import com.iwankurnia.gallery.feature.organise.BusyOverlay
import com.iwankurnia.gallery.feature.organise.GridSelection
import com.iwankurnia.gallery.feature.organise.KeepVaultOpenWhileShown
import com.iwankurnia.gallery.feature.organise.LegacyMoveFlow
import com.iwankurnia.gallery.feature.organise.MessagePill
import com.iwankurnia.gallery.feature.organise.MoveOps
import com.iwankurnia.gallery.feature.organise.MoveOutcome
import com.iwankurnia.gallery.feature.organise.MovePlan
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
import com.iwankurnia.gallery.feature.organise.rememberFilesUnlock
import com.iwankurnia.gallery.feature.organise.rememberSelectionHaptics
import com.iwankurnia.gallery.feature.organise.shareUris
import com.iwankurnia.gallery.feature.organise.vault.AddRequest
import com.iwankurnia.gallery.feature.organise.vault.AddResult
import com.iwankurnia.gallery.feature.organise.vault.FilesAccess
import com.iwankurnia.gallery.feature.organise.vault.FilesCall
import com.iwankurnia.gallery.feature.organise.vault.FilesContract
import com.iwankurnia.gallery.feature.organise.vault.FilesItem
import com.iwankurnia.gallery.feature.organise.vault.FilesMessages
import com.iwankurnia.gallery.feature.organise.vault.FilesVaultClient
import com.iwankurnia.gallery.feature.organise.vault.LegacyVault
import com.iwankurnia.gallery.feature.organise.vault.PinRecord
import com.iwankurnia.gallery.feature.organise.vault.VaultEntry
import com.iwankurnia.gallery.nav.SelectRoute
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch

/** A pending "enter Gallery 1.0's PIN" step: the move or the unhide waits on [answer]. */
private class OldPinAsk(val subtitle: String, val answer: CompletableDeferred<Boolean>)

/**
 * Hidden from 1.1: the Files app's vault, seen from Gallery. Four states:
 * Files missing (get it, or unhide what Gallery 1.0 hid), locked (unlock in Files), open (the grid
 * and hidden-only viewer), and, with Files and leftovers from Gallery 1.0, a banner to move them.
 */
@Composable
internal fun HiddenContent(nav: NavController) {
    val container = appContainer()
    val client = container.vault as FilesVaultClient
    val legacy = client.legacy
    val access by client.access.collectAsState()
    val unlocked by client.unlocked.collectAsState()
    val legacyCount by legacy.count.collectAsState()
    val legacyReady by legacy.ready.collectAsState()
    val legacyUnavailable by legacy.unavailable.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val unlock = rememberFilesUnlock(client)
    var busy by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var oldPin by remember { mutableStateOf<OldPinAsk?>(null) }
    var autoUnlockTried by rememberSaveable { mutableStateOf(false) }
    var oldJobRunning by remember { mutableStateOf(false) }

    LaunchedEffect(client) { client.refresh() }
    LockWhenLeaving(nav, client)

    /** Gallery 1.0's PIN or fingerprint; true when there is none to ask for. */
    suspend fun askOldPin(subtitle: String): Boolean {
        if (!legacy.hasPin) return true
        val ask = OldPinAsk(subtitle, CompletableDeferred())
        oldPin = ask
        return try { ask.answer.await() } finally { oldPin = null }
    }

    fun unlockInFiles() {
        scope.launch { unlock() }
    }

    fun retryOld() {
        scope.launch { legacy.retryLoad() }
    }

    /** One move or unhide of Gallery 1.0's items at a time (a second tap does nothing). */
    fun oldItemsJob(block: suspend () -> Unit) {
        if (oldJobRunning) return
        oldJobRunning = true
        scope.launch {
            try { block() } finally { oldJobRunning = false; busy = null }
        }
    }

    fun unhideOld() = oldItemsJob {
        if (!askOldPin("To unhide what you hid with Gallery 1.0.")) return@oldItemsJob
        val list = legacy.entries.value
        if (list.isEmpty()) return@oldItemsJob
        busy = "Unhiding…"
        val n = runCatching { legacy.unhide(list) { done, total -> busy = "Unhiding $done of $total…" } }.getOrNull()
        if (n == list.size) runCatching { legacy.wipeIfEmpty() }
        busy = null
        message = when (n) {
            null -> "Couldn't finish unhiding. Anything not back in your library is still safe here."
            list.size -> "${SelectionLogic.items(n)} back in your library."
            else -> "Unhid $n of ${list.size}. The rest are still safe here."
        }
    }

    fun moveOld() = oldItemsJob {
        message = client.holdingOpen { moveIntoFiles(client, legacy, container.settings.settings.value.fingerprint, ::askOldPin, unlock) { busy = it } }
    }

    val banner: (@Composable () -> Unit)? = when {
        legacyUnavailable -> { { OldVaultUnavailable(::retryOld) } }
        legacyCount > 0 -> { { MoveBanner(legacyCount, ::moveOld) } }
        else -> null
    }

    Box(Modifier.fillMaxSize()) {
        when {
            access != FilesAccess.READY -> NeedsFiles(
                nav, access, legacyCount, legacyUnavailable,
                onGetFiles = { client.getFiles(context) }, onUnhideOld = ::unhideOld, onRetryOld = ::retryOld,
            )
            !unlocked -> {
                // Opens Files' unlock screen once on arrival, but not while Gallery 1.0's items wait
                // to move: Files would ask for a new PIN before Gallery could hand over its own.
                val auto = legacyReady && legacyCount == 0 && !legacyUnavailable
                LaunchedEffect(auto) {
                    if (auto && !autoUnlockTried) {
                        autoUnlockTried = true
                        unlockInFiles()
                    }
                }
                LockedVault(nav, banner, onUnlock = ::unlockInFiles)
            }
            else -> {
                SecureWindow()
                UnlockedVault(nav, client, banner, setBusy = { busy = it }, setMessage = { message = it })
            }
        }

        MessagePill(
            message, onGone = { message = null },
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 96.dp),
        )

        busy?.let {
            // Back must not cancel a move, unhide or delete half-way. Composed only while busy, so it
            // is the newest handler and wins over the viewer's and the selection's.
            BackHandler {}
            BusyOverlay(it)
        }

        oldPin?.let { ask -> OldPinGate(legacy, ask) }
    }
}

/**
 * The move, step by step as [MovePlan] says. Returns the sentence to show. [setBusy] shows the
 * progress ("Moving 3 of 23…") with Back blocked; null hides it.
 */
private suspend fun moveIntoFiles(
    client: FilesVaultClient,
    legacy: LegacyVault,
    fingerprint: Boolean,
    askOldPin: suspend (String) -> Boolean,
    unlock: suspend () -> Boolean,
    setBusy: (String?) -> Unit,
): String? {
    var oldOpened = !legacy.hasPin
    var handOverTried = false
    val record = PinRecord.parse(legacy.pinRecord())
    var filesHasPin: Boolean? = client.hasPinNow() ?: return FilesMessages.UNREACHABLE
    while (true) {
        val facts = MovePlan.Facts(
            remaining = legacy.count.value,
            oldNeedsPin = !oldOpened,
            filesHasPin = filesHasPin == true,
            canHandOver = record != null,
            handOverTried = handOverTried,
            filesUnlocked = client.isUnlockedNow(),
        )
        when (MovePlan.next(facts)) {
            MovePlan.Step.OPEN_OLD -> {
                if (!askOldPin("To move what you hid with Gallery 1.0 into the shared vault.")) return null
                oldOpened = true
                // Read again: Files may have got a PIN while Gallery's was being entered.
                filesHasPin = client.hasPinNow() ?: return FilesMessages.UNREACHABLE
            }
            MovePlan.Step.HAND_OVER_PIN -> {
                handOverTried = true
                when (val r = client.adoptPin(record ?: continue, fingerprint, legacy.pinLength())) {
                    is FilesCall.Ok -> filesHasPin = true
                    // Files got a PIN of its own meanwhile; that one wins and the move asks for it.
                    is FilesCall.Error -> if (r.code == FilesContract.ERROR_HAS_PIN) filesHasPin = true else return r.message
                }
            }
            MovePlan.Step.UNLOCK_FILES -> {
                if (!unlock()) return "Nothing was moved. The shared vault stayed locked."
            }
            MovePlan.Step.MOVE -> {
                setBusy("Moving…")
                val outcome = LegacyMoveFlow(LegacyMoveOps(client, legacy)).run(legacy.entries.value) { done, total ->
                    setBusy("Moving $done of $total…")
                }
                setBusy(null)
                if (outcome is MoveOutcome.Stopped) return LegacyMoveFlow.messageFor(outcome)
                legacy.wipeIfEmpty()
                return LegacyMoveFlow.messageFor(outcome)
            }
            MovePlan.Step.CLEAN_UP -> {
                legacy.wipeIfEmpty()
                return null
            }
        }
    }
}

/** One Gallery 1.0 item at a time, decrypted as a stream straight into Files' `add`. */
private class LegacyMoveOps(private val client: FilesVaultClient, private val legacy: LegacyVault) : MoveOps<VaultEntry> {
    override suspend fun add(entry: VaultEntry): AddOutcome {
        val request = AddRequest(
            name = entry.displayName.ifBlank { "${entry.id}.${if (entry.isVideo) "mp4" else "jpg"}" },
            mime = entry.mimeType.ifBlank { if (entry.isVideo) "video/mp4" else "image/jpeg" },
            clientKey = "gallery:${entry.id}",
            dateTaken = entry.dateTaken,
            width = entry.width,
            height = entry.height,
            isVideo = entry.isVideo,
            durationMs = entry.durationMs,
            orientation = entry.orientation,
            relativePath = entry.relativePath,
        )
        return when (val r = client.add(request) { out -> legacy.openPlain(entry).use { it.copyTo(out, 256 * 1024) } }) {
            is AddResult.Added -> AddOutcome.Added(r.id)
            is AddResult.Failed -> AddOutcome.Failed(r.message)
        }
    }

    override suspend fun deleteOld(entry: VaultEntry): Boolean = legacy.deleteOne(entry)
}

/**
 * Locks Files' vault when Hidden is left (its back-stack entry is gone), not when the picker opens
 * on top of it or the phone rotates. Leaving Gallery is handled by the client.
 */
@Composable
private fun LockWhenLeaving(nav: NavController, client: FilesVaultClient) {
    val entry = LocalLifecycleOwner.current as? NavBackStackEntry
    val activity = LocalContext.current.findActivity()
    DisposableEffect(entry) {
        onDispose {
            if (activity?.isChangingConfigurations == true || entry == null) return@onDispose
            if (nav.currentBackStack.value.none { it.id == entry.id }) client.lock()
        }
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

/** Gallery 1.0's PIN pad, with the fingerprint first when 1.0 had it on. */
@Composable
private fun OldPinGate(legacy: LegacyVault, ask: OldPinAsk) {
    val context = LocalContext.current
    val settings by appContainer().settings.settings.collectAsState()
    val activity = context.findActivity() as? FragmentActivity
    val biometricReady = remember { biometricAvailable(context) }
    LaunchedEffect(ask) {
        if (settings.fingerprint && biometricReady && activity != null) {
            promptBiometric(
                activity,
                onSuccess = { ask.answer.complete(true) },
                onUsePin = {},
                title = "Open Gallery 1.0's Hidden",
            )
        }
    }
    PinCheck(
        title = "Gallery's PIN",
        subtitle = ask.subtitle,
        verify = legacy::verifyPin,
        onDone = { ask.answer.complete(true) },
        onCancel = { ask.answer.complete(false) },
    )
}

/** The big lock cookie, the title and a line under it. */
@Composable
private fun LockHeader(body: String, cookie: Color, onCookie: Color) {
    val scheme = MaterialTheme.colorScheme
    Box(Modifier.size(132.dp).background(cookie, Cookie9), contentAlignment = Alignment.Center) {
        Icon(Icons.Outlined.Lock, contentDescription = null, tint = onCookie, modifier = Modifier.size(56.dp))
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Hidden", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold, color = scheme.onSurface)
        Text(
            body,
            style = MaterialTheme.typography.bodyLarge, color = scheme.onSurfaceVariant, textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 24.dp),
        )
    }
}

/** State a: Files isn't installed (or can't share its vault). Hidden points to Files. */
@Composable
private fun NeedsFiles(
    nav: NavController,
    access: FilesAccess,
    legacyCount: Int,
    legacyUnavailable: Boolean,
    onGetFiles: () -> Unit,
    onUnhideOld: () -> Unit,
    onRetryOld: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val body = when (access) {
        FilesAccess.OLD_VERSION -> "Hidden lives in the Files app now, and this version of Files can't share its vault yet. Update Files to hide photos and videos: both apps share one encrypted vault with one PIN."
        FilesAccess.OTHER_SIGNER -> "Hidden lives in the Files app now, but this copy of Files is signed by someone else, so it can't share its vault with Gallery. Install Files from its own page."
        FilesAccess.NO_PERMISSION -> "Hidden lives in the Files app now, but Android hasn't let Gallery into its vault yet. Install Gallery again over this one (nothing is lost) to fix it."
        FilesAccess.DISABLED -> "Hidden lives in the Files app, which is turned off on this phone. Turn Files on again to open Hidden: nothing in the vault is lost."
        else -> "Hidden lives in the Files app now. Install Files to hide photos and videos: both apps share one encrypted vault with one PIN."
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
        BackButton(onClick = { nav.popBackStack() })
        Column(
            Modifier.weight(1f).fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(22.dp, Alignment.CenterVertically),
        ) {
            LockHeader(body, scheme.surfaceContainerHigh, scheme.onSurfaceVariant)
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(bottom = 12.dp)) {
            when {
                legacyUnavailable -> OldVaultUnavailable(onRetryOld)
                legacyCount > 0 -> TonalRow(
                    icon = Icons.Outlined.Lock,
                    text = "${SelectionLogic.items(legacyCount)} hidden with Gallery 1.0",
                    action = "Unhide them",
                    onAction = onUnhideOld,
                )
            }
            if (access == FilesAccess.DISABLED) BigPill("Turn on Files", icon = Icons.Outlined.Settings, onClick = onGetFiles)
            else BigPill("Get Files", icon = Icons.Rounded.Download, onClick = onGetFiles)
        }
    }
}

/** State b: Files is there and its vault is locked. */
@Composable
private fun LockedVault(nav: NavController, banner: (@Composable () -> Unit)?, onUnlock: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
        BackButton(onClick = { nav.popBackStack() })
        Column(
            Modifier.weight(1f).fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(22.dp, Alignment.CenterVertically),
        ) {
            LockHeader("Encrypted by Files on this phone. One vault and one PIN for Gallery and Files.", scheme.primaryContainer, scheme.onPrimaryContainer)
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(bottom = 12.dp)) {
            banner?.invoke()
            BigPill("Unlock in Files", icon = Icons.Outlined.LockOpen, onClick = onUnlock)
        }
    }
}

/** State d: Gallery 1.0's own hidden items, waiting to move into the shared vault. */
@Composable
private fun MoveBanner(count: Int, onMove: () -> Unit) {
    TonalRow(
        icon = Icons.Outlined.MoveToInbox,
        text = "Move ${SelectionLogic.items(count)} from Gallery 1.0 into the shared vault",
        action = "Move now",
        onAction = onMove,
        container = MaterialTheme.colorScheme.secondaryContainer,
        content = MaterialTheme.colorScheme.onSecondaryContainer,
    )
}

@Composable
private fun OldVaultUnavailable(onRetry: () -> Unit) {
    TonalRow(
        icon = Icons.Outlined.Shield,
        text = "What Gallery 1.0 hid can't be opened right now. Nothing is lost.",
        action = "Try again",
        onAction = onRetry,
    )
}

/** A rounded tonal card: icon, a line of text and one pill action. */
@Composable
private fun TonalRow(
    icon: ImageVector,
    text: String,
    action: String,
    onAction: () -> Unit,
    container: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    content: Color = MaterialTheme.colorScheme.onSurface,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(24.dp), color = container, contentColor = content, modifier = Modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(start = 18.dp, end = 10.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(22.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            PillButton(action, onClick = onAction, container = scheme.primary, content = scheme.onPrimary)
        }
    }
}

/** State c: the vault is open. The grid, Lock now, Select / Unhide, + to hide more, the hidden-only viewer. */
@Composable
private fun UnlockedVault(
    nav: NavController,
    client: FilesVaultClient,
    banner: (@Composable () -> Unit)?,
    setBusy: (String?) -> Unit,
    setMessage: (String?) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = rememberSelectionHaptics()
    val entries by client.items.collectAsState()
    val loaded by client.itemsLoaded.collectAsState()
    val selection = remember { GridSelection<String>() }
    var selecting by rememberSaveable { mutableStateOf(false) }
    var viewerId by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf<List<FilesItem>?>(null) }
    var confirmUnhideAll by remember { mutableStateOf(false) }
    val picked = selection.selected
    val count = picked.size
    val scheme = MaterialTheme.colorScheme

    // Leaving Gallery from here locks the vault; while Hidden is in front, renew Files' lease.
    KeepVaultOpenWhileShown(client, onResume = { client.markInUse() })

    LaunchedEffect(entries) { selection.retain(entries.map { it.id }) }
    fun chosen() = entries.filter { it.id in picked }
    fun endSelecting() { selecting = false; selection.clear() }

    fun share(list: List<FilesItem>) {
        if (list.isEmpty()) return
        if (!canShare(list.size)) { setMessage(TOO_MANY_TO_SHARE); return }
        scope.launch {
            setBusy("Getting ${SelectionLogic.items(list.size)} ready…")
            val uris = runCatching { client.prepareShare(list) }.getOrDefault(emptyList())
            setBusy(null)
            if (uris.isEmpty()) { setMessage("Couldn't share these."); return@launch }
            client.keepOpenWhileSharing()
            shareUris(context, uris, list.map { it.mime })
        }
    }

    /** Runs [act] on each item (take out or remove), stopping if the vault locks; returns (done, first error). */
    suspend fun each(list: List<FilesItem>, verb: String, act: suspend (FilesItem) -> FilesCall): Pair<Int, String?> {
        var done = 0
        var error: String? = null
        client.holdingOpen {
            for ((i, item) in list.withIndex()) {
                setBusy("$verb ${i + 1} of ${list.size}…")
                when (val r = act(item)) {
                    is FilesCall.Ok -> done++
                    is FilesCall.Error -> {
                        if (error == null) error = r.message
                        if (r.code == FilesContract.ERROR_LOCKED || r.code == FilesContract.ERROR_UNREACHABLE) break
                    }
                }
            }
        }
        return done to error
    }

    fun unhide(list: List<FilesItem>) {
        if (list.isEmpty()) return
        scope.launch {
            val (n, error) = each(list, "Unhiding") { client.takeOut(it) }
            setBusy(null)
            endSelecting()
            setMessage(
                when (n) {
                    list.size -> "${SelectionLogic.items(n)} back in your library."
                    0 -> "Nothing was unhidden. ${error.orEmpty()}".trim()
                    else -> "Unhid $n of ${list.size}. ${error.orEmpty()}".trim()
                },
            )
        }
    }

    fun delete(list: List<FilesItem>) {
        scope.launch {
            val (n, error) = each(list, "Deleting") { client.remove(it.id) }
            setBusy(null)
            endSelecting()
            setMessage(
                when (n) {
                    list.size -> "Deleted ${SelectionLogic.items(n)} for good."
                    0 -> "Nothing was deleted. ${error.orEmpty()}".trim()
                    else -> "Deleted $n of ${list.size}. ${error.orEmpty()}".trim()
                },
            )
        }
    }

    BackHandler(enabled = selecting && viewerId == null) { endSelecting() }
    val grid = rememberLazyGridState()

    Box(Modifier.fillMaxSize()) {
        SelectableGrid(
            state = grid,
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
                        SelectHeader(count, "Select", "Tap, or drag across to select many", Modifier.parallaxTitle(grid, 0).padding(start = GRID_SIDE, end = GRID_SIDE, bottom = 10.dp))
                    } else {
                        TitleBlock(Modifier.parallaxTitle(grid, 0).padding(horizontal = GRID_SIDE + 8.dp), after = TitleSpace.CONTENT_GAP - 2.dp) { // grid spacing 2
                            Text("Hidden", style = MaterialTheme.typography.headlineLarge, color = scheme.onSurface)
                            Text("${SelectionLogic.items(entries.size)} · locks when you leave Gallery", style = MaterialTheme.typography.bodyLarge, color = scheme.onSurfaceVariant)
                        }
                    }
                }
                if (banner != null && !selecting) {
                    item(key = "banner", span = { GridItemSpan(maxLineSpan) }, contentType = "banner") {
                        Box(Modifier.padding(start = GRID_SIDE, end = GRID_SIDE, bottom = 14.dp)) { banner() }
                    }
                }
            },
            footer = {
                if (entries.isEmpty() && loaded) {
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
                        Column(Modifier.padding(start = GRID_SIDE, end = GRID_SIDE, top = 16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            InfoRow(Icons.Outlined.Shield, "Encrypted by the Files app with a key kept in this phone's secure hardware. Gallery and Files share this vault and its PIN.", RoundedCornerShape(20.dp, 20.dp, 6.dp, 6.dp))
                            InfoRow(Icons.Outlined.WarningAmber, "Uninstalling Files or clearing its data deletes these. Unhide anything you want to keep first.", RoundedCornerShape(6.dp, 6.dp, 20.dp, 20.dp))
                        }
                    }
                }
            },
        ) { entry, _, shape -> HiddenThumb(client, entry, shape) }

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
                    "Lock now", icon = Icons.Outlined.Lock, onClick = { client.lock() },
                    container = scheme.primaryContainer, content = scheme.onPrimaryContainer,
                )
            }
        }

        BottomScrim(Modifier.align(Alignment.BottomCenter))
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 20.dp)) {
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
                vault = client,
                entries = entries,
                startId = id,
                onClose = { viewerId = null },
                onShare = { share(listOf(it)) },
                onUnhide = { unhide(listOf(it)) },
                onDelete = { confirmDelete = listOf(it) },
            )
        }
    }

    confirmDelete?.let { list ->
        ConfirmDialog(
            title = "Delete ${SelectionLogic.items(list.size)} for good?",
            body = (if (list.size == 1) "It is" else "They are") + " removed from the vault on this phone and cannot be brought back.",
            confirm = "Delete for good",
            dismiss = if (list.size == 1) "Keep it" else "Keep them",
            destructive = true,
            onConfirm = { confirmDelete = null; delete(list) },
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
private fun HiddenThumb(client: FilesVaultClient, item: FilesItem, shape: Shape) {
    val bitmap by produceState<Bitmap?>(client.cachedThumbnail(item), item.id) {
        if (value == null) value = client.thumbnail(item)
    }
    Box(Modifier.fillMaxSize().clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
        bitmap?.let { Image(it.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        if (item.isVideo) {
            Text(
                formatDuration(item.durationMs),
                color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.BottomEnd).padding(5.dp)
                    .background(Color.Black.copy(alpha = 0.35f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 4.dp, vertical = 1.dp),
            )
        }
    }
}

@Composable
private fun InfoRow(icon: ImageVector, text: String, shape: Shape) {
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
    dismiss: String = "Keep them",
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
        dismissButton = { FilledTonalButton(onClick = onDismiss, shape = CircleShape) { Text(dismiss) } },
        shape = RoundedCornerShape(32.dp),
    )
}

@android.annotation.SuppressLint("PrivateApi")
private fun screenshotsAllowedForTesting(): Boolean = runCatching {
    val get = Class.forName("android.os.SystemProperties").getMethod("get", String::class.java, String::class.java)
    get.invoke(null, "debug.gallery.allow_screenshots", "0") == "1"
}.getOrDefault(false)
