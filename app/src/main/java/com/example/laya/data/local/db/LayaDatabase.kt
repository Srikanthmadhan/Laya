package com.example.laya.data.local.db

import androidx.room.Database
import androidx.room.RoomDatabase
import com.example.laya.data.local.db.dao.OnlineActivityDao
import com.example.laya.data.local.db.entity.OnlineHour
import com.example.laya.data.local.db.dao.OnlineStateDao
import com.example.laya.data.local.db.entity.OnlineStateEntity
import com.example.laya.data.local.db.dao.BookmarkDao
import com.example.laya.data.local.db.dao.InsightsDao
import com.example.laya.data.local.db.dao.LyricsDao
import com.example.laya.data.local.db.dao.MissingArtworkDao
import com.example.laya.data.local.db.dao.PlaylistDao
import com.example.laya.data.local.db.dao.QueueDao
import com.example.laya.data.local.db.dao.ResonanceDao
import com.example.laya.data.local.db.dao.SongDao
import com.example.laya.data.local.db.entity.BookmarkEntity
import com.example.laya.data.local.db.entity.LyricsEntity
import com.example.laya.data.local.db.entity.LyricsFtsEntity
import com.example.laya.data.local.db.entity.MissingArtworkEntity
import com.example.laya.data.local.db.entity.PlayEventEntity
import com.example.laya.data.local.db.entity.PlaylistEntity
import com.example.laya.data.local.db.entity.PlaylistSongCrossRef
import com.example.laya.data.local.db.entity.QueueItemEntity
import com.example.laya.data.local.db.entity.QueueStateEntity
import com.example.laya.data.local.db.entity.ResonanceBanditEntity
import com.example.laya.data.local.db.entity.ResonanceEventEntity
import com.example.laya.data.local.db.entity.SongEntity

@Database(
    entities = [
        SongEntity::class,
        PlaylistEntity::class,
        PlaylistSongCrossRef::class,
        LyricsEntity::class,
        LyricsFtsEntity::class,
        PlayEventEntity::class,
        QueueItemEntity::class,
        QueueStateEntity::class,
        BookmarkEntity::class,
        MissingArtworkEntity::class,
        OnlineStateEntity::class,
        OnlineHour::class,
        ResonanceEventEntity::class,
        ResonanceBanditEntity::class
    ],
    version = 7,
    exportSchema = true
)
abstract class LayaDatabase : RoomDatabase() {
    internal abstract fun onlineActivityDao(): OnlineActivityDao
    abstract fun onlineStateDao(): OnlineStateDao
    abstract fun songDao(): SongDao
    abstract fun playlistDao(): PlaylistDao
    abstract fun lyricsDao(): LyricsDao
    abstract fun insightsDao(): InsightsDao
    abstract fun queueDao(): QueueDao
    abstract fun bookmarkDao(): BookmarkDao
    abstract fun missingArtworkDao(): MissingArtworkDao
    abstract fun resonanceDao(): ResonanceDao
}
