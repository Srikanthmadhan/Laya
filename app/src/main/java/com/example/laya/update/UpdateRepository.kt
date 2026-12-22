package com.example.laya.update

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.example.laya.installedAppVersion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile

internal class UpdateRepository(private val context: Context) {
    companion object {
        private const val API = "https://api.github.com/repos/Srikanthmadhan/Laya/releases/latest"
        private const val ASSET_PREFIX = "https://github.com/Srikanthmadhan/Laya/releases/download/"
        private val json = Json { ignoreUnknownKeys = true }
        private val client = OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS).callTimeout(180, TimeUnit.SECONDS)
            .followSslRedirects(false).build()
    }

    val directory: File get() = File(context.filesDir, "updates").apply { mkdirs() }
    fun fileFor(update: AvailableUpdate): File =
        File(directory, "verified-${update.versionName.replace(Regex("[^0-9.]"), "")}.apk")

    private fun request(url: String, api: Boolean = false): Request = Request.Builder().url(url)
        .header("User-Agent", "Laya-Software-Update")
        .apply { if (api) header("Accept", "application/vnd.github+json") }.build()

    private fun assetText(asset: ReleaseAsset): String {
        require(asset.url.startsWith(ASSET_PREFIX)) { "Invalid release asset URL" }
        return client.newCall(request(asset.url)).execute().use { response ->
            if (!response.isSuccessful) error("Release asset unavailable (HTTP ${response.code})")
            val source = response.body?.source() ?: error("Missing release asset")
            require(!source.request(1_048_577)) { "Release metadata is too large" }
            source.readUtf8()
        }
    }

    suspend fun check(): AvailableUpdate? = withContext(Dispatchers.IO) {
        val release = client.newCall(request(API, api = true)).execute().use { response ->
            if (!response.isSuccessful) {
                if (response.code == 403 || response.code == 429) error("GitHub rate limit reached. Try again later.")
                error("Update check failed (HTTP ${response.code})")
            }
            val source = response.body?.source() ?: error("Empty release response")
            require(!source.request(2_097_153)) { "Release response is too large" }
            json.decodeFromString<GitHubRelease>(source.readUtf8())
        }
        val apk = releaseApk(release) ?: return@withContext null
        require(apk.url.startsWith(ASSET_PREFIX)) { "Invalid APK URL" }
        val version = release.tag.removePrefix("v")
        val metadata = release.assets.firstOrNull { it.name == "laya-update.json" }?.let {
            json.decodeFromString<ReleaseMetadata>(assetText(it))
        }
        if (metadata != null) require(metadata.apkFilename == apk.name && metadata.versionName == version &&
            metadata.versionCode > 0 && validSha256(metadata.sha256) != null) { "Invalid release update metadata" }
        val apiHash = validSha256(apk.digest)
        val metaHash = validSha256(metadata?.sha256)
        if (apiHash != null && metaHash != null) require(apiHash == metaHash) { "Release checksums disagree" }
        val checksum = apiHash ?: metaHash ?: release.assets.firstOrNull { it.name == "${apk.name}.sha256" }?.let {
            validSha256(assetText(it).trim().split(Regex("""\s+""")).firstOrNull())
        }
        val update = AvailableUpdate(version, metadata?.versionCode, release.body.orEmpty(), release.publishedAt.orEmpty(),
            apk.name, apk.url, apk.size, checksum)
        val installed = installedAppVersion(context)
        update.takeIf { isNewerVersion(it, installed.name, installed.code) }
    }

    suspend fun download(update: AvailableUpdate, progress: suspend (Int) -> Unit): File = withContext(Dispatchers.IO) {
        val expected = validSha256(update.sha256) ?: error("The release has no verifiable SHA-256 checksum.")
        require(update.url.startsWith(ASSET_PREFIX) && update.size in 1..536_870_912L) { "Invalid APK asset" }
        val target = fileFor(update)
        if (target.exists() && runCatching { verify(target, update) }.isSuccess) return@withContext target
        val partial = File(directory, "download.partial.apk")
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            client.newCall(request(update.url)).execute().use { response ->
                if (!response.isSuccessful) throw IOException("APK download failed (HTTP ${response.code})")
                val body = response.body ?: throw IOException("Empty APK response")
                body.byteStream().use { input ->
                    partial.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var total = 0L
                        var lastPercent = -1
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            total += count
                            require(total <= update.size) { "APK exceeds published size" }
                            output.write(buffer, 0, count)
                            digest.update(buffer, 0, count)
                            val percent = (total * 100 / update.size).toInt()
                            if (percent != lastPercent) { progress(percent); lastPercent = percent }
                        }
                        require(total == update.size) { "APK download is incomplete" }
                    }
                }
            }
            require(digest.digest().hex() == expected) { "APK SHA-256 mismatch" }
            verify(partial, update)
            if (!partial.renameTo(target)) error("Could not save verified APK")
            target
        } finally { partial.delete() }
    }

    @Suppress("DEPRECATION")
    fun verify(file: File, update: AvailableUpdate) {
        require(file.length() == update.size) { "APK size mismatch" }
        val expected = validSha256(update.sha256) ?: error("Missing release checksum")
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) { val count = input.read(buffer); if (count < 0) break; digest.update(buffer, 0, count) }
        }
        require(digest.digest().hex() == expected) { "APK SHA-256 mismatch" }
        val pm = context.packageManager
        val flag = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val archive = pm.getPackageArchiveInfo(file.absolutePath, flag) ?: error("Invalid APK package")
        val installed = pm.getPackageInfo(context.packageName, flag)
        val archiveCode = if (Build.VERSION.SDK_INT >= 28) archive.longVersionCode else archive.versionCode.toLong()
        val currentCode = if (Build.VERSION.SDK_INT >= 28) installed.longVersionCode else installed.versionCode.toLong()
        val appInfo = archive.applicationInfo ?: error("APK application metadata missing")
        require(appInfo.minSdkVersion <= Build.VERSION.SDK_INT) { "APK requires a newer Android version" }
        val oldSigs = if (Build.VERSION.SDK_INT >= 28) installed.signingInfo?.apkContentsSigners else installed.signatures
        val newSigs = if (Build.VERSION.SDK_INT >= 28) archive.signingInfo?.apkContentsSigners else archive.signatures
        val oldSet = oldSigs.orEmpty().map { it.toCharsString() }.toSet()
        val newSet = newSigs.orEmpty().map { it.toCharsString() }.toSet()
        validateUpdateIdentity(update, context.packageName, archive.packageName, currentCode, archiveCode, archive.versionName, oldSet, newSet)
        ZipFile(file).use { zip ->
            val abis = zip.entries().asSequence().filter { it.name.startsWith("lib/") && it.name.endsWith(".so") }
                .map { it.name.split('/')[1] }.toSet()
            require(abis.isEmpty() || Build.SUPPORTED_ABIS.any { it in abis }) { "APK does not support this device architecture" }
        }
    }

    private fun ByteArray.hex() = joinToString("") { "%02x".format(java.util.Locale.ROOT, it) }
}
