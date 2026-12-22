package com.example.laya

import android.content.Context
import android.os.Build

data class AppVersion(val name: String, val code: Long)

@Suppress("DEPRECATION")
fun installedAppVersion(context: Context): AppVersion {
    val info = runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull()
        ?: return AppVersion(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE.toLong())
    val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
    return AppVersion(info.versionName.orEmpty().ifBlank { BuildConfig.VERSION_NAME }, code)
}
