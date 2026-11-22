package be.sebo.besoplayer.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import be.sebo.besoplayer.data.model.M3UAccount
import be.sebo.besoplayer.data.model.RadioItem
import be.sebo.besoplayer.data.model.EpgProgram
import be.sebo.besoplayer.data.model.EpgSource
import be.sebo.besoplayer.data.model.EpgChannelMapping
import be.sebo.besoplayer.data.model.PlaybackProgress
import be.sebo.besoplayer.data.model.PlaylistItemEntity
import be.sebo.besoplayer.data.model.PlaylistItemFtsEntity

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
