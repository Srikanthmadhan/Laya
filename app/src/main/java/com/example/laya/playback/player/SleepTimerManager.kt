package com.example.laya.playback.player

import android.os.CountDownTimer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

sealed class SleepTimerMode {
    data object None : SleepTimerMode()
    data class Minutes(val totalMinutes: Int) : SleepTimerMode()
    data object EndOfSong : SleepTimerMode()
    data object EndOfQueue : SleepTimerMode()
}

@Singleton
class SleepTimerManager @Inject constructor() {
    private var countDownTimer: CountDownTimer? = null

    private val _mode = MutableStateFlow<SleepTimerMode>(SleepTimerMode.None)
    val mode: StateFlow<SleepTimerMode> = _mode.asStateFlow()

    private val _remainingSeconds = MutableStateFlow(0)
    val remainingSeconds: StateFlow<Int> = _remainingSeconds.asStateFlow()

    fun startTimerMinutes(minutes: Int, onFinishAction: () -> Unit) {
        cancel()
        _mode.value = SleepTimerMode.Minutes(minutes)
        _remainingSeconds.value = minutes * 60
        val millis = minutes * 60 * 1000L

        countDownTimer = object : CountDownTimer(millis, 1000L) {
            override fun onTick(millisUntilFinished: Long) {
                _remainingSeconds.value = (millisUntilFinished / 1000L).toInt()
            }

            override fun onFinish() {
                _remainingSeconds.value = 0
                _mode.value = SleepTimerMode.None
                onFinishAction()
            }
        }.start()
    }

    fun setEndOfSongMode() {
        cancel()
        _mode.value = SleepTimerMode.EndOfSong
    }

    fun setEndOfQueueMode() {
        cancel()
        _mode.value = SleepTimerMode.EndOfQueue
    }

    internal fun stopAtSongBoundary(): Boolean {
        if (_mode.value != SleepTimerMode.EndOfSong) return false
        cancel()
        return true
    }

    internal fun stopAtQueueBoundary(): Boolean {
        if (_mode.value != SleepTimerMode.EndOfQueue) return false
        cancel()
        return true
    }

    fun cancel() {
        countDownTimer?.cancel()
        countDownTimer = null
        _mode.value = SleepTimerMode.None
        _remainingSeconds.value = 0
    }
}
