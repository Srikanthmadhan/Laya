package com.example.laya.data.local.preferences

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

internal data class RecommendationHistory(
    val excludedTracks: Set<String>,
    val excludedArtists: Set<String>,
    val personalizationEnabled: Boolean = true,
    val discoveryIntensity: Float = 0.20f
)

@Singleton
class RecommendationPreferences @Inject constructor(
    @param:ApplicationContext private val context: Context
) {
    private val excludedTracks = stringSetPreferencesKey("excluded_recommended_tracks")
    private val excludedArtists = stringSetPreferencesKey("excluded_recommended_artists")
    private val personalizationEnabledKey = booleanPreferencesKey("resonance_personalization_enabled")
    private val discoveryIntensityKey = floatPreferencesKey("resonance_discovery_intensity")

    val excludedTrackKeys = context.dataStore.data.map { it[excludedTracks].orEmpty() }.distinctUntilChanged()
    val personalizationEnabled = context.dataStore.data.map { it[personalizationEnabledKey] ?: true }.distinctUntilChanged()
    val discoveryIntensity = context.dataStore.data
        .map { (it[discoveryIntensityKey] ?: 0.20f).coerceIn(0f, 1f) }
        .distinctUntilChanged()

    internal suspend fun read(): RecommendationHistory {
        val values = context.dataStore.data.first()
        return RecommendationHistory(
            excludedTracks = values[excludedTracks].orEmpty(),
            excludedArtists = values[excludedArtists].orEmpty(),
            personalizationEnabled = values[personalizationEnabledKey] ?: true,
            discoveryIntensity = (values[discoveryIntensityKey] ?: 0.20f).coerceIn(0f, 1f)
        )
    }

    suspend fun excludeTrack(trackKey: String) {
        context.dataStore.edit { values ->
            values[excludedTracks] = values[excludedTracks].orEmpty() + trackKey
        }
    }

    suspend fun restoreTrack(trackKey: String) {
        context.dataStore.edit { values ->
            values[excludedTracks] = values[excludedTracks].orEmpty() - trackKey
        }
    }

    suspend fun excludeArtist(artist: String) {
        if (artist.isBlank()) return
        context.dataStore.edit { values ->
            values[excludedArtists] = values[excludedArtists].orEmpty() + artist.trim().lowercase()
        }
    }

    suspend fun setPersonalizationEnabled(enabled: Boolean) {
        context.dataStore.edit { values ->
            values[personalizationEnabledKey] = enabled
        }
    }

    suspend fun setDiscoveryIntensity(intensity: Float) {
        context.dataStore.edit { values ->
            values[discoveryIntensityKey] = intensity.coerceIn(0f, 1f)
        }
    }

    suspend fun clearExclusions() {
        context.dataStore.edit { values ->
            values.remove(excludedTracks)
            values.remove(excludedArtists)
        }
    }
}
