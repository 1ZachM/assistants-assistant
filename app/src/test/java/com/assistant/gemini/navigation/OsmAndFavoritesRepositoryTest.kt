package com.assistant.gemini.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class OsmAndFavoritesRepositoryTest {

    private val sampleGpx = """
        <?xml version='1.0' encoding='UTF-8' standalone='yes' ?>
        <gpx version="1.1" creator="OsmAnd+ 5.2">
          <wpt lat="45.5152" lon="-122.6784">
            <name>Home</name>
            <type>Personal</type>
            <extensions>
              <osmand:address>123 Main St &amp; Oak</osmand:address>
            </extensions>
          </wpt>
          <wpt lat="45.3736" lon="-121.6960">
            <name><![CDATA[Timberline Cabin]]></name>
            <type>Camping</type>
            <desc>Mountain getaway</desc>
          </wpt>
          <wpt lat="47.6062" lon="-122.3321">
            <name>Mom's House</name>
            <type>Family</type>
          </wpt>
        </gpx>
    """.trimIndent()

    @Test
    fun parsesStandardOsmAndFavoritesGpxIncludingExtensionsAndCdata() {
        val parsed = OsmAndFavoritesRepository.parseGpxFavorites(sampleGpx)
        assertEquals(3, parsed.size)

        val home = parsed.first { it.name == "Home" }
        assertEquals(45.5152, home.latitude, 0.0001)
        assertEquals(-122.6784, home.longitude, 0.0001)
        assertEquals("Personal", home.category)
        assertEquals("123 Main St & Oak", home.address)

        val cabin = parsed.first { it.name == "Timberline Cabin" }
        assertEquals("Camping", cabin.category)
        assertEquals("Mountain getaway", cabin.description)
    }

    @Test
    fun parsesOsmAndOsfZipArchiveContainingFavoritesGpx() {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            zos.putNextEntry(ZipEntry("favorites/favorites-Personal.gpx"))
            zos.write(sampleGpx.toByteArray(Charsets.UTF_8))
            zos.closeEntry()
        }
        val parsed = OsmAndFavoritesRepository.parseFavoritesPayload(baos.toByteArray())
        assertEquals(3, parsed.size)
        assertTrue(parsed.any { it.name == "Timberline Cabin" })
    }

    @Test
    fun fuzzyMatchesFavoritesWithFillerWordsAndPartialNames() {
        val favs = OsmAndFavoritesRepository.parseGpxFavorites(sampleGpx)

        val home = OsmAndFavoritesRepository.findBestMatch("my favorite Home", favs)
        assertNotNull(home)
        assertEquals("Home", home!!.name)

        val cabin = OsmAndFavoritesRepository.findBestMatch("Timberline", favs)
        assertNotNull(cabin)
        assertEquals("Timberline Cabin", cabin!!.name)

        val mom = OsmAndFavoritesRepository.findBestMatch("mom's house", favs)
        assertNotNull(mom)
        assertEquals("Mom's House", mom!!.name)

        assertNull(OsmAndFavoritesRepository.findBestMatch("Tokyo Tower", favs))
    }
}
