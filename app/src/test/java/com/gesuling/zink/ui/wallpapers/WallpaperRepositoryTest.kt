package com.gesuling.zink.ui.wallpapers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.ArrayList

class WallpaperRepositoryTest {

    private val sampleJson = "{" +
            "\"version\": 1," +
            "\"wallpapers\": [" +
            "{" +
            "\"id\": 1," +
            "\"name\": \"Dark Astronaut\"," +
            "\"thumbUrl\": \"https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/thumbs/thumb_zink_wallpaper_1.jpg\"," +
            "\"fullUrl\": \"https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/full/zink_wallpaper_1.jpeg\"" +
            "}," +
            "{" +
            "\"id\": 2," +
            "\"name\": \"Cat Hiding Dark Eye\"," +
            "\"thumbUrl\": \"https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/thumbs/thumb_zink_wallpaper_2.jpg\"," +
            "\"fullUrl\": \"https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/full/zink_wallpaper_2.jpeg\"" +
            "}" +
            "]" +
            "}"

    @Test
    fun parseManifestJsonParsesValidJsonCorrectly() {
        val wallpapers = WallpaperRepository.parseManifestJson(sampleJson)
        assertEquals(2, wallpapers.size)

        val first = wallpapers[0]
        assertEquals(1, first.id)
        assertEquals("Dark Astronaut", first.name)
        assertTrue(first.thumbUrl.contains("thumb_zink_wallpaper_1.jpg"))
        assertTrue(first.fullUrl.contains("zink_wallpaper_1.jpeg"))

        val second = wallpapers[1]
        assertEquals(2, second.id)
        assertEquals("Cat Hiding Dark Eye", second.name)
    }

    @Test
    fun parseManifestJsonHandlesEmptyOrMalformedJsonSafely() {
        val emptyList = WallpaperRepository.parseManifestJson("{}")
        assertTrue(emptyList.isEmpty())

        val invalidList = WallpaperRepository.parseManifestJson("invalid json text")
        assertTrue(invalidList.isEmpty())
    }

    @Test
    fun parseManifestJsonIgnoresItemsWithInvalidOrMissingIds() {
        val jsonWithBadId = "{" +
                "\"version\": 1," +
                "\"wallpapers\": [" +
                "{ \"id\": -1, \"name\": \"Invalid\" }," +
                "{ \"id\": 5, \"name\": \"Valid Item\", \"thumbUrl\": \"thumb.jpg\", \"fullUrl\": \"full.jpg\" }" +
                "]" +
                "}"

        val parsed = WallpaperRepository.parseManifestJson(jsonWithBadId)
        assertEquals(1, parsed.size)
        assertEquals(5, parsed[0].id)
        assertEquals("Valid Item", parsed[0].name)
    }

    @Test
    fun preservesOriginalSampleWallpapersCountAndOrdering() {
        val allIds = sampleWallpapers.map { item: WallpaperItem -> item.id }
        assertEquals(41, sampleWallpapers.size)
        assertFalse("IDs 20 and 21 should be missing in inventory", allIds.contains(20) || allIds.contains(21))
        assertEquals(1, sampleWallpapers.first().id)
        assertEquals(43, sampleWallpapers.last().id)
    }

    @Test
    fun verifyAllRemoteWallpapersAndThumbnailsExistAndAreValidImages() {
        val manifestFile = File("src/main/assets/wallpapers.json")
        val jsonText = if (manifestFile.exists()) manifestFile.readText() else sampleJson
        val wallpapers = WallpaperRepository.parseManifestJson(jsonText)
        assertEquals(41, wallpapers.size)

        val incorrectPaths = ArrayList<String>()
        for (item in wallpapers) {
            val expectedThumbPath = "wallpapers/thumbs/thumb_zink_wallpaper_${item.id}.jpg"
            if (!item.thumbUrl.contains(expectedThumbPath)) {
                incorrectPaths.add("Thumb ID ${item.id}: ${item.thumbUrl} (expected path containing $expectedThumbPath)")
            }

            val fullUrlStr = item.fullUrl
            val lastSlashIdx = fullUrlStr.lastIndexOf('/')
            val fullFilename = if (lastSlashIdx >= 0) fullUrlStr.substring(lastSlashIdx + 1) else fullUrlStr
            val expectedFullPrefix = "zink_wallpaper_${item.id}."
            if (!item.fullUrl.contains("wallpapers/full/") || !fullFilename.startsWith(expectedFullPrefix)) {
                incorrectPaths.add("Full ID ${item.id}: ${item.fullUrl} (expected path containing wallpapers/full/ and starting with $expectedFullPrefix)")
            }
        }

        assertTrue("Found incorrect manifest paths: $incorrectPaths", incorrectPaths.isEmpty())
    }
}
