package com.gesuling.zink.ui.wallpapers

import android.app.Activity
import android.app.WallpaperManager
import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.gesuling.zink.ui.components.ZinkImageLoader
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerSnapDistance
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Wallpaper
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import com.gesuling.zink.R
import com.gesuling.zink.ui.anim.glowingBorderOnPress
import com.gesuling.zink.ui.anim.pressScale
import com.gesuling.zink.ui.settings.SingleToastManager
import com.gesuling.zink.ui.theme.LocalZinkColors
import com.gesuling.zink.ui.components.ZinkPageHeader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.lang.System
import java.util.HashSet
import kotlin.Pair
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

private val Silver = Color(0xFFE0E0E0)
private val Muted = Color(0xFF888888)

enum class WallpaperDownloadQuality(val label: String, val maxWidth: Int?, val maxHeight: Int?) {
    ORIGINAL("4K Original", null, null),
    FHD_1080P("1080p FHD", 1080, 1920)
}

object WallpaperQualityPreferences {
    private const val PREFS = "zink_wallpaper_prefs"
    private const val KEY_DOWNLOAD_QUALITY = "download_quality"

    fun get(context: Context): WallpaperDownloadQuality {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_DOWNLOAD_QUALITY, WallpaperDownloadQuality.ORIGINAL.name)
        return try {
            WallpaperDownloadQuality.valueOf(raw ?: WallpaperDownloadQuality.ORIGINAL.name)
        } catch (_: Exception) {
            WallpaperDownloadQuality.ORIGINAL
        }
    }

    fun set(context: Context, quality: WallpaperDownloadQuality) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_DOWNLOAD_QUALITY, quality.name)
            .apply()
    }
}

object WallpaperBitmapCache {
    private val memoryCache = android.util.LruCache<Int, Bitmap>(12)

    fun get(resId: Int): Bitmap? = memoryCache.get(resId)

    fun put(resId: Int, bitmap: Bitmap) {
        memoryCache.put(resId, bitmap)
    }

    fun clear(): Long {
        var clearedBytes = 0L
        val snapshot = memoryCache.snapshot()
        for (entry in snapshot.entries) {
            val bitmap = entry.value
            if (bitmap != null && !bitmap.isRecycled) {
                clearedBytes += bitmap.byteCount.toLong()
            }
        }
        memoryCache.evictAll()
        return clearedBytes
    }
}

fun wallpaperDownloadDimensions(width: Int, height: Int, quality: WallpaperDownloadQuality): Pair<Int, Int> {
    if (width <= 0 || height <= 0) throw java.lang.IllegalArgumentException("Invalid dimensions")
    if (quality == WallpaperDownloadQuality.ORIGINAL) return Pair(width, height)

    val targetMaxW = quality.maxWidth ?: width
    val targetMaxH = quality.maxHeight ?: height
    val isLandscape = width > height
    val boundW = if (isLandscape) targetMaxH else targetMaxW
    val boundH = if (isLandscape) targetMaxW else targetMaxH

    if (width <= boundW && height <= boundH) return Pair(width, height)

    val scale = Math.min(boundW.toFloat() / width, boundH.toFloat() / height)
    val finalW = (width * scale).roundToInt().coerceAtLeast(1)
    val finalH = (height * scale).roundToInt().coerceAtLeast(1)
    return Pair(finalW, finalH)
}

data class RestoredWallpaperFavorites(val availableIds: Set<Int>, val unavailableIds: Set<String>)

fun restoreWallpaperFavoriteIds(storedIds: Set<String>?, availableIds: Set<Int>): RestoredWallpaperFavorites {
    if (storedIds == null) return RestoredWallpaperFavorites(emptySet(), emptySet())
    val available = mutableSetOf<Int>()
    val unavailable = mutableSetOf<String>()
    for (idStr in storedIds) {
        val intId = idStr.toIntOrNull()
        if (intId != null && intId in availableIds) {
            available.add(intId)
        } else {
            unavailable.add(idStr)
        }
    }
    return RestoredWallpaperFavorites(available, unavailable)
}

fun String.toIntOrNull(): Int? {
    return try {
        Integer.parseInt(this)
    } catch (_: Exception) {
        null
    }
}

fun encodeWallpaperFavoriteIds(availableIds: Set<Int>, unavailableIds: Set<String>): Set<String> {
    val result = HashSet<String>()
    for (id in availableIds) result.add(id.toString())
    result.addAll(unavailableIds)
    return result
}

const val DEFAULT_HEADER_ARTWORK_ID = "Frieren"

fun resolveHeaderArtworkId(savedId: String?): String {
    if (savedId == null || savedId.length == 0) return DEFAULT_HEADER_ARTWORK_ID
    val trimmed = savedId.trim()
    val valid = listOf("Frieren", "Obsidian", "Nocturne")
    return if (trimmed in valid) trimmed else DEFAULT_HEADER_ARTWORK_ID
}

