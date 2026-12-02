package com.gesuling.zink.ui.icons

import org.junit.Assert.assertEquals
import org.junit.Test

class IconPrecedenceTest {

    @Test
    fun remoteOnlyCatalogueBehaviorAndIdentityKey() {
        val icon1 = AppIconItem(
            id = 1,
            appName = "App One",
            packageName = "com.one.app",
            activityName = "MainActivity",
            category = "Tools",
            imageUrl = "https://example.com/1.png"
        )
        assertEquals("com.one.app/MainActivity", icon1.identityKey)

        val icon2 = AppIconItem(
            id = 2,
            appName = "App Two",
            packageName = "com.two.app",
            activityName = "",
            category = "Tools",
            imageUrl = "https://example.com/2.png"
        )
        assertEquals("com.two.app", icon2.identityKey)
    }
}
