package com.example.laya.data.local.preferences

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import javax.inject.Inject
import javax.inject.Singleton

internal data class RecommendationHistory(
    val excludedTracks: Set<String>,
    val excludedArtists: Set<String>
)

@Singleton
class RecommendationPreferences @Inject constructor(
    @param:ApplicationContext private val context: Context
) {
    private val excludedTracks = stringSetPreferencesKey("excluded_recommended_tracks")
    private val excludedArtists = stringSetPreferencesKey("excluded_recommended_artists")

    val excludedTrackKeys = context.dataStore.data.map { it[excludedTracks].orEmpty() }.distinctUntilChanged()

    internal suspend fun read(): RecommendationHistory {
        val values = context.dataStore.data.first()
        return RecommendationHistory(
            excludedTracks = values[excludedTracks].orEmpty(),
            excludedArtists = values[excludedArtists].orEmpty()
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
}
