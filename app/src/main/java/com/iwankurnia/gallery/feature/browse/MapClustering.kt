package com.iwankurnia.gallery.feature.browse

import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sinh
import kotlin.math.tan

/*
 * Grid clustering for the map pins. Points are projected to Web Mercator "world pixels" at the
 * current zoom (256 px tiles, like OpenStreetMap) and bucketed into square cells; clusters whose
 * centres still land close together are merged so pins never overlap much.
 */

/** A photo with a location. Input order matters: the first point of a cluster is its cover (newest). */
data class GeoPt(val id: Long, val lat: Double, val lon: Double, val time: Long = 0L)

data class Cluster(
    val lat: Double,
    val lon: Double,
    /** Member ids in input order; ids.first() is the cover. */
    val ids: List<Long>,
    /** Furthest member from the centre, in km (at least [MIN_RADIUS_KM]). */
    val radiusKm: Double,
    val minTime: Long,
    val maxTime: Long,
) {
    val count: Int get() = ids.size
    val coverId: Long get() = ids.first()

    companion object { const val MIN_RADIUS_KM = 1.0 }
}

private const val TILE = 256.0
private const val MAX_LAT = 85.05112878

fun worldX(lon: Double, zoom: Double): Double = (lon + 180.0) / 360.0 * TILE * 2.0.pow(zoom)

fun worldY(lat: Double, zoom: Double): Double {
    val la = lat.coerceIn(-MAX_LAT, MAX_LAT) * PI / 180.0
    return (1.0 - ln(tan(la) + 1.0 / kotlin.math.cos(la)) / PI) / 2.0 * TILE * 2.0.pow(zoom)
}

fun latFromWorldY(y: Double, zoom: Double): Double {
    val n = PI - 2.0 * PI * y / (TILE * 2.0.pow(zoom))
    return 180.0 / PI * atan(sinh(n))
}

/**
 * Clusters [points] into cells of [cellPx] world pixels at [zoom], then merges clusters whose
 * centres are within [mergePx]. Biggest clusters first.
 */
fun clusterByGrid(points: List<GeoPt>, zoom: Double, cellPx: Double, mergePx: Double = cellPx * 0.6): List<Cluster> {
    if (points.isEmpty()) return emptyList()
    class Acc(val first: GeoPt) {
        val members = ArrayList<GeoPt>()
        var sumX = 0.0
        var sumY = 0.0
    }
    val cells = LinkedHashMap<Long, Acc>()
    for (p in points) {
        val x = worldX(p.lon, zoom)
        val y = worldY(p.lat, zoom)
        val key = (floor(x / cellPx).toLong() shl 32) xor (floor(y / cellPx).toLong() and 0xffffffffL)
        val acc = cells.getOrPut(key) { Acc(p) }
        acc.members += p
        acc.sumX += x
        acc.sumY += y
    }
    // Merge neighbours: biggest first absorbs anything whose centre is close.
    val accs = cells.values.sortedByDescending { it.members.size }.toMutableList()
    val merged = ArrayList<Acc>()
    val used = BooleanArray(accs.size)
    for (i in accs.indices) {
        if (used[i]) continue
        val a = accs[i]
        used[i] = true
        var cx = a.sumX / a.members.size
        var cy = a.sumY / a.members.size
        for (j in i + 1 until accs.size) {
            if (used[j]) continue
            val b = accs[j]
            val bx = b.sumX / b.members.size
            val by = b.sumY / b.members.size
            val dx = bx - cx
            val dy = by - cy
            if (dx * dx + dy * dy <= mergePx * mergePx) {
                used[j] = true
                a.members += b.members
                a.sumX += b.sumX
                a.sumY += b.sumY
                cx = a.sumX / a.members.size
                cy = a.sumY / a.members.size
            }
        }
        merged += a
    }
    val order = HashMap<Long, Int>(points.size * 2)
    points.forEachIndexed { i, p -> if (p.id !in order) order[p.id] = i }
    return merged.map { a ->
        val members = a.members.sortedBy { order[it.id] ?: Int.MAX_VALUE }
        val cx = a.sumX / members.size
        val cy = a.sumY / members.size
        val lat = latFromWorldY(cy, zoom)
        val lon = cx / (TILE * 2.0.pow(zoom)) * 360.0 - 180.0
        var radius = 0.0
        // Sample at most ~400 members for the radius; enough for a "See all" circle.
        val step = max(1, members.size / 400)
        var k = 0
        while (k < members.size) {
            val m = members[k]
            radius = max(radius, haversineKm(lat, lon, m.lat, m.lon))
            k += step
        }
        Cluster(
            lat = lat, lon = lon, ids = members.map { it.id },
            radiusKm = max(Cluster.MIN_RADIUS_KM, radius * 1.1),
            minTime = members.minOf { it.time }, maxTime = members.maxOf { it.time },
        )
    }.sortedByDescending { it.count }
}

fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val r = 6371.0
    val dLat = Math.toRadians(lat2 - lat1)
    val dLon = Math.toRadians(lon2 - lon1)
    val a = kotlin.math.sin(dLat / 2).pow(2) +
        kotlin.math.cos(Math.toRadians(lat1)) * kotlin.math.cos(Math.toRadians(lat2)) * kotlin.math.sin(dLon / 2).pow(2)
    return 2 * r * kotlin.math.asin(kotlin.math.sqrt(a))
}
