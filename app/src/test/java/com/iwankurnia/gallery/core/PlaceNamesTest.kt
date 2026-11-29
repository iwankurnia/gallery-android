package com.iwankurnia.gallery.core

import com.iwankurnia.gallery.core.data.PlaceNames
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaceNamesTest {
    @Test fun stripsIndonesianAdminWords() {
        assertEquals("Taman Sari", PlaceNames.clean("Kecamatan Taman Sari"))
        assertEquals("Jakarta Barat", PlaceNames.clean("Kota Jakarta Barat"))
        assertEquals("Jakarta", PlaceNames.clean("Daerah Khusus Ibukota Jakarta"))
        assertEquals("Bogor", PlaceNames.clean("Kabupaten Bogor"))
        assertNull(PlaceNames.clean("  "))
    }

    @Test fun composesAreaAndCity() {
        assertEquals("Pinangsia, Jakarta Barat", PlaceNames.compose("Pinangsia", "Jakarta Barat"))
        assertEquals("Bogor", PlaceNames.compose("Bogor", "Bogor"))
        assertEquals("Lembang", PlaceNames.compose(null, "Lembang"))
        assertEquals("Bandung", PlaceNames.compose("Bandung", null))
    }
}
