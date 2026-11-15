package com.example.besoplayer.widget

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.besoplayer.data.preferences.SettingsDataStore
import com.example.besoplayer.service.BesoLinkManager
import kotlinx.coroutines.flow.firstOrNull

class WidgetSyncWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        return try {
            val settingsDataStore = SettingsDataStore(applicationContext)
            val besoLink = BesoLinkManager(applicationContext)

            val ip = settingsDataStore.lastTvIp.firstOrNull()
            val port = settingsDataStore.lastTvPort.firstOrNull() ?: 8080

            if (!ip.isNullOrBlank()) {
                besoLink.requestStateFromHost(ip, port)
                
                // Petit délai pour recevoir la réponse TCP
                kotlinx.coroutines.delay(800)
                
                val title = settingsDataStore.lastPlayingTitle.firstOrNull()
                val position = settingsDataStore.lastPlayingPosition.firstOrNull() ?: 0L
                val duration = settingsDataStore.lastPlayingDuration.firstOrNull() ?: 0L
                
                RemoteWidgetProvider.updateWidgetsNow(
                    context = applicationContext,
                    title = title,
                    positionMs = position,
                    durationMs = duration,
                    isPlaying = duration > 0 && position < duration
                )
            }
            Result.success()
        } catch (e: Exception) {
            Result.failure()
        }
    }
}
