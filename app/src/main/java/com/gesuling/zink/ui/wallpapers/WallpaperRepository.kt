package com.gesuling.zink.ui.wallpapers

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URI
import org.json.JSONObject
import kotlin.text.Regex

internal object ZinkLog {
    fun d(tag: String, msg: String) {
        try {
            android.util.Log.d(tag, msg)
        } catch (_: Throwable) {
            kotlin.io.println("[$tag] D: $msg")
        }
    }
    fun w(tag: String, msg: String) {
        try {
            android.util.Log.w(tag, msg)
        } catch (_: Throwable) {
            kotlin.io.println("[$tag] W: $msg")
        }
    }
    fun e(tag: String, msg: String, tr: Throwable? = null) {
        try {
            android.util.Log.e(tag, msg, tr)
        } catch (_: Throwable) {
            kotlin.io.println("[$tag] E: $msg")
            tr?.printStackTrace()
        }
    }
}

sealed interface WallpaperManifestState {
    object Loading : WallpaperManifestState
    data class Success(
        val wallpapers: List<WallpaperItem>,
        val isOfflineFallback: Boolean = false
    ) : WallpaperManifestState
    data class Error(
        val message: String,
        val fallbackWallpapers: List<WallpaperItem> = emptyList()
    ) : WallpaperManifestState
}

object WallpaperStorageManager {
    private const val WALLPAPER_DIR = "wallpapers"
    private const val TAG = "ZinkStorage"

    private fun getWallpaperDir(context: Context): File {
        val dir = File(context.filesDir, WALLPAPER_DIR)
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun getLocalFullResFile(context: Context, wallpaperId: Int): File {
        return File(getWallpaperDir(context), "full_$wallpaperId.jpg")
    }

    fun isDownloadedLocally(context: Context, wallpaperId: Int): Boolean {
        val file = getLocalFullResFile(context, wallpaperId)
        if (file.exists() && file.length() < 1024) {
            ZinkLog.w(TAG, "Local file for wallpaper $wallpaperId is corrupted or incomplete (< 1 KB), deleting.")
            file.delete()
            return false
        }
        return file.exists() && file.length() >= 1024
    }

    suspend fun saveFullResLocally(context: Context, wallpaperId: Int, bitmap: Bitmap): Boolean = withContext(Dispatchers.IO) {
        val targetFile = getLocalFullResFile(context, wallpaperId)
        val tempFile = File(getWallpaperDir(context), "full_${wallpaperId}_temp.tmp")
        try {
            if (tempFile.exists()) tempFile.delete()
            FileOutputStream(tempFile).use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 100, out)
            }
            if (tempFile.exists() && tempFile.length() >= 1024) {
                if (targetFile.exists()) targetFile.delete()
                val renamed = tempFile.renameTo(targetFile)
                if (!renamed) {
                    tempFile.copyTo(targetFile, overwrite = true)
                    tempFile.delete()
                }
                ZinkLog.d(TAG, "Successfully saved full-res wallpaper $wallpaperId locally (${targetFile.length()} bytes)")
                return@withContext targetFile.exists() && targetFile.length() >= 1024
            } else {
                ZinkLog.e(TAG, "Failed to save full-res wallpaper $wallpaperId: temp file invalid")
                tempFile.delete()
                return@withContext false
            }
        } catch (e: Exception) {
            ZinkLog.e(TAG, "Exception saving full-res wallpaper $wallpaperId: ${e.localizedMessage}", e)
            if (tempFile.exists()) tempFile.delete()
            return@withContext false
        }
    }

    fun decodeLocalFullResBitmap(context: Context, wallpaperId: Int): Bitmap? {
        val file = getLocalFullResFile(context, wallpaperId)
        if (!file.exists() || file.length() <= 0) return null
        return try {
            BitmapFactory.decodeFile(file.absolutePath)
        } catch (e: Exception) {
            ZinkLog.e(TAG, "Failed to decode local full-res bitmap for wallpaper $wallpaperId: ${e.localizedMessage}", e)
            null
        }
    }
}

object WallpaperRepository {
    const val GITHUB_MANIFEST_URL =
        "https://raw.githubusercontent.com/Gesuling/zink-icon-assets/main/wallpapers.json"
    private const val LOCAL_MANIFEST_FILENAME = "wallpapers_manifest.json"
    private const val TAG = "ZinkRepository"

