package com.iwankurnia.gallery.feature.organise

import androidx.compose.runtime.Composable
import androidx.navigation.NavController
import com.iwankurnia.gallery.core.model.MediaSource
import com.iwankurnia.gallery.feature.organise.hidden.HiddenContent

/** Selection over [source]: mode "select" (Share, Album, Hide, Trash) or "pick" (add to [albumId], or [hide]). */
@Composable
fun SelectScreen(nav: NavController, source: MediaSource, mode: String, albumId: String?, hide: Boolean) =
    SelectContent(nav, source, mode, albumId, hide)

/** MediaStore trash with days left, restore and delete for good. */
@Composable
fun TrashScreen(nav: NavController) = TrashContent(nav)

/** The encrypted Hidden vault (locked screen, PIN, grid, hidden-only viewer). */
@Composable
fun HiddenScreen(nav: NavController) = HiddenContent(nav)
