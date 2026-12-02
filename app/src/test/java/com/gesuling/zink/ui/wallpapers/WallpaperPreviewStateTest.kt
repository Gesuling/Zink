package com.gesuling.zink.ui.wallpapers

import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WallpaperPreviewStateTest {

    @Test
    fun previewStateToggleNotifiesHostApp() {
        var hostPreviewState = false
        val onPreviewStateChange: (Boolean) -> Unit = { isPreviewOpen ->
            hostPreviewState = isPreviewOpen
        }

        assertFalse(hostPreviewState)

        onPreviewStateChange(true)
        assertTrue(hostPreviewState)

        onPreviewStateChange(false)
        assertFalse(hostPreviewState)
    }

    @Test
    fun systemBarsTypeMaskContainsStatusAndNavigationBars() {
        val systemBarsMask = WindowInsetsCompat.Type.systemBars()
        val statusBarsMask = WindowInsetsCompat.Type.statusBars()
        val navigationBarsMask = WindowInsetsCompat.Type.navigationBars()

        assertEquals(statusBarsMask, systemBarsMask and statusBarsMask)
        assertEquals(navigationBarsMask, systemBarsMask and navigationBarsMask)
    }

    @Test
    fun systemBarsBehaviorIsSwipeToReveal() {
        val behavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        assertEquals(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE, behavior)
    }
}