    fun parseManifestJson(jsonString: String): List<WallpaperItem> {
        if (jsonString.length == 0) return emptyList()
        val list = mutableListOf<WallpaperItem>()
        try {
            val root = org.json.JSONObject(jsonString)
            val array = root.optJSONArray("wallpapers") ?: return emptyList()
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val id = obj.optInt("id", -1)
                if (id <= 0) continue
                val name = obj.optString("name", "Wallpaper $id")
                val thumbUrl = obj.optString("thumbUrl", "")
                val fullUrl = obj.optString("fullUrl", "")

                val sampleItem = sampleWallpapers.find { it.id == id }
                val fullRes = sampleItem?.fullResId ?: 0
                val thumbRes = sampleItem?.thumbResId ?: 0

                list.add(
                    WallpaperItem(
                        id = id,
                        fullResId = fullRes,
                        thumbResId = thumbRes,
                        name = name,
                        thumbUrl = thumbUrl,
                        fullUrl = fullUrl
                    )
                )
            }
            ZinkLog.d(TAG, "Parsed ${list.size} wallpapers using JSONObject/JSONArray successfully.")
            return list
        } catch (_: Throwable) {
            // Fallback parser for JVM unit tests where org.json.JSONObject is not mocked
            try {
                val blockPattern = Regex("""\{([^}]*)\}""")
                val matches = blockPattern.findAll(jsonString)
                for (match in matches) {
                    val block = match.value
                    val idMatch = Regex(""""id"\s*:\s*(-?\d+)""").find(block)
                    val nameMatch = Regex(""""name"\s*:\s*"([^"]*)"""").find(block)
                    val thumbMatch = Regex(""""thumbUrl"\s*:\s*"([^"]*)"""").find(block)
                    val fullMatch = Regex(""""fullUrl"\s*:\s*"([^"]*)"""").find(block)

                    val id = idMatch?.groupValues?.get(1)?.toIntOrNull() ?: -1
                    if (id <= 0) continue

                    val name = nameMatch?.groupValues?.get(1) ?: "Wallpaper $id"
                    val thumbUrl = thumbMatch?.groupValues?.get(1) ?: ""
                    val fullUrl = fullMatch?.groupValues?.get(1) ?: ""

                    val sampleItem = sampleWallpapers.find { it.id == id }
                    val fullRes = sampleItem?.fullResId ?: 0
                    val thumbRes = sampleItem?.thumbResId ?: 0

                    list.add(
                        WallpaperItem(
                            id = id,
                            fullResId = fullRes,
                            thumbResId = thumbRes,
                            name = name,
                            thumbUrl = thumbUrl,
                            fullUrl = fullUrl
                        )
                    )
                }
            } catch (_: Throwable) {}
        }
        return list
    }

    fun loadBundledManifest(context: Context): List<WallpaperItem> {
        return try {
            val json = context.assets.open("wallpapers.json").bufferedReader().use { it.readText() }
            val parsed = parseManifestJson(json)
            if (parsed.isNotEmpty()) {
                ZinkLog.d(TAG, "Loaded ${parsed.size} items from bundled asset manifest.")
                parsed
            } else {
                ZinkLog.w(TAG, "Bundled asset manifest was empty, using sampleWallpapers.")
                sampleWallpapers
            }
        } catch (e: Exception) {
            ZinkLog.e(TAG, "Error loading bundled asset manifest: ${e.localizedMessage}", e)
            sampleWallpapers
        }
    }

    fun loadPersistedManifest(context: Context): List<WallpaperItem>? {
        val file = File(context.filesDir, LOCAL_MANIFEST_FILENAME)
        if (!file.exists() || file.length() <= 0) return null
        return try {
            val json = file.readText()
            val parsed = parseManifestJson(json)
            if (parsed.isNotEmpty()) {
                ZinkLog.d(TAG, "Loaded ${parsed.size} items from persisted local manifest.")
                parsed
            } else null
        } catch (e: Exception) {
            ZinkLog.e(TAG, "Error loading persisted manifest: ${e.localizedMessage}", e)
            null
        }
    }

    private fun persistManifest(context: Context, json: String) {
        try {
            val file = File(context.filesDir, LOCAL_MANIFEST_FILENAME)
            file.writeText(json)
            ZinkLog.d(TAG, "Successfully persisted manifest to internal storage.")
        } catch (e: Exception) {
            ZinkLog.e(TAG, "Failed to persist manifest: ${e.localizedMessage}", e)
        }
    }

    suspend fun fetchManifest(context: Context): WallpaperManifestState = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        try {
            ZinkLog.d(TAG, "Fetching remote manifest from $GITHUB_MANIFEST_URL")
            conn = URI(GITHUB_MANIFEST_URL).toURL().openConnection() as HttpURLConnection
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            conn.requestMethod = "GET"

            val responseCode = conn.responseCode
            ZinkLog.d(TAG, "Remote manifest HTTP response code: $responseCode")
            if (responseCode in 200..299) {
                val json = conn.inputStream.bufferedReader().use { it.readText() }
                val parsed = parseManifestJson(json)
                if (parsed.isNotEmpty()) {
                    persistManifest(context, json)
                    return@withContext WallpaperManifestState.Success(parsed, isOfflineFallback = false)
                }
            } else {
                val err = try { conn.errorStream?.bufferedReader()?.readText().orEmpty() } catch (_: Exception) { "" }
                ZinkLog.e(TAG, "Remote manifest HTTP error $responseCode: $err")
            }
        } catch (e: Exception) {
            ZinkLog.w(TAG, "Remote manifest fetch failed (offline or network error): ${e.localizedMessage}")
        } finally {
            conn?.disconnect()
        }

        val cached = loadPersistedManifest(context) ?: loadBundledManifest(context)
        ZinkLog.d(TAG, "Falling back to local/bundled manifest with ${cached.size} items.")
        if (cached.isNotEmpty()) {
            WallpaperManifestState.Success(cached, isOfflineFallback = true)
        } else {
            WallpaperManifestState.Error("Unable to load wallpaper catalogue.", sampleWallpapers)
        }
    }
}
