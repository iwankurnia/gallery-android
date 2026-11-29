package com.iwankurnia.gallery.feature.browse.index

import com.iwankurnia.gallery.core.model.ColourFilter
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IndexLogicTest {
    private fun bucket(r: Int, g: Int, b: Int): ColourFilter { val h = rgbToHsl(r, g, b); return bucketColour(h[0], h[1], h[2]) }

    @Test fun primariesLandInTheirBuckets() {
        assertEquals(ColourFilter.RED, bucket(217, 72, 59))
        assertEquals(ColourFilter.ORANGE, bucket(238, 138, 60))
        assertEquals(ColourFilter.YELLOW, bucket(242, 201, 76))
        assertEquals(ColourFilter.GREEN, bucket(79, 154, 74))
        assertEquals(ColourFilter.BLUE, bucket(63, 134, 201))
        assertEquals(ColourFilter.BLUE, bucket(0, 180, 200)) // teal sky counts as blue
        assertEquals(ColourFilter.PURPLE, bucket(138, 91, 196))
        assertEquals(ColourFilter.RED, bucket(240, 98, 146)) // pink flowers
    }

    @Test fun greysBlacksAndWhitesAreMono() {
        assertEquals(ColourFilter.MONO, bucket(128, 128, 128))
        assertEquals(ColourFilter.MONO, bucket(10, 10, 14))
        assertEquals(ColourFilter.MONO, bucket(250, 250, 245))
        assertEquals(ColourFilter.MONO, bucket(120, 110, 105)) // desaturated brown-grey
        assertEquals(ColourFilter.MONO, bucket(235, 225, 230)) // washed-out pastel
    }

    @Test fun hslMatchesKnownValues() {
        val red = rgbToHsl(255, 0, 0)
        assertEquals(0f, red[0], 0.01f); assertEquals(1f, red[1], 0.01f); assertEquals(0.5f, red[2], 0.01f)
        val blue = rgbToHsl(0, 0, 255)
        assertEquals(240f, blue[0], 0.01f)
        val grey = rgbToHsl(100, 100, 100)
        assertEquals(0f, grey[1], 0.001f)
        assertTrue(bucketColour(-10f, 0.8f, 0.5f) == ColourFilter.RED) // wraps negative hues
    }

    @Test fun meanSaturationSpotsBlackAndWhitePhotos() {
        val bw = IntArray(64) { i -> val v = (i * 4) and 0xff; (0xff shl 24) or (v shl 16) or (v shl 8) or v }
        assertTrue(meanSaturation(bw) < MONO_MEAN_SATURATION)
        val colourful = IntArray(64) { (0xff shl 24) or (40 shl 16) or (120 shl 8) or 220 }
        assertTrue(meanSaturation(colourful) > 0.5f)
        assertEquals(0f, meanSaturation(IntArray(0)), 0f)
        assertEquals(0f, meanSaturation(IntArray(4) { 0xff000000.toInt() }), 0f) // all black: ignored
    }

    @Test fun cacheEntriesRoundTripCompactly() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
        val locs = mapOf(1L to LocationEntry(1234, -6.2, 106.8), 2L to LocationEntry(99))
        val ser = MapSerializer(Long.serializer(), LocationEntry.serializer())
        val text = json.encodeToString(ser, locs)
        assertEquals(locs, json.decodeFromString(ser, text))
        assertTrue("no nulls written", !text.contains("null"))
        val cols = mapOf(5L to ColourEntry(10, ColourFilter.BLUE), 6L to ColourEntry(11))
        val cser = MapSerializer(Long.serializer(), ColourEntry.serializer())
        assertEquals(cols, json.decodeFromString(cser, json.encodeToString(cser, cols)))
    }

    @Test fun nominatimNames() {
        val body = """{"place_id":1,"address":{"suburb":"Pinangsia","city":"Jakarta Barat","state":"DKI Jakarta","country":"Indonesia"}}"""
        assertEquals("Pinangsia, Jakarta Barat", parseNominatimName(body))
        val village = """{"address":{"village":"Lembang","county":"Bandung Barat","country":"Indonesia"}}"""
        assertEquals("Lembang, Bandung Barat", parseNominatimName(village))
        val sea = """{"address":{"country":"Indonesia"}}"""
        assertEquals("Indonesia", parseNominatimName(sea))
        assertNull(parseNominatimName("""{"error":"Unable to geocode"}"""))
        assertNull(parseNominatimName("not json"))
        assertNull(parseNominatimName("""{"address":{}}"""))
    }
}
