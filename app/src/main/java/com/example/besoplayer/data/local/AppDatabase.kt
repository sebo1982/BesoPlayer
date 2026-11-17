package com.example.besoplayer.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import com.example.besoplayer.data.model.M3UAccount
import com.example.besoplayer.data.model.RadioItem
import com.example.besoplayer.data.model.EpgProgram
import com.example.besoplayer.data.model.EpgSource
import com.example.besoplayer.data.model.EpgChannelMapping
import com.example.besoplayer.data.model.PlaybackProgress
import com.example.besoplayer.data.model.PlaylistItemEntity
import com.example.besoplayer.data.model.PlaylistItemFtsEntity

@Database(
    entities = [
        M3UAccount::class,
        RadioItem::class,
        EpgProgram::class,
        EpgSource::class,
        EpgChannelMapping::class,
        PlaybackProgress::class,
        PlaylistItemEntity::class,
        PlaylistItemFtsEntity::class
    ],
    version = 15,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun m3uAccountDao(): M3UAccountDao
    abstract fun radioDao(): RadioDao
    abstract fun epgDao(): EpgDao
    abstract fun epgSourceDao(): EpgSourceDao
    abstract fun epgChannelMappingDao(): EpgChannelMappingDao
    abstract fun playbackProgressDao(): PlaybackProgressDao
    abstract fun playlistItemDao(): PlaylistItemDao
}
