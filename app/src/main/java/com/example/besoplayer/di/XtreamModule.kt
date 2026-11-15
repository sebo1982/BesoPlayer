package com.example.besoplayer.di

import com.example.besoplayer.data.repository.XtreamRepository
import com.example.besoplayer.util.CacheManager
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object XtreamModule {

    @Provides
    @Singleton
    fun provideXtreamRepository(
        dnsManager: com.example.besoplayer.data.network.DnsManager,
        cacheManager: CacheManager
    ): XtreamRepository {
        return XtreamRepository(dnsManager, cacheManager)
    }
}
