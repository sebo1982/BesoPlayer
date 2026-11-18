@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package com.example.besoplayer.di

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadManager.DEFAULT_MIN_RETRY_COUNT
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import java.util.concurrent.Executors
import javax.inject.Named
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DownloadModule {

    @Provides
    @Singleton
    @Named("download_cache")
    fun provideDownloadCache(@ApplicationContext context: Context): Cache {
        val downloadDirectory = File(context.getExternalFilesDir(null), "downloads")
        return SimpleCache(
            downloadDirectory,
            NoOpCacheEvictor(), // Ne supprime jamais les fichiers
            StandaloneDatabaseProvider(context)
        )
    }

    @OptIn(UnstableApi::class)
    @Provides
    @Singleton
    fun provideDownloadManager(
        @ApplicationContext context: Context,
        @Named("download_cache") cache: Cache
    ): DownloadManager {
        return DownloadManager(
            context,
            StandaloneDatabaseProvider(context),
            cache,
            androidx.media3.datasource.DefaultHttpDataSource.Factory(),
            Executors.newFixedThreadPool(2)
        ).apply {
            minRetryCount = DEFAULT_MIN_RETRY_COUNT
            maxParallelDownloads = 3
        }
    }
}