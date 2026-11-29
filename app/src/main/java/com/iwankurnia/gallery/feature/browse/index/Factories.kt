package com.iwankurnia.gallery.feature.browse.index

import android.content.Context
import com.iwankurnia.gallery.core.data.ColourIndex
import com.iwankurnia.gallery.core.data.LocationIndex
import com.iwankurnia.gallery.core.data.MediaRepository
import com.iwankurnia.gallery.core.data.NoColours
import com.iwankurnia.gallery.core.data.NoLocations
import com.iwankurnia.gallery.core.data.SettingsStore

// Placeholders: the browse agent returns real indexes here.
fun createLocationIndex(context: Context, media: MediaRepository, settings: SettingsStore): LocationIndex = NoLocations
fun createColourIndex(context: Context, media: MediaRepository): ColourIndex = NoColours
