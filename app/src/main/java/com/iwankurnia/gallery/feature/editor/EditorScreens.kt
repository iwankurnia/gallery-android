package com.iwankurnia.gallery.feature.editor

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.navigation.NavController
import com.iwankurnia.gallery.core.model.MediaSource

// Placeholder: the editor agent replaces this with the real screen (same signature).
@Composable fun EditorScreen(nav: NavController, mediaId: Long) = Placeholder("Editor")

@Composable
internal fun Placeholder(name: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(name) }
}
