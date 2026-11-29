package com.iwankurnia.gallery.nav

import com.iwankurnia.gallery.core.model.MediaSource
import kotlinx.serialization.Serializable

/*
 * Every screen and its arguments. A MediaSource travels as JSON (MediaSource.encode()), so the
 * viewer, slideshow and selection screens show exactly the list the user came from, and Back
 * always returns there.
 */

// Browse (feature.browse)
@Serializable data class LibraryRoute(val startZoom: String = "DAYS")
@Serializable data object CollectionsRoute
@Serializable data object SearchRoute
@Serializable data class MapRoute(val focusLat: Double? = null, val focusLon: Double? = null)
/** Any titled list of photos: an album, device folder, Favourites, Videos, a place, search results. */
@Serializable data class MediaListRoute(val source: String, val title: String, val subtitle: String = "")
@Serializable data object FoldersRoute
@Serializable data object SettingsRoute

// One photo (feature.photo)
@Serializable data class ViewerRoute(val source: String, val startId: Long)
@Serializable data class SlideshowRoute(val source: String, val startId: Long)

// Editor (feature.editor)
@Serializable data class EditorRoute(val mediaId: Long)

// Organise (feature.organise)
/** mode = "select" (act on many) or "pick" (choose photos for [albumId], or to hide when [hide]). */
@Serializable data class SelectRoute(val source: String, val mode: String = "select", val albumId: String? = null, val hide: Boolean = false)
@Serializable data object TrashRoute
@Serializable data object HiddenRoute

fun MediaSource.route(title: String, subtitle: String = "") = MediaListRoute(encode(), title, subtitle)