fun decodeWallpaperBitmap(context: Context, wallpaper: WallpaperItem): Bitmap? {
    // 1. Try local persistent internal storage
    val localBitmap = WallpaperStorageManager.decodeLocalFullResBitmap(context, wallpaper.id)
    if (localBitmap != null) {
        ZinkLog.d("ZinkDecode", "Decoded local full-res bitmap for wallpaper ${wallpaper.id}")
        return localBitmap
    }

    // 2. Try Coil ImageLoader for remote URL
    if (wallpaper.fullUrl.length > 0) {
        try {
            ZinkLog.d("ZinkDecode", "Downloading/decoding full-res URL for wallpaper ${wallpaper.id}: ${wallpaper.fullUrl}")
            val loader = ZinkImageLoader.get(context)
            val request = ImageRequest.Builder(context)
                .data(wallpaper.fullUrl)
                .allowHardware(false)
                .build()
            val result = kotlinx.coroutines.runBlocking { loader.execute(request) }
            val drawable = (result as? coil.request.SuccessResult)?.drawable
            if (drawable is BitmapDrawable) {
                val bitmap = drawable.bitmap
                kotlinx.coroutines.runBlocking {
                    WallpaperStorageManager.saveFullResLocally(context, wallpaper.id, bitmap)
                }
                ZinkLog.d("ZinkDecode", "Successfully decoded and saved full-res bitmap for wallpaper ${wallpaper.id}")
                return bitmap
            }
        } catch (e: Exception) {
            ZinkLog.e("ZinkDecode", "Failed to decode remote full-res image for wallpaper ${wallpaper.id}: ${e.localizedMessage}", e)
        }
    }

    // 3. Fallback to bundled resource if present
    if (wallpaper.fullResId != 0) {
        try {
            val options = BitmapFactory.Options().apply {
                inScaled = false
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = BitmapFactory.decodeResource(context.resources, wallpaper.fullResId, options)
            if (decoded != null) {
                kotlinx.coroutines.runBlocking {
                    WallpaperStorageManager.saveFullResLocally(context, wallpaper.id, decoded)
                }
                return decoded
            }
        } catch (_: Exception) {}
    }

    return null
}

fun decodeWallpaperForDownload(
    context: Context,
    wallpaper: WallpaperItem,
    quality: WallpaperDownloadQuality
): Bitmap? {
    val rawBitmap = decodeWallpaperBitmap(context, wallpaper) ?: return null
    val w = rawBitmap.width
    val h = rawBitmap.height
    val (scaledW, scaledH) = wallpaperDownloadDimensions(w, h, quality)

    if (quality == WallpaperDownloadQuality.ORIGINAL) {
        return rawBitmap.copy(Bitmap.Config.ARGB_8888, true)
    }

    return Bitmap.createScaledBitmap(rawBitmap, scaledW, scaledH, true)
}

fun decodeWallpaperForDownload(context: Context, resId: Int, quality: WallpaperDownloadQuality): Bitmap? {
    val sample = sampleWallpapers.find { it.fullResId == resId }
    if (sample != null) return decodeWallpaperForDownload(context, sample, quality)

    val (w, h) = run {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeResource(context.resources, resId, options)
        Pair(options.outWidth, options.outHeight)
    }
    val (scaledW, scaledH) = wallpaperDownloadDimensions(w, h, quality)

    if (quality == WallpaperDownloadQuality.ORIGINAL) {
        val options = BitmapFactory.Options().apply {
            inScaled = false
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeResource(context.resources, resId, options)
    }

    val srcW = w
    val srcH = h
    if (srcW <= 0 || srcH <= 0) return null

    val targetMaxW = quality.maxWidth ?: srcW
    val targetMaxH = quality.maxHeight ?: srcH

    var sampleSize = 1
    while ((srcW / sampleSize) > targetMaxW * 1.5 || (srcH / sampleSize) > targetMaxH * 1.5) {
        sampleSize *= 2
    }

    val decodeOptions = BitmapFactory.Options().apply {
        inSampleSize = sampleSize
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }

    val sampledBitmap = BitmapFactory.decodeResource(context.resources, resId, decodeOptions) ?: return null
    val currentW = sampledBitmap.width
    val currentH = sampledBitmap.height

    if (currentW <= scaledW && currentH <= scaledH) {
        return sampledBitmap
    }

    val scaledBitmap = Bitmap.createScaledBitmap(sampledBitmap, scaledW, scaledH, true)
    if (scaledBitmap != sampledBitmap) {
        sampledBitmap.recycle()
    }
    return scaledBitmap
}

enum class WallpaperFitMode {
    FIT, ORIGINAL, FILL
}

enum class WallpaperTarget {
    HOME, LOCK, BOTH
}

data class WallpaperItem(
    val id: Int,
    val fullResId: Int = 0,
    val thumbResId: Int = 0,
    val name: String = "",
    val thumbUrl: String = "",
    val fullUrl: String = ""
)

internal fun filterWallpaperItems(
    wallpapers: List<WallpaperItem>,
    favoriteIds: Set<Int>,
    favoritesOnly: Boolean
): List<WallpaperItem> =
    if (favoritesOnly) wallpapers.filter { it.id in favoriteIds } else wallpapers

val sampleWallpapers = listOf(
    WallpaperItem(1, name = "Dark Astronaut", thumbUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/thumbs/thumb_zink_wallpaper_1.jpg", fullUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/full/zink_wallpaper_1.jpeg"),
    WallpaperItem(2, name = "Cat Hiding Dark Eye", thumbUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/thumbs/thumb_zink_wallpaper_2.jpg", fullUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/full/zink_wallpaper_2.jpeg"),
    WallpaperItem(3, name = "Milky Way Galaxy", thumbUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/thumbs/thumb_zink_wallpaper_3.jpg", fullUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/full/zink_wallpaper_3.jpeg"),
    WallpaperItem(4, name = "Lunar Moon Crater", thumbUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/thumbs/thumb_zink_wallpaper_4.jpg", fullUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/full/zink_wallpaper_4.jpeg"),
    WallpaperItem(5, name = "Black Panther", thumbUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/thumbs/thumb_zink_wallpaper_5.jpg", fullUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/full/zink_wallpaper_5.jpeg"),
    WallpaperItem(6, name = "Desert Night Cactus", thumbUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/thumbs/thumb_zink_wallpaper_6.jpg", fullUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/full/zink_wallpaper_6.jpeg"),
    WallpaperItem(7, name = "Ocean Wave Night", thumbUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/thumbs/thumb_zink_wallpaper_7.jpg", fullUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/full/zink_wallpaper_7.jpeg"),
    WallpaperItem(8, name = "Dark Hooded Figure", thumbUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/thumbs/thumb_zink_wallpaper_8.jpg", fullUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/full/zink_wallpaper_8.jpeg"),
    WallpaperItem(9, name = "Black Cat Eyes", thumbUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/thumbs/thumb_zink_wallpaper_9.jpg", fullUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/full/zink_wallpaper_9.jpeg"),
    WallpaperItem(10, name = "Colorful Coral Reef", thumbUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/thumbs/thumb_zink_wallpaper_10.jpg", fullUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/full/zink_wallpaper_10.jpeg"),
    WallpaperItem(11, name = "Dark Cave Explorer", thumbUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/thumbs/thumb_zink_wallpaper_11.jpg", fullUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/full/zink_wallpaper_11.jpg"),
    WallpaperItem(12, name = "Forest Light Beams", thumbUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/thumbs/thumb_zink_wallpaper_12.jpg", fullUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/full/zink_wallpaper_12.jpg"),
    WallpaperItem(13, name = "Floating Island", thumbUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/thumbs/thumb_zink_wallpaper_13.jpg", fullUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/full/zink_wallpaper_13.jpeg"),
    WallpaperItem(14, name = "Aurora Gradient Sky", thumbUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/thumbs/thumb_zink_wallpaper_14.jpg", fullUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/full/zink_wallpaper_14.jpeg"),
    WallpaperItem(15, name = "Golden Eiffel Tower", thumbUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/thumbs/thumb_zink_wallpaper_15.jpg", fullUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/full/zink_wallpaper_15.jpeg"),
    WallpaperItem(16, name = "Night Mountain Road", thumbUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/thumbs/thumb_zink_wallpaper_16.jpg", fullUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/full/zink_wallpaper_16.jpeg"),
    WallpaperItem(17, name = "Snowy Mountain Night", thumbUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/thumbs/thumb_zink_wallpaper_17.jpg", fullUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/full/zink_wallpaper_17.jpeg"),
    WallpaperItem(18, name = "Orange Sports Car", thumbUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/thumbs/thumb_zink_wallpaper_18.jpg", fullUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/full/zink_wallpaper_18.jpeg"),
    WallpaperItem(19, name = "Dark Line Abstract", thumbUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/thumbs/thumb_zink_wallpaper_19.jpg", fullUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/full/zink_wallpaper_19.jpeg"),
    WallpaperItem(22, name = "Keyboard RGB Glow", thumbUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/thumbs/thumb_zink_wallpaper_22.jpg", fullUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/full/zink_wallpaper_22.jpeg"),
    WallpaperItem(23, name = "Sunflower Dark", thumbUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/thumbs/thumb_zink_wallpaper_23.jpg", fullUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/full/zink_wallpaper_23.jpeg"),
    WallpaperItem(24, name = "Deer Night Forest", thumbUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/thumbs/thumb_zink_wallpaper_24.jpg", fullUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/full/zink_wallpaper_24.jpeg"),
    WallpaperItem(25, name = "Potted Flowers", thumbUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/thumbs/thumb_zink_wallpaper_25.jpg", fullUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/full/zink_wallpaper_25.jpeg"),
    WallpaperItem(26, name = "Earth From Space Dark", thumbUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/thumbs/thumb_zink_wallpaper_26.jpg", fullUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/full/zink_wallpaper_26.jpeg"),
    WallpaperItem(27, name = "Earth From Space Blue", thumbUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/thumbs/thumb_zink_wallpaper_27.jpg", fullUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/full/zink_wallpaper_27.jpeg"),
    WallpaperItem(28, name = "Green Leaf Drops", thumbUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/thumbs/thumb_zink_wallpaper_28.jpg", fullUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/full/zink_wallpaper_28.jpeg"),
    WallpaperItem(29, name = "Mario Piranha Plant", thumbUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/thumbs/thumb_zink_wallpaper_29.jpg", fullUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/full/zink_wallpaper_29.jpeg"),
    WallpaperItem(30, name = "Monochrome Mountain Range", thumbUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/thumbs/thumb_zink_wallpaper_30.jpg", fullUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/full/zink_wallpaper_30.jpg"),
    WallpaperItem(31, name = "Retro Aperture Landscape", thumbUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/thumbs/thumb_zink_wallpaper_31.jpg", fullUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/full/zink_wallpaper_31.jpg"),
    WallpaperItem(32, name = "Swimming Cat", thumbUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/thumbs/thumb_zink_wallpaper_32.jpg", fullUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/full/zink_wallpaper_32.jpg"),
    WallpaperItem(33, name = "Star Destroyer XWing", thumbUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/thumbs/thumb_zink_wallpaper_33.jpg", fullUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/full/zink_wallpaper_33.jpg"),
    WallpaperItem(34, name = "Spiderman City", thumbUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/thumbs/thumb_zink_wallpaper_34.jpg", fullUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/full/zink_wallpaper_34.jpg"),
    WallpaperItem(35, name = "Retro Gameboy", thumbUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/thumbs/thumb_zink_wallpaper_35.jpg", fullUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/full/zink_wallpaper_35.webp"),
    WallpaperItem(36, name = "Colored Pencils", thumbUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/thumbs/thumb_zink_wallpaper_36.jpg", fullUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/full/zink_wallpaper_36.webp"),
    WallpaperItem(37, name = "Cherry Blossom", thumbUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/thumbs/thumb_zink_wallpaper_37.jpg", fullUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/full/zink_wallpaper_37.webp"),
    WallpaperItem(38, name = "Red Corvette", thumbUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/thumbs/thumb_zink_wallpaper_38.jpg", fullUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/full/zink_wallpaper_38.webp"),
    WallpaperItem(39, name = "Blue Skyscraper", thumbUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/thumbs/thumb_zink_wallpaper_39.jpg", fullUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/full/zink_wallpaper_39.webp"),
    WallpaperItem(40, name = "Nothing Schematic", thumbUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/thumbs/thumb_zink_wallpaper_40.jpg", fullUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/full/zink_wallpaper_40.png"),
    WallpaperItem(41, name = "Geometric Noise", thumbUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/thumbs/thumb_zink_wallpaper_41.jpg", fullUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/full/zink_wallpaper_41.jpg"),
    WallpaperItem(42, name = "Nothing Tech Glyph", thumbUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/thumbs/thumb_zink_wallpaper_42.jpg", fullUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/full/zink_wallpaper_42.jpg"),
    WallpaperItem(43, name = "White Calla Lily", thumbUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/thumbs/thumb_zink_wallpaper_43.jpg", fullUrl = "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers/full/zink_wallpaper_43.jpg")
)

object WallpapersStateManager {
    private const val PREFS_NAME = "zink_wallpaper_favorites"
    private const val KEY_SHOW_FAVORITES_ONLY = "show_favorites_only"

    var showFavoritesOnly by mutableStateOf(false)

    fun restore(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        showFavoritesOnly = prefs.getBoolean(KEY_SHOW_FAVORITES_ONLY, false)
    }

    fun setShowFavoritesOnly(context: Context, show: Boolean) {
        showFavoritesOnly = show
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_SHOW_FAVORITES_ONLY, show)
            .apply()
    }

    fun resetForTesting() {
        showFavoritesOnly = false
    }
}

object FavouritesManager {
    private const val PREFS_NAME = "zink_wallpaper_favourites"
    private const val KEY_FAVOURITES = "favourite_ids"

    private val favouriteIds = mutableStateSetOf<Int>()
    val favoritedIds: Set<Int> get() = favouriteIds

    fun restore(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val rawSet = prefs.getStringSet(KEY_FAVOURITES, emptySet()) ?: emptySet()
        favouriteIds.clear()
        rawSet.mapNotNullTo(favouriteIds) { it.toIntOrNull() }
    }

    fun isFavorite(id: Int): Boolean = favouriteIds.contains(id)

    fun toggleFavorite(context: Context, id: Int, availableIds: Set<Int>) {
        if (favouriteIds.contains(id)) {
            favouriteIds.remove(id)
        } else {
            favouriteIds.add(id)
        }
        val validFavorites = favouriteIds.intersect(availableIds)
        val stringSet = validFavorites.mapTo(HashSet()) { it.toString() }

        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putStringSet(KEY_FAVOURITES, stringSet)
            .apply()
    }

    fun getFavoritesList(allWallpapers: List<WallpaperItem>): List<WallpaperItem> {
        return allWallpapers.filter { favouriteIds.contains(it.id) }
    }
}

fun renderCustomWallpaperBitmap(
    context: Context,
    wallpaper: WallpaperItem,
    scale: Float,
    panOffset: Offset,
    mode: WallpaperFitMode,
    targetWidth: Int,
    targetHeight: Int,
    screenWidth: Int = targetWidth,
    screenHeight: Int = targetHeight
): Bitmap {
    val cached = WallpaperBitmapCache.get(wallpaper.id)
    val srcBitmap = if (cached != null && !cached.isRecycled) {
        cached
    } else {
        val decoded = decodeWallpaperBitmap(context, wallpaper)
            ?: throw IllegalStateException("Failed to decode wallpaper bitmap")
        WallpaperBitmapCache.put(wallpaper.id, decoded)
        decoded
    }

    val srcW = srcBitmap.width.toFloat()
    val srcH = srcBitmap.height.toFloat()
    val screenW = screenWidth.toFloat()
    val screenH = screenHeight.toFloat()
    val dstW = targetWidth.toFloat()
    val dstH = targetHeight.toFloat()

    val fillScale = Math.max(dstW / srcW, dstH / srcH)

    val baseScale = when (mode) {
        WallpaperFitMode.FIT -> Math.min(screenW / srcW, screenH / srcH)
        WallpaperFitMode.FILL -> fillScale
        WallpaperFitMode.ORIGINAL -> 1.0f
    }

    val totalScale = if (mode == WallpaperFitMode.FILL) {
        Math.max(baseScale * scale, fillScale)
    } else {
        baseScale * scale
    }

    val scaledW = srcW * totalScale
    val scaledH = srcH * totalScale

    val baseCenterX = dstW / 2f
    val baseCenterY = dstH / 2f

    val desiredLeft = (baseCenterX - scaledW / 2f) + panOffset.x
    val desiredTop = (baseCenterY - scaledH / 2f) + panOffset.y

    val drawLeft = if (mode == WallpaperFitMode.FILL) {
        desiredLeft.coerceIn(dstW - scaledW, 0f)
    } else {
        desiredLeft
    }

    val drawTop = if (mode == WallpaperFitMode.FILL) {
        desiredTop.coerceIn(dstH - scaledH, 0f)
    } else {
        desiredTop
    }

    val outputBitmap = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(outputBitmap)
    canvas.drawColor(android.graphics.Color.BLACK)

    val matrix = Matrix()
    matrix.postScale(totalScale, totalScale)
    matrix.postTranslate(drawLeft, drawTop)

    val paint = Paint().apply {
        isAntiAlias = true
        isFilterBitmap = true
    }

    canvas.drawBitmap(srcBitmap, matrix, paint)
    return outputBitmap
}

fun renderCustomWallpaperBitmap(
    context: Context,
    resId: Int,
    scale: Float,
    panOffset: Offset,
    mode: WallpaperFitMode,
    targetWidth: Int,
    targetHeight: Int,
    screenWidth: Int = targetWidth,
    screenHeight: Int = targetHeight
): Bitmap {
    val cached = WallpaperBitmapCache.get(resId)
    val srcBitmap = if (cached != null && !cached.isRecycled) {
        cached
    } else {
        val options = BitmapFactory.Options().apply {
            inScaled = false
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeResource(context.resources, resId, options)
            ?: throw IllegalStateException("Failed to decode wallpaper resource")
        WallpaperBitmapCache.put(resId, decoded)
        decoded
    }

    val srcW = srcBitmap.width.toFloat()
    val srcH = srcBitmap.height.toFloat()
    val screenW = screenWidth.toFloat()
    val screenH = screenHeight.toFloat()
    val dstW = targetWidth.toFloat()
    val dstH = targetHeight.toFloat()

    val fillScale = Math.max(dstW / srcW, dstH / srcH)

    val baseScale = when (mode) {
        WallpaperFitMode.FIT -> Math.min(screenW / srcW, screenH / srcH)
        WallpaperFitMode.FILL -> fillScale
        WallpaperFitMode.ORIGINAL -> 1.0f
    }

    val totalScale = if (mode == WallpaperFitMode.FILL) {
        Math.max(baseScale * scale, fillScale)
    } else {
        baseScale * scale
    }

    val scaledW = srcW * totalScale
    val scaledH = srcH * totalScale

    val baseCenterX = dstW / 2f
    val baseCenterY = dstH / 2f

    val desiredLeft = (baseCenterX - scaledW / 2f) + panOffset.x
    val desiredTop = (baseCenterY - scaledH / 2f) + panOffset.y

    val drawLeft = if (mode == WallpaperFitMode.FILL) {
        desiredLeft.coerceIn(dstW - scaledW, 0f)
    } else {
        desiredLeft
    }

    val drawTop = if (mode == WallpaperFitMode.FILL) {
        desiredTop.coerceIn(dstH - scaledH, 0f)
    } else {
        desiredTop
    }

    val outputBitmap = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(outputBitmap)
    canvas.drawColor(android.graphics.Color.BLACK)

    val matrix = Matrix()
    matrix.postScale(totalScale, totalScale)
    matrix.postTranslate(drawLeft, drawTop)

    val paint = Paint().apply {
        isAntiAlias = true
        isFilterBitmap = true
    }

    canvas.drawBitmap(srcBitmap, matrix, paint)
    return outputBitmap
}

internal data class WallpaperCarouselDimensions(
    val cardWidth: Dp,
    val cardHeight: Dp,
    val horizontalContentPadding: Dp
)

internal fun calculateWallpaperCarouselDimensions(
    availableWidth: Dp,
    availableHeight: Dp
): WallpaperCarouselDimensions {
    val safeWidth = availableWidth.value.coerceAtLeast(0f)
    val safeHeight = availableHeight.value.coerceAtLeast(0f)

    val portraitAspectRatio = 9f / 16f
    val verticalBuffer = (safeHeight * 0.08f).coerceIn(8f, 24f)
    val maxCardHeight = (safeHeight - verticalBuffer * 2f).coerceAtLeast(0f)

    val maxCardWidthByRatio = safeWidth * 0.68f
    val maxCardWidthByPeek = (safeWidth - 88f).coerceAtLeast(safeWidth * 0.55f)
    val maxCardWidth = minOf(maxCardWidthByRatio, maxCardWidthByPeek).coerceAtLeast(0f)

    val widthFromMaxHeight = maxCardHeight * portraitAspectRatio
    val cardWidth = minOf(widthFromMaxHeight, maxCardWidth)
    val cardHeight = (cardWidth / portraitAspectRatio).coerceAtMost(maxCardHeight)
    val horizontalPadding = ((safeWidth - cardWidth) / 2f).coerceAtLeast(0f)

    return WallpaperCarouselDimensions(
        cardWidth = cardWidth.dp,
        cardHeight = cardHeight.dp,
        horizontalContentPadding = horizontalPadding.dp
    )
}

internal data class WallpaperCarouselTabPosition(
    val selectedWallpaperId: Int? = null,
    val index: Int = 0
)

internal object WallpaperCarouselSessionState {
    private var allWallpapersPosition = WallpaperCarouselTabPosition()
    private var favouritesPosition = WallpaperCarouselTabPosition()

    fun getPosition(favoritesOnly: Boolean): WallpaperCarouselTabPosition =
        if (favoritesOnly) favouritesPosition else allWallpapersPosition

    fun resolveIndex(
        favoritesOnly: Boolean,
        wallpapers: List<WallpaperItem>
    ): Int {
        if (wallpapers.isEmpty()) return 0
        val saved = getPosition(favoritesOnly)
        val savedId = saved.selectedWallpaperId
        if (savedId != null) {
            val matchedIndex = wallpapers.indexOfFirst { it.id == savedId }
            if (matchedIndex >= 0) return matchedIndex
        }
        return saved.index.coerceIn(0, wallpapers.lastIndex)
    }

    fun updatePosition(
        favoritesOnly: Boolean,
        wallpaperId: Int,
        index: Int
    ) {
        val next = WallpaperCarouselTabPosition(
            selectedWallpaperId = wallpaperId,
            index = index.coerceAtLeast(0)
        )
        if (favoritesOnly) {
            favouritesPosition = next
        } else {
            allWallpapersPosition = next
        }
    }

    fun resetForTesting() {
        allWallpapersPosition = WallpaperCarouselTabPosition()
        favouritesPosition = WallpaperCarouselTabPosition()
    }
}

internal data class WallpaperCarouselCardTransform(
    val translationX: Float,
    val scale: Float,
    val alpha: Float,
    val blurDp: Float,
    val dimAlpha: Float,
    val shadowElevationDp: Float,
    val zIndex: Float
)

internal fun calculateWallpaperCarouselCardTransform(
    pageOffset: Float,
    cardWidthPx: Float,
    horizontalContentPaddingPx: Float
): WallpaperCarouselCardTransform {
    val absOffset = abs(pageOffset)

    val scale = when {
        absOffset <= 1f -> lerp(1.0f, 0.88f, absOffset)
        absOffset <= 2f -> lerp(0.88f, 0.77f, absOffset - 1f)
        else -> lerp(0.77f, 0.68f, (absOffset - 2f).coerceIn(0f, 1f))
    }

    val blurDp = when {
        absOffset <= 0.02f -> 0f
        absOffset <= 1f -> lerp(0f, 10f, ((absOffset - 0.02f) / 0.98f).coerceIn(0f, 1f))
        absOffset <= 2f -> lerp(10f, 18f, absOffset - 1f)
        else -> lerp(18f, 22f, (absOffset - 2f).coerceIn(0f, 1f))
    }

    val dimAlpha = when {
        absOffset <= 0.02f -> 0f
        absOffset <= 1f -> lerp(0f, 0.36f, ((absOffset - 0.02f) / 0.98f).coerceIn(0f, 1f))
        absOffset <= 2f -> lerp(0.36f, 0.58f, absOffset - 1f)
        else -> lerp(0.58f, 0.72f, (absOffset - 2f).coerceIn(0f, 1f))
    }

    val alpha = when {
        absOffset <= 2f -> 1f
        else -> lerp(1f, 0f, ((absOffset - 2f) / 0.65f).coerceIn(0f, 1f))
    }

    val shadowElevationDp = when {
        absOffset <= 1f -> lerp(24f, 10f, absOffset)
        absOffset <= 2f -> lerp(10f, 4f, absOffset - 1f)
        else -> 0f
    }

    val maxPeek1 = (horizontalContentPaddingPx * 0.54f).coerceAtLeast(0f)
    val peek1 = minOf(cardWidthPx * 0.12f, maxPeek1)
    val maxPeek2 = (horizontalContentPaddingPx - peek1).coerceAtLeast(0f)
    val peek2 = minOf(peek1 * 0.60f, maxPeek2 * 0.72f)

    val centerOffset1 = cardWidthPx * (1f - 0.88f) / 2f + peek1
    val centerOffset2 = cardWidthPx * (1f - 0.77f) / 2f + peek1 + peek2

    val desiredDistanceFromCenter = when {
        absOffset <= 1f -> lerp(0f, centerOffset1, absOffset)
        absOffset <= 2f -> lerp(centerOffset1, centerOffset2, absOffset - 1f)
        else -> centerOffset2
    }

    val direction = if (pageOffset == 0f) 0f else -sign(pageOffset)
    val desiredCenter = direction * desiredDistanceFromCenter
    val layoutCenter = -pageOffset * cardWidthPx
    val translationX = desiredCenter - layoutCenter

    val zIndex = 10f - absOffset

    return WallpaperCarouselCardTransform(
        translationX = translationX,
        scale = scale,
        alpha = alpha,
        blurDp = blurDp,
        dimAlpha = dimAlpha,
        shadowElevationDp = shadowElevationDp,
        zIndex = zIndex
    )
}

@Composable
private fun LayeredWallpaperCard(
    wallpaper: WallpaperItem,
    cardWidth: Dp,
    cardHeight: Dp,
    cardWidthPx: Float,
    horizontalPaddingPx: Float,
    cardBackgroundColor: Color,
    pageOffsetProvider: () -> Float,
    onClick: () -> Unit
) {
    val cardShape = RoundedCornerShape(26.dp)
    var lastBlurPxInt by remember { mutableIntStateOf(-1) }
    var cachedBlurEffect by remember { mutableStateOf<BlurEffect?>(null) }

    Card(
        modifier = Modifier
            .graphicsLayer {
                val transform = calculateWallpaperCarouselCardTransform(
                    pageOffset = pageOffsetProvider(),
                    cardWidthPx = cardWidthPx,
                    horizontalContentPaddingPx = horizontalPaddingPx
                )
                translationX = transform.translationX
                scaleX = transform.scale
                scaleY = transform.scale
                alpha = transform.alpha
                shadowElevation = transform.shadowElevationDp * density
                shape = cardShape
                clip = true
                ambientShadowColor = Color.Black
                spotShadowColor = Color.Black
            }
            .size(width = cardWidth, height = cardHeight)
            .clip(cardShape)
            .border(1.dp, Color.White.copy(alpha = 0.18f), cardShape)
            .pressScale(onClick = onClick),
        shape = cardShape,
        colors = CardDefaults.cardColors(containerColor = cardBackgroundColor)
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            val context = LocalContext.current
            val thumbModel = remember(wallpaper.id, wallpaper.thumbUrl, wallpaper.thumbResId) {
                ZinkLog.d("ZinkCard", "Loading thumbnail for wallpaper ${wallpaper.id}: ${if (wallpaper.thumbUrl.length > 0) wallpaper.thumbUrl else wallpaper.thumbResId}")
                ImageRequest.Builder(context)
                    .data(if (wallpaper.thumbUrl.length > 0) wallpaper.thumbUrl else wallpaper.thumbResId)
                    .crossfade(true)
                    .listener(
                        onSuccess = { _, _ -> ZinkLog.d("ZinkCard", "Thumbnail loaded successfully for wallpaper ${wallpaper.id}") },
                        onError = { _, t -> ZinkLog.e("ZinkCard", "Thumbnail failed for wallpaper ${wallpaper.id}: ${t.throwable.message}") }
                    )
                    .build()
            }

            AsyncImage(
                model = thumbModel,
                contentDescription = if (wallpaper.name.length > 0) wallpaper.name else null,
                contentScale = ContentScale.Crop,
                error = if (wallpaper.thumbResId != 0) painterResource(wallpaper.thumbResId) else null,
                placeholder = if (wallpaper.thumbResId != 0) painterResource(wallpaper.thumbResId) else null,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val absOffset = abs(pageOffsetProvider())
                        val blurDp = when {
                            absOffset <= 0.02f -> 0f
                            absOffset <= 1f -> lerp(0f, 10f, ((absOffset - 0.02f) / 0.98f).coerceIn(0f, 1f))
                            absOffset <= 2f -> lerp(10f, 18f, absOffset - 1f)
                            else -> lerp(18f, 22f, (absOffset - 2f).coerceIn(0f, 1f))
                        }
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && blurDp > 0.25f) {
                            val blurPxInt = (blurDp * density).toInt()
                            if (blurPxInt != lastBlurPxInt) {
                                lastBlurPxInt = blurPxInt
                                cachedBlurEffect = BlurEffect(blurPxInt.toFloat(), blurPxInt.toFloat(), TileMode.Clamp)
                            }
                            renderEffect = cachedBlurEffect
                        } else {
                            if (lastBlurPxInt != 0) {
                                lastBlurPxInt = 0
                                cachedBlurEffect = null
                            }
                            renderEffect = null
                        }
                    }
            )

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawBehind {
                        val absOffset = abs(pageOffsetProvider())
                        val dimAlpha = when {
                            absOffset <= 0.02f -> 0f
                            absOffset <= 1f -> lerp(0f, 0.36f, ((absOffset - 0.02f) / 0.98f).coerceIn(0f, 1f))
                            absOffset <= 2f -> lerp(0.36f, 0.58f, absOffset - 1f)
                            else -> lerp(0.58f, 0.72f, (absOffset - 2f).coerceIn(0f, 1f))
                        }
                        if (dimAlpha > 0f) {
                            drawRect(Color.Black.copy(alpha = dimAlpha))
                        }
                    }
            )
        }
    }
}

