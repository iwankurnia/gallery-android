package com.iwankurnia.gallery.feature.photo

import androidx.compose.runtime.Composable
import androidx.navigation.NavController
import com.iwankurnia.gallery.core.model.MediaSource

/*
 * Entry points called by nav/AppNavHost.kt. The viewer lives in ViewerScreen.kt (with the chrome,
 * zoom, video, info sheet and dialogs beside it); the slideshow in SlideshowScreen.kt.
 */

/** One photo or video at a time over [source], starting at [startId]; Back returns to the list. */
@Composable
fun ViewerScreen(nav: NavController, source: MediaSource, startId: Long) = ViewerRoot(nav, source, startId)

/** Manual slideshow over the photos in [source], starting at [startId]. */
@Composable
fun SlideshowScreen(nav: NavController, source: MediaSource, startId: Long) = SlideshowRoot(nav, source, startId)
