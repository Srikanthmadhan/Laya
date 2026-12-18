package com.example.laya.playback.audiofx

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioTrack
import android.media.Spatializer
import android.os.Build
import androidx.annotation.RequiresApi
import android.os.Handler
import android.os.Looper
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.lang.ref.WeakReference
import javax.inject.Inject
import javax.inject.Singleton

enum class OutputRoute(val key: String, val label: String) {
    SPEAKER("speaker", "Speaker"),
    WIRED("wired", "Wired Headphones"),
    BLUETOOTH("bluetooth", "Bluetooth"),
    USB_DAC("usb_dac", "USB DAC");

    companion object {
        fun fromKey(key: String?): OutputRoute =
            entries.firstOrNull { it.key == key } ?: SPEAKER
    }
}

data class AudioRouteCapabilities(
    val activeRoute: OutputRoute = OutputRoute.SPEAKER,
    val deviceName: String = "Route unknown",
    val connectedRoutes: List<OutputRoute> = listOf(OutputRoute.SPEAKER),
    val nativeEqSupported: Boolean = true,
    val spatializerAvailable: Boolean = false,
    val spatializerEnabled: Boolean = false,
    val systemSpatializationEligible: Boolean = false,
    val spatializerImmersiveLevel: String = "None",
    val spatializerReason: String = "Unavailable on this Android version or output route",
    val supportedEffectsSummary: String = "Laya 64-bit Biquad EQ, Dynamics, Spatial Crossfeed"
)