@Composable
fun WallpapersScreen(
    onWallpaperClick: (WallpaperItem) -> Unit = {},
    onPreviewStateChange: (isPreviewOpen: Boolean) -> Unit = {}
) {
    val context = LocalContext.current
    val colors = LocalZinkColors.current

    var manifestState by remember { mutableStateOf<WallpaperManifestState>(WallpaperManifestState.Loading) }
    var refreshTrigger by remember { mutableIntStateOf(0) }

    LaunchedEffect(refreshTrigger) {
        WallpapersStateManager.restore(context)
        FavouritesManager.restore(context)
        manifestState = WallpaperRepository.fetchManifest(context)
    }

    val activeWallpapers = when (val state = manifestState) {
        is WallpaperManifestState.Success -> state.wallpapers
        is WallpaperManifestState.Error -> if (state.fallbackWallpapers.size > 0) state.fallbackWallpapers else sampleWallpapers
        is WallpaperManifestState.Loading -> WallpaperRepository.loadPersistedManifest(context) ?: WallpaperRepository.loadBundledManifest(context)
    }

    val showFavoritesOnly = WallpapersStateManager.showFavoritesOnly
    val visibleWallpapers = filterWallpaperItems(
        wallpapers = activeWallpapers,
        favoriteIds = FavouritesManager.favoritedIds,
        favoritesOnly = showFavoritesOnly
    )

    var selectedWallpaper by remember { mutableStateOf<WallpaperItem?>(null) }

    LaunchedEffect(selectedWallpaper) {
        onPreviewStateChange(selectedWallpaper != null)
    }

    DisposableEffect(Unit) {
        onDispose {
            onPreviewStateChange(false)
        }
    }
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = navBarBottom + 84.dp)
        ) {
            ZinkPageHeader(
                title = "WALLPAPERS",
                subtitleContent = {
                    Text(
                        text = if (showFavoritesOnly) {
                            "${visibleWallpapers.size} SAVED FAVOURITES"
                        } else {
                            "${sampleWallpapers.size} CURATED WALLPAPERS"
                        },
                        color = Muted,
                        fontSize = 10.sp,
                        letterSpacing = 2.sp
                    )
                },
                modifier = Modifier.padding(horizontal = 16.dp)
            )

            Spacer(Modifier.height(10.dp))

            // Two controls: All Wallpapers | Favourites (Animated segmented control)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .height(42.dp)
                    .clip(RoundedCornerShape(21.dp))
                    .background(colors.cardBackground)
                    .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(21.dp))
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                listOf(Pair("All Wallpapers", false), Pair("Favourites", true)).forEach { (label, favoritesOnly) ->
                    val isSelected = showFavoritesOnly == favoritesOnly
                    val bgColor by animateColorAsState(
                        targetValue = if (isSelected) Color(0xFF282830) else Color.Transparent,
                        animationSpec = tween(200, easing = FastOutSlowInEasing),
                        label = "tab_bg"
                    )
                    val textColor by animateColorAsState(
                        targetValue = if (isSelected) Color.White else Muted,
                        animationSpec = tween(200, easing = FastOutSlowInEasing),
                        label = "tab_text"
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(18.dp))
                            .background(bgColor)
                            .border(
                                width = 1.dp,
                                color = if (isSelected) Color.White.copy(alpha = 0.35f) else Color.Transparent,
                                shape = RoundedCornerShape(18.dp)
                            )
                            .pressScale {
                                WallpapersStateManager.setShowFavoritesOnly(context, favoritesOnly)
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            color = textColor,
                            fontSize = 13.sp,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            // Dynamically proportioned layered carousel centered between selector and bottom navigation
            if (visibleWallpapers.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (showFavoritesOnly) {
                            "No favourite wallpapers yet.\nTap any wallpaper to preview."
                        } else {
                            "No wallpapers found."
                        },
                        color = Muted,
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                }
            } else {
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    val dimensions = calculateWallpaperCarouselDimensions(
                        availableWidth = maxWidth,
                        availableHeight = maxHeight
                    )
                    val density = LocalDensity.current
                    val cardWidthPx = with(density) { dimensions.cardWidth.toPx() }
                    val horizontalPaddingPx = with(density) { dimensions.horizontalContentPadding.toPx() }
                    val scope = rememberCoroutineScope()

                    key(showFavoritesOnly) {
                        val initialIndex = remember(showFavoritesOnly) {
                            WallpaperCarouselSessionState.resolveIndex(showFavoritesOnly, visibleWallpapers)
                        }
                        val pagerState = rememberPagerState(
                            initialPage = initialIndex,
                            pageCount = { visibleWallpapers.size }
                        )
                        val currentVisibleWallpapers by rememberUpdatedState(visibleWallpapers)
                        val visibleIds = remember(visibleWallpapers) { visibleWallpapers.map { it.id } }

                        LaunchedEffect(pagerState, showFavoritesOnly) {
                            snapshotFlow { pagerState.currentPage }
                                .collect { page ->
                                    val item = currentVisibleWallpapers.getOrNull(page)
                                    if (item != null) {
                                        WallpaperCarouselSessionState.updatePosition(
                                            favoritesOnly = showFavoritesOnly,
                                            wallpaperId = item.id,
                                            index = page
                                        )
                                    }
                                }
                        }

                        LaunchedEffect(visibleIds, showFavoritesOnly) {
                            val targetIndex = WallpaperCarouselSessionState.resolveIndex(
                                favoritesOnly = showFavoritesOnly,
                                wallpapers = visibleWallpapers
                            )
                            if (pagerState.currentPage != targetIndex) {
                                pagerState.scrollToPage(targetIndex)
                            }
                            visibleWallpapers.getOrNull(targetIndex)?.let { item ->
                                WallpaperCarouselSessionState.updatePosition(
                                    favoritesOnly = showFavoritesOnly,
                                    wallpaperId = item.id,
                                    index = targetIndex
                                )
                            }
                        }

                        val flingBehavior = PagerDefaults.flingBehavior(
                            state = pagerState,
                            pagerSnapDistance = PagerSnapDistance.atMost(3),
                            snapAnimationSpec = spring(
                                stiffness = 600f,
                                dampingRatio = 0.85f
                            ),
                            snapPositionalThreshold = 0.3f
                        )

                        HorizontalPager(
                            state = pagerState,
                            contentPadding = PaddingValues(horizontal = dimensions.horizontalContentPadding),
                            pageSpacing = 0.dp,
                            beyondViewportPageCount = 2,
                            flingBehavior = flingBehavior,
                            verticalAlignment = Alignment.CenterVertically,
                            key = { index -> visibleWallpapers[index].id },
                            modifier = Modifier
                                .fillMaxWidth()
                                .fillMaxHeight()
                        ) { page ->
                            val wallpaper = visibleWallpapers[page]
                            val pageOffsetProvider = remember(pagerState, page) {
                                { (pagerState.currentPage - page) + pagerState.currentPageOffsetFraction }
                            }
                            val zIndex = remember(pagerState.currentPage, page) {
                                10f - abs(pagerState.currentPage - page)
                            }
                            val onCardClick = remember(wallpaper, pagerState, page) {
                                {
                                    val absOffset = abs(pageOffsetProvider())
                                    if (absOffset < 0.35f) {
                                        selectedWallpaper = wallpaper
                                        onWallpaperClick(wallpaper)
                                    } else {
                                        scope.launch { pagerState.animateScrollToPage(page) }
                                    }
                                    Unit
                                }
                            }

                            Box(
                                modifier = Modifier
                                    .zIndex(zIndex)
                                    .fillMaxWidth()
                                    .fillMaxHeight(),
                                contentAlignment = Alignment.Center
                            ) {
                                LayeredWallpaperCard(
                                    wallpaper = wallpaper,
                                    cardWidth = dimensions.cardWidth,
                                    cardHeight = dimensions.cardHeight,
                                    cardWidthPx = cardWidthPx,
                                    horizontalPaddingPx = horizontalPaddingPx,
                                    cardBackgroundColor = colors.cardBackground,
                                    pageOffsetProvider = pageOffsetProvider,
                                    onClick = onCardClick
                                )
                            }
                        }
                    }
                }
            }
        }

        selectedWallpaper?.let { item ->
            WallpaperDetailSheet(
                wallpaper = item,
                onDismiss = { selectedWallpaper = null }
            )
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is android.content.ContextWrapper -> this.baseContext.findActivity()
    else -> null
}

