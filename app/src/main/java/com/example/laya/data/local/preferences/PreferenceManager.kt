package com.example.laya.data.local.preferences

import android.content.Context
import androidx.datastore.core.DataMigration
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.laya.ui.theme.AccentColor
import com.example.laya.ui.theme.ThemeMode
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import javax.inject.Inject
import javax.inject.Singleton

val Context.dataStore: DataStore<Preferences> by preferencesDataStore(
    name = "laya_settings",
    produceMigrations = { listOf(BackgroundStyleMigration) }
)

private object BackgroundStyleMigration : DataMigration<Preferences> {
    private val style = stringPreferencesKey("backgroundStyle")
    private val obsoleteMotion = stringPreferencesKey("motionIntensity")
    private val obsoleteTexture = booleanPreferencesKey("backgroundBlur")

    override suspend fun shouldMigrate(currentData: Preferences): Boolean =
        currentData[style]?.let { it !in PreferenceManager.VALID_BACKGROUND_STYLES } == true ||
            obsoleteMotion in currentData || obsoleteTexture in currentData

    override suspend fun migrate(currentData: Preferences): Preferences =
        currentData.toMutablePreferences().apply {
            this[style] = PreferenceManager.normalizeBackgroundStyle(currentData[style])
            remove(obsoleteMotion)
            remove(obsoleteTexture)
        }

    override suspend fun cleanUp() = Unit
}

enum class PlayerLayout {
    CLASSIC,
    VINYL,
    MINIMAL
}

enum class HomeSource { OFFLINE, ONLINE }

enum class AudioQuality(val kbps: Int, val displayName: String) {
    LOW(96, "Low (96 kbps)"),
    NORMAL(160, "Normal (160 kbps)"),
    HIGH(320, "High (320 kbps)"),
    MAX(320, "Max (Lossless / 320 kbps)")
}

enum class StreamingQuality(val kbps: Int?, val label: String) {
    AUTOMATIC(null, "Automatic"),
    DATA_SAVER(64, "Data Saver"),
    STANDARD(128, "Standard"),
    HIGH(320, "High"),
    HIGHEST_AVAILABLE(320, "Highest Available")
}

enum class FocusPosition(val label: String, val defaultOpacity: Float, val defaultBlur: Float) {
    EARLIER("Earlier sung lines", .20f, 4f),
    PREVIOUS("Previous line", .40f, 2f),
    NEXT("Upcoming +1", .80f, 1f),
    NEXT_TWO("Upcoming +2", .60f, 2f),
    NEXT_THREE("Upcoming +3", .40f, 3f),
    REMAINING("Remaining lines", .25f, 4f)
}
data class FocusLineStyle(val opacity: Float, val blurDp: Float)
data class FocusAppearance(val values: Map<FocusPosition, FocusLineStyle> = emptyMap()) {
    operator fun get(position: FocusPosition): FocusLineStyle =
        values[position] ?: FocusLineStyle(position.defaultOpacity, position.defaultBlur)
}

data class AppPreferences(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val accentColor: AccentColor = AccentColor.EMERALD,
    val reducedMotion: Boolean = false,
    val playerLayout: PlayerLayout = PlayerLayout.CLASSIC,
    val autoplayEnabled: Boolean = true,
    val artworkColorTint: Boolean = true,
    val animatedArtwork: Boolean = true,
    val gestureArtworkSwipe: Boolean = true,
    val songListSwipeActions: Boolean = true,
    val gestureDoubleTapLike: Boolean = true,
    val excludedFolders: Set<String> = emptySet(),
    val minDurationSec: Int = 30,
    val playbackSpeed: Float = 1.0f,
    val gaplessPlayback: Boolean = true,
    val wifiAudioQuality: AudioQuality = AudioQuality.HIGH,
    val mobileAudioQuality: AudioQuality = AudioQuality.NORMAL,
    val dataSaver: Boolean = false,
    val eqEnabled: Boolean = false,
    val eqPresetName: String = "Normal",
    val bassBoostStrength: Int = 0,
    val loudnessGainMb: Int = 0,
    val audioBalance: Float = 0.0f,
    val wifiStreamingQuality: StreamingQuality = StreamingQuality.AUTOMATIC,
    val mobileStreamingQuality: StreamingQuality = StreamingQuality.AUTOMATIC,
    val homeSource: HomeSource = HomeSource.OFFLINE,
    val backgroundStyle: String = "Artwork Gradient",
    val effectsDisabled: Boolean = false,
    val activeScaling: Boolean = true,
    val playerAccent: String = "Artwork",
    val progressStyle: String = "Classic",
    val progressThickness: Int = 4,
    val seekHandle: Boolean = true,
    val remainingTime: Boolean = false,
    val waveMotion: Boolean = true,
    val depthBlur: Boolean = true,
    val lyricSize: Int = 24,
    val progressiveLyrics: Boolean = true,
    val autoLyricsEnabled: Boolean = true,
    val wifiOnlyDownloads: Boolean = false,
    val focusAppearance: FocusAppearance = FocusAppearance()
)

