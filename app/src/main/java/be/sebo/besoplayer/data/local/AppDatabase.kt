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
    // 16 (29/11/2026) : repère sur playlist_items.tmdbId, ajouté par MIGRATION_15_16 (di/DatabaseModule). Toute
    // nouvelle version DOIT avoir sa migration : sans elle, fallbackToDestructiveMigration efface la base entière,
    // comptes et progression compris.
    // 17 (06/12/2026) : 4 colonnes d'identité Stalker (stalkerSn, stalkerDeviceId, stalkerDeviceId2, stalkerStbType)
    // sur m3u_accounts, ajoutées par MIGRATION_16_17.
    // 18 (21/12/2026) : connexion annoncée et agent personnalisé des comptes Stalker (stalkerLink, stalkerUserAgent)
    // sur m3u_accounts, ajoutés par MIGRATION_17_18.
    version = 18,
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