@Composable
fun WallpaperDetailSheet(
    wallpaper: WallpaperItem,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val configuration = LocalConfiguration.current
    val scope = rememberCoroutineScope()

    val toastManager = remember(context) { SingleToastManager(context) }
    DisposableEffect(Unit) {
        onDispose {
            toastManager.cancelActive()
        }
    }

    val screenWidthPx = configuration.screenWidthDp * density.density
    val screenHeightPx = configuration.screenHeightDp * density.density

    var zoomScale by remember { mutableFloatStateOf(1.0f) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }
    var previewMode by remember { mutableStateOf(WallpaperTarget.HOME) }
    var controlsVisible by remember { mutableStateOf(true) }

    LaunchedEffect(previewMode) {
        zoomScale = 1.0f
        panOffset = Offset.Zero
    }

    val activity = context.findActivity()
    val window = activity?.window
    val insetsController = remember(window) {
        window?.let { WindowCompat.getInsetsController(it, it.decorView) }
    }

    LaunchedEffect(insetsController) {
        insetsController?.let { controller ->
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    DisposableEffect(insetsController) {
        onDispose {
            insetsController?.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    var showApplyDialog by remember { mutableStateOf(false) }
    var isApplying by remember { mutableStateOf(false) }
    var isDownloading by remember { mutableStateOf(false) }

    var isAppeared by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        isAppeared = true
    }

    val previewScale by animateFloatAsState(
        targetValue = if (isAppeared) 1.0f else 0.92f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = Spring.DampingRatioLowBouncy),
        label = "preview_scale"
    )

    val previewAlpha by animateFloatAsState(
        targetValue = if (isAppeared) 1.0f else 0f,
        animationSpec = tween(250),
        label = "preview_alpha"
    )

    val controlsAlpha by animateFloatAsState(
        targetValue = if (controlsVisible && isAppeared) 1.0f else 0f,
        animationSpec = tween(250, easing = FastOutSlowInEasing),
        label = "controls_alpha"
    )

    val topBarOffset by animateDpAsState(
        targetValue = if (controlsVisible && isAppeared) 0.dp else (-120).dp,
        animationSpec = tween(250, easing = FastOutSlowInEasing),
        label = "top_bar_offset"
    )

    val bottomBarOffset by animateDpAsState(
        targetValue = if (controlsVisible && isAppeared) 0.dp else 150.dp,
        animationSpec = tween(250, easing = FastOutSlowInEasing),
        label = "bottom_bar_offset"
    )

    val favScale = remember { Animatable(1.0f) }
    val downloadScale = remember { Animatable(1.0f) }

    fun downloadWallpaper() {
        if (isDownloading) return
        isDownloading = true
        scope.launch {
            downloadScale.animateTo(1.25f, spring(stiffness = Spring.StiffnessHigh))
            downloadScale.animateTo(1.0f, spring(stiffness = Spring.StiffnessMedium))
        }

        val quality = WallpaperQualityPreferences.get(context)
        scope.launch(Dispatchers.IO) {
            var success = false
            var errorMsg = ""
            try {
                val bitmap = decodeWallpaperForDownload(context, wallpaper, quality)
                    ?: throw IllegalStateException("Unable to decode wallpaper")
                try {
                    val filename = "Zink_Wallpaper_${wallpaper.id}_${System.currentTimeMillis()}.jpg"

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        val contentValues = ContentValues().apply {
                            put(MediaStore.Images.Media.DISPLAY_NAME, filename)
                            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Zink")
                            put(MediaStore.Images.Media.IS_PENDING, 1)
                        }
                        val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, contentValues)
                        if (uri != null) {
                            context.contentResolver.openOutputStream(uri)?.use { stream ->
                                bitmap.compress(Bitmap.CompressFormat.JPEG, 100, stream)
                            }
                            contentValues.clear()
                            contentValues.put(MediaStore.Images.Media.IS_PENDING, 0)
                            context.contentResolver.update(uri, contentValues, null, null)
                            success = true
                        }
                    } else {
                        val picturesDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
                        val zinkDir = File(picturesDir, "Zink").apply { mkdirs() }
                        val imageFile = File(zinkDir, filename)
                        FileOutputStream(imageFile).use { stream ->
                            bitmap.compress(Bitmap.CompressFormat.JPEG, 100, stream)
                        }
                        success = true
                    }
                } finally {
                    bitmap.recycle()
                }
            } catch (e: Exception) {
                errorMsg = e.localizedMessage ?: "Error downloading wallpaper"
            }

            withContext(Dispatchers.Main) {
                isDownloading = false
                if (success) {
                    toastManager.showToast("Wallpaper downloaded to gallery!")
                } else {
                    toastManager.showToast("Download failed: $errorMsg", duration = Toast.LENGTH_LONG)
                }
            }
        }
    }

    fun applyWallpaper(target: WallpaperTarget) {
        if (isApplying) return
        isApplying = true
        scope.launch(Dispatchers.IO) {
            val wm = WallpaperManager.getInstance(context)
            var success = false
            var errorMsg = ""
            try {
                val flags = when (target) {
                    WallpaperTarget.HOME -> WallpaperManager.FLAG_SYSTEM
                    WallpaperTarget.LOCK -> WallpaperManager.FLAG_LOCK
                    WallpaperTarget.BOTH -> WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK
                }
                val metrics = context.resources.displayMetrics
                val realWidth = metrics.widthPixels
                val realHeight = metrics.heightPixels

                val targetWidth = realWidth
                val targetHeight = realHeight

                val processedBitmap = renderCustomWallpaperBitmap(
                    context = context,
                    wallpaper = wallpaper,
                    scale = zoomScale,
                    panOffset = panOffset,
                    mode = WallpaperFitMode.FILL,
                    targetWidth = targetWidth,
                    targetHeight = targetHeight,
                    screenWidth = realWidth,
                    screenHeight = realHeight
                )
                wm.setBitmap(processedBitmap, null, true, flags)
                success = true
            } catch (e: Exception) {
                errorMsg = e.localizedMessage ?: "Error applying wallpaper"
            }

            withContext(Dispatchers.Main) {
                isApplying = false
                if (success) {
                    val targetName = when (target) {
                        WallpaperTarget.HOME -> "Home screen"
                        WallpaperTarget.LOCK -> "Lock screen"
                        WallpaperTarget.BOTH -> "Home & Lock screens"
                    }
                    toastManager.showToast("Wallpaper applied to $targetName!")
                    showApplyDialog = false
                } else {
                    toastManager.showToast("Failed: $errorMsg", duration = Toast.LENGTH_LONG)
                }
            }
        }
    }

    val animatedZoomScale by animateFloatAsState(
        targetValue = zoomScale,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioLowBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "zoom"
    )

    val animatedPanOffset by animateOffsetAsState(
        targetValue = panOffset,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioLowBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "pan"
    )

    BackHandler(enabled = true) {
        onDismiss()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = {
                        controlsVisible = !controlsVisible
                    }
                )
            }
    ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            zoomScale = (zoomScale * zoom).coerceIn(0.75f, 3.0f)
                            panOffset += pan
                        }
                    }
                    .graphicsLayer {
                        scaleX = previewScale * animatedZoomScale
                        scaleY = previewScale * animatedZoomScale
                        translationX = animatedPanOffset.x
                        translationY = animatedPanOffset.y
                        alpha = previewAlpha
                    },
                contentAlignment = Alignment.Center
            ) {
                // Layer 1: Selected custom wallpaper with zoom/pan
                val fullResModel = remember(wallpaper.id, wallpaper.fullUrl, wallpaper.fullResId) {
                    if (WallpaperStorageManager.isDownloadedLocally(context, wallpaper.id)) {
                        ZinkLog.d("ZinkDetail", "Loading full-res locally for wallpaper ${wallpaper.id}")
                        WallpaperStorageManager.getLocalFullResFile(context, wallpaper.id)
                    } else if (wallpaper.fullUrl.length > 0) {
                        ZinkLog.d("ZinkDetail", "Loading full-res from GitHub URL for wallpaper ${wallpaper.id}: ${wallpaper.fullUrl}")
                        ImageRequest.Builder(context)
                            .data(wallpaper.fullUrl)
                            .crossfade(true)
                            .listener(
                                onSuccess = { _, _ ->
                                    ZinkLog.d("ZinkDetail", "Full-res loaded successfully via Coil for wallpaper ${wallpaper.id}")
                                    scope.launch(Dispatchers.IO) {
                                        val bmp = WallpaperStorageManager.decodeLocalFullResBitmap(context, wallpaper.id)
                                        if (bmp == null) {
                                            try {
                                                val loader = ZinkImageLoader.get(context)
                                                val req = ImageRequest.Builder(context).data(wallpaper.fullUrl).allowHardware(false).build()
                                                val res = loader.execute(req)
                                                val drw = (res as? coil.request.SuccessResult)?.drawable
                                                if (drw is BitmapDrawable) {
                                                    WallpaperStorageManager.saveFullResLocally(context, wallpaper.id, drw.bitmap)
                                                }
                                            } catch (_: Exception) {}
                                        }
                                    }
                                },
                                onError = { _, t -> ZinkLog.e("ZinkDetail", "Full-res failed for wallpaper ${wallpaper.id}: ${t.throwable.message}") }
                            )
                            .build()
                    } else {
                        wallpaper.fullResId
                    }
                }

                AsyncImage(
                    model = fullResModel,
                    contentDescription = if (wallpaper.name.length > 0) wallpaper.name else null,
                    contentScale = ContentScale.Crop,
                    error = if (wallpaper.fullResId != 0) painterResource(wallpaper.fullResId) else null,
                    placeholder = if (wallpaper.thumbResId != 0) painterResource(wallpaper.thumbResId) else null,
                    modifier = Modifier.fillMaxSize()
                )

                // Layer 2: Bundled Nothing Phone template screenshot (Home or Lock) with Screen blend mode
                AnimatedContent(
                    targetState = previewMode,
                    transitionSpec = {
                        fadeIn(animationSpec = tween(220)) togetherWith fadeOut(animationSpec = tween(220))
                    },
                    label = "preview_mode_transition"
                ) { mode ->
                    Image(
                        painter = painterResource(
                            if (mode == WallpaperTarget.LOCK) R.drawable.preview_lock_template else R.drawable.preview_home_template
                        ),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                blendMode = BlendMode.Screen
                            }
                    )
                }
            }

            if (controlsAlpha > 0.001f) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .offset(y = bottomBarOffset)
                        .graphicsLayer { alpha = controlsAlpha }
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(32.dp))
                            .background(Color(0xFF18181B).copy(alpha = 0.85f))
                            .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(32.dp))
                            .padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // Top Row — Segmented Preview Toggle (Home / Lock)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp)
                                .clip(RoundedCornerShape(23.dp))
                                .background(Color(0x22000000))
                                .border(1.dp, Color.White.copy(alpha = 0.15f), RoundedCornerShape(23.dp))
                                .padding(3.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            listOf(
                                Pair(WallpaperTarget.HOME, "Home"),
                                Pair(WallpaperTarget.LOCK, "Lock")
                            ).forEach { (target, label) ->
                                val icon = if (target == WallpaperTarget.HOME) Icons.Outlined.PhoneAndroid else Icons.Outlined.Lock
                                val isSelected = previewMode == target
                                val bgCol by animateColorAsState(
                                    targetValue = if (isSelected) Color(0xFF282830) else Color.Transparent,
                                    animationSpec = tween(200, easing = FastOutSlowInEasing),
                                    label = "target_bg"
                                )
                                val borderCol by animateColorAsState(
                                    targetValue = if (isSelected) Color.White.copy(alpha = 0.60f) else Color.Transparent,
                                    animationSpec = tween(200, easing = FastOutSlowInEasing),
                                    label = "target_border"
                                )
                                val contentCol by animateColorAsState(
                                    targetValue = if (isSelected) Color.White else Color.White.copy(alpha = 0.60f),
                                    animationSpec = tween(200, easing = FastOutSlowInEasing),
                                    label = "target_text"
                                )

                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .clip(RoundedCornerShape(20.dp))
                                        .background(bgCol)
                                        .border(1.dp, borderCol, RoundedCornerShape(20.dp))
                                        .pressScale {
                                            if (controlsVisible) {
                                                previewMode = target
                                            }
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center
                                    ) {
                                        Icon(
                                            imageVector = icon,
                                            contentDescription = null,
                                            tint = contentCol,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = label,
                                            color = contentCol,
                                            fontSize = 14.sp,
                                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                                        )
                                    }
                                }
                            }
                        }

                        // Bottom Row — Compact Action Bar (Download + Set Wallpaper + Favorite)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Left: Download Button (48dp x 48dp)
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .graphicsLayer {
                                        scaleX = downloadScale.value
                                        scaleY = downloadScale.value
                                    }
                                    .clip(CircleShape)
                                    .background(Color(0xFF282830))
                                    .border(1.dp, Color.White.copy(alpha = 0.20f), CircleShape)
                                    .pressScale {
                                        if (controlsVisible) downloadWallpaper()
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                if (isDownloading) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(20.dp),
                                        color = Color.White,
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Outlined.FileDownload,
                                        contentDescription = "Download",
                                        tint = Color.White,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }

                            // Center: Compact Set Wallpaper Button
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .clip(RoundedCornerShape(24.dp))
                                    .background(Color(0xFF222226))
                                    .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(24.dp))
                                    .pressScale {
                                        if (controlsVisible && !isApplying) showApplyDialog = true
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    if (isApplying) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            color = Color.White,
                                            strokeWidth = 2.dp
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text("Applying...", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                    } else {
                                        Icon(
                                            imageVector = Icons.Outlined.Check,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text("Set Wallpaper", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }

                            // Right: Favorite Button (48dp x 48dp)
                            val isFav = FavouritesManager.isFavorite(wallpaper.id)
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .graphicsLayer {
                                        scaleX = favScale.value
                                        scaleY = favScale.value
                                    }
                                    .clip(CircleShape)
                                    .background(Color(0xFF282830))
                                    .border(
                                        border = BorderStroke(
                                            width = 1.dp,
                                            color = if (isFav) Color(0xFFFF5252).copy(alpha = 0.6f) else Color.White.copy(alpha = 0.20f)
                                        ),
                                        shape = CircleShape
                                    )
                                    .pressScale {
                                        if (controlsVisible) {
                                            scope.launch {
                                                favScale.animateTo(1.35f, spring(stiffness = Spring.StiffnessHigh))
                                                favScale.animateTo(1.0f, spring(stiffness = Spring.StiffnessMedium, dampingRatio = Spring.DampingRatioMediumBouncy))
                                            }
                                            FavouritesManager.toggleFavorite(
                                                context = context,
                                                id = wallpaper.id,
                                                availableIds = sampleWallpapers.mapTo(mutableSetOf()) { it.id }
                                            )
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (isFav) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                                    contentDescription = "Favourite",
                                    tint = if (isFav) Color(0xFFFF5252) else Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = showApplyDialog,
                enter = fadeIn(tween(200)) + slideInVertically(tween(250)) { it / 2 } + scaleIn(tween(250), initialScale = 0.92f),
                exit = fadeOut(tween(180)) + slideOutVertically(tween(200)) { it / 2 } + scaleOut(tween(200), targetScale = 0.92f),
                modifier = Modifier.fillMaxSize()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.7f))
                        .clickable { showApplyDialog = false },
                    contentAlignment = Alignment.BottomCenter
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                            .background(Color(0xFF141417))
                            .border(
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f)),
                                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
                            )
                            .navigationBarsPadding()
                            .padding(28.dp)
                            .clickable(enabled = false) {}
                    ) {
                        Text(
                            text = "Apply Wallpaper",
                            color = Silver,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.align(Alignment.CenterHorizontally)
                        )

                        Spacer(Modifier.height(20.dp))

                        WallpaperOptionRow(
                            title = "Home Screen",
                            subtitle = "Apply to Home screen",
                            icon = Icons.Outlined.PhoneAndroid,
                            onClick = { applyWallpaper(WallpaperTarget.HOME) }
                        )

                        Spacer(Modifier.height(10.dp))

                        WallpaperOptionRow(
                            title = "Lock Screen",
                            subtitle = "Apply to Lock screen",
                            icon = Icons.Outlined.Lock,
                            onClick = { applyWallpaper(WallpaperTarget.LOCK) }
                        )

                        Spacer(Modifier.height(10.dp))

                        WallpaperOptionRow(
                            title = "Both Screens",
                            subtitle = "Apply to Home and Lock screens",
                            icon = Icons.Outlined.Check,
                            onClick = { applyWallpaper(WallpaperTarget.BOTH) }
                        )

                        Spacer(Modifier.height(20.dp))

                        TextButton(
                            onClick = { showApplyDialog = false },
                            modifier = Modifier.align(Alignment.CenterHorizontally)
                        ) {
                            Text("Cancel", color = Muted, fontSize = 14.sp)
                        }
                    }
                }
            }
        }
    }

@Composable
fun WallpaperOptionRow(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0x22FFFFFF))
            .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(18.dp))
            .pressScale(onClick = onClick)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(CircleShape)
                .background(Color(0x33FFFFFF)),
            contentAlignment = Alignment.Center
        ) {
            Icon(imageVector = icon, contentDescription = null, tint = Silver, modifier = Modifier.size(20.dp))
        }

        Spacer(Modifier.width(16.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, color = Silver, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(2.dp))
            Text(text = subtitle, color = Muted, fontSize = 12.sp)
        }
    }
}
