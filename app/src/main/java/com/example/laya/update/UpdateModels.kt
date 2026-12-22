package com.example.laya.update

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class ReleaseAsset(
    val name: String,
    val size: Long = 0,
    @SerialName("browser_download_url") val url: String,
    val digest: String? = null
)

@Serializable
data class GitHubRelease(
    @SerialName("tag_name") val tag: String,
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    val body: String? = null,
    @SerialName("published_at") val publishedAt: String? = null,
    val assets: List<ReleaseAsset> = emptyList()
)

@Serializable
data class ReleaseMetadata(val versionCode: Long, val versionName: String, val apkFilename: String, val sha256: String)

@Serializable
data class AvailableUpdate(
    val versionName: String, val versionCode: Long? = null, val notes: String = "",
    val publishedAt: String = "", val filename: String, val url: String, val size: Long,
    val sha256: String? = null
)

fun semanticVersion(value: String): List<Long>? {
    val version = value.trim().removePrefix("v")
    if (!version.matches(Regex("""\d+\.\d+\.\d+"""))) return null
    return version.split('.').map { it.toLongOrNull() ?: return null }
}

fun isNewerVersion(update: AvailableUpdate, installedName: String, installedCode: Long): Boolean {
    update.versionCode?.let { return it > installedCode }
    val a = semanticVersion(update.versionName) ?: return false
    val b = semanticVersion(installedName) ?: return false
    for (index in a.indices) if (a[index] != b[index]) return a[index] > b[index]
    return false
}

internal fun validSha256(value: String?): String? =
    value?.lowercase(java.util.Locale.ROOT)?.removePrefix("sha256:")?.takeIf { it.matches(Regex("[0-9a-f]{64}")) }

internal fun releaseApk(release: GitHubRelease): ReleaseAsset? {
    if (release.draft || release.prerelease || semanticVersion(release.tag) == null) return null
    val name = "Laya-v${release.tag.removePrefix("v")}.apk"
    return release.assets.firstOrNull { it.name.equals(name, true) && it.size > 0 }
        ?: release.assets.singleOrNull { it.name.endsWith(".apk", true) && it.name.contains("universal", true) &&
            !it.name.contains("debug", true) && it.size > 0 }
}


internal fun validateUpdateIdentity(
    update: AvailableUpdate, installedPackage: String, archivePackage: String?,
    installedCode: Long, archiveCode: Long, archiveVersion: String?,
    installedSigners: Set<String>, archiveSigners: Set<String>
) {
    require(archivePackage == installedPackage) { "APK belongs to another application" }
    require(archiveCode > installedCode && (update.versionCode == null || archiveCode == update.versionCode) &&
        archiveVersion == update.versionName) { "APK version is incompatible" }
    require(installedSigners.isNotEmpty() && installedSigners == archiveSigners) {
        "APK signing certificate does not match installed Laya"
    }
}
