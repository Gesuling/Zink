package com.gesuling.zink.ui.wallpapers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class WallpaperCarouselStateTest {

    private val allWallpapers = (1..10).map { id ->
        WallpaperItem(id = id, fullResId = id, thumbResId = id)
    }

    @Before
    fun setUp() {
        WallpaperCarouselSessionState.resetForTesting()
    }

    @Test
    fun maintainsIndependentPositionsAcrossAllAndFavouritesTabs() {
        WallpaperCarouselSessionState.updatePosition(
            favoritesOnly = false,
            wallpaperId = 7,
            index = 6
        )
        val favList = listOf(allWallpapers[1], allWallpapers[4], allWallpapers[8])
        WallpaperCarouselSessionState.updatePosition(
            favoritesOnly = true,
            wallpaperId = 9,
            index = 2
        )

        assertEquals(6, WallpaperCarouselSessionState.resolveIndex(favoritesOnly = false, wallpapers = allWallpapers))
        assertEquals(2, WallpaperCarouselSessionState.resolveIndex(favoritesOnly = true, wallpapers = favList))

        // Switching back to All Wallpapers preserves page 6 (id = 7)
        assertEquals(6, WallpaperCarouselSessionState.resolveIndex(favoritesOnly = false, wallpapers = allWallpapers))
    }

    @Test
    fun addingEarlierFavouritePreservesSelectedWallpaperById() {
        val initialFavs = listOf(allWallpapers[2], allWallpapers[7]) // ids: 3, 8
        WallpaperCarouselSessionState.updatePosition(
            favoritesOnly = true,
            wallpaperId = 8,
            index = 1
        )

        // Wallpaper 1 is favourited while user is in All Wallpapers
        val updatedFavs = listOf(allWallpapers[0], allWallpapers[2], allWallpapers[7]) // ids: 1, 3, 8
        val resolvedIndex = WallpaperCarouselSessionState.resolveIndex(
            favoritesOnly = true,
            wallpapers = updatedFavs
        )

        assertEquals(2, resolvedIndex)
        assertEquals(8, updatedFavs[resolvedIndex].id)
    }

    @Test
    fun removingEarlierFavouriteShiftsToUpdatedIndexOfSameWallpaper() {
        val initialFavs = listOf(allWallpapers[0], allWallpapers[2], allWallpapers[7]) // ids: 1, 3, 8
        WallpaperCarouselSessionState.updatePosition(
            favoritesOnly = true,
            wallpaperId = 8,
            index = 2
        )

        val updatedFavs = listOf(allWallpapers[2], allWallpapers[7]) // ids: 3, 8
        val resolvedIndex = WallpaperCarouselSessionState.resolveIndex(
            favoritesOnly = true,
            wallpapers = updatedFavs
        )

        assertEquals(1, resolvedIndex)
        assertEquals(8, updatedFavs[resolvedIndex].id)
    }

    @Test
    fun removingCurrentlySelectedWallpaperMovesToNearestValidPosition() {
        val initialFavs = listOf(allWallpapers[0], allWallpapers[2], allWallpapers[7]) // ids: 1, 3, 8
        // Last item selected (index 2, id 8)
        WallpaperCarouselSessionState.updatePosition(
            favoritesOnly = true,
            wallpaperId = 8,
            index = 2
        )

        val afterRemovingLast = listOf(allWallpapers[0], allWallpapers[2]) // ids: 1, 3
        assertEquals(1, WallpaperCarouselSessionState.resolveIndex(true, afterRemovingLast))

        // Middle item selected (index 1, id 3)
        WallpaperCarouselSessionState.updatePosition(
            favoritesOnly = true,
            wallpaperId = 3,
            index = 1
        )
        val afterRemovingMiddle = listOf(allWallpapers[0], allWallpapers[7]) // ids: 1, 8
        assertEquals(1, WallpaperCarouselSessionState.resolveIndex(true, afterRemovingMiddle))

        // Empty list returns 0 safely
        assertEquals(0, WallpaperCarouselSessionState.resolveIndex(true, emptyList()))
    }

    @Test
    fun layeredTransformKeepsSelectedSharpInFrontAndNeighborsBlurredOverlappingBehind() {
        val cardWidthPx = 856.8f
        val paddingPx = 201.6f

        val center = calculateWallpaperCarouselCardTransform(0f, cardWidthPx, paddingPx)
        val rightNeighbor = calculateWallpaperCarouselCardTransform(-1f, cardWidthPx, paddingPx)
        val leftNeighbor = calculateWallpaperCarouselCardTransform(1f, cardWidthPx, paddingPx)
        val farNeighbor = calculateWallpaperCarouselCardTransform(-2f, cardWidthPx, paddingPx)

        // Selected card: centered, sharp, full scale, no dim, highest zIndex
        assertEquals(0f, center.translationX, 0.01f)
        assertEquals(1f, center.scale, 0.001f)
        assertEquals(0f, center.blurDp, 0.001f)
        assertEquals(0f, center.dimAlpha, 0.001f)
        assertTrue(center.zIndex > rightNeighbor.zIndex)
        assertTrue(rightNeighbor.zIndex > farNeighbor.zIndex)

        // Immediate neighbors: blurred, dimmed, scaled down, symmetrical
        assertTrue(rightNeighbor.blurDp > 0f)
        assertEquals(rightNeighbor.blurDp, leftNeighbor.blurDp, 0.001f)
        assertTrue(rightNeighbor.dimAlpha > 0f)
        assertTrue(rightNeighbor.scale < 1f)
        assertEquals(rightNeighbor.scale, leftNeighbor.scale, 0.001f)
        assertEquals(-rightNeighbor.translationX, leftNeighbor.translationX, 0.01f)

        // Verify genuine overlap: right neighbor's inner edge lies behind center card, outer edge peeks beyond it
        val rightNeighborVisualCenter = cardWidthPx + rightNeighbor.translationX
        val rightNeighborHalfWidth = (cardWidthPx * rightNeighbor.scale) / 2f
        val rightNeighborInnerEdge = rightNeighborVisualCenter - rightNeighborHalfWidth
        val rightNeighborOuterEdge = rightNeighborVisualCenter + rightNeighborHalfWidth
        val centerHalfWidth = cardWidthPx / 2f

        assertTrue("Inner edge should tuck behind center card", rightNeighborInnerEdge < centerHalfWidth)
        assertTrue("Outer edge should peek out beyond center card", rightNeighborOuterEdge > centerHalfWidth)
        assertTrue("Outer edge must stay within viewport padding", rightNeighborOuterEdge <= centerHalfWidth + paddingPx)

        // Further cards: progressively more blurred, smaller, darker
        assertTrue(farNeighbor.blurDp > rightNeighbor.blurDp)
        assertTrue(farNeighbor.scale < rightNeighbor.scale)
        assertTrue(farNeighbor.dimAlpha > rightNeighbor.dimAlpha)
    }
}
