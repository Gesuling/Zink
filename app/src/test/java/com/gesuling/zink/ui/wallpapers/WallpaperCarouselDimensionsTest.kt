package com.gesuling.zink.ui.wallpapers

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WallpaperCarouselDimensionsTest {

    @Test
    fun tallPhone_preservesPortraitRatioAndLeavesClearance() {
        val width = 420.dp
        val height = 644.dp
        val dims = calculateWallpaperCarouselDimensions(
            availableWidth = width,
            availableHeight = height
        )

        assertEquals(9f / 16f, dims.cardWidth.value / dims.cardHeight.value, 0.001f)
        assertTrue("Card height ${dims.cardHeight} should leave vertical clearance in $height", dims.cardHeight <= height - 48.dp)
        assertTrue("Horizontal padding ${dims.horizontalContentPadding} should leave room for neighboring cards", dims.horizontalContentPadding > 16.dp)
        assertEquals(width.value, dims.cardWidth.value + dims.horizontalContentPadding.value * 2f, 0.01f)
    }

    @Test
    fun compactPhone_scalesDownProportionallyWithoutOverflowingHeight() {
        val width = 360.dp
        val height = 380.dp
        val dims = calculateWallpaperCarouselDimensions(
            availableWidth = width,
            availableHeight = height
        )

        assertEquals(9f / 16f, dims.cardWidth.value / dims.cardHeight.value, 0.001f)
        assertTrue("Card height ${dims.cardHeight} must stay strictly within $height", dims.cardHeight <= height - 16.dp)
        assertTrue("Card width ${dims.cardWidth} must fit within $width", dims.cardWidth < width)
        assertEquals(width.value, dims.cardWidth.value + dims.horizontalContentPadding.value * 2f, 0.01f)
    }

    @Test
    fun tabletOrFoldable_doesNotStretchCardAndStaysWithinBounds() {
        val width = 840.dp
        val height = 480.dp
        val dims = calculateWallpaperCarouselDimensions(
            availableWidth = width,
            availableHeight = height
        )

        assertEquals(9f / 16f, dims.cardWidth.value / dims.cardHeight.value, 0.001f)
        assertTrue(dims.cardHeight < height)
        assertTrue(dims.cardWidth < width * 0.68f)
        assertEquals(width.value, dims.cardWidth.value + dims.horizontalContentPadding.value * 2f, 0.01f)
    }

    @Test
    fun shortLandscape_neverExceedsAvailableSpace() {
        val width = 800.dp
        val height = 100.dp
        val dims = calculateWallpaperCarouselDimensions(
            availableWidth = width,
            availableHeight = height
        )

        assertEquals(9f / 16f, dims.cardWidth.value / dims.cardHeight.value, 0.001f)
        assertTrue(dims.cardHeight < height)
        assertTrue(dims.cardWidth > 0.dp)
        assertTrue(dims.horizontalContentPadding >= 0.dp)
    }
}
