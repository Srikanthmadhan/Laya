package com.example.laya.update

import android.content.Context
import androidx.datastore.preferences.core.*
import com.example.laya.data.local.preferences.dataStore
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString

data class UpdateSettings(
    val autoCheck: Boolean = true, val autoDownload: Boolean = false, val wifiOnly: Boolean = true,
    val checkedAt: Long = 0, val release: AvailableUpdate? = null, val error: String? = null,
    val notifiedVersion: String? = null
)

class UpdateStore(private val context: Context) {
    private object Keys {
        val autoCheck = booleanPreferencesKey("updates_auto_check")
        val autoDownload = booleanPreferencesKey("updates_auto_download")
        val wifiOnly = booleanPreferencesKey("updates_wifi_only")
        val checkedAt = longPreferencesKey("updates_checked_at")
        val release = stringPreferencesKey("updates_release")
        val error = stringPreferencesKey("updates_error")
        val notified = stringPreferencesKey("updates_notified_version")
    }
    private val json = Json { ignoreUnknownKeys = true }
    val state = context.dataStore.data.map { p ->
        UpdateSettings(p[Keys.autoCheck] ?: true, p[Keys.autoDownload] ?: false, p[Keys.wifiOnly] ?: true,
            p[Keys.checkedAt] ?: 0, p[Keys.release]?.let { runCatching { json.decodeFromString<AvailableUpdate>(it) }.getOrNull() },
            p[Keys.error], p[Keys.notified])
    }
    suspend fun setAutoCheck(value: Boolean) { context.dataStore.edit { it[Keys.autoCheck] = value } }
    suspend fun setAutoDownload(value: Boolean) { context.dataStore.edit { it[Keys.autoDownload] = value } }
    suspend fun setWifiOnly(value: Boolean) { context.dataStore.edit { it[Keys.wifiOnly] = value } }
    suspend fun save(release: AvailableUpdate?) { context.dataStore.edit {
        if (release == null) it.remove(Keys.release) else it[Keys.release] = json.encodeToString(release)
        it[Keys.checkedAt] = System.currentTimeMillis()
        it.remove(Keys.error)
    } }
    suspend fun setError(message: String?) { context.dataStore.edit {
        if (message == null) it.remove(Keys.error) else it[Keys.error] = message
    } }
    suspend fun markNotified(version: String) { context.dataStore.edit { it[Keys.notified] = version } }
}
