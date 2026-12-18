package com.example.laya.data.repository

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.net.Uri
import android.os.Build
import android.util.Size
import com.example.laya.R
import com.example.laya.data.local.db.dao.MissingArtworkDao
import com.example.laya.data.local.db.entity.MissingArtworkEntity
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.util.Collections
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
open class ArtworkRepository(
    private val contextProvider: (() -> Context?)?,
    private val missingArtworkDao: MissingArtworkDao
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        missingArtworkDao: MissingArtworkDao
    ) : this({ context }, missingArtworkDao)

    constructor(missingArtworkDao: MissingArtworkDao) : this(null, missingArtworkDao)

    private val context: Context? get() = contextProvider?.invoke()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val missingKeys = Collections.synchronizedSet(mutableSetOf<String>())
    private var cachedPlaceholderBytes: ByteArray? = null

    init {
        scope.launch {
            try {
                val dbMissing = missingArtworkDao.getAllMissingKeys()
                missingKeys.addAll(dbMissing)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {}
        }
    }

    open fun isArtworkMissing(trackKey: String): Boolean {
        return missingKeys.contains(trackKey)
    }

    open fun markArtworkMissing(trackKey: String) {
        if (missingKeys.add(trackKey)) {
            scope.launch {
                try {
                    missingArtworkDao.insertMissingKey(MissingArtworkEntity(trackKey))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {}
            }
        }
    }

    open fun markArtworkPresent(trackKey: String) {
        if (missingKeys.remove(trackKey)) {
            scope.launch {
                try {
                    missingArtworkDao.removeMissingKey(trackKey)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {}
            }
        }
    }

    open fun getMissingCount(): Int = missingKeys.size

    /**
     * Safely probes if artwork URI is accessible.
     * Never called on main thread. Catches IOException/FileNotFoundException.
     * Caches negative results in-memory and Room.
     */
    open suspend fun verifyArtworkAccessible(trackKey: String, artworkUri: String?): Boolean = withContext(Dispatchers.IO) {
        if (artworkUri.isNullOrBlank() || missingKeys.contains(trackKey)) {
            return@withContext false
        }
        val ctx = context ?: run {
            markArtworkMissing(trackKey)
            return@withContext false
        }

        val uri = try {
            Uri.parse(artworkUri)
        } catch (_: Throwable) {
            markArtworkMissing(trackKey)
            return@withContext false
        }

        try {
            if (uri.scheme == "content") {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ctx.contentResolver.loadThumbnail(uri, Size(64, 64), null)?.recycle()
                } else {
                    ctx.contentResolver.openFileDescriptor(uri, "r")?.use { /* ok */ } ?: throw FileNotFoundException("No FD")
                }
            } else if (uri.scheme == "file") {
                val file = File(uri.path ?: "")
                if (!file.exists() || !file.canRead()) {
                    throw FileNotFoundException("File not found or unreadable: ${file.absolutePath}")
                }
            }
            true
        } catch (_: FileNotFoundException) {
            markArtworkMissing(trackKey)
            false
        } catch (_: IOException) {
            markArtworkMissing(trackKey)
            false
        } catch (_: SecurityException) {
            markArtworkMissing(trackKey)
            false
        } catch (_: Throwable) {
            markArtworkMissing(trackKey)
            false
        }
    }

    /**
     * Returns pre-rendered PNG bytes of app logo on dark tile (#10100E).
     */
    open fun getPlaceholderArtworkBytes(): ByteArray {
        cachedPlaceholderBytes?.let { return it }

        val ctx = context
        if (ctx == null) {
            val fallback = ByteArray(32) { 0 }
            cachedPlaceholderBytes = fallback
            return fallback
        }

        return try {
            val size = 512
            val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            // Dark background tile #10100E
            canvas.drawColor(android.graphics.Color.parseColor("#10100E"))

            // Draw app logo inside center safe zone
            val logoBitmap = BitmapFactory.decodeResource(ctx.resources, R.drawable.logo)
            if (logoBitmap != null) {
                val srcRect = android.graphics.Rect(0, 0, logoBitmap.width, logoBitmap.height)
                val padding = 64
                val dstRect = android.graphics.Rect(padding, padding, size - padding, size - padding)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                canvas.drawBitmap(logoBitmap, srcRect, dstRect, paint)
            }

            val stream = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
            val bytes = stream.toByteArray()
            cachedPlaceholderBytes = bytes
            bytes
        } catch (_: Throwable) {
            // Fallback for JVM tests or unexpected graphics issues
            val fallback = ByteArray(32) { 0 }
            cachedPlaceholderBytes = fallback
            fallback
        }
    }
}
