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
        ).fallbackToDestructiveMigration()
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
