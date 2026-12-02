package com.gesuling.zink.generator

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IconPackGeneratorTest {

    @Test
    fun testResourceNameSanitisation() {
        val name1 = IconPackGeneratorCore.sanitizeResourceName("com.zarz.mornye")
        assertEquals("zink_ic_com_zarz_mornye", name1)

        val name2 = IconPackGeneratorCore.sanitizeResourceName("com.Facebook.Katana", "LoginActivity")
        assertEquals("zink_ic_com_facebook_katana_loginactivity", name2)

        val name3 = IconPackGeneratorCore.sanitizeResourceName("123.App-Name!")
        assertEquals("zink_ic_123_app_name_", name3)
    }

    @Test
    fun testImageDataValidation() {
        val validPng = byteArrayOf(0x89.toByte(), 0x50.toByte(), 0x4E.toByte(), 0x47.toByte(), 0x0D.toByte(), 0x0A.toByte(), 0x1A.toByte(), 0x0A.toByte())
        assertTrue(IconPackGeneratorCore.validateImageData(validPng))

        val invalidBytes = byteArrayOf(0x00, 0x01, 0x02, 0x03)
        assertFalse(IconPackGeneratorCore.validateImageData(invalidBytes))
        assertFalse(IconPackGeneratorCore.validateImageData(null))
        assertFalse(IconPackGeneratorCore.validateImageData(ByteArray(0)))
    }

    @Test
    fun testFilterAndDeduplicateHandlesMissingAndDuplicates() {
        val records = listOf(
            IconRecord("1", "Valid One", "com.one.app", "com.one.app.MainActivity", "http://url1", "Tools"),
            IconRecord("2", "Duplicate One", "com.one.app", "com.one.app.MainActivity", "http://url2", "Tools"),
            IconRecord("3", "Missing Package", "", "com.three.app.MainActivity", "http://url3", "Tools"),
            IconRecord("4", "Missing Activity", "com.four.app", "", "http://url4", "Tools"),
            IconRecord("5", "Valid Two", "com.five.app", "com.five.app.MainActivity", "http://url5", "Tools")
        )

        val result = IconPackGeneratorCore.filterAndDeduplicate(records)
        assertEquals(2, result.size)
        assertEquals("com.one.app", result[0].packageName)
        assertEquals("com.five.app", result[1].packageName)
    }

    @Test
    fun testXmlGenerationEscapingAndScaleFactor() {
        val records = listOf(
            Pair(
                IconRecord("1", "App & Game", "com.test.app", "com.test.app.Main<Activity>", "http://url", "Tools"),
                "zink_ic_com_test_app"
            )
        )

        val appfilterXml = IconPackGeneratorCore.generateAppFilterXml(records, "0.74")
        assertTrue(appfilterXml.contains("<scale factor=\"0.74\" />"))
        assertTrue(appfilterXml.contains("ComponentInfo{com.test.app/com.test.app.Main&lt;Activity&gt;}"))
        assertTrue(appfilterXml.contains("drawable=\"zink_ic_com_test_app\""))

        val drawableXml = IconPackGeneratorCore.generateDrawableXml(listOf("zink_ic_com_test_app"))
        assertTrue(drawableXml.contains("<item drawable=\"zink_ic_com_test_app\" />"))

        val themeResourcesXml = IconPackGeneratorCore.generateThemeResourcesXml(listOf("zink_ic_com_test_app"))
        assertTrue(themeResourcesXml.contains("<item drawable=\"zink_ic_com_test_app\" />"))
    }
}
