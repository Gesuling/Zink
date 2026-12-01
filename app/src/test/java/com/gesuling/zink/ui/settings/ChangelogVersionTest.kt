package com.gesuling.zink.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class ChangelogVersionTest {

    @Test
    fun versionComparisonWorksCorrectly() {
        assertEquals(0, compareVersions("v0.1.4", "0.1.4"))
        assertEquals(1, compareVersions("v0.1.4", "v0.1.3"))
        assertEquals(-1, compareVersions("0.1.3", "v0.1.4"))
        assertEquals(0, compareVersions("0.1.4", "0.1.4"))
    }

    @Test
    fun versionComparisonHandlesMajorAndPatchChanges() {
        assertEquals(1, compareVersions("v1.0.0", "v0.9.9"))
        assertEquals(-1, compareVersions("v1.0.0", "v1.0.1"))
    }

    @Test
    fun versionComparisonHandlesMissingTrailingSegments() {
        assertEquals(0, compareVersions("v1.0", "1.0.0"))
    }
}