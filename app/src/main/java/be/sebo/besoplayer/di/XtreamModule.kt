package be.sebo.besoplayer.di

import be.sebo.besoplayer.data.repository.XtreamRepository
import be.sebo.besoplayer.util.CacheManager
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
        dnsManager: be.sebo.besoplayer.data.network.DnsManager,
        cacheManager: CacheManager
    ): XtreamRepository {
        return XtreamRepository(dnsManager, cacheManager)
    }
}
