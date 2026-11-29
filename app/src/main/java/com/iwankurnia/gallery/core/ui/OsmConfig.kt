package com.iwankurnia.gallery.core.ui

import android.content.Context
import org.osmdroid.config.Configuration
import java.io.File

@Volatile private var osmConfigured = false

/**
 * osmdroid setup shared by every map (Map screen, Search's Places card, the Info sheet): our
 * User-Agent (OSM tile policy) and one tile cache under the app's cache dir, cacheDir/osmdroid.
 * Configure only through here: a second `Configuration.load` would reset the cache folder.
 */
@Synchronized
fun configureOsm(context: Context) {
    if (osmConfigured) return
    val app = context.applicationContext
    val config = Configuration.getInstance()
    config.load(app, app.getSharedPreferences("osmdroid", Context.MODE_PRIVATE))
    config.userAgentValue = "com.iwankurnia.gallery"
    val base = File(app.cacheDir, "osmdroid")
    config.osmdroidBasePath = base
    config.osmdroidTileCache = File(base, "tiles")
    osmConfigured = true
}
