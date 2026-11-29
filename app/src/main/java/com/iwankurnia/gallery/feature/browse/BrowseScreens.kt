package com.iwankurnia.gallery.feature.browse

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.navigation.NavController
import com.iwankurnia.gallery.core.model.MediaSource

// Placeholders: the browse agent replaces these with the real screens (same signatures).
@Composable fun LibraryScreen(nav: NavController, startZoom: String) = Placeholder("Library")
@Composable fun CollectionsScreen(nav: NavController) = Placeholder("Collections")
@Composable fun SearchScreen(nav: NavController) = Placeholder("Search")
@Composable fun MapScreen(nav: NavController, focusLat: Double?, focusLon: Double?) = Placeholder("Map")
@Composable fun MediaListScreen(nav: NavController, source: MediaSource, title: String, subtitle: String) = Placeholder(title)
@Composable fun FoldersScreen(nav: NavController) = Placeholder("Folders")
@Composable fun SettingsScreen(nav: NavController) = Placeholder("Settings")

@Composable
internal fun Placeholder(name: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(name) }
}
