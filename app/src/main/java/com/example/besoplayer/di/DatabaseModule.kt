package com.example.besoplayer.di

import android.content.Context
import androidx.room.Room
import com.example.besoplayer.data.local.AppDatabase
import com.example.besoplayer.data.local.M3UAccountDao
import com.example.besoplayer.data.local.PlaylistItemDao
import com.example.besoplayer.data.local.RadioDao
import com.example.besoplayer.data.local.EpgDao
import com.example.besoplayer.data.local.EpgSourceDao
import com.example.besoplayer.data.local.EpgChannelMappingDao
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
            .addMigrations(MIGRATION_14_15)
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
    fun providePlaybackProgressDao(database: AppDatabase): com.example.besoplayer.data.local.PlaybackProgressDao {
        return database.playbackProgressDao()
    }

    @Provides
    fun providePlaylistItemDao(database: AppDatabase): PlaylistItemDao {
        return database.playlistItemDao()
    }
}
