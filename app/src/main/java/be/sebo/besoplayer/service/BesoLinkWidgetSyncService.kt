package be.sebo.besoplayer.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import be.sebo.besoplayer.MainActivity
import be.sebo.besoplayer.R
import be.sebo.besoplayer.data.preferences.SettingsDataStore
import be.sebo.besoplayer.widget.RemoteWidgetProvider
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.firstOrNull
import javax.inject.Inject

/**
 * Service d'arrière-plan sur le mobile (télécommande) qui écoute passivement les retours d'état de la TV
 * et affiche une Notification Multimédia sur l'Écran de Verrouillage.
 */
@AndroidEntryPoint
class BesoLinkWidgetSyncService : Service() {

    @Inject
    lateinit var besoLink: BesoLinkManager

    @Inject
    lateinit var settingsDataStore: SettingsDataStore

    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var lastTitle: String? = null
    private var lastIsPlaying: Boolean = false

    // Nom de la télé, lu en arrière-plan (plus de lecture bloquante à chaque notification)
    @Volatile
    private var tvName: String = "Téléviseur"

    // Dernière réponse de la télé : sans réponse pendant SANS_REPONSE_MAX_MS, le service s'arrête
    @Volatile
    private var derniereReponseTv: Long = SystemClock.elapsedRealtime()

    companion object {
        private const val NOTIFICATION_ID = 8282
        private const val CHANNEL_ID = "besolink_remote_lockscreen"
        
        const val ACTION_NOTIF_COMMAND = "be.sebo.besoplayer.action.NOTIF_COMMAND"
        const val EXTRA_COMMAND_KEY = "extra_command_key"

        // Interrogation de la télé une fois par minute (avant : toutes les 5 s, mesure du 21/11/2026) :
        // la télé prévient d'elle-même à chaque changement, la question dit seulement « j'écoute ».
        // Arrêt après 3 min sans réponse (télé éteinte, autre réseau ou aucune télé reliée)
        private val INTERVALLE_MS = be.sebo.besoplayer.util.RythmeBesoLink.QUESTION_ARRIERE_PLAN_MS
        private const val SANS_REPONSE_MAX_MS = 3 * 60_000L
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @androidx.media3.common.util.UnstableApi
    override fun onCreate() {
        super.onCreate()
        Log.d("BesoLinkSync", "Service de synchronisation et notification écran de verrouillage démarré")
        
        createNotificationChannel()
        try {
            val notif = buildNotification(lastTitle, lastIsPlaying)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                // Type « appareil connecté » : piloter la télé sur le réseau, sans la limite
                // de 6 h par jour du type dataSync (Android 15 et plus)
                startForeground(NOTIFICATION_ID, notif, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            } else {
                startForeground(NOTIFICATION_ID, notif)
            }
        } catch (e: Exception) {
            Log.e("BesoLinkSync", "Error starting foreground service: ${e.message}")
        }
        
        // Démarrer le serveur BesoLink sur le mobile pour recevoir les paquets "STATE" de la TV
        besoLink.startServer(force = true)

        // Écouter les commandes reçues (notamment STATE)
        serviceScope.launch {
            besoLink.receivedCommand.collect { command ->
                if (command is BesoLinkManager.BesoLinkCommand.State) {
                    derniereReponseTv = SystemClock.elapsedRealtime()
                    // 1. Sauvegarder les nouvelles infos de lecture
                    settingsDataStore.savePlaybackState(
                        title = command.title,
                        position = command.position,
                        duration = command.duration
                    )

                    // Sauvegarder l'adresse MAC si présente pour le Wake-on-LAN
                    if (!command.mac.isNullOrEmpty()) {
                        val currentIp = settingsDataStore.lastTvIp.firstOrNull()
                        val currentPort = settingsDataStore.lastTvPort.firstOrNull() ?: 8080
                        val currentName = settingsDataStore.lastTvName.firstOrNull() ?: "TV"
                        if (!currentIp.isNullOrEmpty()) {
                            settingsDataStore.saveLastTv(currentIp, currentPort, currentName, command.mac)
                        }
                    }
                    
                    // 2. Mettre à jour la notification multimédia de l'écran de verrouillage
                    lastTitle = command.title
                    lastIsPlaying = command.isPlaying
                    showOrUpdateNotification(command.title, command.isPlaying)

                    // 3. Notifier le Widget qu'il doit se mettre à jour graphiquement avec les données en direct
                    RemoteWidgetProvider.updateWidgetsNow(
                        context = applicationContext,
                        title = command.title,
                        positionMs = command.position,
                        durationMs = command.duration,
                        isPlaying = command.isPlaying
                    )
                }
            }
        }

        // Nom de la télé pour la notification, tenu à jour sans bloquer
        serviceScope.launch {
            settingsDataStore.lastTvName.collect { nom -> tvName = nom ?: "Téléviseur" }
        }

        // Interroger la TV périodiquement pour garder le Widget et la télécommande à jour,
        // et s'arrêter proprement quand elle ne répond plus
        serviceScope.launch {
            while (isActive) {
                if (SystemClock.elapsedRealtime() - derniereReponseTv > SANS_REPONSE_MAX_MS) {
                    Log.d("BesoLinkSync", "La télé ne répond plus : arrêt du service de télécommande")
                    arreter()
                    break
                }
                try {
                    val ip = settingsDataStore.lastTvIp.firstOrNull()
                    val port = settingsDataStore.lastTvPort.firstOrNull() ?: 8080
                    if (!ip.isNullOrEmpty()) {
                        besoLink.sendGetStateCommandToHost(ip, port)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w("BesoLinkSync", "Interrogation de la télé impossible : ${e.message}")
                }
                delay(INTERVALLE_MS)
            }
        }
    }

    @androidx.media3.common.util.UnstableApi
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Chaque demande (retour dans l'appli, bouton de la notification) relance l'attente de la télé
        derniereReponseTv = SystemClock.elapsedRealtime()
        if (intent?.action == ACTION_NOTIF_COMMAND) {
            val key = intent.getStringExtra(EXTRA_COMMAND_KEY)
            if (key != null) {
                serviceScope.launch {
                    val ip = settingsDataStore.lastTvIp.firstOrNull()
                    val port = settingsDataStore.lastTvPort.firstOrNull()
                    if (!ip.isNullOrEmpty() && port != null) {
                        besoLink.sendRemoteCommandToHost(ip, port, key)
                        
                        // Optimisation visuelle immédiate
                        if (key == "PLAY") {
                            lastIsPlaying = true
                            showOrUpdateNotification(lastTitle, true)
                        } else if (key == "PAUSE") {
                            lastIsPlaying = false
                            showOrUpdateNotification(lastTitle, false)
                        }
                    }
                }
            }
        }
        // Pas de relance automatique par Android en arrière-plan : le service reprend
        // quand l'appli revient au premier plan
        return START_NOT_STICKY
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Télécommande Écran de Verrouillage",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Contrôles multimédias BesoPlayer sur votre écran de verrouillage"
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                setShowBadge(false)
            }
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }
    }

