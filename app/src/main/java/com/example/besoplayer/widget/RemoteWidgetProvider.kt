package com.example.besoplayer.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.example.besoplayer.R
import com.example.besoplayer.data.preferences.SettingsDataStore
import com.example.besoplayer.service.BesoLinkManager
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import java.util.concurrent.TimeUnit
import javax.inject.Inject

@AndroidEntryPoint
class RemoteWidgetProvider : AppWidgetProvider() {

    @Inject
    lateinit var besoLinkManager: BesoLinkManager

    @Inject
    lateinit var settingsDataStore: SettingsDataStore

    companion object {
        const val ACTION_REMOTE_COMMAND = "com.example.besoplayer.action.REMOTE_COMMAND"
        const val ACTION_SEEK_COMMAND = "com.example.besoplayer.action.SEEK_COMMAND"
        const val ACTION_POWER_ON = "com.example.besoplayer.action.POWER_ON"
        const val EXTRA_KEY_CODE = "extra_key_code"
        const val EXTRA_SEEK_OFFSET = "extra_seek_offset"

        // Travail court du module hors du fil principal (remplace les lectures bloquantes et GlobalScope)
        private val widgetScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        // Android laisse une dizaine de secondes à un module pour finir son travail
        private const val DELAI_MAX_MS = 8_000L

        fun schedulePeriodicWork(context: Context) {
            try {
                val request = PeriodicWorkRequestBuilder<WidgetSyncWorker>(15, TimeUnit.MINUTES).build()
                WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                    "besolink_widget_sync",
                    ExistingPeriodicWorkPolicy.KEEP,
                    request
                )
            } catch (e: Exception) {
                android.util.Log.e("RemoteWidgetProvider", "Erreur schedulePeriodicWork: ${e.message}")
            }
        }

