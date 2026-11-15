package com.example.besoplayer.di

import com.example.besoplayer.data.repository.StalkerRepository
import com.example.besoplayer.util.CacheManager
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object StalkerModule {

    @Provides
    @Singleton
    fun provideStalkerRepository(
        dnsManager: com.example.besoplayer.data.network.DnsManager,
        cacheManager: CacheManager
    ): StalkerRepository {
        return StalkerRepository(dnsManager, cacheManager)
    }
}
