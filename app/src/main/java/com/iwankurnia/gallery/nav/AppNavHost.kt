package com.iwankurnia.gallery.nav

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.iwankurnia.gallery.core.model.MediaSource
import com.iwankurnia.gallery.feature.browse.CollectionsScreen
import com.iwankurnia.gallery.feature.browse.FoldersScreen
import com.iwankurnia.gallery.feature.browse.LibraryScreen
import com.iwankurnia.gallery.feature.browse.MapScreen
import com.iwankurnia.gallery.feature.browse.MediaListScreen
import com.iwankurnia.gallery.feature.browse.SearchScreen
import com.iwankurnia.gallery.feature.browse.SettingsScreen
import com.iwankurnia.gallery.feature.editor.EditorScreen
import com.iwankurnia.gallery.feature.organise.HiddenScreen
import com.iwankurnia.gallery.feature.organise.SelectScreen
import com.iwankurnia.gallery.feature.organise.TrashScreen
import com.iwankurnia.gallery.feature.photo.SlideshowScreen
import com.iwankurnia.gallery.feature.photo.ViewerScreen

@Composable
fun AppNavHost() {
    val nav = rememberNavController()
    NavHost(
        navController = nav,
        startDestination = LibraryRoute(),
        enterTransition = { fadeIn(tween(220)) + scaleIn(tween(260), initialScale = 0.97f) },
        exitTransition = { fadeOut(tween(160)) },
        popEnterTransition = { fadeIn(tween(220)) },
        popExitTransition = { fadeOut(tween(160)) + scaleOut(tween(220), targetScale = 0.97f) },
    ) {
        composable<LibraryRoute> { LibraryScreen(nav, it.toRoute<LibraryRoute>().startZoom) }
        composable<CollectionsRoute> { CollectionsScreen(nav) }
        composable<SearchRoute> { SearchScreen(nav) }
        composable<MapRoute> { val r = it.toRoute<MapRoute>(); MapScreen(nav, r.focusLat, r.focusLon) }
        composable<MediaListRoute> { val r = it.toRoute<MediaListRoute>(); MediaListScreen(nav, MediaSource.decode(r.source), r.title, r.subtitle) }
        composable<FoldersRoute> { FoldersScreen(nav) }
        composable<SettingsRoute> { SettingsScreen(nav) }

        composable<ViewerRoute> { val r = it.toRoute<ViewerRoute>(); ViewerScreen(nav, MediaSource.decode(r.source), r.startId) }
        composable<SlideshowRoute> { val r = it.toRoute<SlideshowRoute>(); SlideshowScreen(nav, MediaSource.decode(r.source), r.startId) }

        composable<EditorRoute> { EditorScreen(nav, it.toRoute<EditorRoute>().mediaId) }

        composable<SelectRoute> { val r = it.toRoute<SelectRoute>(); SelectScreen(nav, MediaSource.decode(r.source), r.mode, r.albumId, r.hide) }
        composable<TrashRoute> { TrashScreen(nav) }
        composable<HiddenRoute> { HiddenScreen(nav) }
    }
}
