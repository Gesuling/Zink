package com.gesuling.zink.ui.components

import android.content.Context
import coil.ImageLoader
import coil.disk.DiskCache
import java.io.File
import kotlin.concurrent.Volatile

object ZinkImageLoader {
    @Volatile
    private var instance: ImageLoader? = null

    fun get(context: Context): ImageLoader {
        return instance ?: synchronized(this) {
            instance ?: ImageLoader.Builder(context.applicationContext)
                .diskCache {
                    DiskCache.Builder()
                        .directory(File(context.applicationContext.cacheDir, "zink_shared_image_cache"))
                        .maxSizeBytes(15 * 1024 * 1024)
                        .build()
                }
                .crossfade(true)
                .build().also { instance = it }
        }
    }
}