        fun buildViews(
            context: Context,
            tvName: String?,
            nowPlaying: String?,
            currentPos: Long,
            duration: Long,
            isPlaying: Boolean
        ): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.remote_widget)

            if (!tvName.isNullOrEmpty()) {
                views.setTextViewText(R.id.txt_title, "Télécommande : $tvName")
            } else {
                views.setTextViewText(R.id.txt_title, "BesoPlayer Remote")
            }

            if (!nowPlaying.isNullOrEmpty()) {
                views.setTextViewText(R.id.txt_now_playing, "En cours : $nowPlaying")
                views.setViewVisibility(R.id.txt_now_playing, android.view.View.VISIBLE)

                if (duration > 0) {
                    views.setTextViewText(R.id.txt_widget_progress, " / ${formatTime(duration)}")

                    // Chronomètre autonome géré directement par le système Android à l'écran
                    val baseTime = android.os.SystemClock.elapsedRealtime() - currentPos
                    views.setChronometer(R.id.widget_chrono, baseTime, "%s", isPlaying)

                    val pct = ((currentPos.toDouble() / duration.toDouble()) * 1000).toInt().coerceIn(0, 1000)
                    views.setProgressBar(R.id.widget_progress_bar, 1000, pct, false)

                    views.setViewVisibility(R.id.layout_progress, android.view.View.VISIBLE)
                } else {
                    views.setViewVisibility(R.id.layout_progress, android.view.View.GONE)
                }
            } else {
                views.setViewVisibility(R.id.txt_now_playing, android.view.View.GONE)
                views.setViewVisibility(R.id.layout_progress, android.view.View.GONE)
            }

            views.setInt(R.id.btn_widget_power, "setColorFilter", android.graphics.Color.RED)
            views.setOnClickPendingIntent(R.id.btn_widget_power, getPowerPendingIntent(context))

            views.setOnClickPendingIntent(R.id.btn_widget_rewind_10m, getSeekPendingIntent(context, -600000L))
            views.setOnClickPendingIntent(R.id.btn_widget_rewind_5m, getSeekPendingIntent(context, -300000L))
            views.setOnClickPendingIntent(R.id.btn_widget_rewind_1m, getSeekPendingIntent(context, -60000L))
            views.setOnClickPendingIntent(R.id.btn_widget_forward_1m, getSeekPendingIntent(context, 60000L))
            views.setOnClickPendingIntent(R.id.btn_widget_forward_5m, getSeekPendingIntent(context, 300000L))
            views.setOnClickPendingIntent(R.id.btn_widget_forward_10m, getSeekPendingIntent(context, 600000L))

            views.setOnClickPendingIntent(R.id.btn_up, getPendingIntent(context, "UP"))
            views.setOnClickPendingIntent(R.id.btn_down, getPendingIntent(context, "DOWN"))
            views.setOnClickPendingIntent(R.id.btn_left, getPendingIntent(context, "LEFT"))
            views.setOnClickPendingIntent(R.id.btn_right, getPendingIntent(context, "RIGHT"))
            views.setOnClickPendingIntent(R.id.btn_ok, getPendingIntent(context, "OK"))
            views.setOnClickPendingIntent(R.id.btn_back, getPendingIntent(context, "BACK"))
            views.setOnClickPendingIntent(R.id.btn_home, getPendingIntent(context, "HOME"))
            views.setOnClickPendingIntent(R.id.btn_vol_up, getPendingIntent(context, "VOL_UP"))
            views.setOnClickPendingIntent(R.id.btn_vol_down, getPendingIntent(context, "VOL_DOWN"))
            views.setOnClickPendingIntent(R.id.btn_play, getPendingIntent(context, "PLAY"))
            views.setOnClickPendingIntent(R.id.btn_pause, getPendingIntent(context, "PAUSE"))
            views.setOnClickPendingIntent(R.id.btn_stop, getPendingIntent(context, "STOP"))

            return views
        }

        /** Met à jour le module tout de suite, sans bloquer l'appelant : le travail se fait en arrière-plan. */
        fun updateWidgetsNow(
            context: Context,
            title: String?,
            positionMs: Long,
            durationMs: Long,
            isPlaying: Boolean
        ) {
            val appContext = context.applicationContext
            widgetScope.launch {
                try {
                    val appWidgetManager = AppWidgetManager.getInstance(appContext)
                    val component = ComponentName(appContext, RemoteWidgetProvider::class.java)
                    val appWidgetIds = appWidgetManager.getAppWidgetIds(component)
                    if (appWidgetIds.isEmpty()) return@launch

                    val tvName = try {
                        SettingsDataStore(appContext).lastTvName.firstOrNull()
                    } catch (e: Exception) { null }

                    val views = buildViews(appContext, tvName, title, positionMs, durationMs, isPlaying)
                    for (id in appWidgetIds) {
                        appWidgetManager.updateAppWidget(id, views)
                    }
                } catch (e: Exception) {
                    android.util.Log.e("RemoteWidgetProvider", "Erreur updateWidgetsNow: ${e.message}")
                }
            }
        }

        private fun getPendingIntent(context: Context, key: String): PendingIntent {
            val intent = Intent(context, RemoteWidgetProvider::class.java).apply {
                action = ACTION_REMOTE_COMMAND
                putExtra(EXTRA_KEY_CODE, key)
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            return PendingIntent.getBroadcast(context, key.hashCode(), intent, flags)
        }

        private fun getPowerPendingIntent(context: Context): PendingIntent {
            val intent = Intent(context, RemoteWidgetProvider::class.java).apply {
                action = ACTION_POWER_ON
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            return PendingIntent.getBroadcast(context, ACTION_POWER_ON.hashCode(), intent, flags)
        }

        private fun getSeekPendingIntent(context: Context, offsetMs: Long): PendingIntent {
            val intent = Intent(context, RemoteWidgetProvider::class.java).apply {
                action = ACTION_SEEK_COMMAND
                putExtra(EXTRA_SEEK_OFFSET, offsetMs)
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            return PendingIntent.getBroadcast(context, offsetMs.hashCode(), intent, flags)
        }

        private fun formatTime(ms: Long): String {
            val totalSeconds = ms / 1000
            val hours = totalSeconds / 3600
            val minutes = (totalSeconds % 3600) / 60
            val seconds = totalSeconds % 60
            return if (hours > 0) {
                String.format(java.util.Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
            } else {
                String.format(java.util.Locale.US, "%02d:%02d", minutes, seconds)
            }
        }
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        schedulePeriodicWork(context)
        // Réglages lus hors du fil principal ; goAsync fait patienter Android jusqu'à la fin
        val enCours: android.content.BroadcastReceiver.PendingResult? = goAsync()
        widgetScope.launch {
            try {
                withTimeout(DELAI_MAX_MS) {
                    val nowPlaying = settingsDataStore.lastPlayingTitle.firstOrNull()
                    val currentPos = settingsDataStore.lastPlayingPosition.firstOrNull() ?: 0L
                    val duration = settingsDataStore.lastPlayingDuration.firstOrNull() ?: 0L
                    val tvName = settingsDataStore.lastTvName.firstOrNull()

                    val views = buildViews(context, tvName, nowPlaying, currentPos, duration, isPlaying = duration > 0 && currentPos < duration)
                    for (appWidgetId in appWidgetIds) {
                        appWidgetManager.updateAppWidget(appWidgetId, views)
                    }

                    // Demander son état à la télé pour rafraîchir le module
                    val ip = settingsDataStore.lastTvIp.firstOrNull()
                    val port = settingsDataStore.lastTvPort.firstOrNull()
                    if (!ip.isNullOrEmpty() && port != null) {
                        besoLinkManager.sendGetStateCommandToHost(ip, port)
                    }
                }
            } catch (e: Exception) {
                android.util.Log.e("RemoteWidgetProvider", "Erreur onUpdate: ${e.message}")
            } finally {
                enCours?.finish()
            }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)

        // Les mises à jour du module passent par onUpdate ; ici, seulement ses boutons
        val action = intent.action ?: return
        if (action != ACTION_REMOTE_COMMAND && action != ACTION_SEEK_COMMAND && action != ACTION_POWER_ON) return

        val enCours: android.content.BroadcastReceiver.PendingResult? = goAsync()
        widgetScope.launch {
            try {
                withTimeout(DELAI_MAX_MS) { executerBouton(intent, action) }
            } catch (e: Exception) {
                android.util.Log.e("RemoteWidgetProvider", "Erreur bouton du module: ${e.message}")
            } finally {
                enCours?.finish()
            }
        }
    }

    private suspend fun executerBouton(intent: Intent, action: String) {
        val ip = settingsDataStore.lastTvIp.firstOrNull()
        val port = settingsDataStore.lastTvPort.firstOrNull()

        if (action == ACTION_POWER_ON) {
            val mac = settingsDataStore.lastTvMac.firstOrNull()
            if (!mac.isNullOrEmpty() && !ip.isNullOrEmpty()) {
                com.example.besoplayer.util.DeviceUtils.sendWakeOnLan(mac, ip)
            } else {
                com.example.besoplayer.util.DeviceUtils.sendWakeOnLan("FF:FF:FF:FF:FF:FF", "255.255.255.255")
            }
            if (!ip.isNullOrEmpty() && port != null) {
                besoLinkManager.sendRemoteCommandToHost(ip, port, "POWER")
            }
            return
        }

        if (ip.isNullOrEmpty() || port == null) return

        when (action) {
            ACTION_REMOTE_COMMAND -> {
                val key = intent.getStringExtra(EXTRA_KEY_CODE)
                if (key != null) {
                    besoLinkManager.sendRemoteCommandToHost(ip, port, key)
                    besoLinkManager.sendGetStateCommandToHost(ip, port)
                }
            }
            ACTION_SEEK_COMMAND -> {
                val offsetMs = intent.getLongExtra(EXTRA_SEEK_OFFSET, 0L)
                val currentPos = settingsDataStore.lastPlayingPosition.firstOrNull() ?: 0L
                val duration = settingsDataStore.lastPlayingDuration.firstOrNull() ?: 0L
                if (duration > 0) {
                    val targetPos = (currentPos + offsetMs).coerceIn(0L, duration)
                    besoLinkManager.sendSeekCommandToHost(ip, port, targetPos)
                    besoLinkManager.sendGetStateCommandToHost(ip, port)
                }
            }
        }
    }
}