    @androidx.media3.common.util.UnstableApi
    private fun buildNotification(title: String?, isPlaying: Boolean): Notification {
        val displayTitle = title ?: "Aucun flux en cours"
        // Nom de la télé : champ tvName, tenu à jour en arrière-plan

        val activityIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentIntent = PendingIntent.getActivity(
            this, 0, activityIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val mediaStyle = androidx.media.app.NotificationCompat.MediaStyle()
            .setShowActionsInCompactView(0, 1, 2)

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            // Silhouette blanche sur fond transparent, comme Android l'exige : le logo en couleur, sans transparence,
            // donnait un carré uni (26/11/2026, outil d'icônes)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(displayTitle)
            .setContentText("Connecté à $tvName")
            .setContentIntent(contentIntent)
            .setOngoing(isPlaying)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setStyle(mediaStyle)

        builder.addAction(
            android.R.drawable.ic_media_rew,
            "-1m",
            getPendingIntentAction("REWIND")
        )

        if (isPlaying) {
            builder.addAction(
                android.R.drawable.ic_media_pause,
                "Pause",
                getPendingIntentAction("PAUSE")
            )
        } else {
            builder.addAction(
                android.R.drawable.ic_media_play,
                "Play",
                getPendingIntentAction("PLAY")
            )
        }

        builder.addAction(
            android.R.drawable.ic_media_ff,
            "+1m",
            getPendingIntentAction("FAST_FORWARD")
        )

        return builder.build()
    }

    @androidx.media3.common.util.UnstableApi
    private fun showOrUpdateNotification(title: String?, isPlaying: Boolean) {
        val notif = buildNotification(title, isPlaying)
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID, notif)
    }

    private fun getPendingIntentAction(key: String): PendingIntent {
        val intent = Intent(this, BesoLinkWidgetSyncService::class.java).apply {
            action = ACTION_NOTIF_COMMAND
            putExtra(EXTRA_COMMAND_KEY, key)
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getService(this, key.hashCode(), intent, flags)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /**
     * Android 15 et plus : temps maximal atteint pour ce type de service.
     * On s'arrête proprement au lieu de laisser Android fermer l'appli.
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        Log.w("BesoLinkSync", "Temps maximal atteint (type $fgsType) : arrêt du service")
        arreter()
    }

    /** Arrêt propre : retire la notification et libère le service. */
    private fun arreter() {
        try {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } catch (_: Exception) {
        }
        stopSelf()
    }

    override fun onDestroy() {
        super.onDestroy()
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.cancel(NOTIFICATION_ID)
        serviceScope.cancel()
    }
}
