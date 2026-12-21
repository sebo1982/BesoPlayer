package be.sebo.besoplayer.di

import android.content.Context
import androidx.room.Room
import be.sebo.besoplayer.data.local.AppDatabase
import be.sebo.besoplayer.data.local.M3UAccountDao
import be.sebo.besoplayer.data.local.PlaylistItemDao
import be.sebo.besoplayer.data.local.RadioDao
import be.sebo.besoplayer.data.local.EpgDao
import be.sebo.besoplayer.data.local.EpgSourceDao
import be.sebo.besoplayer.data.local.EpgChannelMappingDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

val MIGRATION_14_15 = object : Migration(14, 15) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `playback_progress_new` (`profileId` TEXT NOT NULL DEFAULT 'default', `mediaId` TEXT NOT NULL, `positionMs` INTEGER NOT NULL, `durationMs` INTEGER NOT NULL, `lastUpdated` INTEGER NOT NULL, `seriesTitle` TEXT, `tmdbId` TEXT, PRIMARY KEY(`profileId`, `mediaId`))"
        )
        db.execSQL(
            "INSERT INTO `playback_progress_new` (`profileId`, `mediaId`, `positionMs`, `durationMs`, `lastUpdated`, `seriesTitle`, `tmdbId`) SELECT 'default', `mediaId`, `positionMs`, `durationMs`, `lastUpdated`, `seriesTitle`, `tmdbId` FROM `playback_progress`"
        )
        db.execSQL("DROP TABLE `playback_progress`")
        db.execSQL("ALTER TABLE `playback_progress_new` RENAME TO `playback_progress`")
    }
}

// 29/11/2026 : repère sur le numéro TheMovieDB de l'index de recherche (data/model/PlaylistItemEntity). Seulement un
// index ajouté : aucune donnée touchée. Le nom et la forme sont ceux que Room attend pour Index("tmdbId"), sinon sa
// vérification d'après migration refuserait la base.
val MIGRATION_15_16 = object : Migration(15, 16) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_playlist_items_tmdbId` ON `playlist_items` (`tmdbId`)")
    }
}

// 06/12/2026 : identité facultative d'une box MAG pour les comptes Stalker (sn, device_id, device_id2, stb_type).
// 4 colonnes TEXT nullables ajoutées sans défaut : aucune donnée existante touchée, comptes et progression gardés.
val MIGRATION_16_17 = object : Migration(16, 17) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `m3u_accounts` ADD COLUMN `stalkerSn` TEXT")
        db.execSQL("ALTER TABLE `m3u_accounts` ADD COLUMN `stalkerDeviceId` TEXT")
        db.execSQL("ALTER TABLE `m3u_accounts` ADD COLUMN `stalkerDeviceId2` TEXT")
        db.execSQL("ALTER TABLE `m3u_accounts` ADD COLUMN `stalkerStbType` TEXT")
    }
}

// 21/12/2026 : connexion annoncée (« Link: Ethernet ») et agent personnalisé des comptes Stalker. 2 colonnes TEXT
// nullables ajoutées sans défaut, comme MIGRATION_16_17 : null = Wi-Fi et agent du modèle, comme avant ; aucune
// donnée existante touchée, comptes et progression gardés.
val MIGRATION_17_18 = object : Migration(17, 18) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `m3u_accounts` ADD COLUMN `stalkerLink` TEXT")
        db.execSQL("ALTER TABLE `m3u_accounts` ADD COLUMN `stalkerUserAgent` TEXT")
    }
}

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): AppDatabase {
        return Room.databaseBuilder(
            context,
            AppDatabase::class.java,
            "besoplayer_database"
        )
            .addMigrations(MIGRATION_14_15, MIGRATION_15_16, MIGRATION_16_17, MIGRATION_17_18)
            .fallbackToDestructiveMigration()
            .build()
    }

    @Provides
    fun provideM3UAccountDao(database: AppDatabase): M3UAccountDao {
        return database.m3uAccountDao()
    }

    @Provides
    fun provideRadioDao(database: AppDatabase): RadioDao {
        return database.radioDao()
    }

    @Provides
    fun provideEpgDao(database: AppDatabase): EpgDao {
        return database.epgDao()
    }

    @Provides
    fun provideEpgSourceDao(database: AppDatabase): EpgSourceDao {
        return database.epgSourceDao()
    }

    @Provides
    fun provideEpgChannelMappingDao(database: AppDatabase): EpgChannelMappingDao {
        return database.epgChannelMappingDao()
    }

    @Provides
    fun providePlaybackProgressDao(database: AppDatabase): be.sebo.besoplayer.data.local.PlaybackProgressDao {
        return database.playbackProgressDao()
    }

    @Provides
    fun providePlaylistItemDao(database: AppDatabase): PlaylistItemDao {
        return database.playlistItemDao()
    }
}
