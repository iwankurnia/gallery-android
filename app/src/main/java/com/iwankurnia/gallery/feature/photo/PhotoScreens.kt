package com.iwankurnia.gallery.feature.photo

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.navigation.NavController
import com.iwankurnia.gallery.core.model.MediaSource

// Placeholders: the photo agent replaces these with the real screens (same signatures).
@Composable fun ViewerScreen(nav: NavController, source: MediaSource, startId: Long) = Placeholder("Viewer")
@Composable fun SlideshowScreen(nav: NavController, source: MediaSource, startId: Long) = Placeholder("Slideshow")

@Composable
internal fun Placeholder(name: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(name) }
}
