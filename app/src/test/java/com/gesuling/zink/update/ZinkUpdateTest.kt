package com.gesuling.zink.update

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ZinkUpdateTest {

    @Test
    fun testVersionAvailabilityComparison() {
        assertTrue(ZinkUpdateManager.isNewVersionAvailableWithVersion("v0.1.4", "0.1.3"))
        assertTrue(ZinkUpdateManager.isNewVersionAvailableWithVersion("0.1.5", "0.1.3"))
    }

    @Test
    fun testUpdateFilePathIsUnderUpdatesSubdirectory() {
        val cacheDir = File("/mock/cache")
        val updatesDir = File(cacheDir, "updates")
        val targetFile = File(updatesDir, "zink_update.apk")
        assertTrue(targetFile.absolutePath.contains("updates"))
        assertTrue(targetFile.name == "zink_update.apk")
    }

    @Test
    fun testNotificationTitleFormatting() {
        val titleWithV = ZinkUpdateManager.formatNotificationTitle("v1.0.1")
        org.junit.Assert.assertEquals("ZINK v1.0.1 Available", titleWithV)

        val titleWithoutV = ZinkUpdateManager.formatNotificationTitle("1.0.1")
        org.junit.Assert.assertEquals("ZINK v1.0.1 Available", titleWithoutV)

        val titleMajor = ZinkUpdateManager.formatNotificationTitle("v2.0.0")
        org.junit.Assert.assertEquals("ZINK v2.0.0 Available", titleMajor)
    }

    @Test
    fun testNotificationActionConstants() {
        org.junit.Assert.assertEquals("ACTION_UPDATE", ZinkUpdateManager.ACTION_UPDATE)
        org.junit.Assert.assertEquals("ACTION_LATER", ZinkUpdateManager.ACTION_LATER)
        org.junit.Assert.assertEquals(1001, ZinkUpdateManager.NOTIFICATION_ID)
    }

    @Test
    fun testUpdateUiEventAndViewModelState() {
        val viewModel = ZinkUpdateViewModel()
        org.junit.Assert.assertNull(viewModel.updateEvent.value)

        val file = File("/tmp/test.apk")
        val readyEvent = UpdateUiEvent.ReadyToInstall(file)
        org.junit.Assert.assertEquals(file, readyEvent.file)

        val errorEvent = UpdateUiEvent.Error("HTTP 404")
        org.junit.Assert.assertEquals("HTTP 404", errorEvent.message)
    }
}
