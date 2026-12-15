package com.example.laya.playback.player

import android.util.Log
import com.example.laya.BuildConfig

object PlaybackTrace {
    private const val TAG = "PlaybackTrace"

    fun logCall(method: String, caller: String, mediaId: String? = null, details: String = "") {
        if (!BuildConfig.DEBUG) return
        val timestamp = System.currentTimeMillis()
        val mediaStr = mediaId?.let { " [mediaId=$it]" } ?: ""
        val detailStr = if (details.isNotEmpty()) " ($details)" else ""
        Log.d(TAG, "[$timestamp] CALL: $method by $caller$mediaStr$detailStr")
    }

    fun logEvent(event: String, mediaId: String? = null, details: String = "") {
        if (!BuildConfig.DEBUG) return
        val timestamp = System.currentTimeMillis()
        val mediaStr = mediaId?.let { " [mediaId=$it]" } ?: ""
        val detailStr = if (details.isNotEmpty()) " ($details)" else ""
        Log.d(TAG, "[$timestamp] EVENT: $event$mediaStr$detailStr")
    }
}
