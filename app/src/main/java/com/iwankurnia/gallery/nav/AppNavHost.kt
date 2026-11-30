package com.iwankurnia.gallery.nav

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.ui.Modifier
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination.Companion.hasRoute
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
        // Library and Collections are the two tabs of the bottom bar: switching between them (with
        // the bar or Back) is instant, as in Files, so the bar never fades over itself.
        // Opening and closing other pages fades, and only the page on top animates; the one
        // underneath stays solid. When both faded at once they were each half see-through mid-way
        // and the window showed through them. Going forward the new page is on top; going back
        // the page that closes is.
        enterTransition = { if (isTabSwitch()) EnterTransition.None else fadeIn(tween(220)) + scaleIn(tween(260), initialScale = 0.97f) },
        exitTransition = { if (isTabSwitch()) ExitTransition.None else ExitTransition.KeepUntilTransitionsFinished },
        popEnterTransition = { EnterTransition.None },
        popExitTransition = { if (isTabSwitch()) ExitTransition.None else fadeOut(tween(160)) + scaleOut(tween(220), targetScale = 0.97f) },
    ) {
        composable<LibraryRoute> { Page { LibraryScreen(nav, it.toRoute<LibraryRoute>().startZoom) } }
        composable<CollectionsRoute> { Page { CollectionsScreen(nav) } }
        composable<SearchRoute> { Page { SearchScreen(nav) } }
        composable<MapRoute> { Page { val r = it.toRoute<MapRoute>(); MapScreen(nav, r.focusLat, r.focusLon) } }
        composable<MediaListRoute> { Page { val r = it.toRoute<MediaListRoute>(); MediaListScreen(nav, MediaSource.decode(r.source), r.title, r.subtitle) } }
        composable<FoldersRoute> { Page { FoldersScreen(nav) } }
        composable<SettingsRoute> { Page { SettingsScreen(nav) } }

        composable<ViewerRoute> { Page { val r = it.toRoute<ViewerRoute>(); ViewerScreen(nav, MediaSource.decode(r.source), r.startId) } }
        composable<SlideshowRoute> { Page { val r = it.toRoute<SlideshowRoute>(); SlideshowScreen(nav, MediaSource.decode(r.source), r.startId) } }

        composable<EditorRoute> { Page { EditorScreen(nav, it.toRoute<EditorRoute>().mediaId) } }

        composable<SelectRoute> { Page { val r = it.toRoute<SelectRoute>(); SelectScreen(nav, MediaSource.decode(r.source), r.mode, r.albumId, r.hide) } }
        composable<TrashRoute> { Page { TrashScreen(nav) } }
        composable<HiddenRoute> { Page { HiddenScreen(nav) } }
    }
}

/** The two bottom-bar tabs. */
private fun NavBackStackEntry.isTab(): Boolean =
    destination.hasRoute<LibraryRoute>() || destination.hasRoute<CollectionsRoute>()

/** Moving from one bottom-bar tab to the other (not to the same one, and not to or from another page). */
private fun AnimatedContentTransitionScope<NavBackStackEntry>.isTabSwitch(): Boolean =
    initialState.isTab() && targetState.isTab() && initialState.destination.id != targetState.destination.id

/**
 * Every page sits on a solid surface. A tab switch is instant, so for the new page's first frame
 * the old one is still drawn underneath: without this, a page whose list isn't laid out yet would
 * let the old page show through for that frame, which reads as a blink.
 */
@Composable
private fun Page(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) { content() }
}

