package com.example.besoplayer

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import coil.ImageLoader
import coil.ImageLoaderFactory
import com.example.besoplayer.util.DeviceUtils
import com.google.android.gms.cast.tv.CastReceiverContext
import dagger.hilt.android.HiltAndroidApp
import okhttp3.OkHttpClient
import javax.inject.Inject

import coil.disk.DiskCache
import coil.memory.MemoryCache

@HiltAndroidApp
class VideoStreamerApp : Application(), ImageLoaderFactory {
    
    @Inject
    lateinit var okHttpClient: OkHttpClient

    override fun newImageLoader(): ImageLoader {
        val isTv = DeviceUtils.isTv(this)
        return ImageLoader.Builder(this)
            .okHttpClient(okHttpClient)
            .components {
                add(coil.decode.VideoFrameDecoder.Factory())
            }
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(if (isTv) 0.12 else 0.20)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("image_cache"))
                    .maxSizeBytes(if (isTv) 100L * 1024 * 1024 else 250L * 1024 * 1024)
                    .build()
            }
            .crossfade(true)
            .respectCacheHeaders(false)
            .build()
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()

        // Initialisation de Cast Connect pour Android TV (sécurisée contre les crashs sur Sony TV/Play Services)
        if (DeviceUtils.isTv(this)) {
            try {
                val googleApiAvailability = com.google.android.gms.common.GoogleApiAvailability.getInstance()
                val resultCode = googleApiAvailability.isGooglePlayServicesAvailable(this)
                if (resultCode == com.google.android.gms.common.ConnectionResult.SUCCESS) {
                    CastReceiverContext.initInstance(this)
                }
            } catch (t: Throwable) {
                // Capturer Throwable (y compris NoClassDefFoundError / UnsatisfiedLinkError sur TV Sony)
                android.util.Log.e("VideoStreamerApp", "Failed to initialize CastReceiverContext on TV", t)
            }
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val name = "Lecture Radio"
            val descriptionText = "Contrôles de lecture pour la radio"
            val importance = NotificationManager.IMPORTANCE_HIGH
            val channel = NotificationChannel("radio_playback_channel", name, importance).apply {
                description = descriptionText
                setShowBadge(true)
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            }
            val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            notificationManager.createNotificationChannel(channel)
        }
    }
}
