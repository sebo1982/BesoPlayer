package com.example.besoplayer.service

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.*
import com.example.besoplayer.MainActivity
import com.example.besoplayer.data.repository.BackupRepository
import com.example.besoplayer.data.repository.RadioRepository
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import javax.inject.Inject

@UnstableApi
@AndroidEntryPoint
class PlaybackService : MediaSessionService() {

    @Inject
    lateinit var player: ExoPlayer

    @Inject
    lateinit var radioRepository: RadioRepository

    @Inject
    lateinit var backupRepository: BackupRepository

    @Inject
    lateinit var besoLink: BesoLinkManager

    private var mediaSession: MediaSession? = null
    private val serviceScope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    override fun onCreate() {
        super.onCreate()

        if (com.example.besoplayer.util.DeviceUtils.isTv(this)) {
            besoLink.startServer()
            serviceScope.launch {
                besoLink.receivedCommand.collect { command ->
                    when (command) {
                        is BesoLinkManager.BesoLinkCommand.Play -> handleRemotePlay(command.item, command.position)
                        is BesoLinkManager.BesoLinkCommand.Backup -> handleRemoteBackup(command.data)
                        is BesoLinkManager.BesoLinkCommand.Remote -> { /* Handled by MainActivity */ }
                        is BesoLinkManager.BesoLinkCommand.Seek -> {}
                        is BesoLinkManager.BesoLinkCommand.State -> {}
                        is BesoLinkManager.BesoLinkCommand.GetState -> {}
                        is BesoLinkManager.BesoLinkCommand.Text -> { /* Handled by MainActivity */ }
                        is BesoLinkManager.BesoLinkCommand.KeyboardState -> { /* Handled by MainActivity/RemoteControl */ }
                    }
                }
            }
        }
        
        val intent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this, 0, intent, 
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val prevButton = CommandButton.Builder()
            .setDisplayName("Précédent")
            .setIconResId(android.R.drawable.ic_media_previous)
            .setSessionCommand(SessionCommand("ACTION_PREV", Bundle.EMPTY))
            .build()

        val nextButton = CommandButton.Builder()
            .setDisplayName("Suivant")
            .setIconResId(android.R.drawable.ic_media_next)
            .setSessionCommand(SessionCommand("ACTION_NEXT", Bundle.EMPTY))
            .build()

        val stopButton = CommandButton.Builder()
            .setDisplayName("Arrêter")
            .setIconResId(android.R.drawable.ic_menu_close_clear_cancel)
            .setSessionCommand(SessionCommand("ACTION_STOP", Bundle.EMPTY))
            .build()

        mediaSession = MediaSession.Builder(this, player)
            .setSessionActivity(pendingIntent)
            .setCustomLayout(listOf(prevButton, nextButton, stopButton))
            .setCallback(object : MediaSession.Callback {
                override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
                    val sessionCommands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                        .add(SessionCommand("ACTION_PREV", Bundle.EMPTY))
                        .add(SessionCommand("ACTION_NEXT", Bundle.EMPTY))
                        .add(SessionCommand("ACTION_STOP", Bundle.EMPTY))
                        .build()
                    return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                        .setAvailableSessionCommands(sessionCommands)
                        .build()
                }

                override fun onCustomCommand(
                    session: MediaSession,
                    controller: MediaSession.ControllerInfo,
                    customCommand: SessionCommand,
                    args: Bundle
                ): ListenableFuture<SessionResult> {
                    when (customCommand.customAction) {
                        "ACTION_STOP" -> {
                            player.stop()
                            player.clearMediaItems()
                            stopSelf()
                        }
                        "ACTION_NEXT" -> zappingRadio(true)
                        "ACTION_PREV" -> zappingRadio(false)
                    }
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
            })
            .build()

        val notificationProvider = DefaultMediaNotificationProvider.Builder(this)
            .setChannelId("radio_playback_channel")
            .setChannelName(com.example.besoplayer.R.string.app_name)
            .build()
        setMediaNotificationProvider(notificationProvider)
    }

    private fun handleRemotePlay(item: com.example.besoplayer.data.model.PlaylistItem, position: Long = 0) {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra("EXTRA_PLAY_ITEM_JSON", com.google.gson.Gson().toJson(item))
            putExtra("EXTRA_PLAY_POSITION", position)
        }
        startActivity(intent)
    }

    private fun handleRemoteBackup(json: String) {
        serviceScope.launch {
            val result = backupRepository.importBackup(json)
            withContext(Dispatchers.Main) {
                if (result.isSuccess) {
                    val info = result.getOrNull()
                    android.widget.Toast.makeText(
                        this@PlaybackService,
                        "Import réussi : ${info?.accountsAdded} comptes, ${info?.favoritesAdded} favoris",
                        android.widget.Toast.LENGTH_LONG
                    ).show()
                } else {
                    android.widget.Toast.makeText(
                        this@PlaybackService,
                        "Erreur lors de l'import du backup",
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    private fun zappingRadio(next: Boolean) {
        serviceScope.launch {
            val radios = radioRepository.allRadios.first()
            if (radios.isEmpty()) return@launch
            
            val currentMediaId = player.currentMediaItem?.mediaId ?: ""
            val currentIndex = radios.indexOfFirst { "radio_${it.id}" == currentMediaId }
            
            val newIndex = if (currentIndex == -1) {
                0
            } else if (next) {
                (currentIndex + 1) % radios.size
            } else {
                if (currentIndex <= 0) radios.size - 1 else currentIndex - 1
            }
            
            val nextRadio = radios[newIndex]
            val mediaItem = MediaItem.Builder()
                .setUri(Uri.parse(nextRadio.url))
                .setMediaId("radio_${nextRadio.id}")
                .setMediaMetadata(androidx.media3.common.MediaMetadata.Builder()
                    .setTitle(nextRadio.name)
                    .setArtist(nextRadio.group)
                    .setArtworkUri(nextRadio.logo?.let { Uri.parse(it) })
                    .setExtras(Bundle().apply { putBoolean("is_radio", true) })
                    .build())
                .build()
            
            val dataSourceFactory = DefaultHttpDataSource.Factory().setUserAgent("Lavf53.32.100").setAllowCrossProtocolRedirects(true)
            val mediaSource = DefaultMediaSourceFactory(dataSourceFactory).createMediaSource(mediaItem)
            
            player.setMediaSource(mediaSource)
            player.prepare()
            player.play()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        return START_STICKY
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onDestroy() {
        serviceScope.cancel()
        mediaSession?.run {
            player.stop()
            release()
        }
        mediaSession = null
        super.onDestroy()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }
}
