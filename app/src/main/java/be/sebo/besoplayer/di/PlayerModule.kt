package be.sebo.besoplayer.di

import android.content.Context
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import androidx.media3.datasource.okhttp.OkHttpDataSource
import be.sebo.besoplayer.util.DeviceUtils
import okhttp3.OkHttpClient
import java.io.File
import javax.inject.Named
import javax.inject.Singleton

@UnstableApi
@Module
@InstallIn(SingletonComponent::class)
object PlayerModule {

    @Provides
    @Singleton
    fun provideExoPlayer(
        @ApplicationContext context: Context,
        dnsManager: be.sebo.besoplayer.data.network.DnsManager
    ): ExoPlayer {
        // Créer un client OkHttp dédié à la lecture avec DNS personnalisé
        val okHttpClient = OkHttpClient.Builder()
            .connectTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
            .dns(dnsManager)
            .build()

        val httpDataSourceFactory = OkHttpDataSource.Factory(okHttpClient)
            .setUserAgent("Lavf53.32.100")

        val audioAttributes = androidx.media3.common.AudioAttributes.Builder()
            .setUsage(androidx.media3.common.C.USAGE_MEDIA)
            .setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()

        val renderersFactory = DefaultRenderersFactory(context)
            // Décodeurs de l'appareil (MediaCodec, vidéo matérielle zéro-copie) toujours en premier ;
            // FFmpeg ne prend que les sons que l'appareil ne sait pas lire (DTS, TrueHD, AC3 sans licence Dolby...)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            .setEnableDecoderFallback(true)
            .setAllowedVideoJoiningTimeMs(5000)

        val isTv = DeviceUtils.isTv(context)
        // Télé (13/12/2026, lot reserve-vod) : films et épisodes jusqu'à 2 min d'avance, reprise à 10 s après un arrêt,
        // plafond d'un quart du tas ; chaînes en direct exactement comme avant (5 s / 15 s, reprise 3 s).
        // Règles dans util/ReserveLecture, réglage du lecteur dans util/ChargementTele.
        val loadControl: androidx.media3.exoplayer.LoadControl = if (isTv) {
            be.sebo.besoplayer.util.ChargementTele(
                be.sebo.besoplayer.util.ReserveLecture.plafondOctets(Runtime.getRuntime().maxMemory())
            )
        } else {
            // Téléphone : inchangé
            androidx.media3.exoplayer.DefaultLoadControl.Builder()
                .setBufferDurationsMs(
                    10000,  // minBufferMs
                    25000,  // maxBufferMs
                    1500,   // bufferForPlaybackMs
                    3000    // bufferForPlaybackAfterRebufferMs
                )
                .setPrioritizeTimeOverSizeThresholds(false) // Respecter strictement les seuils mémoire pour éviter l'épuisement RAM/GC
                .setBackBuffer(10000, false)
                .build()
        }

        val tsFlags = androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES or
                androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS
        val extractorsFactory = androidx.media3.extractor.DefaultExtractorsFactory()
            .setTsExtractorFlags(tsFlags)

        return ExoPlayer.Builder(context)
            .setRenderersFactory(renderersFactory)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(context, extractorsFactory)
                    .setDataSourceFactory(httpDataSourceFactory)
            )
            .setSeekBackIncrementMs(10000)
            .setSeekForwardIncrementMs(10000)
            .setWakeMode(androidx.media3.common.C.WAKE_MODE_NETWORK)
            .setAudioAttributes(audioAttributes, true)
            .build()
    }

    @Provides
    @Singleton
    @Named("media_cache")
    fun provideCache(@ApplicationContext context: Context): Cache {
        val cacheDir = File(context.cacheDir, "media_cache")
        return SimpleCache(
            cacheDir,
            LeastRecentlyUsedCacheEvictor(100 * 1024 * 1024L),
            StandaloneDatabaseProvider(context)
        )
    }

    @Provides
    @Singleton
    fun provideBesoLinkManager(@ApplicationContext context: Context): be.sebo.besoplayer.service.BesoLinkManager {
        return be.sebo.besoplayer.service.BesoLinkManager(context)
    }
}
