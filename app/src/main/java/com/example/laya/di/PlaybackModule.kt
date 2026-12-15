package com.example.laya.di

import com.example.laya.playback.player.AutoplayProvider
import com.example.laya.playback.player.LayaAutoplayProvider
import com.example.laya.playback.player.QueueEngine
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class PlaybackBindingModule {
    @Binds
    @Singleton
    abstract fun bindAutoplayProvider(impl: LayaAutoplayProvider): AutoplayProvider
}

@Module
@InstallIn(SingletonComponent::class)
object PlaybackModule {

    @Provides
    @Singleton
    fun provideQueueEngine(autoplayProvider: LayaAutoplayProvider): QueueEngine {
        return QueueEngine(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
            dispatcher = Dispatchers.Main.immediate,
            autoplayProvider = autoplayProvider,
            recordingIdentity = autoplayProvider::recording
        )
    }
}
