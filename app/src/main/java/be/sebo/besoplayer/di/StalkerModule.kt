package be.sebo.besoplayer.di

import be.sebo.besoplayer.data.repository.StalkerRepository
import be.sebo.besoplayer.util.CacheManager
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
        dnsManager: be.sebo.besoplayer.data.network.DnsManager,
        cacheManager: CacheManager
    ): StalkerRepository {
        return StalkerRepository(dnsManager, cacheManager)
    }
}