@Singleton
class PreferenceManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val HOME_SOURCE = stringPreferencesKey("home_source")
        val ACCENT_COLOR = stringPreferencesKey("accent_color")
        val REDUCED_MOTION = booleanPreferencesKey("reduced_motion")
        val PLAYER_LAYOUT = stringPreferencesKey("player_layout")
        val AUTOPLAY_ENABLED = booleanPreferencesKey("autoplay_enabled")
        val ARTWORK_COLOR_TINT = booleanPreferencesKey("artwork_color_tint")
        val ANIMATED_ARTWORK = booleanPreferencesKey("animated_artwork")
        val GESTURE_ARTWORK_SWIPE = booleanPreferencesKey("gesture_artwork_swipe")
        val SONG_LIST_SWIPE_ACTIONS = booleanPreferencesKey("song_list_swipe_actions")
        val GESTURE_DOUBLE_TAP_LIKE = booleanPreferencesKey("gesture_double_tap_like")
        val EXCLUDED_FOLDERS = stringSetPreferencesKey("excluded_folders")
        val MIN_DURATION_SEC = intPreferencesKey("min_duration_sec")
        val PLAYBACK_SPEED = floatPreferencesKey("playback_speed")
        val GAPLESS_PLAYBACK = booleanPreferencesKey("gapless_playback")
        val WIFI_AUDIO_QUALITY = stringPreferencesKey("wifi_audio_quality")
        val MOBILE_AUDIO_QUALITY = stringPreferencesKey("mobile_audio_quality")
        val DATA_SAVER = booleanPreferencesKey("data_saver")
        val WIFI_STREAMING_QUALITY = stringPreferencesKey("laya_wifi_streaming_quality")
        val MOBILE_STREAMING_QUALITY = stringPreferencesKey("laya_mobile_streaming_quality")
        val STREAMING_BITRATE = intPreferencesKey("laya_streaming_bitrate")
        val EQ_ENABLED = booleanPreferencesKey("eq_enabled")
        val EQ_PRESET = stringPreferencesKey("eq_preset")
        val BASS_BOOST = intPreferencesKey("bass_boost")
        val LOUDNESS_GAIN = intPreferencesKey("loudness_gain")
        val AUDIO_BALANCE = floatPreferencesKey("audio_balance")
        val BackgroundStyle = stringPreferencesKey("backgroundStyle")
        val EffectsDisabled = booleanPreferencesKey("effectsDisabled")
        val ActiveScaling = booleanPreferencesKey("activeScaling")
        val PlayerAccent = stringPreferencesKey("playerAccent")
        val ProgressStyle = stringPreferencesKey("progressStyle")
        val ProgressThickness = intPreferencesKey("progressThickness")
        val SeekHandle = booleanPreferencesKey("seekHandle")
        val RemainingTime = booleanPreferencesKey("remainingTime")
        val WaveMotion = booleanPreferencesKey("waveMotion")
        val DepthBlur = booleanPreferencesKey("depthBlur")
        val LyricSize = intPreferencesKey("lyricSize")
        val PROGRESSIVE_LYRICS = booleanPreferencesKey("progressive_lyrics")
        val AUTO_LYRICS_ENABLED = booleanPreferencesKey("auto_lyrics_enabled")
        val WIFI_ONLY_DOWNLOADS = booleanPreferencesKey("wifi_only_downloads")
        val FocusOpacity = FocusPosition.entries.associateWith { floatPreferencesKey("focus_opacity_${it.name.lowercase()}") }
        val FocusBlur = FocusPosition.entries.associateWith { floatPreferencesKey("focus_blur_${it.name.lowercase()}") }
    }

    private val pendingHomeSource = MutableStateFlow<HomeSource?>(null)

    val preferencesFlow: Flow<AppPreferences> = combine(context.dataStore.data, pendingHomeSource) { pref, pendingSource ->
        val storedSource = HomeSource.entries.firstOrNull { it.name == pref[Keys.HOME_SOURCE] } ?: HomeSource.OFFLINE
        AppPreferences(
            themeMode = pref[Keys.THEME_MODE]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.DARK,
            accentColor = AccentColor.fromName(pref[Keys.ACCENT_COLOR]),
            reducedMotion = pref[Keys.REDUCED_MOTION] ?: false,
            playerLayout = pref[Keys.PLAYER_LAYOUT]?.let { runCatching { PlayerLayout.valueOf(it) }.getOrNull() } ?: PlayerLayout.CLASSIC,
            autoplayEnabled = pref[Keys.AUTOPLAY_ENABLED] ?: true,
            artworkColorTint = pref[Keys.ARTWORK_COLOR_TINT] ?: true,
            animatedArtwork = pref[Keys.ANIMATED_ARTWORK] ?: true,
            gestureArtworkSwipe = pref[Keys.GESTURE_ARTWORK_SWIPE] ?: true,
            songListSwipeActions = pref[Keys.SONG_LIST_SWIPE_ACTIONS] ?: true,
            gestureDoubleTapLike = pref[Keys.GESTURE_DOUBLE_TAP_LIKE] ?: true,
            excludedFolders = pref[Keys.EXCLUDED_FOLDERS] ?: emptySet(),
            minDurationSec = pref[Keys.MIN_DURATION_SEC] ?: 30,
            playbackSpeed = pref[Keys.PLAYBACK_SPEED] ?: 1.0f,
            gaplessPlayback = pref[Keys.GAPLESS_PLAYBACK] ?: true,
            wifiAudioQuality = pref[Keys.WIFI_AUDIO_QUALITY]?.let { runCatching { AudioQuality.valueOf(it) }.getOrNull() } ?: AudioQuality.HIGH,
            mobileAudioQuality = pref[Keys.MOBILE_AUDIO_QUALITY]?.let { runCatching { AudioQuality.valueOf(it) }.getOrNull() } ?: AudioQuality.NORMAL,
            dataSaver = pref[Keys.DATA_SAVER] ?: false,
            wifiStreamingQuality = streamingQuality(pref[Keys.WIFI_STREAMING_QUALITY], pref[Keys.STREAMING_BITRATE]),
            mobileStreamingQuality = streamingQuality(pref[Keys.MOBILE_STREAMING_QUALITY], pref[Keys.STREAMING_BITRATE]),
            eqEnabled = pref[Keys.EQ_ENABLED] ?: false,
            eqPresetName = pref[Keys.EQ_PRESET] ?: "Normal",
            bassBoostStrength = pref[Keys.BASS_BOOST] ?: 0,
            loudnessGainMb = pref[Keys.LOUDNESS_GAIN] ?: 0,
            audioBalance = pref[Keys.AUDIO_BALANCE] ?: 0.0f,
            homeSource = pendingSource ?: storedSource,
            backgroundStyle = normalizeBackgroundStyle(pref[Keys.BackgroundStyle]),
            effectsDisabled = pref[Keys.EffectsDisabled] ?: false,
            activeScaling = pref[Keys.ActiveScaling] ?: true,
            playerAccent = pref[Keys.PlayerAccent].takeIf { it in VALID_PLAYER_ACCENTS } ?: "Artwork",
            progressStyle = pref[Keys.ProgressStyle].takeIf { it in VALID_PROGRESS_STYLES } ?: "Classic",
            progressThickness = (pref[Keys.ProgressThickness] ?: 4).coerceIn(2, 10),
            seekHandle = pref[Keys.SeekHandle] ?: true,
            remainingTime = pref[Keys.RemainingTime] ?: false,
            waveMotion = pref[Keys.WaveMotion] ?: true,
            depthBlur = pref[Keys.DepthBlur] ?: true,
            lyricSize = (pref[Keys.LyricSize] ?: 24).coerceIn(18, 32),
            progressiveLyrics = pref[Keys.PROGRESSIVE_LYRICS] ?: true,
            autoLyricsEnabled = pref[Keys.AUTO_LYRICS_ENABLED] ?: true,
            wifiOnlyDownloads = pref[Keys.WIFI_ONLY_DOWNLOADS] ?: false,
            focusAppearance = FocusAppearance(FocusPosition.entries.associateWith { position ->
                FocusLineStyle((pref[Keys.FocusOpacity.getValue(position)] ?: position.defaultOpacity).coerceIn(0f, 1f),
                    (pref[Keys.FocusBlur.getValue(position)] ?: position.defaultBlur).coerceIn(0f, 8f))
            })
        )
    }

    internal fun setHomeSourceOptimistic(source: HomeSource) {
        pendingHomeSource.value = source
    }

    suspend fun setThemeMode(mode: ThemeMode) = context.dataStore.edit { it[Keys.THEME_MODE] = mode.name }
    suspend fun setHomeSource(source: HomeSource) {
        pendingHomeSource.value = source
        context.dataStore.edit { it[Keys.HOME_SOURCE] = source.name }
        if (pendingHomeSource.value == source) pendingHomeSource.value = null
    }
    suspend fun setAccentColor(accent: AccentColor) = context.dataStore.edit { it[Keys.ACCENT_COLOR] = accent.name }
    suspend fun setReducedMotion(enabled: Boolean) = context.dataStore.edit { it[Keys.REDUCED_MOTION] = enabled }
    suspend fun setPlayerLayout(layout: PlayerLayout) = context.dataStore.edit { it[Keys.PLAYER_LAYOUT] = layout.name }
    suspend fun setAutoplayEnabled(enabled: Boolean) = context.dataStore.edit { it[Keys.AUTOPLAY_ENABLED] = enabled }
    suspend fun setArtworkColorTint(enabled: Boolean) = context.dataStore.edit { it[Keys.ARTWORK_COLOR_TINT] = enabled }
    suspend fun setAnimatedArtwork(enabled: Boolean) = context.dataStore.edit { it[Keys.ANIMATED_ARTWORK] = enabled }
    suspend fun setSongListSwipeActions(enabled: Boolean) = context.dataStore.edit { it[Keys.SONG_LIST_SWIPE_ACTIONS] = enabled }
    suspend fun setGestureArtworkSwipe(enabled: Boolean) = context.dataStore.edit { it[Keys.GESTURE_ARTWORK_SWIPE] = enabled }
    suspend fun setGestureDoubleTapLike(enabled: Boolean) = context.dataStore.edit { it[Keys.GESTURE_DOUBLE_TAP_LIKE] = enabled }
    suspend fun setExcludedFolders(folders: Set<String>) = context.dataStore.edit { it[Keys.EXCLUDED_FOLDERS] = folders }
    suspend fun setMinDurationSec(sec: Int) = context.dataStore.edit { it[Keys.MIN_DURATION_SEC] = sec }
    suspend fun setGaplessPlayback(enabled: Boolean) = context.dataStore.edit { it[Keys.GAPLESS_PLAYBACK] = enabled }

    suspend fun setPlaybackSpeed(speed: Float) = context.dataStore.edit { it[Keys.PLAYBACK_SPEED] = speed }
    suspend fun setWifiAudioQuality(quality: AudioQuality) = context.dataStore.edit { it[Keys.WIFI_AUDIO_QUALITY] = quality.name }
    suspend fun setMobileAudioQuality(quality: AudioQuality) = context.dataStore.edit { it[Keys.MOBILE_AUDIO_QUALITY] = quality.name }
    suspend fun setStreamingQuality(quality: StreamingQuality, mobile: Boolean) = context.dataStore.edit {
        it[if (mobile) Keys.MOBILE_STREAMING_QUALITY else Keys.WIFI_STREAMING_QUALITY] = quality.name
    }

    private fun streamingQuality(name: String?, legacy: Int?): StreamingQuality =
        StreamingQuality.entries.firstOrNull { it.name == name }
            ?: StreamingQuality.entries.firstOrNull { it.kbps != null && it.kbps == legacy }
            ?: StreamingQuality.AUTOMATIC

    suspend fun setDataSaver(enabled: Boolean) = context.dataStore.edit { it[Keys.DATA_SAVER] = enabled }
    suspend fun setEqEnabled(enabled: Boolean) = context.dataStore.edit { it[Keys.EQ_ENABLED] = enabled }
    suspend fun setEqPresetName(name: String) = context.dataStore.edit { it[Keys.EQ_PRESET] = name }
    suspend fun setBassBoostStrength(strength: Int) = context.dataStore.edit { it[Keys.BASS_BOOST] = strength }
    suspend fun setLoudnessGainMb(gainMb: Int) = context.dataStore.edit { it[Keys.LOUDNESS_GAIN] = gainMb }
    suspend fun setAudioBalance(balance: Float) = context.dataStore.edit { it[Keys.AUDIO_BALANCE] = balance }
    suspend fun setBackgroundStyle(value: String) = context.dataStore.edit { it[Keys.BackgroundStyle] = normalizeBackgroundStyle(value) }
    suspend fun setEffectsDisabled(value: Boolean) = context.dataStore.edit { it[Keys.EffectsDisabled] = value }
    suspend fun setActiveScaling(value: Boolean) = context.dataStore.edit { it[Keys.ActiveScaling] = value }
    suspend fun setPlayerAccent(value: String) = context.dataStore.edit { it[Keys.PlayerAccent] = value }
    suspend fun setProgressStyle(value: String) = context.dataStore.edit { it[Keys.ProgressStyle] = value }
    suspend fun setProgressThickness(value: Int) = context.dataStore.edit { it[Keys.ProgressThickness] = value }
    suspend fun setSeekHandle(value: Boolean) = context.dataStore.edit { it[Keys.SeekHandle] = value }
    suspend fun setRemainingTime(value: Boolean) = context.dataStore.edit { it[Keys.RemainingTime] = value }
    suspend fun setWaveMotion(value: Boolean) = context.dataStore.edit { it[Keys.WaveMotion] = value }
    suspend fun setDepthBlur(value: Boolean) = context.dataStore.edit { it[Keys.DepthBlur] = value }
    suspend fun setLyricSize(value: Int) = context.dataStore.edit { it[Keys.LyricSize] = value }
    suspend fun setProgressiveLyrics(enabled: Boolean) = context.dataStore.edit { it[Keys.PROGRESSIVE_LYRICS] = enabled }
    suspend fun setAutoLyricsEnabled(enabled: Boolean) = context.dataStore.edit { it[Keys.AUTO_LYRICS_ENABLED] = enabled }
    suspend fun setWifiOnlyDownloads(enabled: Boolean) = context.dataStore.edit { it[Keys.WIFI_ONLY_DOWNLOADS] = enabled }

    suspend fun setFocusOpacity(position: FocusPosition, value: Float) = context.dataStore.edit {
        it[Keys.FocusOpacity.getValue(position)] = value.coerceIn(0f, 1f)
    }
    suspend fun setFocusBlur(position: FocusPosition, value: Float) = context.dataStore.edit {
        it[Keys.FocusBlur.getValue(position)] = value.coerceIn(0f, 8f)
    }
    suspend fun resetFocusAppearance() = context.dataStore.edit { preferences ->
        FocusPosition.entries.forEach { position ->
            preferences.remove(Keys.FocusOpacity.getValue(position))
            preferences.remove(Keys.FocusBlur.getValue(position))
        }
    }

    companion object {
        val VALID_BACKGROUND_STYLES = setOf("Artwork Gradient", "Solid Artwork Color", "AMOLED Black")
        fun normalizeBackgroundStyle(value: String?): String =
            value?.takeIf { it in VALID_BACKGROUND_STYLES } ?: "Artwork Gradient"

        val VALID_PLAYER_ACCENTS = setOf("Artwork", "Monochrome", "System")
        val VALID_PROGRESS_STYLES = setOf("Minimal", "Capsule", "Classic", "Wave", "Segmented")
    }
}
