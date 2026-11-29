package com.iwankurnia.gallery.feature.browse

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class MapClusteringTest {
    // Kota Tua and Monas are ~3 km apart; Bandung ~120 km away.
    private val kotaTua = listOf(GeoPt(1, -6.1352, 106.8133, 300), GeoPt(2, -6.1355, 106.8130, 200))
    private val monas = listOf(GeoPt(3, -6.1754, 106.8272, 100))
    private val bandung = listOf(GeoPt(4, -6.9175, 107.6191, 50))
    private val all = kotaTua + monas + bandung

    @Test fun mercatorRoundTrip() {
        for (lat in listOf(-60.0, -6.2, 0.0, 51.5)) {
            val y = worldY(lat, 10.0)
            assertTrue(abs(latFromWorldY(y, 10.0) - lat) < 1e-9)
        }
        assertEquals(256.0 * 2 / 2, worldX(0.0, 1.0), 1e-9)
    }

    @Test fun lowZoomMergesNearbyPlaces() {
        val c = clusterByGrid(all, zoom = 5.0, cellPx = 84.0)
        assertEquals(1, c.size)
        assertEquals(4, c.single().count)
        assertEquals(1L, c.single().coverId) // first in input order = newest
        assertEquals(50L, c.single().minTime)
        assertEquals(300L, c.single().maxTime)
    }

    @Test fun cityZoomSplitsCities() {
        val c = clusterByGrid(all, zoom = 9.0, cellPx = 84.0)
        assertEquals(2, c.size)
        assertEquals(3, c[0].count) // biggest first: Jakarta
        assertEquals(1, c[1].count)
        assertEquals(4L, c[1].coverId)
    }

    @Test fun streetZoomSplitsNeighbourhoods() {
        val c = clusterByGrid(all, zoom = 15.0, cellPx = 84.0)
        assertEquals(3, c.size)
        assertEquals(listOf(1L, 2L), c[0].ids)
    }

    @Test fun centreAndRadius() {
        val c = clusterByGrid(kotaTua, zoom = 12.0, cellPx = 84.0).single()
        assertEquals(-6.13535, c.lat, 1e-3)
        assertEquals(106.81315, c.lon, 1e-3)
        assertEquals(Cluster.MIN_RADIUS_KM, c.radiusKm, 1e-9)
        val wide = clusterByGrid(all, zoom = 4.0, cellPx = 84.0).single()
        assertTrue("radius covers Bandung", wide.radiusKm > 80)
    }

    @Test fun mergesPinsThatStraddleACellEdge() {
        // Two points 20 world px apart either side of a cell boundary at zoom 10.
        val z = 10.0
        val x0 = 84.0 * 100 - 10
        val lon0 = x0 / (256.0 * 1024) * 360.0 - 180.0
        val lon1 = (x0 + 20) / (256.0 * 1024) * 360.0 - 180.0
        val pts = listOf(GeoPt(1, 10.0, lon0), GeoPt(2, 10.0, lon1))
        assertEquals(1, clusterByGrid(pts, z, 84.0).size)
        assertEquals(2, clusterByGrid(pts, z, 84.0, mergePx = 0.0).size)
    }

    @Test fun haversineIsSane() {
        assertEquals(0.0, haversineKm(1.0, 1.0, 1.0, 1.0), 1e-9)
        val jb = haversineKm(-6.1754, 106.8272, -6.9175, 107.6191)
        assertTrue(jb in 110.0..130.0)
    }

    @Test fun emptyInput() {
        assertTrue(clusterByGrid(emptyList(), 10.0, 84.0).isEmpty())
    }
}
