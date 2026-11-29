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
import com.iwankurnia.gallery.core.ui.BackButton
import com.iwankurnia.gallery.core.ui.Cookie9
import com.iwankurnia.gallery.feature.organise.vault.PinHasher
import com.iwankurnia.gallery.feature.organise.vault.PinResult
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Asks for Gallery 1.0's PIN (from 1.1 the PIN for new things is set in Files; this one only opens
 * what Gallery 1.0 hid, to move or unhide it). [verify] checks it with the 1.0 back-off; [onDone]
 * runs once it is right.
 */
@Composable
internal fun PinCheck(
    title: String,
    subtitle: String,
    verify: suspend (String) -> PinResult,
    onDone: () -> Unit,
    onCancel: () -> Unit,
) {
    val scope = rememberCoroutineScope()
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

    val shownError = if (waiting) "Too many tries. Try again in ${((waitUntil - now + 999) / 1000)} s." else error

    PinPad(
        title = title,
        subtitle = subtitle,
        error = shownError,
        enabled = !busy && !waiting,
        resetKey = resetKey,
        onBack = onCancel,
        onSubmit = { pin ->
            error = null
            busy = true
            scope.launch { val r = verify(pin); busy = false; handle(r, onDone) }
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
