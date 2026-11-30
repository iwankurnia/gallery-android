package com.iwankurnia.gallery.feature.browse

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.iwankurnia.gallery.core.ui.TitleBlock
import com.iwankurnia.gallery.core.ui.TitleSpace
import com.iwankurnia.gallery.core.ui.parallaxTitle
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.iwankurnia.gallery.BuildConfig
import com.iwankurnia.gallery.appContainer
import com.iwankurnia.gallery.core.data.HiddenStatus
import com.iwankurnia.gallery.core.data.SaveMode
import com.iwankurnia.gallery.core.data.ThemeMode
import com.iwankurnia.gallery.core.ui.BackButton

@Composable
fun SettingsScreen(nav: NavController) {
    val store = appContainer().settings
    val s by store.settings.collectAsState()
    val vault = appContainer().vault
    val hidden by vault.status.collectAsState()
    val context = LocalContext.current
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    val scroll = rememberScrollState()
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        Column(
            Modifier.fillMaxSize().verticalScroll(scroll)
                .padding(start = 12.dp, end = 12.dp, top = statusTop + 8.dp, bottom = navBottom + 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Back and the title drift and fade together as one block.
            Column(Modifier.parallaxTitle(scroll), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                BackButton({ nav.popBackStack() })
                TitleBlock(Modifier.padding(horizontal = 8.dp), after = TitleSpace.CONTENT_GAP - 20.dp) { // column gap 10 + group label 10
                    Text("Settings", style = MaterialTheme.typography.headlineLarge)
                }
            }

            GroupLabel("Look")
            Group {
                ChoiceRow("Theme", listOf("System" to ThemeMode.SYSTEM, "Light" to ThemeMode.LIGHT, "Dark" to ThemeMode.DARK), s.theme, first = true, last = false) { v ->
                    store.update { it.copy(theme = v) }
                }
                SwitchRow(
                    "Match the photo on screen", "Off: colours come from your wallpaper, like the rest of the phone.",
                    s.matchPhoto, first = false, last = true,
                ) { v -> store.update { it.copy(matchPhoto = v) } }
            }

            GroupLabel("Online")
            Group {
                SwitchRow(
                    "Maps and place names", "Sends only the location numbers. Photos never leave the phone.",
                    s.online, first = true, last = true,
                ) { v -> store.update { it.copy(online = v) } }
            }

            GroupLabel("Editing")
            Group {
                ChoiceRow("When I tap Save", listOf("Ask" to SaveMode.ASK, "Save" to SaveMode.SAVE, "Copy" to SaveMode.COPY), s.saveMode, first = true, last = true) { v ->
                    store.update { it.copy(saveMode = v) }
                }
            }

            GroupLabel("Hidden")
            Group {
                SwitchRow(
                    "Show Hidden in Collections", "When off, nothing shows that Hidden exists. Long-press the Library title to open it.",
                    s.showHidden, first = true, last = false,
                ) { v -> store.update { it.copy(showHidden = v) } }
                // The vault, its PIN and fingerprint belong to the Files app from 1.1.
                val label = when (hidden) {
                    HiddenStatus.NeedsFiles -> "Get Files"
                    HiddenStatus.FilesOff -> "Turn on Files"
                    else -> "Set in the Files app"
                }
                LinkRow("PIN and fingerprint", label, first = false, last = true) {
                    vault.openFiles(context)
                }
            }

            Text(
                "Gallery ${BuildConfig.VERSION_NAME}. No AI, no cloud, no account: your photos stay on this phone.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
            )
        }
        StatusBarScrim(Modifier.align(Alignment.TopCenter))
    }
}

@Composable
private fun GroupLabel(text: String) {
    Text(
        text.uppercase(), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 8.dp, top = 10.dp),
    )
}

@Composable
private fun Group(content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp), content = content)
}

private fun rowShape(first: Boolean, last: Boolean) = RoundedCornerShape(
    topStart = if (first) 22.dp else 6.dp, topEnd = if (first) 22.dp else 6.dp,
    bottomStart = if (last) 22.dp else 6.dp, bottomEnd = if (last) 22.dp else 6.dp,
)

@Composable
private fun SwitchRow(title: String, detail: String?, checked: Boolean, first: Boolean, last: Boolean, onChange: (Boolean) -> Unit) {
    Surface(shape = rowShape(first, last), color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
        Row(
            Modifier.toggleable(value = checked, role = Role.Switch, onValueChange = onChange).heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                if (detail != null) Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = checked, onCheckedChange = null)
        }
    }
}

@Composable
private fun LinkRow(title: String, detail: String?, first: Boolean, last: Boolean, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = rowShape(first, last), color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                if (detail != null) Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** A titled row with a pill segmented choice under it (Theme, When I tap Save). */
@Composable
private fun <T> ChoiceRow(title: String, options: List<Pair<String, T>>, value: T, first: Boolean, last: Boolean, onPick: (T) -> Unit) {
    Surface(shape = rowShape(first, last), color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Row(
                Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface, CircleShape).padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                options.forEach { (label, v) ->
                    val on = v == value
                    Surface(
                        onClick = { onPick(v) },
                        shape = CircleShape,
                        color = if (on) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                        contentColor = if (on) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f).height(40.dp).semantics { selected = on },
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}
