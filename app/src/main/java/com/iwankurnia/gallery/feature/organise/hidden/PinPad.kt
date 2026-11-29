package com.iwankurnia.gallery.feature.organise.hidden

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.iwankurnia.gallery.appContainer
import com.iwankurnia.gallery.core.ui.BackButton
import com.iwankurnia.gallery.core.ui.Cookie9
import com.iwankurnia.gallery.feature.organise.vault.EncryptedVault
import com.iwankurnia.gallery.feature.organise.vault.PinHasher
import com.iwankurnia.gallery.feature.organise.vault.PinResult
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal enum class PinMode { CREATE, UNLOCK, CHANGE }

/**
 * Every PIN conversation: choose a first PIN (twice), unlock, or change it (current, new, new again).
 * [onDone] runs after success; the vault is unlocked by then for CREATE and UNLOCK.
 */
@Composable
internal fun PinFlow(mode: PinMode, vault: EncryptedVault, onDone: () -> Unit, onCancel: () -> Unit) {
    val scope = rememberCoroutineScope()
    var step by remember { mutableIntStateOf(0) }
    var first by remember { mutableStateOf("") }
    var current by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var waitUntil by remember { mutableLongStateOf(0L) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var resetKey by remember { mutableIntStateOf(0) }

    LaunchedEffect(waitUntil) {
        while (waitUntil > System.currentTimeMillis()) {
            now = System.currentTimeMillis()
            delay(500)
        }
        now = System.currentTimeMillis()
        if (waitUntil != 0L) { waitUntil = 0L; error = null }
    }
    val waiting = waitUntil > now

    fun fail(msg: String) { error = msg; resetKey++ }
    fun handle(r: PinResult, onOk: () -> Unit) {
        when (r) {
            PinResult.Ok -> onOk()
            is PinResult.Wrong -> fail(if (r.triesBeforeWait <= 2) "Wrong PIN. ${r.triesBeforeWait} more ${if (r.triesBeforeWait == 1) "try" else "tries"} before a wait." else "Wrong PIN. Try again.")
            is PinResult.Wait -> { waitUntil = r.untilMillis; fail("Too many tries.") }
        }
    }

    val title: String
    val subtitle: String
    when (mode) {
        PinMode.CREATE -> {
            title = if (step == 0) "Choose a PIN" else "Enter it again"
            subtitle = if (step == 0) "4 to 8 digits. It opens Hidden when fingerprint is off or not set up." else "So we know it's the one you meant."
        }
        PinMode.UNLOCK -> { title = "Enter your PIN"; subtitle = "To open Hidden." }
        PinMode.CHANGE -> {
            title = when (step) { 0 -> "Current PIN"; 1 -> "New PIN"; else -> "Enter it again" }
            subtitle = when (step) { 0 -> "Enter the PIN you use now."; 1 -> "4 to 8 digits."; else -> "So we know it's the one you meant." }
        }
    }
    val shownError = if (waiting) "Too many tries. Try again in ${((waitUntil - now + 999) / 1000)} s." else error

    PinPad(
        title = title,
        subtitle = subtitle,
        error = shownError,
        enabled = !busy && !waiting,
        resetKey = "$step-$resetKey",
        onBack = onCancel,
        onSubmit = { pin ->
            error = null
            when (mode) {
                PinMode.CREATE -> if (step == 0) { first = pin; step = 1 } else if (pin != first) {
                    step = 0; first = ""; fail("Those didn't match. Choose a PIN again.")
                } else {
                    busy = true
                    scope.launch { val ok = vault.createPin(pin); busy = false; if (ok) onDone() else fail("Could not save the PIN.") }
                }
                PinMode.UNLOCK -> {
                    busy = true
                    scope.launch { val r = vault.unlockWithPin(pin); busy = false; handle(r, onDone) }
                }
                PinMode.CHANGE -> when (step) {
                    0 -> { busy = true; scope.launch { val r = vault.verifyPin(pin); busy = false; handle(r) { current = pin; step = 1 } } }
                    1 -> { first = pin; step = 2 }
                    else -> if (pin != first) { step = 1; first = ""; fail("Those didn't match. Choose a new PIN again.") } else {
                        busy = true
                        scope.launch { val r = vault.changePin(current, pin); busy = false; handle(r, onDone) }
                    }
                }
            }
        },
    )
}

/** Full-screen number pad with round keys; the PIN shows as dots. */
@Composable
internal fun PinPad(
    title: String,
    subtitle: String,
    error: String?,
    enabled: Boolean,
    resetKey: Any,
    onBack: () -> Unit,
    onSubmit: (String) -> Unit,
) {
    var pin by remember(resetKey) { mutableStateOf("") }
    val scheme = MaterialTheme.colorScheme
    BackHandler(onBack = onBack)

    Column(Modifier.fillMaxSize().background(scheme.surface).safeDrawingPadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
        BackButton(onClick = onBack)
        Column(
            Modifier.weight(1f).fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box(Modifier.size(72.dp).background(scheme.primaryContainer, Cookie9), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Lock, contentDescription = null, tint = scheme.onPrimaryContainer, modifier = Modifier.size(30.dp))
            }
            Spacer(Modifier.height(18.dp))
            Text(title, style = MaterialTheme.typography.headlineMedium, color = scheme.onSurface, textAlign = TextAlign.Center)
            Spacer(Modifier.height(6.dp))
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 24.dp))
            Spacer(Modifier.height(24.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val slots = maxOf(PinHasher.MIN_LENGTH, pin.length)
                repeat(slots) { i ->
                    val filled = i < pin.length
                    val c by animateColorAsState(if (filled) scheme.primary else scheme.surface, label = "dot")
                    Box(Modifier.size(14.dp).background(c, CircleShape).border(2.dp, if (filled) scheme.primary else scheme.outline, CircleShape))
                }
            }
            Spacer(Modifier.height(14.dp))
            Text(error ?: " ", style = MaterialTheme.typography.bodyMedium, color = scheme.error, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 24.dp))
        }
        Column(
            Modifier.fillMaxWidth().padding(bottom = 12.dp).alpha(if (enabled) 1f else 0.5f),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            val rows = listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"))
            rows.forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                    row.forEach { d -> Key(d, enabled) { if (pin.length < PinHasher.MAX_LENGTH) pin += d } }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                KeyIcon(Icons.AutoMirrored.Rounded.Backspace, "Delete digit", enabled && pin.isNotEmpty()) { pin = pin.dropLast(1) }
                Key("0", enabled) { if (pin.length < PinHasher.MAX_LENGTH) pin += "0" }
                KeyIcon(
                    Icons.Rounded.Check, "Done", enabled && PinHasher.isValid(pin),
                    container = scheme.primary, content = scheme.onPrimary,
                ) { val p = pin; pin = ""; onSubmit(p) }
            }
        }
    }
}

@Composable
private fun Key(digit: String, enabled: Boolean, onClick: () -> Unit) {
    Surface(onClick = onClick, enabled = enabled, shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.size(72.dp)) {
        Box(contentAlignment = Alignment.Center) {
            Text(digit, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

@Composable
private fun KeyIcon(
    icon: ImageVector,
    description: String,
    enabled: Boolean,
    container: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.surfaceContainer,
    content: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick, enabled = enabled, shape = CircleShape, color = container, contentColor = content,
        modifier = Modifier.size(72.dp).alpha(if (enabled) 1f else 0.4f),
    ) {
        Box(contentAlignment = Alignment.Center) { Icon(icon, contentDescription = description) }
    }
}

/**
 * Settings > Change PIN (for feature.browse): a full-screen PIN conversation over the current
 * screen. With no PIN yet it asks for a first one instead.
 */
@Composable
fun ChangePinDialog(onDismiss: () -> Unit) {
    val vault = appContainer().vault as EncryptedVault
    val mode = if (vault.hasPin.value) PinMode.CHANGE else PinMode.CREATE
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        PinFlow(mode, vault, onDone = onDismiss, onCancel = onDismiss)
    }
}
