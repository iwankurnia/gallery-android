package com.iwankurnia.gallery.feature.organise

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.navigation.NavController
import com.iwankurnia.gallery.core.model.MediaSource

// Placeholders: the organise agent replaces these with the real screens (same signatures).
@Composable fun SelectScreen(nav: NavController, source: MediaSource, mode: String, albumId: String?, hide: Boolean) = Placeholder("Select")
@Composable fun TrashScreen(nav: NavController) = Placeholder("Trash")
@Composable fun HiddenScreen(nav: NavController) = Placeholder("Hidden")

@Composable
internal fun Placeholder(name: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(name) }
}
