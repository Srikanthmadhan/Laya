package com.example.laya

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.example.laya.playback.player.LayaDiagnostics
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.launch

@HiltAndroidApp
class LayaApplication : Application(), ImageLoaderFactory {
    override fun onCreate() {
        super.onCreate()
        LayaDiagnostics.startPersistence(this)
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            runCatching { com.example.laya.update.UpdateScheduler.schedule(this@LayaApplication) }
        }
    }

    override fun newImageLoader(): ImageLoader {
        val imageCacheDir = cacheDir.resolve("image_cache")
        return ImageLoader.Builder(this)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.20)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(imageCacheDir)
                    .maxSizeBytes(64L * 1024L * 1024L)
                    .build()
            }
            .respectCacheHeaders(false)
            .build()
    }
}