@Singleton
class AudioRouteInspector @Inject constructor(
    @param:ApplicationContext private val context: Context
) {
    private val audioManager: AudioManager? =
        runCatching { context.getSystemService(AudioManager::class.java) }.getOrNull()

    @Volatile private var observedTrack = WeakReference<AudioTrack>(null)

    private val _capabilities = MutableStateFlow(inspectCurrentCapabilities())
    val capabilities: StateFlow<AudioRouteCapabilities> = _capabilities.asStateFlow()

    private var callbackRegistered = false
    private var spatializerSubscription: AutoCloseable? = null

    private val handler = Handler(Looper.getMainLooper())
    private val policyPoll = object : Runnable {
        override fun run() {
            refresh()
            handler.postDelayed(this, 2000)
        }
    }

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            refresh()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            refresh()
        }
    }

    @Synchronized
    fun startMonitoring() {
        if (callbackRegistered) return
        val manager = audioManager ?: return
        runCatching {
            manager.registerAudioDeviceCallback(deviceCallback, handler)
            callbackRegistered = true
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S_V2) {
            spatializerSubscription = runCatching { subscribeSpatializer(manager) }.getOrNull()
        }
        handler.removeCallbacks(policyPoll)
        handler.post(policyPoll)
    }

    @Synchronized
    fun stopMonitoring() {
        handler.removeCallbacks(policyPoll)
        runCatching { spatializerSubscription?.close() }
        spatializerSubscription = null
        observedTrack.clear()
        if (!callbackRegistered) return
        runCatching {
            audioManager?.unregisterAudioDeviceCallback(deviceCallback)
        }
        callbackRegistered = false
    }

    fun observeTrack(track: AudioTrack) {
        observedTrack = WeakReference(track)
        runCatching {
            track.addOnRoutingChangedListener({ routing ->
                if (observedTrack.get() === routing) refresh()
            }, handler)
        }
        handler.post(::refresh)
    }

    fun refresh() {
        _capabilities.value = inspectCurrentCapabilities()
    }

    private fun inspectCurrentCapabilities(): AudioRouteCapabilities {
        val manager = audioManager ?: return AudioRouteCapabilities()
        val outputs = runCatching {
            manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()
        }.getOrDefault(emptyList())

        val routeDevices = outputs.mapNotNull { info ->
            classifyRoute(info)?.let { route -> route to info }
        }
        val connectedRoutes = buildList {
            if (routeDevices.any { it.first == OutputRoute.USB_DAC }) add(OutputRoute.USB_DAC)
            if (routeDevices.any { it.first == OutputRoute.BLUETOOTH }) add(OutputRoute.BLUETOOTH)
            if (routeDevices.any { it.first == OutputRoute.WIRED }) add(OutputRoute.WIRED)
            if (routeDevices.any { it.first == OutputRoute.SPEAKER } || isEmpty()) add(OutputRoute.SPEAKER)
        }

        val actual = observedTrack.get()?.let { track ->
            runCatching { track.routedDevice }.getOrNull()
        }
        val routed = if (actual == null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching {
                manager.getAudioDevicesForAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
            }.getOrDefault(emptyList())
        } else emptyList()
        val selectedDevice = actual ?: routed.singleOrNull()
        val reportedRoute = selectedDevice?.let(::classifyRoute)
        val activeRoute = reportedRoute ?: OutputRoute.SPEAKER
        val deviceName = if (reportedRoute != null) {
            val product = selectedDevice.productName.toString().trim().ifEmpty { reportedRoute.label }
            if (actual != null) product else "$product (media route estimate)"
        } else {
            "Route unknown (speaker profile)"
        }

        val spatialInfo = inspectNativeSpatializer(manager, activeRoute)
        val effectsSummary = buildString {
            append("Laya EQ, dynamics and adaptive stereo")
            if (spatialInfo.available) {
                append(", Android Spatializer (${spatialInfo.levelLabel})")
            }
        }

        return AudioRouteCapabilities(
            activeRoute = activeRoute,
            deviceName = deviceName,
            connectedRoutes = connectedRoutes,
            nativeEqSupported = true,
            spatializerAvailable = spatialInfo.available,
            spatializerEnabled = spatialInfo.enabled,
            systemSpatializationEligible = actual != null && spatialInfo.enabled &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S_V2 && canSpatialize(manager, observedTrack.get()),
            spatializerImmersiveLevel = spatialInfo.levelLabel,
            spatializerReason = spatialInfo.reason,
            supportedEffectsSummary = effectsSummary
        )
    }

    @RequiresApi(32)
    private fun canSpatialize(manager: AudioManager, track: AudioTrack?): Boolean {
        if (track == null) return false
        return runCatching {
            manager.spatializer.canBeSpatialized(track.audioAttributes, track.format)
        }.getOrDefault(false)
    }

    @RequiresApi(32)
    private fun subscribeSpatializer(manager: AudioManager): AutoCloseable {
        val spatializer = manager.spatializer
        val listener = object : Spatializer.OnSpatializerStateChangedListener {
            override fun onSpatializerEnabledChanged(spatializer: Spatializer, enabled: Boolean) = refresh()
            override fun onSpatializerAvailableChanged(spatializer: Spatializer, available: Boolean) = refresh()
        }
        spatializer.addOnSpatializerStateChangedListener(context.mainExecutor, listener)
        return AutoCloseable { spatializer.removeOnSpatializerStateChangedListener(listener) }
    }

    private fun classifyRoute(info: AudioDeviceInfo): OutputRoute? = when (info.type) {
        AudioDeviceInfo.TYPE_USB_DEVICE,
        AudioDeviceInfo.TYPE_USB_ACCESSORY,
        AudioDeviceInfo.TYPE_USB_HEADSET -> OutputRoute.USB_DAC

        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
        AudioDeviceInfo.TYPE_BLE_HEADSET,
        AudioDeviceInfo.TYPE_BLE_SPEAKER -> OutputRoute.BLUETOOTH

        AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
        AudioDeviceInfo.TYPE_WIRED_HEADSET -> OutputRoute.WIRED

        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> OutputRoute.SPEAKER
        else -> null
    }

    private data class NativeSpatialInfo(
        val available: Boolean,
        val enabled: Boolean,
        val levelLabel: String,
        val reason: String
    )

    private fun inspectNativeSpatializer(manager: AudioManager, route: OutputRoute): NativeSpatialInfo {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S_V2) {
            return NativeSpatialInfo(
                available = false,
                enabled = false,
                levelLabel = "None",
                reason = "Requires Android 12L (API 32) or higher"
            )
        }
        return runCatching {
            val spatializer = manager.spatializer
            val level = spatializer.immersiveAudioLevel
            val levelLabel = when (level) {
                Spatializer.SPATIALIZER_IMMERSIVE_LEVEL_MULTICHANNEL -> "Multichannel"
                Spatializer.SPATIALIZER_IMMERSIVE_LEVEL_NONE -> "None"
                else -> "Supported ($level)"
            }
            val available = spatializer.isAvailable && level != Spatializer.SPATIALIZER_IMMERSIVE_LEVEL_NONE
            val enabled = available && spatializer.isEnabled
            val reason = when {
                !spatializer.isAvailable -> "Not supported by current ${route.label} sink"
                level == Spatializer.SPATIALIZER_IMMERSIVE_LEVEL_NONE -> "Device reports no spatial immersive level"
                enabled -> "Active in system audio settings"
                else -> "Available in system settings, currently turned off"
            }
            NativeSpatialInfo(
                available = available,
                enabled = enabled,
                levelLabel = levelLabel,
                reason = reason
            )
        }.getOrElse {
            NativeSpatialInfo(
                available = false,
                enabled = false,
                levelLabel = "None",
                reason = "System Spatializer query unavailable on this device"
            )
        }
    }
}
