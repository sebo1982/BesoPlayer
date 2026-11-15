package com.example.besoplayer.viewmodel

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Environment
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.example.besoplayer.data.model.AccountType
import com.example.besoplayer.data.model.M3UAccount
import com.example.besoplayer.data.model.PlaylistItem
import com.example.besoplayer.data.model.RadioItem
import com.example.besoplayer.data.parser.M3UParser
import com.example.besoplayer.data.repository.M3UAccountRepository
import com.example.besoplayer.data.repository.RadioRepository
import com.example.besoplayer.data.repository.StalkerRepository
import com.example.besoplayer.data.repository.XtreamRepository
import com.example.besoplayer.data.repository.EpgRepository
import com.example.besoplayer.data.remote.XtreamEpisode
import com.example.besoplayer.service.PlaybackService
import com.example.besoplayer.data.trakt.TraktMovie
import com.example.besoplayer.data.trakt.TraktShow
import com.example.besoplayer.data.trakt.TraktEpisode
import com.example.besoplayer.data.trakt.TraktIds
import com.example.besoplayer.data.trakt.TraktRepository
import com.example.besoplayer.data.trakt.TraktAuthManager
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.google.common.util.concurrent.MoreExecutors
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.SessionManagerListener
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaMetadata
import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.common.images.WebImage
import androidx.core.content.ContextCompat
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import androidx.media3.datasource.HttpDataSource
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.GzipSource
import okio.buffer
import okio.sink
import java.io.File
import java.io.FileOutputStream
import com.example.besoplayer.util.DeviceUtils
import com.example.besoplayer.util.CacheManager
import com.example.besoplayer.util.CrashJournal
import com.example.besoplayer.util.MessageErreur
import java.net.URLEncoder
import java.util.Collections
import java.util.LinkedHashMap
import java.util.Stack
import javax.inject.Inject

enum class Screen { HOME, FAVORITES, CHANNELS, MOVIES, SERIES, RADIO, SETTINGS, ACCOUNTS, EPG_GUIDE, REMOTE_CONTROL }
enum class MenuPosition { LEFT, RIGHT, TOP, BOTTOM }
enum class PlaybackStatus { NONE, IN_PROGRESS, WATCHED }

data class PinnedFolder(
    val id: String = "",
    val title: String = "",
    val screen: String = "CHANNELS",
    val group: String? = null,
    val accountId: Long? = null
)

sealed class PlayerUIState {
    object Idle : PlayerUIState()
    data class Loading(val message: String = "Chargement...") : PlayerUIState()
    object Playing : PlayerUIState()
    data class Error(val message: String) : PlayerUIState()
}

data class GlobalSearchResults(
    val query: String = "",
    val channels: List<PlaylistItem> = emptyList(),
    val movies: List<PlaylistItem> = emptyList(),
    val series: List<PlaylistItem> = emptyList(),
    val epgPrograms: List<com.example.besoplayer.data.model.EpgProgram> = emptyList(),
    val isLoading: Boolean = false
) {
    val isEmpty: Boolean get() = channels.isEmpty() && movies.isEmpty() && series.isEmpty() && epgPrograms.isEmpty()
    val totalCount: Int get() = channels.size + movies.size + series.size + epgPrograms.size
}

enum class AspectRatioMode(val keyName: String, val label: String) {
    AUTO("auto", "Adapté (Automatique)"),
    SIXTEEN_NINE("16_9", "16:9"),
    FOUR_THREE("4_3", "4:3"),
    ZOOM("zoom", "Plein écran (Zoom)"),
    STRETCH("stretch", "Étirer (Remplir)")
}

@UnstableApi
@OptIn(UnstableApi::class)
@HiltViewModel
class PlayerViewModel @Inject constructor(
    val player: ExoPlayer,
    @ApplicationContext private val context: Context,
    private val accountRepository: M3UAccountRepository,
    private val stalkerRepository: StalkerRepository,
    private val radioRepository: RadioRepository,
    private val xtreamRepository: XtreamRepository,
    private val enigmaRepository: com.example.besoplayer.data.repository.EnigmaRepository,
    private val epgRepository: EpgRepository,
    private val traktRepository: TraktRepository,
    private val traktAuth: TraktAuthManager,
    private val dnsManager: com.example.besoplayer.data.network.DnsManager,
    private val dnsSettings: com.example.besoplayer.data.network.DnsSettingsManager,
    private val tmdbRepository: com.example.besoplayer.data.repository.TmdbRepository,
    private val tmdbSettings: com.example.besoplayer.data.tmdb.TmdbSettingsManager,
    private val progressDao: com.example.besoplayer.data.local.PlaybackProgressDao,
    private val cacheManager: CacheManager,
    val settingsDataStore: com.example.besoplayer.data.preferences.SettingsDataStore,
    val besoLink: com.example.besoplayer.service.BesoLinkManager,
    private val backupRepository: com.example.besoplayer.data.repository.BackupRepository,
    private val playlistSearchRepository: com.example.besoplayer.data.repository.PlaylistSearchRepository
) : ViewModel() {

    private val gson = Gson()
    private val isTvDevice = DeviceUtils.isTv(context)

    // Pool de connexions et dispatcher partagés pour éviter les fuites de threads et de sockets OkHttp lors des changements de chaînes
    private val playerConnectionPool = okhttp3.ConnectionPool(8, 5, java.util.concurrent.TimeUnit.MINUTES)
    private val playerDispatcher = okhttp3.Dispatcher().apply {
        maxRequests = 16
        maxRequestsPerHost = 8
    }

    private val _isCasting = MutableStateFlow(false)
    val isCasting: StateFlow<Boolean> = _isCasting.asStateFlow()

    private val _workMessage = MutableStateFlow<String?>(null)
    val workMessage: StateFlow<String?> = _workMessage.asStateFlow()

    private val _isWorkInProgress = MutableStateFlow(false)
    val isWorkInProgress: StateFlow<Boolean> = _isWorkInProgress.asStateFlow()

    private val _isAndroidTvConnected = MutableStateFlow(false)
    val isAndroidTvConnected: StateFlow<Boolean> = _isAndroidTvConnected.asStateFlow()

    val discoveredTvs = besoLink.discoveredTvs

    private val _isInPipMode = MutableStateFlow(false)
    val isInPipMode: StateFlow<Boolean> = _isInPipMode.asStateFlow()

    private val _showTrackSelection = MutableStateFlow(false)
    val showTrackSelection: StateFlow<Boolean> = _showTrackSelection.asStateFlow()

    private val _aspectRatioMode = MutableStateFlow(AspectRatioMode.AUTO)
    val aspectRatioMode: StateFlow<AspectRatioMode> = _aspectRatioMode.asStateFlow()

    fun setAspectRatioMode(mode: AspectRatioMode) {
        _aspectRatioMode.value = mode
        viewModelScope.launch {
            settingsDataStore.setAspectRatioMode(mode.keyName)
        }
    }

    fun applyAspectRatioMode(view: androidx.media3.ui.PlayerView, mode: AspectRatioMode) {
        val contentFrame = view.findViewById<androidx.media3.ui.AspectRatioFrameLayout>(androidx.media3.ui.R.id.exo_content_frame)
        when (mode) {
            AspectRatioMode.AUTO -> {
                view.resizeMode = androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
                contentFrame?.setAspectRatio(0f)
            }
            AspectRatioMode.SIXTEEN_NINE -> {
                view.resizeMode = androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
                contentFrame?.setAspectRatio(16f / 9f)
            }
            AspectRatioMode.FOUR_THREE -> {
                view.resizeMode = androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
                contentFrame?.setAspectRatio(4f / 3f)
            }
            AspectRatioMode.ZOOM -> {
                view.resizeMode = androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                contentFrame?.setAspectRatio(0f)
            }
            AspectRatioMode.STRETCH -> {
                view.resizeMode = androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FILL
                contentFrame?.setAspectRatio(0f)
            }
        }
    }

    fun showTrackSelection() {
        _showTrackSelection.value = true
    }

    fun hideTrackSelection() {
        _showTrackSelection.value = false
    }

    fun seekForward() {
        val pos = player.currentPosition
        player.seekTo(pos + 10000)
    }

    fun seekBackward() {
        val pos = player.currentPosition
        player.seekTo(pos - 10000)
    }

    private var castContext: CastContext? = null
    private val sessionManagerListener = object : SessionManagerListener<CastSession> {
        override fun onSessionStarted(session: CastSession, sessionId: String) {
            _isCasting.value = true
            val device = session.castDevice
            val isTv = device?.modelName?.contains("Android TV", ignoreCase = true) == true ||
                       device?.modelName?.contains("Google TV", ignoreCase = true) == true

            // Détection Cast Connect (Si l'app est sur la TV)
            if (session.applicationConnectionResult?.wasLaunched == false) {
                viewModelScope.launch {
                    _statusMessage.emit("🔗 Cast Connect : Lecture via BesoPlayer TV.")
                }
            }

            _isAndroidTvConnected.value = isTv
            if (isTv) {
                viewModelScope.launch {
                    _statusMessage.emit("📺 Android TV détectée. Utilisez VLC pour une lecture optimale.")
                }
            }
            loadCurrentMediaToCast(session)
        }
        override fun onSessionResumed(session: CastSession, wasSuspended: Boolean) {
            _isCasting.value = true
        }
        override fun onSessionEnded(session: CastSession, error: Int) {
            _isCasting.value = false
            resumeLocalPlayback()
        }
        override fun onSessionStarting(session: CastSession) {}
        override fun onSessionStartFailed(session: CastSession, error: Int) {
            _isCasting.value = false
            resumeLocalPlayback()
        }
        override fun onSessionResuming(session: CastSession, sessionId: String) {}
        override fun onSessionResumeFailed(session: CastSession, error: Int) {
            _isCasting.value = false
            resumeLocalPlayback()
        }
        override fun onSessionEnding(session: CastSession) {
            // Capturer la position juste avant la déconnexion
            session.remoteMediaClient?.let {
                lastCastPosition = it.approximateStreamPosition
            }
        }
        override fun onSessionSuspended(session: CastSession, reason: Int) {
            _isCasting.value = false
        }
    }

    private fun resumeLocalPlayback() {
        val channel = _currentChannel.value
        val url = lastResolvedUrl
        if (channel != null && url != null) {
            val isLive = !isMovieItem(channel) && !isSeriesItem(channel)
            viewModelScope.launch(Dispatchers.Main) {
                // Petit délai pour laisser le Cast Session Manager se fermer proprement
                kotlinx.coroutines.delay(500)
                playStream(url, if (isLive) 0 else lastCastPosition, forceLocal = true)
                lastCastPosition = 0
            }
        } else {
            // Aucun flux à reprendre, retour à l'accueil
            navigateTo(Screen.HOME, addToStack = false)
        }
    }

    private val _mediaDetailCache = Collections.synchronizedMap(object : LinkedHashMap<String, MediaDetail>(50, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, MediaDetail>?): Boolean = size > (if (isTvDevice) 300 else 2000)
    })

    private val _statusMessage = MutableSharedFlow<String>()
    val statusMessage = _statusMessage.asSharedFlow()

    private val _screenStatuses = MutableStateFlow<Map<Screen, String>>(emptyMap())
    val screenStatuses: StateFlow<Map<Screen, String>> = _screenStatuses.asStateFlow()

    private val _indexingStatuses = MutableStateFlow<Map<Screen, String>>(emptyMap())
    val indexingStatuses: StateFlow<Map<Screen, String>> = _indexingStatuses.asStateFlow()

    val selectedDnsId = dnsSettings.selectedProvider
    val customDnsProviders = dnsSettings.customProviders
    val hiddenDnsProviders = dnsSettings.hiddenProviders
    val isDnsFallbackActive = dnsManager.isUsingFallback

    val isPipEnabled = settingsDataStore.isPipEnabled
    val tvModeOverride = settingsDataStore.tvModeOverride

    fun setTvModeOverride(mode: String) {
        viewModelScope.launch {
            settingsDataStore.setTvModeOverride(mode)
        }
    }
    val isTraktLoggedIn = traktAuth.isLoggedIn
    val traktHasClientCredentials = traktAuth.hasClientCredentials
    val traktClientIdHint: Flow<String?> = traktAuth.clientId.map { it?.takeLast(4) }
    private val traktClientIdCache = traktAuth.clientId.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val traktAuthUrl: String get() = traktAuth.getAuthUrl(traktClientIdCache.value ?: "")

    private val _traktDeviceCode = MutableStateFlow<com.example.besoplayer.data.trakt.TraktDeviceCodeResponse?>(null)
    val traktDeviceCode: StateFlow<com.example.besoplayer.data.trakt.TraktDeviceCodeResponse?> = _traktDeviceCode.asStateFlow()

    private val _traktQrCodeUrl = MutableStateFlow<String?>(null)
    val traktQrCodeUrl: StateFlow<String?> = _traktQrCodeUrl.asStateFlow()

    private val _remoteText = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val remoteText = _remoteText.asSharedFlow()

    private val _currentInputText = MutableStateFlow("")
    val currentInputText = _currentInputText.asStateFlow()

    val syncQrCodeUrl = besoLink.syncQrCodeUrl
    val isBesoLinkServerActive = besoLink.isServerActive

    private val _tvPlaybackState = MutableStateFlow<com.example.besoplayer.service.BesoLinkManager.BesoLinkCommand.State?>(null)
    val tvPlaybackState = _tvPlaybackState.asStateFlow()

    private val _pendingBackupData = MutableStateFlow<String?>(null)
    val pendingBackupData: StateFlow<String?> = _pendingBackupData.asStateFlow()

    private val _availableLocalBackups = MutableStateFlow<List<File>>(emptyList())
    val availableLocalBackups: StateFlow<List<File>> = _availableLocalBackups.asStateFlow()

    fun dismissLocalBackups() {
        _availableLocalBackups.value = emptyList()
    }

    fun confirmImport() {
        val data = _pendingBackupData.value
        if (data != null) {
            importData(data.byteInputStream())
            _pendingBackupData.value = null
        }
    }

    fun cancelImport() {
        _pendingBackupData.value = null
    }

    fun restartBesoLinkServer() {
        // Arrêt ciblé du serveur sans couper la découverte NSD
        besoLink.stopServer()
        // On force le démarrage même si isTv pourrait être faux sur certaines box mal détectées
        viewModelScope.launch {
            _statusMessage.emit("Démarrage du serveur BesoLink...")
            besoLink.startServer(force = true)
        }
    }

    fun stopBesoLinkServer() {
        viewModelScope.launch {
            _statusMessage.emit("Arrêt du serveur BesoLink...")
            besoLink.stopServer()
        }
    }

    fun startTraktDeviceAuth() {
        viewModelScope.launch {
            if (!traktAuth.hasClientCredentials.first()) {
                _statusMessage.emit("Ajoutez d'abord votre clé Trakt dans les réglages")
                return@launch
            }
            _statusMessage.emit("Génération du code Trakt.tv...")
            val response = traktRepository.getDeviceCode()
            if (response != null) {
                _traktDeviceCode.value = response
                val fullUrl = try {
                    Uri.parse(response.verificationUrl).buildUpon()
                        .appendQueryParameter("user_code", response.userCode)
                        .build().toString()
                } catch (e: Exception) {
                    if (response.verificationUrl.contains("?")) {
                        "${response.verificationUrl}&user_code=${response.userCode}"
                    } else {
                        "${response.verificationUrl}?user_code=${response.userCode}"
                    }
                }

                val encodedUrl = URLEncoder.encode(fullUrl, "UTF-8")
                val qrUrl = "https://api.qrserver.com/v1/create-qr-code/?size=300x300&data=$encodedUrl"
                _traktQrCodeUrl.value = qrUrl
                Log.d("TraktAuth", "Full Verification URL: $fullUrl")
                Log.d("TraktAuth", "QR Code URL: $qrUrl")

                // Démarrer le polling
                pollTraktDeviceToken(response)
            } else {
                _statusMessage.emit("Erreur lors de la génération du code ❌")
            }
        }
    }

    private fun pollTraktDeviceToken(deviceCodeRes: com.example.besoplayer.data.trakt.TraktDeviceCodeResponse) {
        viewModelScope.launch {
            val interval = (deviceCodeRes.interval.toLong() * 1000).coerceAtLeast(5000L)
            val expiresAt = System.currentTimeMillis() + (deviceCodeRes.expiresIn * 1000)

            while (System.currentTimeMillis() < expiresAt && _traktDeviceCode.value?.deviceCode == deviceCodeRes.deviceCode) {
                kotlinx.coroutines.delay(interval)
                val tokenRes = traktRepository.getDeviceToken(deviceCodeRes.deviceCode)
                if (tokenRes != null) {
                    traktAuth.saveTokens(tokenRes.accessToken, tokenRes.refreshToken)
                    _traktDeviceCode.value = null
                    _traktQrCodeUrl.value = null
                    _statusMessage.emit("Trakt.tv : Connecté ✅")
                    break
                }
            }
        }
    }

    val epgSources = epgRepository.allSources

    val defaultPlayer = settingsDataStore.defaultPlayer
    val defaultAudioLang = settingsDataStore.defaultAudioLang
    val defaultVideoLang = settingsDataStore.defaultVideoLang
    val autoPlayNext = settingsDataStore.autoPlayNext
    val consecutiveEpisodesCountLimit = settingsDataStore.consecutiveEpisodesCount

    private var currentConsecutiveEpisodesWatched = 0

    private val _installedPlayers = MutableStateFlow<List<PlayerAppInfo>>(emptyList())
    val installedPlayers: StateFlow<List<PlayerAppInfo>> = _installedPlayers.asStateFlow()

    fun refreshInstalledPlayers() {
        viewModelScope.launch {
            _installedPlayers.value = getInstalledPlayers()
        }
    }

    fun setDefaultAudioLang(lang: String) {
        viewModelScope.launch {
            settingsDataStore.setDefaultAudioLang(lang)
            _statusMessage.emit("Langue Audio par défaut : ${getLanguageName(lang)} ✅")
        }
    }

    fun setDefaultVideoLang(lang: String) {
        viewModelScope.launch {
            settingsDataStore.setDefaultVideoLang(lang)
            _statusMessage.emit("Piste Vidéo par défaut : ${getLanguageName(lang)} ✅")
        }
    }

    private fun findHttpStatusCode(error: Throwable): Int? {
        var cause: Throwable? = error
        while (cause != null) {
            if (cause is HttpDataSource.InvalidResponseCodeException) {
                return cause.responseCode
            }

            // Extraction depuis le message "HTTP XXX"
            val msg = cause.message ?: ""
            if (msg.startsWith("HTTP ")) {
                val code = msg.substring(5).substringBefore(" ").toIntOrNull()
                if (code != null) return code
            }

            // Pour Retrofit / OkHttp direct
            try {
                val codeMethod = cause.javaClass.getMethod("code")
                return codeMethod.invoke(cause) as? Int
            } catch (e: Exception) {}

            cause = cause.cause
        }
        return null
    }

    private fun extractHttpStatusCode(error: Throwable?): Int? {
        return error?.let { findHttpStatusCode(it) }
    }

    private fun getLanguageName(code: String): String {
        return when(code) {
            "fr" -> "Français"
            "en" -> "Anglais"
            "nl" -> "Néerlandais"
            "de" -> "Allemand"
            "es" -> "Espagnol"
            else -> "Langue du système"
        }
    }

    fun setDefaultPlayer(packageName: String) {
        viewModelScope.launch {
            settingsDataStore.setDefaultPlayer(packageName)
            val name = getAppName(packageName)
            _statusMessage.emit("Lecteur par défaut : $name ✅")

            // Si c'est le sélecteur Android, on propose de fixer le choix immédiatement via le système
            if (packageName == "chooser") {
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    // Utilisation d'un type MIME pur sans URL spécifique pour éviter les erreurs de lecture
                    // mais permettre au système de proposer des lecteurs vidéo.
                    setDataAndType(Uri.parse("content://besoplayer/setup"), "video/*")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                try {
                    // Force l'affichage du sélecteur (ne pas utiliser createChooser pour permettre le bouton "Toujours")
                    context.startActivity(intent)

                    // Rafraîchir après interaction
                    viewModelScope.launch {
                        kotlinx.coroutines.delay(3000)
                        refreshInstalledPlayers()
                    }
                } catch (e: Exception) {
                    // Fallback si l'URL content:// pose problème
                    try {
                        val fallbackIntent = Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(Uri.parse("http://"), "video/*")
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        context.startActivity(fallbackIntent)
                    } catch (e2: Exception) {
                        CrashJournal.note("Choix du lecteur externe", e2)
                        _statusMessage.emit("Impossible d'ouvrir le choix du lecteur sur cet appareil.")
                    }
                }
            } else {
                refreshInstalledPlayers()
            }
        }
    }

    private fun getAppName(packageName: String): String {
        if (packageName == "internal") return "Lecteur interne"
        if (packageName == "chooser") {
            val systemName = getSystemDefaultPlayerName()
            return if (systemName != null) "Lecteur android par défaut ($systemName)" else "Lecteur android par défaut"
        }
        return try {
            val pm = context.packageManager
            val info = pm.getApplicationInfo(packageName, 0)
            pm.getApplicationLabel(info).toString()
        } catch (e: Exception) { packageName }
    }

    private fun getSystemDefaultPlayerName(): String? {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.parse("http://test.com/video.mp4"), "video/*")
        }
        val resolveInfo = pm.resolveActivity(intent, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)
        // On vérifie que c'est une vraie application et pas le sélecteur système lui-même ("android")
        if (resolveInfo != null &&
            resolveInfo.activityInfo.packageName != "android" &&
            resolveInfo.activityInfo.packageName != "com.android.internal.app.ResolverActivity" &&
            resolveInfo.activityInfo.packageName != context.packageName) {
            return resolveInfo.loadLabel(pm).toString()
        }
        return null
    }

    fun getInstalledPlayers(): List<PlayerAppInfo> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.parse("http://test.com/video.mp4"), "video/*")
        }
        val resolveInfos = pm.queryIntentActivities(intent, 0)

        val systemDefaultName = getSystemDefaultPlayerName()

        val players = mutableListOf<PlayerAppInfo>()
        // 1) Lecteur interne
        players.add(PlayerAppInfo("Lecteur interne", "internal", null))

        // 2) Lecteur android par défaut
        val defaultLabel = if (systemDefaultName != null) "Lecteur android par défaut ($systemDefaultName)" else "Lecteur android par défaut"
        players.add(PlayerAppInfo(defaultLabel, "chooser", null))

        // 3) Liste des lecteurs installés
        resolveInfos.forEach { res ->
            val pName = res.activityInfo.packageName
            val label = res.loadLabel(pm).toString()
            val icon = res.loadIcon(pm)
            // Éviter les doublons et l'app elle-même
            if (players.none { it.packageName == pName } && pName != context.packageName) {
                players.add(PlayerAppInfo(label, pName, icon))
            }
        }
        return players
    }

    val tmdbApiKey = tmdbSettings.apiKey

    fun saveTmdbApiKey(key: String) {
        viewModelScope.launch {
            tmdbSettings.saveApiKey(key)
            _statusMessage.emit("Clé TMDB enregistrée ✅")
            // Re-fetch trending
            tmdbRepository.getTrendingMovies().onSuccess {
                _trendingMovies.value = it
                enrichAllCachedItems()
            }
            tmdbRepository.getTrendingSeries().onSuccess {
                _trendingSeries.value = it
                enrichAllCachedItems()
            }
        }
    }

    fun clearTmdbApiKey() {
        viewModelScope.launch {
            tmdbSettings.clearApiKey()
            _trendingMovies.value = emptyList()
            _trendingSeries.value = emptyList()
            _statusMessage.emit("Clé TMDB supprimée")
        }
    }

    fun loginToTrakt(code: String) {
        viewModelScope.launch {
            _statusMessage.emit("Connexion à Trakt.tv...")
            if (traktRepository.authenticate(code)) {
                _statusMessage.emit("Trakt.tv : Connecté ✅")
            } else {
                _statusMessage.emit("Échec de connexion Trakt.tv ❌")
            }
        }
    }

    fun logoutFromTrakt() {
        viewModelScope.launch {
            traktAuth.clearTokens()
            _statusMessage.emit("Déconnecté de Trakt.tv")
        }
    }

    fun saveTraktClientCredentials(id: String, secret: String) {
        viewModelScope.launch {
            traktAuth.saveClientCredentials(id, secret)
            _statusMessage.emit("Clé Trakt enregistrée ✅")
        }
    }

    fun clearTraktClientCredentials() {
        viewModelScope.launch {
            _traktDeviceCode.value = null
            _traktQrCodeUrl.value = null
            traktAuth.clearClientCredentials()
            _statusMessage.emit("Clé Trakt supprimée")
        }
    }

    fun setDnsProvider(id: String) {
        viewModelScope.launch { dnsSettings.setSelectedProvider(id) }
    }

    fun setPipEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsDataStore.setPipEnabled(enabled)
        }
    }

    fun setPipMode(inPip: Boolean) {
        _isInPipMode.value = inPip
        if (inPip) {
            hideMenu()
        } else {
            showMenu()
        }
    }

    fun setMenuPosition(position: MenuPosition) {
        viewModelScope.launch {
            settingsDataStore.setMenuPosition(com.example.besoplayer.data.preferences.MenuPosition.valueOf(position.name))
            _statusMessage.emit("Position du menu : ${when(position) {
                MenuPosition.LEFT -> "Gauche"
                MenuPosition.RIGHT -> "Droite"
                MenuPosition.TOP -> "Haut"
                MenuPosition.BOTTOM -> "Bas"
            }} ✅")
        }
    }

    fun addCustomDns(hostname: String) {
        viewModelScope.launch { dnsSettings.addCustomProvider(hostname) }
    }

    fun removeDnsProvider(id: String) {
        viewModelScope.launch { dnsSettings.removeCustomProvider(id) }
    }

    fun resetDnsToDefaults() {
        viewModelScope.launch { dnsSettings.resetDnsToDefaults() }
    }

    fun exportData(
        selectedAccountIds: Set<Long>,
        includeEpg: Boolean,
        includeFavorites: Boolean,
        includeDns: Boolean,
        includeTrakt: Boolean,
        includeTmdb: Boolean = true,
        includeRadios: Boolean = true,
        includeProgress: Boolean = true,
        includeHistory: Boolean = true,
        outputStream: java.io.OutputStream
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                _statusMessage.emit("Sauvegarde en cours...")
                val json = backupRepository.createBackupJson(
                    selectedAccountIds = selectedAccountIds,
                    includeEpg = includeEpg,
                    includeFavorites = includeFavorites,
                    includeDns = includeDns,
                    includeTrakt = includeTrakt,
                    includeTmdb = includeTmdb,
                    includeRadios = includeRadios,
                    includeProgress = includeProgress,
                    includeHistory = includeHistory
                )
                outputStream.use { it.write(json.toByteArray()) }
                _statusMessage.emit("Sauvegarde terminée ✅")
            } catch (e: Exception) {
                Log.e("PlayerViewModel", "Export error", e)
                _statusMessage.emit("Erreur lors de la sauvegarde ❌")
            }
        }
    }

    fun importData(inputStream: java.io.InputStream, isManual: Boolean = false) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                _isWorkInProgress.value = true
                _workMessage.value = "Restauration des données en cours..."
                if (isManual) _statusMessage.emit("Restauration depuis le dossier local...")
                else _statusMessage.emit("Restauration en cours...")

                val json = inputStream.bufferedReader().use { it.readText() }
                val result = backupRepository.importBackup(json)

                if (result.isSuccess) {
                    val info = result.getOrNull()

                    // Mettre à jour les favoris et historiques en mémoire
                    _favorites.value = loadFavorites()
                    _history.value = loadHistory()

                    val summary = buildString {
                        append("Restauration terminée ✅")
                        val details = mutableListOf<String>()
                        if (info != null) {
                            if (info.accountsAdded > 0) details.add("${info.accountsAdded} compte(s) ajouté(s)")
                            if (info.favoritesAdded > 0) details.add("${info.favoritesAdded} favori(s) ajouté(s)")
                            if (info.epgAdded > 0) details.add("${info.epgAdded} source(s) EPG ajouté(s)")
                            if (info.radiosAdded > 0) details.add("${info.radiosAdded} radio(s) ajouté(s)")
                        }

                        if (details.isNotEmpty()) {
                            append(" : ")
                            append(details.joinToString(", "))
                        } else {
                            append(" (Aucune nouvelle donnée)")
                        }
                    }
                    _statusMessage.emit(summary)
                } else {
                    _statusMessage.emit("Erreur lors de l'import : ${result.exceptionOrNull()?.message}")
                }
            } catch (e: Exception) {
                Log.e("PlayerViewModel", "Import error", e)
                _statusMessage.emit("Erreur lors de la restauration ❌")
            } finally {
                updateWorkProgressState()
            }
        }
    }

    fun exportToLocal(
        selectedAccountIds: Set<Long>,
        includeEpg: Boolean,
        includeFavorites: Boolean,
        includeDns: Boolean,
        includeTrakt: Boolean,
        includeTmdb: Boolean = true,
        includeRadios: Boolean = true,
        includeProgress: Boolean = true,
        includeHistory: Boolean = true
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                _statusMessage.emit("Exportation vers le dossier local...")
                val downloadDir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "BesoPlayer")
                if (!downloadDir.exists()) downloadDir.mkdirs()
                val file = File(downloadDir, "BesoPlayer_Backup.json")
                val out = FileOutputStream(file)

                val json = backupRepository.createBackupJson(
                    selectedAccountIds = selectedAccountIds,
                    includeEpg = includeEpg,
                    includeFavorites = includeFavorites,
                    includeDns = includeDns,
                    includeTrakt = includeTrakt,
                    includeTmdb = includeTmdb,
                    includeRadios = includeRadios,
                    includeProgress = includeProgress,
                    includeHistory = includeHistory
                )
                out.use { it.write(json.toByteArray()) }
                _statusMessage.emit("Exporté : Downloads/BesoPlayer/BesoPlayer_Backup.json ✅")
            } catch (e: Exception) {
                Log.e("PlayerViewModel", "Local export error", e)
                _statusMessage.emit("Erreur export local (Permissions ?) ❌")
            }
        }
    }

    fun importFromLocal() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val downloadDir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "BesoPlayer")
                if (!downloadDir.exists()) {
                    _statusMessage.emit("Dossier Downloads/BesoPlayer non trouvé ❌")
                    return@launch
                }

                val backupFiles = downloadDir.listFiles { file ->
                    file.isFile && file.name.endsWith(".json", ignoreCase = true)
                }?.toList() ?: emptyList()

                if (backupFiles.isEmpty()) {
                    _statusMessage.emit("Aucun fichier .json trouvé dans Downloads/BesoPlayer ❌")
                } else if (backupFiles.size == 1) {
                    // Si un seul fichier, on l'importe directement
                    importData(backupFiles[0].inputStream(), isManual = true)
                } else {
                    // Si plusieurs fichiers, on demande à l'utilisateur
                    _availableLocalBackups.value = backupFiles.sortedByDescending { it.lastModified() }
                }
            } catch (e: Exception) {
                Log.e("PlayerViewModel", "Local import error", e)
                _statusMessage.emit("Erreur lors de l'import local ❌")
            }
        }
    }

    fun importLocalFile(file: File) {
        _availableLocalBackups.value = emptyList()
        viewModelScope.launch(Dispatchers.IO) {
            try {
                importData(file.inputStream(), isManual = true)
            } catch (e: Exception) {
                Log.e("PlayerViewModel", "Import local file error", e)
                _statusMessage.emit("Erreur lors de l'import du fichier ❌")
            }
        }
    }

    fun resetApp() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                _isWorkInProgress.value = true
                _workMessage.value = "Réinitialisation de l'application..."
                _statusMessage.emit("Réinitialisation en cours...")

                // 1. Arrêter le player
                withContext(Dispatchers.Main) {
                    player.stop()
                    player.clearMediaItems()
                    _currentChannel.value = null
                    _playlist.value = emptyList()
                    _allLiveItems.value = emptyList()
                    _allVodItems.value = emptyList()
                    _allSeriesItems.value = emptyList()
                }

                // 2. Vider les bases de données
                accountRepository.clearAllData()
                radioRepository.clearAllData()
                epgRepository.clearAllData()
                progressDao.deleteAllProgress()
                playlistSearchRepository.clearAll()

                // 3. Vider les SharedPreferences (Favoris, Historique)
                context.getSharedPreferences("besoplayer_favorites", Context.MODE_PRIVATE).edit().clear().apply()
                context.getSharedPreferences("besoplayer_history", Context.MODE_PRIVATE).edit().clear().apply()
                _favorites.value = emptyList()
                _history.value = emptyList()

                // 4. Vider les réglages
                dnsSettings.resetDnsToDefaults()
                tmdbSettings.clearApiKey()
                traktAuth.clearClientCredentials()

                // 5. Vider le cache disque (M3U)
                context.cacheDir.listFiles()?.forEach { it.delete() }

                // 6. Vider les caches mémoire
                cacheLive.clear()
                cacheFolders.clear()
                cacheFolderContent.clear()
                cacheAllLivePerAccount.clear()
                cacheAllVodPerAccount.clear()
                cacheAllSeriesPerAccount.clear()

                _statusMessage.emit("Application réinitialisée ✅")

                // Retour à l'accueil
                withContext(Dispatchers.Main) {
                    navigateTo(Screen.HOME, addToStack = false)
                }
            } catch (e: Exception) {
                Log.e("PlayerViewModel", "Reset error", e)
                _statusMessage.emit("Erreur lors de la réinitialisation ❌")
            } finally {
                updateWorkProgressState()
            }
        }
    }

    fun addEpgSource(name: String, url: String) {
        viewModelScope.launch {
            val trimmedUrl = url.trim()
            val sources = epgRepository.allSources.first()
            if (sources.any { it.url == trimmedUrl }) {
                _statusMessage.emit("Cette source EPG existe déjà ⚠️")
                return@launch
            }

            epgRepository.addSource(name, trimmedUrl)
            val newSource = com.example.besoplayer.data.model.EpgSource(name = name, url = trimmedUrl)
            // On tente un premier rafraîchissement
            forceRefreshEpg(newSource)
        }
    }

    fun deleteEpgSource(source: com.example.besoplayer.data.model.EpgSource) {
        viewModelScope.launch { epgRepository.deleteSource(source) }
    }

    fun updateEpgSource(source: com.example.besoplayer.data.model.EpgSource) {
        viewModelScope.launch { epgRepository.updateSource(source) }
    }

    fun forceRefreshEpg(source: com.example.besoplayer.data.model.EpgSource) {
        viewModelScope.launch {
            _isWorkInProgress.value = true
            _workMessage.value = "Mise à jour EPG : ${source.name}..."
            try {
                epgRepository.fetchAndParseEpg(source)
                updateEpgSnapshot()
                if (currentScreen.value == Screen.EPG_GUIDE) {
                    updateUpcomingEpg()
                }
                _statusMessage.emit("EPG à jour ✅")
            } catch (e: Exception) {
                _statusMessage.emit("Erreur EPG : " + MessageErreur.pour(e) + " ❌")
            } finally {
                updateWorkProgressState()
            }
        }
    }

    fun forceRefreshEpgGuide() {
        viewModelScope.launch {
            _isWorkInProgress.value = true
            _workMessage.value = "Mise à jour du Guide EPG..."
            try {
                epgRepository.refreshAllEnabledSources(force = true)
                updateEpgSnapshot()
                updateUpcomingEpg()
                _statusMessage.emit("Guide EPG mis à jour ✅")
            } catch (e: Exception) {
                _statusMessage.emit("Erreur EPG : " + MessageErreur.pour(e) + " ❌")
            } finally {
                updateWorkProgressState()
            }
        }
    }

    private val _playerState = MutableStateFlow<PlayerUIState>(PlayerUIState.Idle)
    val playerState: StateFlow<PlayerUIState> = _playerState.asStateFlow()

    private val _isShowingMergedAccounts = MutableStateFlow(false)
    val isShowingMergedAccounts: StateFlow<Boolean> = _isShowingMergedAccounts.asStateFlow()

    private val _expandedAccountIdInMergedMode = MutableStateFlow<Long?>(null)
    val expandedAccountIdInMergedMode: StateFlow<Long?> = _expandedAccountIdInMergedMode.asStateFlow()

    private val _playlist = MutableStateFlow<List<PlaylistItem>>(emptyList())
    private val _playbackPlaylist = MutableStateFlow<List<PlaylistItem>>(emptyList())
    private val _currentChannel = MutableStateFlow<PlaylistItem?>(null)
    val currentChannel: StateFlow<PlaylistItem?> = _currentChannel.asStateFlow()
    private var lastResolvedUrl: String? = null
    private var lastCastPosition: Long = 0L

    private val _currentScreen = MutableStateFlow(Screen.HOME)
    val currentScreen: StateFlow<Screen> = _currentScreen.asStateFlow()

    private val _isMenuVisible = MutableStateFlow(true)
    val isMenuVisible: StateFlow<Boolean> = _isMenuVisible.asStateFlow()

    private val _isMenuContentVisible = MutableStateFlow(true)
    val isMenuContentVisible: StateFlow<Boolean> = _isMenuContentVisible.asStateFlow()

    private val _isSplitMode = MutableStateFlow(false)
    val isSplitMode: StateFlow<Boolean> = _isSplitMode.asStateFlow()

    fun isTvChannel(item: PlaylistItem): Boolean {
        return !isMovieItem(item) && !isSeriesItem(item) && !item.id.startsWith("folder_") && !item.id.contains("_folder_") && !item.id.startsWith("radio_") && !item.isRadio
    }

    val playbackProgressMap: StateFlow<Map<String, com.example.besoplayer.data.model.PlaybackProgress>> = progressDao.getAllProgress()
        .map { list -> list.associateBy { it.mediaId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    /**
     * Calcule le statut de lecture pour un média donné
     */
    fun getPlaybackStatus(item: PlaylistItem): PlaybackStatus {
        val universalId = getUniversalId(item)
        val progress = playbackProgressMap.value[universalId] ?: playbackProgressMap.value[item.id] ?: return PlaybackStatus.NONE
        if (progress.durationMs <= 0) return PlaybackStatus.NONE

        val percent = (progress.positionMs.toFloat() / progress.durationMs.toFloat()) * 100f
        return when {
            percent > 90f -> PlaybackStatus.WATCHED
            percent > 3f -> PlaybackStatus.IN_PROGRESS
            else -> PlaybackStatus.NONE
        }
    }

    val seriesProgressMap: StateFlow<Map<String, List<com.example.besoplayer.data.model.PlaybackProgress>>> = progressDao.getAllProgress()
        .map { list -> 
            list.filter { it.seriesTitle != null }
                .groupBy { it.seriesTitle!!.uppercase(java.util.Locale.ROOT) } 
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    private val _isFullscreen = MutableStateFlow(false)
    val isFullscreen: StateFlow<Boolean> = _isFullscreen.asStateFlow()

    private val _showAccountMenu = MutableStateFlow(false)
    val showAccountMenu: StateFlow<Boolean> = _showAccountMenu.asStateFlow()

    private val _menuPosition = MutableStateFlow(MenuPosition.TOP)
    val menuPosition: StateFlow<MenuPosition> = _menuPosition.asStateFlow()

    private val _currentAccount = MutableStateFlow<M3UAccount?>(null)
    val currentAccount: StateFlow<M3UAccount?> = _currentAccount.asStateFlow()

    private val _activeAccounts = MutableStateFlow<List<M3UAccount>>(emptyList())
    val activeAccounts: StateFlow<List<M3UAccount>> = _activeAccounts.asStateFlow()

    private val _favorites = MutableStateFlow(loadFavorites())

    /**
     * Favorites filtered by active accounts.
     * Favorites with null accountId are considered global and always visible.
     */
    val filteredFavoritesList: StateFlow<List<PlaylistItem>> = combine(_favorites, _activeAccounts) { favs, active ->
        val activeIds = active.map { it.id }.toSet()
        favs.filter { it.accountId == null || activeIds.contains(it.accountId) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val favorites: StateFlow<Set<String>> = filteredFavoritesList
        .map { list -> list.map { it.id }.toSet() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    private val _history = MutableStateFlow(loadHistory())
    val history: StateFlow<List<PlaylistItem>> = _history.asStateFlow()

    private val _trendingMovies = MutableStateFlow<List<com.example.besoplayer.data.model.TmdbItem>>(emptyList())
    val trendingMovies = _trendingMovies.asStateFlow()

    private val _trendingSeries = MutableStateFlow<List<com.example.besoplayer.data.model.TmdbItem>>(emptyList())
    val trendingSeries = _trendingSeries.asStateFlow()

    val recentChannels: StateFlow<List<PlaylistItem>> = _history.map { list ->
        getHistoryForCategory(Screen.CHANNELS, list)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val recentMovies: StateFlow<List<PlaylistItem>> = _history.map { list ->
        getHistoryForCategory(Screen.MOVIES, list)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val recentSeries: StateFlow<List<PlaylistItem>> = _history.map { list ->
        getHistoryForCategory(Screen.SERIES, list)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _searchHistory = MutableStateFlow(loadSearchHistory())
    val searchHistory: StateFlow<List<String>> = _searchHistory.asStateFlow()

    private val _searchTmdbId = MutableStateFlow<String?>(null)
    val searchTmdbId: StateFlow<String?> = _searchTmdbId.asStateFlow()

    // RECHERCHE GLOBALE MULTI-CATÉGORIES
    private val _isGlobalSearchOpen = MutableStateFlow(false)
    val isGlobalSearchOpen: StateFlow<Boolean> = _isGlobalSearchOpen.asStateFlow()

    private val _globalSearchQuery = MutableStateFlow("")
    val globalSearchQuery: StateFlow<String> = _globalSearchQuery.asStateFlow()

    private val _globalSearchResults = MutableStateFlow(GlobalSearchResults())
    val globalSearchResults: StateFlow<GlobalSearchResults> = _globalSearchResults.asStateFlow()

    private var globalSearchJob: kotlinx.coroutines.Job? = null

    fun openGlobalSearch() {
        _isGlobalSearchOpen.value = true
    }

    fun closeGlobalSearch() {
        _isGlobalSearchOpen.value = false
    }

    fun setGlobalSearchQuery(query: String) {
        _globalSearchQuery.value = query
        performGlobalSearch(query)
    }

    private fun performGlobalSearch(query: String) {
        globalSearchJob?.cancel()
        val trimmed = query.trim()
        if (trimmed.isBlank()) {
            _globalSearchResults.value = GlobalSearchResults(query = query, isLoading = false)
            return
        }

        _globalSearchResults.value = GlobalSearchResults(query = query, isLoading = true)

        globalSearchJob = viewModelScope.launch(Dispatchers.IO) {
            kotlinx.coroutines.delay(350) // Debounce pour soulager le CPU/RAM lors de la saisie rapide
            val account = _currentAccount.value

            // Si Xtream / Stalker / Enigma et que VOD / Séries ne sont pas en mémoire, charger le cache disque
            if (account != null && (account.getAccountType() == AccountType.XTREAM || account.getAccountType() == AccountType.STALKER || account.getAccountType() == AccountType.ENIGMA)) {
                if (_allVodItems.value.isEmpty()) {
                    loadMappedItemsFromDisk(account.id, "vod")?.let {
                        cacheAllVodPerAccount[account.id] = it
                        _allVodItems.value = it
                        playlistSearchRepository.indexItems(account.id, "vod", it)
                    }
                }
                if (_allSeriesItems.value.isEmpty()) {
                    loadMappedItemsFromDisk(account.id, "series")?.let {
                        cacheAllSeriesPerAccount[account.id] = it
                        _allSeriesItems.value = it
                        playlistSearchRepository.indexItems(account.id, "series", it)
                    }
                }
            }

            // 1. Résolution de l'ID TMDB (par saisie directe d'un ID numérique ou par appel à l'API TMDB)
            val targetTmdbIds = mutableSetOf<String>()
            if (trimmed.all { it.isDigit() }) {
                targetTmdbIds.add(trimmed)
            }
            try {
                val tmdbRes = tmdbRepository.searchMedia(trimmed).getOrNull()
                if (tmdbRes != null) {
                    val idStr = tmdbRes.id.toString()
                    if (idStr.isNotBlank()) {
                        targetTmdbIds.add(idStr)
                    }
                }
            } catch (e: Exception) {
                Log.e("PlayerViewModel", "Erreur recherche TMDB ID pour $trimmed", e)
            }

            // 2. Recherche rapide Room FTS
            val dbMatches = playlistSearchRepository.search(trimmed, account?.id, categoryType = null, limit = 500)

            // 3. Recherche complémentaire en mémoire
            val memoryItems = (_playlist.value + _allLiveItems.value + _allVodItems.value + _allSeriesItems.value).distinctBy { it.id }

            val memoryMatches = memoryItems.asSequence()
                .map { Pair(it, com.example.besoplayer.util.FuzzySearchUtils.calculateScore(trimmed, it.title, it.group)) }
                .filter { it.second > 0 }
                .sortedByDescending { it.second }
                .map { it.first }
                .take(300)
                .toList()

            val combinedMatches = (dbMatches + memoryMatches).distinctBy { it.id }

            // 4. Extrapolation des correspondances exactes par TMDB ID
            val allAvailableItems = (combinedMatches + memoryItems).distinctBy { it.id }
            val exactTmdbMatches = if (targetTmdbIds.isNotEmpty()) {
                allAvailableItems.filter { item ->
                    val cleanTmdbId = item.tmdbId?.trim()?.substringBefore(".0")
                    cleanTmdbId != null && cleanTmdbId in targetTmdbIds
                }
            } else emptyList()

            val channels = combinedMatches.filter { !isMovieItem(it) && !isSeriesItem(it) && !it.isRadio && !it.id.startsWith("folder_") }.take(100)

            // Prioriser les résultats TMDB ID en tête de liste pour Films et Séries
            val rawMovies = combinedMatches.filter { isMovieItem(it) }
            val exactMovies = exactTmdbMatches.filter { isMovieItem(it) }
            val otherMovies = rawMovies.filter { m -> exactMovies.none { it.id == m.id } }
            val movies = (exactMovies + otherMovies).take(100)

            val rawSeries = combinedMatches.filter { isSeriesItem(it) }
            val exactSeries = exactTmdbMatches.filter { isSeriesItem(it) }
            val otherSeries = rawSeries.filter { s -> exactSeries.none { it.id == s.id } }
            val series = (exactSeries + otherSeries).take(100)

            _globalSearchResults.update {
                it.copy(
                    channels = channels,
                    movies = movies,
                    series = series
                )
            }

            // 3. Recherche EPG
            val epgPrograms = epgRepository.searchPrograms(trimmed, limit = 50)

            _globalSearchResults.update {
                it.copy(
                    epgPrograms = epgPrograms,
                    isLoading = false
                )
            }
        }
    }

    @OptIn(kotlinx.coroutines.FlowPreview::class)
    private val debouncedSearchQuery = _searchQuery
        .debounce(400)
        .distinctUntilChanged()

    private val _hiddenGroups = MutableStateFlow<Set<String>>(emptySet())
    val hiddenGroups: StateFlow<Set<String>> = _hiddenGroups.asStateFlow()

    private val _pinnedHomeFolders = MutableStateFlow<List<PinnedFolder>>(emptyList())
    val pinnedHomeFolders: StateFlow<List<PinnedFolder>> = _pinnedHomeFolders.asStateFlow()

    fun pinFolderToHome(title: String, id: String, screen: String, group: String?, accountId: Long? = null) {
        viewModelScope.launch(Dispatchers.IO) {
            val folder = PinnedFolder(id, title, screen, group, accountId ?: _currentAccount.value?.id)
            val json = gson.toJson(folder)
            settingsDataStore.addPinnedHomeFolder(json)
            _statusMessage.emit("Dossier '$title' ajouté à l'accueil ✅")
        }
    }

    fun unpinFolderFromHome(folder: PinnedFolder) {
        viewModelScope.launch(Dispatchers.IO) {
            val json = gson.toJson(folder)
            settingsDataStore.removePinnedHomeFolder(json)
            _statusMessage.emit("Dossier '${folder.title}' retiré de l'accueil")
        }
    }

    fun openPinnedFolder(folder: PinnedFolder) {
        viewModelScope.launch {
            val targetScreen = try { Screen.valueOf(folder.screen) } catch (e: Exception) { Screen.CHANNELS }
            navigateTo(targetScreen, addToStack = true)
            val folderItem = PlaylistItem(
                id = folder.id,
                title = folder.title,
                url = "folder://${folder.id}",
                group = folder.group
            )
            enterFolder(folderItem)
        }
    }

    private val _sleepTimerRemaining = MutableStateFlow<Long?>(null)
    val sleepTimerRemaining: StateFlow<Long?> = _sleepTimerRemaining.asStateFlow()

    private val _lastSleepDurationMinutes = MutableStateFlow<Int?>(null)
    val lastSleepDurationMinutes: StateFlow<Int?> = _lastSleepDurationMinutes.asStateFlow()

    private var sleepTimerJob: kotlinx.coroutines.Job? = null
    private val _radios = MutableStateFlow<List<RadioItem>>(emptyList())

    private val _currentFolderItems = MutableStateFlow<List<PlaylistItem>>(emptyList())
    private val _isInsideFolder = MutableStateFlow(false)
    val isInsideFolder: StateFlow<Boolean> = _isInsideFolder.asStateFlow()

    private val _currentFolderTitle = MutableStateFlow("")
    val currentFolderTitle: StateFlow<String> = _currentFolderTitle.asStateFlow()

    private val _isParentalUnlocked = MutableStateFlow(false)
    val isParentalUnlocked: StateFlow<Boolean> = _isParentalUnlocked.asStateFlow()

    private var lastEnteredPin: String = "0000"

    private val _pendingLockedItem = MutableStateFlow<PlaylistItem?>(null)
    val pendingLockedItem: StateFlow<PlaylistItem?> = _pendingLockedItem.asStateFlow()

    private val _resumeRequest = MutableStateFlow<Pair<PlaylistItem, Long>?>(null)
    val resumeRequest: StateFlow<Pair<PlaylistItem, Long>?> = _resumeRequest.asStateFlow()

    private val _isForceDimmed = MutableStateFlow(false)
    val isForceDimmed: StateFlow<Boolean> = _isForceDimmed.asStateFlow()

    private val _isDetailsExpanded = MutableStateFlow(false)
    val isDetailsExpanded: StateFlow<Boolean> = _isDetailsExpanded.asStateFlow()

    private val _selectedMediaDetail = MutableStateFlow<MediaDetail?>(null)
    val selectedMediaDetail: StateFlow<MediaDetail?> = _selectedMediaDetail.asStateFlow()

    private val _previewDetail = MutableStateFlow<MediaDetail?>(null)
    val previewDetail: StateFlow<MediaDetail?> = _previewDetail.asStateFlow()
    private var previewJob: kotlinx.coroutines.Job? = null

    private val _detailPlaylist = MutableStateFlow<List<PlaylistItem>>(emptyList())
    val detailPlaylist: StateFlow<List<PlaylistItem>> = _detailPlaylist.asStateFlow()

    private val _detailCurrentIndex = MutableStateFlow(0)
    val detailCurrentIndex: StateFlow<Int> = _detailCurrentIndex.asStateFlow()

    private val _epgMap = MutableStateFlow<Map<String, com.example.besoplayer.data.model.EpgProgram>>(emptyMap())
    val epgMap: StateFlow<Map<String, com.example.besoplayer.data.model.EpgProgram>> = _epgMap.asStateFlow()

    private val downloadReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == DownloadManager.ACTION_DOWNLOAD_COMPLETE) {
                refreshDownloads()
            }
        }
    }

    private val _downloads = MutableStateFlow<List<PlaylistItem>>(emptyList())
    val downloads: StateFlow<List<PlaylistItem>> = _downloads.asStateFlow()

    fun refreshDownloads() {
        viewModelScope.launch(Dispatchers.IO) {
            val downloadDir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "BesoPlayer")
            if (downloadDir.exists() && downloadDir.isDirectory) {
                val files = downloadDir.listFiles()?.filter { it.isFile && (it.extension == "mp4" || it.extension == "mkv" || it.extension == "ts" || it.extension == "avi") } ?: emptyList()
                val items = files.map { file ->
                    val title = file.nameWithoutExtension.replace(".", " ")
                    PlaylistItem(
                        id = "download_${file.name.hashCode()}",
                        title = title,
                        url = Uri.fromFile(file).toString(),
                        group = "TÉLÉCHARGÉ",
                        logo = null
                    )
                }
                _downloads.value = items
            } else {
                _downloads.value = emptyList()
            }
        }
    }

    private val _upcomingEpg = MutableStateFlow<Map<PlaylistItem, List<com.example.besoplayer.data.model.EpgProgram>>>(emptyMap())
    val upcomingEpg: StateFlow<Map<PlaylistItem, List<com.example.besoplayer.data.model.EpgProgram>>> = _upcomingEpg.asStateFlow()

    private val _introDurations = MutableStateFlow<Map<String, Long>>(emptyMap())
    val autoSkipIntros = settingsDataStore.autoSkipIntros

    private val _showSkipIntro = MutableStateFlow(false)
    val showSkipIntro: StateFlow<Boolean> = _showSkipIntro.asStateFlow()

    private val _showNextEpisodeSuggestion = MutableStateFlow<PlaylistItem?>(null)
    val showNextEpisodeSuggestion: StateFlow<PlaylistItem?> = _showNextEpisodeSuggestion.asStateFlow()

    private var hasAutoSkippedCurrentItem = false

    val currentChannelEpgPrograms: StateFlow<List<com.example.besoplayer.data.model.EpgProgram>> = combine(
        _currentChannel,
        _upcomingEpg,
        epgMap
    ) { channel, upcomingMap, currentEpgMap ->
        if (channel == null) return@combine emptyList()
        // D'abord chercher dans upcomingEpg
        val fromUpcoming = upcomingMap[channel] ?: upcomingMap.entries.find { it.key.id == channel.id || it.key.tvgId == channel.tvgId }?.value
        if (!fromUpcoming.isNullOrEmpty()) {
            return@combine fromUpcoming
        }
        // Sinon récupérer les programmes depuis epgRepository pour la chaîne actuelle
        val channelId = channel.tvgId ?: channel.title
        val now = System.currentTimeMillis()
        val sixHoursAgo = now - (6 * 3600 * 1000L)
        try {
            epgRepository.getProgramsSince(channelId, sixHoursAgo)
        } catch (e: Exception) {
            emptyList()
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private var isFetchingContent = false

    // Historiques pour le bouton Retour
    private val navigationStack = Stack<Screen>()
    private val folderItemsStack = Stack<List<PlaylistItem>>()
    private val folderFocusStack = Stack<String>()
    private val _pendingFocusId = MutableStateFlow<String?>(null)
    val pendingFocusId = _pendingFocusId.asStateFlow()
    
    // Map context -> lastFocusedId
    private val contextFocusMap = mutableMapOf<String, String>()

    fun saveFocusForContext(context: String, id: String) {
        contextFocusMap[context] = id
    }

    fun getFocusForContext(context: String): String? {
        return contextFocusMap[context]
    }

    private val cacheLive = Collections.synchronizedMap(object : LinkedHashMap<Long, List<PlaylistItem>>(10, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, List<PlaylistItem>>?): Boolean = size > (if (isTvDevice) 10 else 50)
    })
    private val cacheFolders = Collections.synchronizedMap(object : LinkedHashMap<String, List<PlaylistItem>>(50, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<PlaylistItem>>?): Boolean = size > (if (isTvDevice) 50 else 200)
    })
    private val cacheFolderContent = Collections.synchronizedMap(object : LinkedHashMap<String, List<PlaylistItem>>(100, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<PlaylistItem>>?): Boolean = size > (if (isTvDevice) 100 else 500)
    })
    private val screenQueries = mutableMapOf<Screen, String>()
    private val screenTmdbIds = mutableMapOf<Screen, String?>()

    // États de navigation persistants par écran
    private val screenInsideFolder = mutableMapOf<Screen, Boolean>()
    private val screenFolderItems = mutableMapOf<Screen, List<PlaylistItem>>()
    private val screenPlaylist = mutableMapOf<Screen, List<PlaylistItem>>()
    private val screenFolderTitle = mutableMapOf<Screen, String>()
    private val screenFolderStacks = mutableMapOf<Screen, List<List<PlaylistItem>>>()

    private val _allLiveItems = MutableStateFlow<List<PlaylistItem>>(emptyList())
    private val _allVodItems = MutableStateFlow<List<PlaylistItem>>(emptyList())
    private val _allSeriesItems = MutableStateFlow<List<PlaylistItem>>(emptyList())

    // Caches en mémoire adaptatifs (limités sur TV pour éviter les crashs OutOfMemory)
    private val cacheAllLivePerAccount = Collections.synchronizedMap(object : LinkedHashMap<Long, List<PlaylistItem>>(10, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, List<PlaylistItem>>?): Boolean = size > (if (isTvDevice) 3 else 15)
    })
    private val cacheAllVodPerAccount = Collections.synchronizedMap(object : LinkedHashMap<Long, List<PlaylistItem>>(10, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, List<PlaylistItem>>?): Boolean = size > (if (isTvDevice) 3 else 15)
    })
    private val cacheAllSeriesPerAccount = Collections.synchronizedMap(object : LinkedHashMap<Long, List<PlaylistItem>>(10, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, List<PlaylistItem>>?): Boolean = size > (if (isTvDevice) 3 else 15)
    })

    private val _uiRefreshSignal = MutableStateFlow(0)
    
    private val activeIndexingTypes = mutableSetOf<String>()
    private var handshakeJob: kotlinx.coroutines.Job? = null
    private var retryJob: kotlinx.coroutines.Job? = null
    private var detailFetchJob: kotlinx.coroutines.Job? = null

    private var currentRetryCount = 0
    private val MAX_RETRIES = 5

    private var currentTraktMovie: com.example.besoplayer.data.trakt.TraktMovie? = null
    private var currentTraktShow: com.example.besoplayer.data.trakt.TraktShow? = null
    private var currentTraktEpisode: com.example.besoplayer.data.trakt.TraktEpisode? = null

    val allAccounts = accountRepository.allAccounts

    @Suppress("UNCHECKED_CAST")
    val filteredPlaylist: StateFlow<List<PlaylistItem>> = combine(
        _playlist, _radios, _currentFolderItems, _isInsideFolder, _currentScreen, filteredFavoritesList, _history, debouncedSearchQuery, _currentAccount,
        _allLiveItems, _allVodItems, _allSeriesItems, _hiddenGroups, _activeAccounts, _isShowingMergedAccounts, _expandedAccountIdInMergedMode,
        _downloads, _searchTmdbId, _uiRefreshSignal
    ) { args ->
        val playlist = args[0] as List<PlaylistItem>
        val radios = args[1] as List<RadioItem>
        val folderItems = args[2] as List<PlaylistItem>
        val inside = args[3] as Boolean
        val screen = args[4] as Screen
        val favItems = args[5] as List<PlaylistItem>
        val historyItems = args[6] as List<PlaylistItem>
        val query = args[7] as String
        val account = args[8] as M3UAccount?
        val allLive = args[9] as List<PlaylistItem>
        val allVod = args[10] as List<PlaylistItem>
        val allSeries = args[11] as List<PlaylistItem>
        val hidden = args[12] as Set<String>
        val activeAccs = args[13] as List<M3UAccount>
        val showingMerged = args[14] as Boolean
        val expandedAccId = args[15] as Long?
        val downloadItems = args[16] as List<PlaylistItem>
        val searchTmdbId = args[17] as String?
        // _uiRefreshSignal est args[18], on ne l'utilise pas directement, sa simple présence force le recalcul

        // Calculer le filtrage sur un thread de calcul (Default) pour éviter les lags/crashs UI
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val baseList = when {
                inside -> folderItems
                showingMerged && query.isBlank() && activeAccs.size > 1 && (screen == Screen.CHANNELS || screen == Screen.MOVIES || screen == Screen.SERIES) -> {
                    val resultList = mutableListOf<PlaylistItem>()
                    activeAccs.forEach { acc ->
                        resultList.add(PlaylistItem(
                            id = "folder_account_root_${acc.id}",
                            title = "📡 ${acc.name.uppercase()}",
                            url = "folder://account_root_${acc.id}",
                            group = "SOURCES IPTV",
                            logo = if (acc.id == expandedAccId) "expanded" else null,
                            accountId = acc.id
                        ))

                        if (acc.id == expandedAccId && acc.id == account?.id) {
                            // Injecter les dossiers du compte s'il est celui sélectionné et étendu
                            resultList.addAll(playlist)
                        }
                    }
                    resultList
                }
                screen == Screen.RADIO -> {
                    val accountType = account?.getAccountType()
                    val accountRadios = if (accountType == AccountType.M3U || accountType == AccountType.ENIGMA) {
                        playlist.filter { it.isRadio }
                    } else emptyList()
                    radios.map { it.toPlaylistItem() } + accountRadios
                }
                query.isNotBlank() && !inside && account?.getAccountType() != AccountType.M3U && account?.getAccountType() != AccountType.ENIGMA -> {
                    // RECHERCHE GLOBALE POUR XTREAM/STALKER
                    when (screen) {
                        Screen.CHANNELS -> if (allLive.isNotEmpty()) allLive else playlist
                        Screen.MOVIES -> if (allVod.isNotEmpty()) allVod else playlist
                        Screen.SERIES -> if (allSeries.isNotEmpty()) allSeries else playlist
                        else -> playlist
                    }
                }
                screen == Screen.SERIES && (account?.getAccountType() == AccountType.M3U || account?.getAccountType() == AccountType.ENIGMA) && !inside && query.isBlank() -> {
                    // AFFICHAGE DES CATÉGORIES DE SÉRIES (GROUP-TITLE) POUR M3U CLASSIQUE
                    val seriesItems = playlist.filter { isSeriesItem(it) }
                    seriesItems.groupBy { it.group ?: "Général" }
                        .map { (groupName, items) ->
                            PlaylistItem(
                                id = "folder_m3u_series_cat_${groupName.hashCode()}",
                                title = groupName,
                                url = "folder://m3u_series_cat_${groupName}",
                                logo = items.firstOrNull { !it.logo.isNullOrBlank() }?.logo,
                                group = null
                            )
                        }.sortedBy { it.title }
                }
                else -> {
                    val accountType = account?.getAccountType()
                    if (accountType == AccountType.M3U || accountType == AccountType.ENIGMA) {
                        when (screen) {
                            Screen.MOVIES -> playlist.filter { isMovieItem(it) }
                            Screen.SERIES -> playlist.filter { isSeriesItem(it) }
                            Screen.CHANNELS -> playlist.filter { !isMovieItem(it) && !isSeriesItem(it) && !it.isRadio }
                            else -> playlist
                        }
                    } else {
                        playlist
                    }
                }
            }

            // FILTRAGE DES GROUPES CACHÉS
            val filteredByHidden = if (!inside) {
                baseList.filter { item ->
                    if (item.group == "SOURCES IPTV" || item.group == "SYSTÈME") true
                    else {
                        val groupName = if (item.id.startsWith("folder_")) item.title else item.group
                        !hidden.contains(groupName)
                    }
                }
            } else {
                baseList
            }

            // INTEGRATION DES FAVORIS ET HISTORIQUE (Dossiers système)
            val listWithSystemFolders = if (!inside && query.isBlank() && screen != Screen.HOME && screen != Screen.ACCOUNTS && screen != Screen.SETTINGS) {
                val finalFolders = mutableListOf<PlaylistItem>()

                // 1. Dossier Favoris
                if (getFavoritesForCategory(screen, favItems).isNotEmpty()) {
                    finalFolders.add(PlaylistItem(
                        id = "folder_internal_category_favs",
                        title = "⭐ FAVORIS",
                        url = "folder://favs",
                        group = "SYSTÈME"
                    ))
                }

                // 2. Dossier Historique
                if (getHistoryForCategory(screen, historyItems).isNotEmpty()) {
                    finalFolders.add(PlaylistItem(
                        id = "folder_internal_category_history",
                        title = "🕒 HISTORIQUE",
                        url = "folder://history",
                        group = "SYSTÈME"
                    ))
                }

                // 3. Dossier Téléchargements
                if (getDownloadedForCategory(screen, downloadItems).isNotEmpty()) {
                    finalFolders.add(PlaylistItem(
                        id = "folder_internal_category_downloads",
                        title = "📥 TÉLÉCHARGÉS",
                        url = "folder://downloads",
                        group = "SYSTÈME"
                    ))
                }

                finalFolders + filteredByHidden
            } else {
                filteredByHidden
            }

            if (query.isNotBlank() && !inside) {
                val categoryType = when (screen) {
                    Screen.CHANNELS -> "live"
                    Screen.MOVIES -> "vod"
                    Screen.SERIES -> "series"
                    Screen.RADIO -> "radio"
                    else -> null
                }

                // 1. Recherche haute vitesse via Room FTS
                val ftsResults = if (searchTmdbId == null) {
                    playlistSearchRepository.search(
                        query = query,
                        accountId = account?.id,
                        categoryType = categoryType,
                        limit = 500
                    )
                } else emptyList()

                if (ftsResults.isNotEmpty()) {
                    ftsResults
                } else {
                    // Fallback filtrage en mémoire avec tolérance aux fautes (Fuzzy Search & Normalisation)
                    listWithSystemFolders.asSequence()
                        .map { item ->
                            if (searchTmdbId != null && !item.tmdbId.isNullOrBlank() && item.tmdbId == searchTmdbId) {
                                return@map Pair(item, 100)
                            }
                            val score = com.example.besoplayer.util.FuzzySearchUtils.calculateScore(query, item.title, item.group)
                            Pair(item, score)
                        }
                        .filter { it.second > 0 }
                        .sortedByDescending { it.second }
                        .take(500)
                        .map { it.first }
                        .toList()
                }
            } else {
                listWithSystemFolders
            }
        }
    }.flowOn(kotlinx.coroutines.Dispatchers.Default)
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(), emptyList())

    // Groupement pré-calculé pour fluidifier l'UI TV
    val groupedPlaylist: StateFlow<Map<String, List<PlaylistItem>>> = filteredPlaylist
        .map { list ->
            withContext(Dispatchers.Default) {
                list.filter { !it.id.startsWith("folder_") }
                    .groupBy { it.group ?: "Liste" }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    val folderItemsList: StateFlow<List<PlaylistItem>> = filteredPlaylist
        .map { list ->
            withContext(Dispatchers.Default) {
                list.filter { it.id.startsWith("folder_") }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private fun getFavoritesForCategory(
        screen: Screen,
        favs: List<PlaylistItem>
    ): List<PlaylistItem> {
        return favs
            .distinctBy { it.id }
            .filter { item ->
                if (item.isLocked) return@filter false

                when (screen) {
                    Screen.CHANNELS -> !isMovieItem(item) && !isSeriesItem(item) && !item.id.startsWith("radio_")
                    Screen.MOVIES -> isMovieItem(item) && !isEpisode(item)
                    Screen.SERIES -> isSeriesItem(item) || isEpisode(item)
                    Screen.RADIO -> item.id.startsWith("radio_")
                    else -> false
                }
            }
            .sortedBy { it.title }
    }

    private fun getHistoryForCategory(
        screen: Screen,
        history: List<PlaylistItem>
    ): List<PlaylistItem> {
        return history
            .distinctBy { it.id }
            .filter { item ->
                if (item.isLocked) return@filter false

                when (screen) {
                    Screen.CHANNELS -> !isMovieItem(item) && !isSeriesItem(item) && !item.id.startsWith("radio_") && !item.isRadio
                    Screen.MOVIES -> isMovieItem(item) && !isEpisode(item)
                    Screen.SERIES -> isSeriesItem(item) || isEpisode(item)
                    Screen.RADIO -> item.id.startsWith("radio_") || item.isRadio
                    else -> false
                }
            }
    }

    private fun getDownloadedForCategory(
        screen: Screen,
        downloads: List<PlaylistItem>
    ): List<PlaylistItem> {
        return downloads.filter { item ->
            when (screen) {
                Screen.MOVIES -> isMovieItem(item)
                Screen.SERIES -> isSeriesItem(item)
                else -> false
            }
        }.sortedBy { it.title }
    }

    companion object {
        private val REGEX_COUNTRY_PREFIX = Regex("(?i)^\\s*[a-z]{2,3}\\s+")
        private val REGEX_NOISE_TAGS = Regex("(?i)\\b(1080p|720p|4k|uhd|fhd|hdlight|bluray|web-dl|webrip|hdtv|x264|x265|h264|h265|hevc|multi|french|truefrench|vostfr|subfrench|aac|dts|ac3|dd5\\.1|dvdrip|bdrip|repack)\\b")
        private val REGEX_SEASON_EP1 = Regex("(?i)s\\d+e\\d+.*")
        private val REGEX_SEASON_EP2 = Regex("(?i)\\d+x\\d+.*")
        private val REGEX_BRACKETS = Regex("\\[.*?]")
        private val REGEX_DOUBLE_SPACES = Regex("\\s+")
        private val REGEX_YEAR = Regex("\\b(19|20)\\d{2}\\b")
        private val REGEX_SERIES_NAME = Regex("(?i)(.+?)\\s*(?:s(\\d+)|(\\d+)x).*")
    }

    private fun cleanTitle(title: String): String {
        var cleaned = title.replace(".", " ").replace("_", " ").replace("-", " ")

        // 1. Supprimer les préfixes de pays/langue courants (ex: FR -, EN -, etc)
        cleaned = REGEX_COUNTRY_PREFIX.replace(cleaned, "")

        // 2. Supprimer les tags de qualité et de langue courants (compilé en une seule passe)
        cleaned = REGEX_NOISE_TAGS.replace(cleaned, "")

        // 3. Supprimer les informations de saison/épisode si présentes pour trouver la série
        cleaned = REGEX_SEASON_EP1.replace(cleaned, "")
        cleaned = REGEX_SEASON_EP2.replace(cleaned, "")

        // 4. Supprimer tout ce qui est entre crochets ou parenthèses
        cleaned = REGEX_BRACKETS.replace(cleaned, "")

        // 5. Nettoyer les espaces doubles
        return REGEX_DOUBLE_SPACES.replace(cleaned, " ").trim()
    }

    private fun extractYear(title: String): Int? {
        return REGEX_YEAR.findAll(title).lastOrNull()?.value?.toIntOrNull()
    }

    private fun parseSeriesName(title: String): String {
        val cleaned = title.replace(".", " ").replace("_", " ")
        val match = REGEX_SERIES_NAME.find(cleaned)
        return if (match != null) match.groupValues[1].trim() else cleanTitle(title)
    }

    private fun parseSeasonNumber(title: String, group: String? = null, id: String? = null): String? {
        // Liste de motifs stricts pour éviter de capturer des IDs techniques
        val sPatterns = listOf(
            Regex("(?i)\\bS(\\d{1,2})\\b"),
            Regex("(?i)\\bSaison\\s*(\\d{1,2})\\b"),
            Regex("(?i)\\bSeason\\s*(\\d{1,2})\\b"),
            Regex("(?i)\\b(\\d{1,2})x\\d+"),
            Regex("(?i)S(\\d{1,2})E\\d+")
        )
        
        // 1. Chercher dans le titre (Priorité haute : "My Show S03E02")
        for (p in sPatterns) {
            val m = p.find(title)
            val v = m?.groupValues?.drop(1)?.firstOrNull { it?.isNotBlank() == true }
            if (v != null) return v
        }

        // 2. Chercher dans le groupe (catégorie) (ex: "Saison 3")
        // On n'accepte QUE les motifs avec préfixe dans le groupe pour Stalker
        if (group != null && !group.all { it.isDigit() }) {
            for (p in sPatterns) {
                val m = p.find(group)
                val v = m?.groupValues?.drop(1)?.firstOrNull { it?.isNotBlank() == true }
                if (v != null) return v
            }
        }

        // 3. Chercher dans l'ID uniquement si formaté explicitement
        if (id != null) {
            if (id.contains("_season_") || id.contains("_saison_")) {
                val part = id.substringAfterLast("_season_").substringAfterLast("_saison_").substringBefore("_")
                if (part.all { it.isDigit() } && part.length <= 2) return part
            }
        }

        return null
    }

    private fun parseEpisodeNumber(title: String): String {
        val ePatterns = listOf(
            Regex("(?i)\\bE(\\d{1,3})\\b"),
            Regex("(?i)\\bEP(\\d{1,3})\\b"),
            Regex("(?i)\\bEpisode\\s*(\\d{1,3})\\b"),
            Regex("(?i)\\bÉpisode\\s*(\\d{1,3})\\b"),
            Regex("(?i)S\\d+E(\\d{1,3})"),
            Regex("(?i)\\d+x(\\d{1,3})\\b")
        )
        
        for (p in ePatterns) {
            val m = p.find(title)
            val v = m?.groupValues?.drop(1)?.firstOrNull { it.isNotBlank() }
            if (v != null) return v
        }
        
        // Fallback: On cherche le dernier nombre dans le titre qui n'est pas une année et pas un ID entre crochets
        val cleanedTitle = title.replace(Regex("\\[.*?\\]"), "").replace(Regex("\\(.*?\\)"), "")
        val allNumbers = Regex("\\b(\\d{1,3})\\b").findAll(cleanedTitle)
            .map { it.groupValues[1] }
            .filter { val n = it.toIntOrNull() ?: 0; n < 1900 || n > 2100 }
            .toList()
            
        if (allNumbers.isNotEmpty()) {
            return allNumbers.last()
        }
        
        return "1"
    }

    fun getUniversalId(item: PlaylistItem): String {
        val isEp = isEpisode(item)
        if (isSeriesItem(item) || isEp) {
            val sRawName = item.seriesTitle ?: parseSeriesName(item.title)
            val sName = cleanTitle(sRawName).lowercase().replace(" ", "_")
            
            // 1. Détermination stricte du numéro de saison
            // Priorité : seasonNumber passé par le ViewModel, puis parsing du titre
            var sNumStr = if (!item.seasonNumber.isNullOrBlank() && item.seasonNumber!!.length <= 2 && item.seasonNumber!!.all { it.isDigit() }) {
                item.seasonNumber
            } else {
                null
            }
            
            if (sNumStr.isNullOrBlank()) {
                sNumStr = parseSeasonNumber(item.title, item.group, null)
            }
            
            val sNum = sNumStr?.trim()?.toIntOrNull()?.toString() ?: "1"

            // 2. Référence de série unique
            // On extrait l'ID numérique MAG s'il existe dans seriesId ou id (ex: "38")
            var seriesRef = sName
            if (!item.seriesId.isNullOrBlank()) {
                val techId = item.seriesId!!.replace("info_", "").replace("series_", "").replace("episodes_", "").substringBefore("_")
                if (techId.all { it.isDigit() }) seriesRef = "id_$techId"
            }

            if (isEp) {
                val eNumRaw = parseEpisodeNumber(item.title)
                val eNum = eNumRaw.trim().toIntOrNull()?.toString() ?: eNumRaw.trim()
                
                if (!item.tmdbId.isNullOrBlank() && item.tmdbId != "0" && item.tmdbId != "N/A") {
                    return "tmdb_show_${item.tmdbId}_s${sNum}_e${eNum}"
                }
                
                return "fingerprint_series_${seriesRef}_s${sNum}_e${eNum}"
            } else {
                if (!item.tmdbId.isNullOrBlank() && item.tmdbId != "0" && item.tmdbId != "N/A") {
                    return "tmdb_show_${item.tmdbId}"
                }
                return "fingerprint_series_$seriesRef"
            }
        }

        if (isMovieItem(item)) {
            // Priorité aux IDs officiels (TMDB/IMDB)
            if (!item.tmdbId.isNullOrBlank() && item.tmdbId != "0") return "tmdb_movie_${item.tmdbId}"
            if (!item.imdbId.isNullOrBlank() && item.imdbId != "N/A") return "imdb_movie_${item.imdbId}"

            val name = cleanTitle(item.title).lowercase().replace(" ", "_")
            val year = extractYear(item.title)
            return if (year != null) "fingerprint_movie_${name}_$year" else "fingerprint_movie_$name"
        }

        return item.id // Par défaut pour le Live ou Radio
    }

    /**
     * Tente d'assigner un TMDB ID à un item en le comparant aux tendances actuelles
     * Améliore la précision de recherche en mémorisant l'ID dès l'indexation.
     */
    private fun enrichItemWithTmdbId(item: PlaylistItem): PlaylistItem {
        if (!item.tmdbId.isNullOrBlank() && item.tmdbId != "0") return item

        val isMovie = isMovieItem(item)
        val isSeries = isSeriesItem(item)

        if (!isMovie && !isSeries) return item

        val trending = if (isSeries) _trendingSeries.value else _trendingMovies.value
        if (trending.isEmpty()) return item

        val cleanedTitle = cleanTitle(item.title)
        val year = extractYear(item.title)

        val match = trending.find { t ->
            val tTitle = t.getDisplayName()
            val tYear = (t.releaseDate ?: t.firstAirDate)?.take(4)?.toIntOrNull()

            // Match exact cleaned title ou forte contenance
            val titleMatch = cleanedTitle.equals(tTitle, ignoreCase = true) ||
                            (cleanedTitle.length > 3 && tTitle.contains(cleanedTitle, ignoreCase = true)) ||
                            (tTitle.length > 3 && cleanedTitle.contains(tTitle, ignoreCase = true))

            if (titleMatch) {
                if (year != null && tYear != null) {
                    year == tYear // Précision par année si disponible
                } else true
            } else false
        }

        return if (match != null) {
            item.copy(
                tmdbId = match.id.toString(),
                plot = if (item.plot.isNullOrBlank()) match.overview else item.plot,
                rating = if (item.rating.isNullOrBlank() || item.rating == "0" || item.rating == "N/A")
                    String.format(java.util.Locale.US, "%.1f", match.voteAverage ?: 0.0) else item.rating,
                releaseDate = if (item.releaseDate.isNullOrBlank() || item.releaseDate == "N/A") (match.releaseDate ?: match.firstAirDate) else item.releaseDate
            )
        } else item
    }

    /**
     * Parcourt tous les items en cache pour appliquer l'enrichissement TMDB.
     * Utile quand les tendances sont chargées APRES l'indexation initiale.
     */
    private fun enrichAllCachedItems() {
        viewModelScope.launch(Dispatchers.Default) {
            // Sur TV, on évite d'enrichir le "Live" pour préserver le CPU
            val isTvDeviceLocal = DeviceUtils.isTv(context)
            
            // 1. Enrichir la playlist actuelle (partielle, donc rapide)
            _playlist.update { list -> list.map { enrichItemWithTmdbId(it) } }
            _currentFolderItems.update { list -> list.map { enrichItemWithTmdbId(it) } }

            // 2. Enrichir les caches persistants par compte (VOD et SERIES uniquement sur TV)
            val categoriesToEnrich = if (isTvDeviceLocal) listOf("vod", "series") else listOf("live", "vod", "series")
            
            categoriesToEnrich.forEach { cat ->
                val cacheMap = when(cat) {
                    "live" -> cacheAllLivePerAccount
                    "vod" -> cacheAllVodPerAccount
                    "series" -> cacheAllSeriesPerAccount
                    else -> null
                } ?: return@forEach
                
                val keys = synchronized(cacheMap) { cacheMap.keys.toList() }
                keys.forEach { id ->
                    val items = cacheMap[id] ?: return@forEach
                    // On map par petits paquets pour ne pas freezer le thread Default trop longtemps
                    val enriched = items.map { enrichItemWithTmdbId(it) }
                    cacheMap[id] = enriched
                    kotlinx.coroutines.delay(200) // Laisser respirer davantage
                }
            }

            updateCombinedItems()
        }
    }

    /**
     * Met à jour un item dans tous les caches mémoire et StateFlows actifs
     */
    private fun updatePlaylistItemInCaches(oldItem: PlaylistItem, newItem: PlaylistItem) {
        viewModelScope.launch(Dispatchers.Default) {
            val accId = _currentAccount.value?.id ?: return@launch

            // 1. Mettre à jour la playlist principale
            val currentPlaylist = _playlist.value
            if (currentPlaylist.any { it.id == oldItem.id }) {
                _playlist.value = currentPlaylist.map { if (it.id == oldItem.id) newItem else it }
            }

            // 2. Mettre à jour les items du dossier courant
            val currentFolderItems = _currentFolderItems.value
            if (currentFolderItems.any { it.id == oldItem.id }) {
                _currentFolderItems.value = currentFolderItems.map { if (it.id == oldItem.id) newItem else it }
            }

            // 3. Mettre à jour les caches par compte
            synchronized(cacheAllLivePerAccount) {
                cacheAllLivePerAccount[accId]?.let { list ->
                    if (list.any { it.id == oldItem.id }) {
                        cacheAllLivePerAccount[accId] = list.map { if (it.id == oldItem.id) newItem else it }
                    }
                }
            }
            synchronized(cacheAllVodPerAccount) {
                cacheAllVodPerAccount[accId]?.let { list ->
                    if (list.any { it.id == oldItem.id }) {
                        cacheAllVodPerAccount[accId] = list.map { if (it.id == oldItem.id) newItem else it }
                    }
                }
            }
            synchronized(cacheAllSeriesPerAccount) {
                cacheAllSeriesPerAccount[accId]?.let { list ->
                    if (list.any { it.id == oldItem.id }) {
                        cacheAllSeriesPerAccount[accId] = list.map { if (it.id == oldItem.id) newItem else it }
                    }
                }
            }

            updateCombinedItems()
        }
    }

    fun isMovieItem(item: PlaylistItem): Boolean {
        if (item.isMovie || item.id.startsWith("local_") || item.url.startsWith("content://") || item.url.startsWith("file://") || item.url.startsWith("/")) return true
        if (item.id.contains("folder_series_info_") || item.id.contains("folder_m3u_series_name_") || item.id.contains("folder_m3u_series_cat_")) return false

        if (item.id.startsWith("download_")) {
            return !item.title.contains(Regex("(?i)S\\d{2} E\\d{2}"))
        }

        // Un épisode est traité comme un film (VOD) pour la lecture directe
        if (item.id.contains("_vod_") || item.id.startsWith("vod_") ||
            item.id.startsWith("tmdb_movie_") || item.id.contains("_ep_") ||
            item.id.contains("series_ep_")) return true

        val url = item.url.lowercase()
        if (url.contains("/movie/")) return true

        val g = item.group?.uppercase() ?: ""
        return g.contains("VOD") || g.contains("MOVIES") || g.contains("FILMS") || g.contains("CINEMA")
    }

    fun isSeriesItem(item: PlaylistItem): Boolean {
        // Un épisode n'est PAS un "SeriesItem" au sens de l'UI (il ne doit pas ouvrir un overlay de détail)
        if (item.id.contains("_ep_") || item.id.contains("series_ep_") || item.url.contains("/series/")) {
            // Sauf si c'est explicitement un dossier d'info
            if (!item.id.contains("folder_series_info_")) return false
        }

        if (item.id.startsWith("download_")) {
            return item.title.contains(Regex("(?i)S\\d{2} E\\d{2}"))
        }

        // Les dossiers de catégories ou de système ne sont PAS des items de série
        if (item.id.contains("_cat_") || item.id.contains("_category_") || item.id.startsWith("folder_internal_category_") || item.url.startsWith("folder://account_root_")) {
            return false
        }

        if (item.id.contains("folder_series_info_") || item.id.contains("folder_m3u_series_name_") || item.id.contains("_series_") ||
            item.id.contains("_season_") || item.id.startsWith("series_") ||
            item.id.startsWith("tmdb_show_")) return true

        val g = item.group?.uppercase() ?: ""
        return (g.contains("SERIES") || g.contains("SÉRIES")) && !g.contains("EPISODES") && !g.contains("SAISON")
    }

    fun isEpisode(item: PlaylistItem): Boolean {
        if (item.id.startsWith("folder_") || item.id.contains("_folder_")) return false

        val g = item.group?.uppercase() ?: ""
        return item.id.contains("_ep_") || item.id.contains("series_ep_") ||
               item.id.startsWith("stalker_series_") ||
               item.url.contains("/series/") ||
               item.title.contains(Regex("(?i)S\\d{2} E\\d{2}")) ||
               item.seriesTitle != null || !item.seriesId.isNullOrBlank() ||
               (g.contains("SERIES") || g.contains("SÉRIES"))
    }

    private fun checkAdultKeywords(title: String?, group: String?): Boolean {
        val t = title?.uppercase() ?: ""
        val g = group?.uppercase() ?: ""
        return t.contains("ADULT") || t.contains("XXX") || t.contains("18+") ||
               g.contains("ADULT") || g.contains("XXX") || g.contains("18+")
    }

    private fun updateCombinedItems() {
        viewModelScope.launch(Dispatchers.Default) {
            val activeIds = _activeAccounts.value.map { it.id }.toSet()

            val newLive = cacheAllLivePerAccount.asSequence()
                .filter { it.key in activeIds }
                .flatMap { it.value.asSequence() }
                .toList()
            if (_allLiveItems.value.size != newLive.size) {
                _allLiveItems.value = newLive
            }

            val newVod = cacheAllVodPerAccount.asSequence()
                .filter { it.key in activeIds }
                .flatMap { it.value.asSequence() }
                .toList()
            if (_allVodItems.value.size != newVod.size) {
                _allVodItems.value = newVod
            }

            val newSeries = cacheAllSeriesPerAccount.asSequence()
                .filter { it.key in activeIds }
                .flatMap { it.value.asSequence() }
                .toList()
            if (_allSeriesItems.value.size != newSeries.size) {
                _allSeriesItems.value = newSeries
            }
        }
    }

    fun toggleAccountActivation(account: M3UAccount) {
        viewModelScope.launch {
            accountRepository.toggleAccountActive(account.id, !account.isActive)
        }
    }

    init {
        val sessionToken = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        MediaController.Builder(context, sessionToken).buildAsync().addListener({}, MoreExecutors.directExecutor())

        viewModelScope.launch {
            settingsDataStore.pinnedHomeFolders.collect { set ->
                val list = set.mapNotNull { json ->
                    try {
                        gson.fromJson(json, PinnedFolder::class.java)
                    } catch (e: Exception) {
                        null
                    }
                }
                _pinnedHomeFolders.value = list
            }
        }

        viewModelScope.launch {
            settingsDataStore.aspectRatioMode.collect { key ->
                val mode = AspectRatioMode.entries.find { it.keyName == key } ?: AspectRatioMode.AUTO
                _aspectRatioMode.value = mode
            }
        }

        viewModelScope.launch(Dispatchers.IO) {
            kotlinx.coroutines.delay(1500)
            enrichHistoryItemsMissingPosters()
        }

        // Register download receiver
        ContextCompat.registerReceiver(
            context,
            downloadReceiver,
            IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE),
            ContextCompat.RECEIVER_EXPORTED
        )

        // Initialize Cast safely (différé pour ne pas bloquer le démarrage)
        viewModelScope.launch {
            kotlinx.coroutines.delay(3000)
            try {
                castContext = CastContext.getSharedInstance(context)
                castContext?.sessionManager?.addSessionManagerListener(sessionManagerListener, CastSession::class.java)
                _isCasting.value = castContext?.sessionManager?.currentCastSession?.isConnected == true
            } catch (e: Throwable) {
                Log.e("PlayerViewModel", "Cast initialization ignored or unsupported on this device", e)
            }
        }

        // Synchroniser les messages de statut avec l'écran actuel
        viewModelScope.launch {
            statusMessage.collect { msg ->
                val screen = _currentScreen.value
                _screenStatuses.update { it + (screen to msg) }

                // Si c'est un message de fin (contient une coche ou erreur), on démarre un timer de 3.5s
                if (msg.contains("✅") || msg.contains("❌") || !msg.endsWith("...")) {
                    launch {
                        kotlinx.coroutines.delay(3500)
                        // On ne supprime que si le message n'a pas été remplacé entre temps
                        _screenStatuses.update {
                            if (it[screen] == msg) it - screen else it
                        }
                    }
                }
            }
        }

        // Chargement différé des ressources secondaires (très espacé pour TV)
        viewModelScope.launch {
            kotlinx.coroutines.delay(10000)
            refreshInstalledPlayers()
            refreshDownloads()
            
            kotlinx.coroutines.delay(5000)
            if (DeviceUtils.isTv(context)) {
                besoLink.startServer()
            } else {
                besoLink.startDiscovery()
            }
            
            kotlinx.coroutines.delay(5000)
            radioRepository.allRadios.collect { _radios.value = it }
        }

        viewModelScope.launch {
            besoLink.receivedCommand.collect { command ->
                handleBesoLinkCommand(command)
            }
        }

        // EPG Refresh cycle (différé au démarrage)
        viewModelScope.launch {
            kotlinx.coroutines.delay(8000)
            while (true) {
                updateEpgSnapshot()
                kotlinx.coroutines.delay(60000) // Update every minute
            }
        }

        // Lancer l'initialisation des comptes de manière différée
        viewModelScope.launch {
            kotlinx.coroutines.delay(3000)
            accountRepository.activeAccounts.collect { accounts ->
                _activeAccounts.value = accounts

                // Si aucun compte n'est défini comme "courant" (pour la navigation), on prend le premier actif
                if (_currentAccount.value == null && accounts.isNotEmpty()) {
                    val firstActive = accounts.first()
                    _currentAccount.value = firstActive
                    loadPlaylistForAccount(firstActive, forceHome = false, shouldNavigate = false)
                } else if (_currentAccount.value != null && accounts.none { it.id == _currentAccount.value?.id }) {
                    val nextAccount = accounts.firstOrNull()
                    _currentAccount.value = nextAccount
                    if (nextAccount != null) {
                        loadPlaylistForAccount(nextAccount, forceHome = false, shouldNavigate = false)
                    }
                } else if (_currentAccount.value != null) {
                    val updated = accounts.find { it.id == _currentAccount.value?.id }
                    if (updated != null && (updated.expiryDate != _currentAccount.value?.expiryDate || updated.hiddenGroupsJson != _currentAccount.value?.hiddenGroupsJson)) {
                        if (updated.hiddenGroupsJson != _currentAccount.value?.hiddenGroupsJson) {
                            _hiddenGroups.value = try {
                                if (updated.hiddenGroupsJson.isNullOrBlank()) emptySet()
                                else gson.fromJson(updated.hiddenGroupsJson, object : com.google.gson.reflect.TypeToken<Set<String>>() {}.type)
                            } catch (e: Exception) { emptySet() }
                        }
                        _currentAccount.value = updated
                    }
                }

                updateCombinedItems()

                // Ajuster automatiquement le mode fusionné si le nombre de comptes change
                if (accounts.size > 1) {
                    if (!_isInsideFolder.value) {
                        _isShowingMergedAccounts.value = true
                    }
                } else {
                    _isShowingMergedAccounts.value = false
                    // Si un seul compte reste, on le sélectionne s'il n'y en avait pas
                    if (accounts.size == 1 && _currentAccount.value == null) {
                        _currentAccount.value = accounts.first()
                        loadPlaylistForAccount(accounts.first(), shouldNavigate = false)
                    }
                }

                // Lancer l'indexation pour les nouveaux comptes actifs de manière séquentielle
                for (acc in accounts) {
                    if (!cacheAllLivePerAccount.containsKey(acc.id)) {
                        preloadAccountContent(acc)
                        // Laisser un peu de répit au CPU entre chaque compte
                        kotlinx.coroutines.delay(2000)
                    }
                }
            }
        }

        // Vérification périodique (toutes les 15 min) pour re-télécharger en arrière-plan les playlists ayant atteint 24h
        viewModelScope.launch {
            kotlinx.coroutines.delay(60000) // Attendre 1 min au démarrage
            while (true) {
                val activeAccs = _activeAccounts.value
                val now = System.currentTimeMillis()
                val twentyFourHours = 24 * 60 * 60 * 1000L
                for (acc in activeAccs) {
                    val type = acc.getAccountType()
                    if (type == AccountType.XTREAM || type == AccountType.STALKER) {
                        if (acc.lastIndexedLive > 0L && now - acc.lastIndexedLive >= twentyFourHours) {
                            loadAllItems("live", force = false, specificAccount = acc)
                        }
                        if (acc.lastIndexedVod > 0L && now - acc.lastIndexedVod >= twentyFourHours) {
                            loadAllItems("vod", force = false, specificAccount = acc)
                        }
                        if (acc.lastIndexedSeries > 0L && now - acc.lastIndexedSeries >= twentyFourHours) {
                            loadAllItems("series", force = false, specificAccount = acc)
                        }
                    } else if (type == AccountType.M3U || type == AccountType.ENIGMA) {
                        if (acc.lastIndexedLive > 0L && now - acc.lastIndexedLive >= twentyFourHours) {
                            loadPlaylist(acc.url, acc, shouldNavigate = false)
                        }
                    }
                }
                kotlinx.coroutines.delay(15 * 60 * 1000L) // Répéter toutes les 15 minutes
            }
        }

        // Update EPG snapshot whenever playlist changes
        viewModelScope.launch {
            filteredPlaylist.collectLatest {
                updateEpgSnapshot()
                // Force rafraîchissement du guide si on est dessus
                if (_currentScreen.value == Screen.EPG_GUIDE) {
                    updateUpcomingEpg()
                }
            }
        }

        // Rafraîchir le guide EPG dès qu'on change de compte ou de dossier
        viewModelScope.launch {
            combine(_currentAccount, _isInsideFolder, _currentFolderItems) { acc, inside, items ->
                acc to (if (inside) items else null)
            }.collectLatest {
                if (_currentScreen.value == Screen.EPG_GUIDE) {
                    updateUpcomingEpg()
                }
            }
        }

        // Auto-fetch default EPG
        viewModelScope.launch {
            epgRepository.refreshAllEnabledSources()
            updateEpgSnapshot()
        }

        // Fetch Trending from TMDB at startup (différé)
        viewModelScope.launch {
            kotlinx.coroutines.delay(30000) // Attendre 30s que le reste soit stable
            tmdbApiKey.collectLatest { key ->
                if (!key.isNullOrBlank()) {
                    fetchTrendingItems()
                }
            }
        }

        // Synchroniser la position du menu
        viewModelScope.launch {
            settingsDataStore.menuPosition.collect { position ->
                _menuPosition.value = MenuPosition.valueOf(position.name)
            }
        }

        // Rechargement automatique lors d'un changement de DNS
        viewModelScope.launch {
            selectedDnsId.collect {
                _currentAccount.value?.let { account ->
                    // On vide les caches pour forcer un rafraîchissement réseau propre avec le nouveau DNS
                    cacheLive.remove(account.id)
                    cacheFolders.clear()
                    cacheFolderContent.clear()
                    _allLiveItems.value = emptyList()
                    _allVodItems.value = emptyList()
                    _allSeriesItems.value = emptyList()

                    // Recharger la playlist
                    loadPlaylistForAccount(account)
                }
            }
        }

        // BesoLink Feedback loop for Remotes
        if (DeviceUtils.isTv(context)) {
            viewModelScope.launch {
                var lastSentPosition = -5000L
                var lastSentState = -1
                var lastSentIsPlaying = false
                
                while (true) {
                    try {
                        val currentPos = player.currentPosition
                        val currentState = player.playbackState
                        val currentIsPlaying = player.isPlaying
                        
                        // Déterminer si un envoi est nécessaire :
                        // 1. Changement d'état (PLAY/PAUSE/BUFFERING)
                        // 2. Progression régulière en lecture (toutes les 2 secondes)
                        val posDiff = kotlin.math.abs(currentPos - lastSentPosition)
                        val isProgressSync = currentIsPlaying && posDiff >= 2000
                        val isStateChanged = currentState != lastSentState || currentIsPlaying != lastSentIsPlaying
                        
                        if (isStateChanged || isProgressSync) {
                            if (currentState == Player.STATE_READY || currentState == Player.STATE_BUFFERING) {
                                val localMac = com.example.besoplayer.util.DeviceUtils.getLocalMacAddress()
                                val ch = _currentChannel.value
                                val currentTitle = if (ch != null && !ch.title.isNullOrBlank()) {
                                    ch.title
                                } else if (ch != null) {
                                    getFormattedTitleForItem(ch)
                                } else {
                                    player.currentMediaItem?.mediaMetadata?.title?.toString()
                                        ?: player.currentMediaItem?.localConfiguration?.uri?.lastPathSegment
                                }
                                val currentItem = ch ?: player.currentMediaItem?.let { mediaItem ->
                                    PlaylistItem(
                                        title = currentTitle ?: "Flux TV",
                                        url = mediaItem.localConfiguration?.uri?.toString() ?: "",
                                        id = if (mediaItem.mediaId.isNotBlank()) mediaItem.mediaId else (mediaItem.localConfiguration?.uri?.toString() ?: "tv_stream")
                                    )
                                }
                                
                                val cleanItem = currentItem?.let { 
                                    it.copy(plot = null, cast = null, director = null) 
                                }
                                
                                besoLink.sendPlaybackState(
                                    position = currentPos,
                                    duration = player.duration,
                                    isPlaying = currentIsPlaying,
                                    title = currentTitle,
                                    item = cleanItem,
                                    mac = localMac
                                )
                                lastSentPosition = currentPos
                                lastSentState = currentState
                                lastSentIsPlaying = currentIsPlaying
                            }
                        }
                    } catch (e: Exception) {
                        CrashJournal.note("Envoi de l'état à la télécommande", e)
                    }
                    // On vérifie plus souvent (toutes les secondes) mais on n'envoie que si nécessaire
                    kotlinx.coroutines.delay(1000)
                }
            }
        }

        // Initialiser les durées d'intro
        viewModelScope.launch {
            settingsDataStore.seriesIntroDurations.collect { json ->
                _introDurations.value = try {
                    gson.fromJson(json, object : com.google.gson.reflect.TypeToken<Map<String, Long>>() {}.type)
                } catch (e: Exception) { emptyMap() }
            }
        }

        // Boucle de surveillance pour Skip Intro et Épisode Suivant
        viewModelScope.launch {
            while (true) {
                try {
                    val item = _currentChannel.value
                    val isActive = player.playbackState == Player.STATE_READY || player.playbackState == Player.STATE_BUFFERING
                    if (item != null && isEpisode(item) && isActive) {
                        val pos = player.currentPosition
                        val dur = player.duration
                        val seriesTitle = item.seriesTitle ?: parseSeriesName(item.title)
                        val duration = _introDurations.value[seriesTitle] ?: 90000L // 90s par défaut
                        
                        // 1. GESTION SKIP INTRO
                        // Affichage du bouton pendant les 5 premières minutes et si on est avant la fin de l'intro
                        val shouldShowSkip = pos < 300000L && pos < (duration - 2000L)
                        if (_showSkipIntro.value != shouldShowSkip) {
                            _showSkipIntro.value = shouldShowSkip
                        }
                        
                        // Auto-skip si activé
                        val autoSkip = autoSkipIntros.first()
                        if (autoSkip && !hasAutoSkippedCurrentItem && pos > 2000L && pos < duration) {
                            withContext(Dispatchers.Main) {
                                player.seekTo(duration)
                                hasAutoSkippedCurrentItem = true
                                _statusMessage.emit("⏩ Intro passée automatiquement")
                            }
                        }

                        // 2. GESTION SUGGESTION ÉPISODE SUIVANT (Dernière minute)
                        if (dur > 0) {
                            val remaining = dur - pos
                            if (remaining in 1000L..60000L) { // Entre 1s et 60s restantes
                                val list = _playbackPlaylist.value
                                if (list.isNotEmpty()) {
                                    val idx = list.indexOfFirst { it.id == item.id }
                                    if (idx != -1 && idx < list.size - 1) {
                                        val next = list[idx + 1]
                                        if (_showNextEpisodeSuggestion.value?.id != next.id) {
                                            _showNextEpisodeSuggestion.value = next
                                        }
                                    } else {
                                        _showNextEpisodeSuggestion.value = null
                                    }
                                }
                            } else {
                                _showNextEpisodeSuggestion.value = null
                            }
                        } else {
                            _showNextEpisodeSuggestion.value = null
                        }
                    } else {
                        _showSkipIntro.value = false
                        _showNextEpisodeSuggestion.value = null
                    }
                } catch (e: Exception) {
                    CrashJournal.note("Générique et épisode suivant", e)
                }
                kotlinx.coroutines.delay(1000)
            }
        }

        player.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                Log.e("PlayerViewModel", "Playback Error: ${error.message}", error)

                if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                    Log.w("PlayerViewModel", "Behind live window, seeking to default position and retrying...")
                    player.seekToDefaultPosition()
                    player.prepare()
                    player.play()
                    return
                }

                val statusCode = findHttpStatusCode(error)
                val statusPrefix = if (statusCode != null) "[$statusCode] " else ""

                val item = _currentChannel.value
                if (item != null && currentRetryCount < MAX_RETRIES) {
                    currentRetryCount++
                    retryJob?.cancel()
                    retryJob = viewModelScope.launch {
                        _statusMessage.emit("⚠️ ${statusPrefix}Flux interrompu. Tentative de reconnexion $currentRetryCount/$MAX_RETRIES...")
                        kotlinx.coroutines.delay(2000)
                        // On retente la lecture complète (nouvelle résolution de lien)
                        startPlayback(item, player.currentPosition, isRetry = true, forceFullscreen = !_isSplitMode.value)
                    }
                } else {
                    CrashJournal.note("Lecture", error, error.errorCodeName)
                    _playerState.value = PlayerUIState.Error("Erreur : " + MessageErreur.lecture(error.errorCode, statusCode))
                    currentRetryCount = 0
                    if (item != null) {
                        viewModelScope.launch {
                            // On ne fait plus d'emit ici car l'UI affiche déjà l'erreur via PlayerUIState.Error
                            // de manière plus discrète dans le coin droit, évitant le double emploi.
                            // _statusMessage.emit("${statusPrefix}Impossible de charger le flux ❌")
                            kotlinx.coroutines.delay(3000)
                            stopAndShowMenu()
                        }
                    }
                }
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY) {
                    _playerState.value = PlayerUIState.Playing
                    if (currentRetryCount > 0) {
                        viewModelScope.launch { _statusMessage.emit("Flux rétabli ✅") }
                    }
                    currentRetryCount = 0 // Réinitialiser en cas de succès
                }
                else if (state == Player.STATE_BUFFERING) _playerState.value = PlayerUIState.Loading("Mise en mémoire tampon...")

                // Sauvegarder la progression régulièrement
                if (state == Player.STATE_READY || state == Player.STATE_ENDED) {
                    savePlaybackProgress()
                }

                if (state == Player.STATE_ENDED) {
                    val item = _currentChannel.value
                    val isLive = item != null && !isMovieItem(item) && !isSeriesItem(item)

                    // Si c'est du Live et que ça s'arrête, on tente de relancer (souvent une coupure serveur)
                    if (isLive && currentRetryCount < MAX_RETRIES) {
                        currentRetryCount++
                        retryJob?.cancel()
                        retryJob = viewModelScope.launch {
                            _statusMessage.emit("🔄 Flux coupé. Reconnexion $currentRetryCount/$MAX_RETRIES...")
                            kotlinx.coroutines.delay(1000)
                            item?.let { startPlayback(it, isRetry = true, forceFullscreen = !_isSplitMode.value) }
                        }
                    } else if (item != null && isEpisode(item)) {
                        // GESTION AUTO-PLAY NEXT
                        viewModelScope.launch {
                            val autoPlay = autoPlayNext.first()
                            val limit = consecutiveEpisodesCountLimit.first()
                            
                            if (autoPlay) {
                                currentConsecutiveEpisodesWatched++
                                
                                if (limit == 0 || currentConsecutiveEpisodesWatched < limit) {
                                    val list = _playbackPlaylist.value
                                    val idx = list.indexOfFirst { it.id == item.id }
                                    if (idx != -1 && idx < list.size - 1) {
                                        _statusMessage.emit("🎬 Lecture de l'épisode suivant...")
                                        playChannel(list[idx + 1], isAutoPlay = true)
                                        return@launch
                                    }
                                } else {
                                    _statusMessage.emit("🛑 Limite d'épisodes consécutifs atteinte")
                                    currentConsecutiveEpisodesWatched = 0
                                }
                            }
                            stopAndShowMenu()
                        }
                    } else {
                        stopAndShowMenu()
                        currentRetryCount = 0
                    }
                }
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int
            ) {
                savePlaybackProgress()
            }
        })
    }

    private fun getEffectiveCredentials(account: M3UAccount): Pair<String?, String?> {
        if (account.username != null && account.password != null) return account.username to account.password
        return try {
            val uri = Uri.parse(account.url)
            uri.getQueryParameter("username") to uri.getQueryParameter("password")
        } catch (e: Exception) { null to null }
    }

    private suspend fun getAccountForItem(item: PlaylistItem): M3UAccount? {
        if (item.accountId != null) {
            val allAccs = allAccounts.first()
            val acc = allAccs.find { it.id == item.accountId }
            if (acc != null) return acc
        }
        
        val allAccs = allAccounts.first()
        // Fallback robuste par ID pour Xtream/Stalker
        return when {
            item.id.contains("_live_") -> {
                val accId = item.id.substringAfter("_live_").substringBefore("_").toLongOrNull()
                allAccs.find { it.id == accId }
            }
            item.id.contains("_vod_") -> {
                val accId = item.id.substringAfter("_vod_").substringBefore("_").toLongOrNull()
                allAccs.find { it.id == accId }
            }
            item.id.contains("_cat_") -> {
                val accId = item.id.substringAfter("_cat_").substringBefore("_").toLongOrNull()
                allAccs.find { it.id == accId }
            }
            item.id.contains("_series_") -> {
                val prefix = when {
                    item.id.contains("folder_series_info_") -> "folder_series_info_"
                    item.id.contains("folder_series_season_") -> "folder_series_season_"
                    item.id.contains("folder_series_") -> "folder_series_"
                    item.id.contains("xtream_series_ep_") -> "xtream_series_ep_"
                    else -> ""
                }
                if (prefix.isNotEmpty()) {
                    val accId = item.id.substringAfter(prefix).substringBefore("_").toLongOrNull()
                    allAccs.find { it.id == accId }
                } else null
            }
            else -> null
        }
    }

    private fun extractTechnicalId(id: String, prefix: String, accountId: Long?): String {
        var cleanId = id.substringAfter(prefix)
        if (accountId != null) {
            val accPrefix = "${accountId}_"
            if (cleanId.startsWith(accPrefix)) {
                cleanId = cleanId.substringAfter(accPrefix)
            }
        }
        
        // Pour les dossiers Xtream de type saison, l'ID est SERIESID_SNUM. On veut SERIESID.
        if (prefix.contains("season")) {
             return cleanId.substringBeforeLast("_")
        }
        
        // Pour les catégories Stalker de type info_ID_CAT, on garde tout
        return cleanId
    }

    fun selectAccount(account: M3UAccount) {
        if (_currentAccount.value?.id == account.id) {
            _isShowingMergedAccounts.value = false
            return
        }
        _currentAccount.value = account
        _isShowingMergedAccounts.value = false

        // S'assurer que le compte sélectionné est bien actif dans la base de données
        if (!account.isActive) {
            toggleAccountActivation(account)
        }

        loadPlaylistForAccount(account, forceHome = true)
    }

    private fun selectAccountWithoutClosingMerged(account: M3UAccount) {
        _currentAccount.value = account
        // On ne change pas _isShowingMergedAccounts
        loadPlaylistForAccount(account, forceHome = false)
    }

    private fun updateWorkProgressState() {
        val indexingActive = activeIndexingTypes.isNotEmpty()
        val foldersActive = activeFoldersLoading.isNotEmpty()
        val handshakeActive = handshakeJob?.isActive == true

        _isWorkInProgress.value = indexingActive || foldersActive || handshakeActive
        if (!_isWorkInProgress.value) {
            _workMessage.value = null
        }
    }

    fun refreshUi() {
        viewModelScope.launch(Dispatchers.IO) {
            val accounts = accountRepository.activeAccounts.first()
            _activeAccounts.value = accounts
            
            // Ajuster automatiquement le mode fusionné
            if (accounts.size <= 1) {
                _isShowingMergedAccounts.value = false
                if (accounts.size == 1) {
                    _currentAccount.value = accounts.first()
                }
            } else {
                if (!_isInsideFolder.value) {
                    _isShowingMergedAccounts.value = true
                }
            }
            
            _uiRefreshSignal.value += 1
            _statusMessage.emit("Affichage actualisé 🔄")
        }
    }

    fun loadPlaylistForAccount(account: M3UAccount, forceHome: Boolean = false, shouldNavigate: Boolean = true) {
        _isInsideFolder.value = false
        _currentFolderItems.value = emptyList()
        _currentFolderTitle.value = ""

        // On ne met plus à jour _allLiveItems ici directement pour ne pas casser le multi-compte
        // C'est updateCombinedItems() qui s'en occupe globalement

        activeIndexingTypes.clear()

        // Charger les groupes cachés
        _hiddenGroups.value = try {
            if (account.hiddenGroupsJson.isNullOrBlank()) emptySet()
            else gson.fromJson(account.hiddenGroupsJson, object : com.google.gson.reflect.TypeToken<Set<String>>() {}.type)
        } catch (e: Exception) { emptySet() }

        // Vider la mémoire de navigation
        screenInsideFolder.clear()
        screenFolderItems.clear()
        screenPlaylist.clear()
        screenFolderTitle.clear()
        screenFolderStacks.clear()

        // XTREAM, STALKER & ENIGMA API logic (Folder-based navigation)
        val isFolderBased = account.getAccountType() == AccountType.XTREAM || 
                           account.getAccountType() == AccountType.STALKER ||
                           (account.getAccountType() == AccountType.ENIGMA && account.url.contains("enigma2.php"))

        if (isFolderBased) {
            _playlist.value = emptyList()

            // Toujours forcer le retour à l'ACCUEIL lors d'un changement de compte ou si demandé
            if (shouldNavigate && (forceHome || _currentScreen.value == Screen.ACCOUNTS || _currentScreen.value == Screen.SETTINGS)) {
                navigateTo(Screen.HOME, addToStack = false)
            } else {
                // Rafraîchir les dossiers de l'écran actuel
                when(_currentScreen.value) {
                    Screen.CHANNELS -> loadFolders("live")
                    Screen.MOVIES -> loadFolders("vod")
                    Screen.SERIES -> loadFolders("series")
                    else -> {}
                }
            }

            handshakeJob?.cancel()
            handshakeJob = viewModelScope.launch {
                _isWorkInProgress.value = true
                _workMessage.value = "Connexion au serveur ${account.name}..."
                try {
                    // 1. HANDSHAKE / CONNEXION (Essentiel avant tout chargement)
                    _statusMessage.emit("Connexion au serveur...")
                    if (account.getAccountType() == AccountType.STALKER) {
                        stalkerRepository.testConnection(account.url, account.macAddress.orEmpty())
                        val currentExpiry = stalkerRepository.getExpirationDate()
                        if (currentExpiry.isNotBlank() && currentExpiry != account.expiryDate) {
                            accountRepository.updateAccount(account.copy(expiryDate = currentExpiry))
                        }
                    }

                    // 2. DÉMARRAGE DU CHARGEMENT SÉQUENTIEL
                    _workMessage.value = "Initialisation du contenu..."
                    preloadAccountContent(account)
                } finally {
                    updateWorkProgressState()
                }
            }
            return
        }

        // M3U classic logic (File-based)
        val lastIndexed = account.lastIndexedLive
        val isExpired = lastIndexed == 0L || (System.currentTimeMillis() - lastIndexed >= 24 * 60 * 60 * 1000L)
        val cachedRamList = cacheLive[account.id]
        if (cachedRamList != null) {
            _playlist.value = cachedRamList
            _playerState.value = PlayerUIState.Idle
            if (isExpired) {
                // Si les 24h sont écoulées, déclencher le re-téléchargement silencieux en arrière-plan
                loadPlaylist(account.url, account, shouldNavigate = false)
            }
            return
        }
        loadPlaylist(account.url, account, shouldNavigate = shouldNavigate)
    }

    fun refreshCurrentAccount() {
        _currentAccount.value?.let { refreshAccount(it) }
    }

    fun refreshAccount(account: M3UAccount) {
        // 1. Invalider la session Stalker si nécessaire pour forcer un nouveau handshake
        if (account.getAccountType() == AccountType.STALKER) {
            // Un moyen simple d'invalider la session dans le repository
            viewModelScope.launch { stalkerRepository.testConnection(account.url, account.macAddress.orEmpty()) }
        }

        // 2. Vider les caches pour forcer un rechargement réseau complet
        cacheLive.remove(account.id)
        cacheFolders.remove("${account.id}_live")
        cacheFolders.remove("${account.id}_vod")
        cacheFolders.remove("${account.id}_series")
        cacheFolderContent.keys.filter { it.contains("cache_folder_${account.id}_") }.forEach { cacheFolderContent.remove(it) }
        
        cacheAllLivePerAccount.remove(account.id)
        cacheAllVodPerAccount.remove(account.id)
        cacheAllSeriesPerAccount.remove(account.id)
        
        // xtreamRepository.clearCache() // Ne pas tout vider si multi-compte
        // stalkerRepository.clearCache()
        
        _allLiveItems.value = emptyList()
        _allVodItems.value = emptyList()
        _allSeriesItems.value = emptyList()

        // 3. Pour M3U & ENIGMA, supprimer le cache disque
        if (account.getAccountType() == AccountType.M3U || account.getAccountType() == AccountType.ENIGMA) {
            val cacheFileName = "playlist_${account.url.trim().hashCode()}.m3u"
            val cacheFile = File(context.cacheDir, cacheFileName)
            if (cacheFile.exists()) cacheFile.delete()
        }

        // Réinitialiser les horodatages pour forcer l'indexation complète
        val resetAccount = account.copy(lastIndexedLive = 0L, lastIndexedVod = 0L, lastIndexedSeries = 0L)
        viewModelScope.launch {
            accountRepository.updateAccount(resetAccount)
            if (_currentAccount.value?.id == resetAccount.id) {
                _currentAccount.value = resetAccount
                loadPlaylistForAccount(resetAccount)
            } else {
                preloadAccountContent(resetAccount, force = true)
            }
        }
    }

    fun navigateTo(s: Screen, addToStack: Boolean = true) {
        val oldScreen = _currentScreen.value

        if (s != oldScreen) {
            // Activer le mode "Merged" si plusieurs comptes sont actifs au moment d'arriver sur un écran de contenu
            if (_activeAccounts.value.size > 1 && (s == Screen.CHANNELS || s == Screen.MOVIES || s == Screen.SERIES)) {
                _isShowingMergedAccounts.value = true
                _isInsideFolder.value = false
                _expandedAccountIdInMergedMode.value = null
            } else if (_activeAccounts.value.size <= 1) {
                _isShowingMergedAccounts.value = false
            }

            // 1. Sauvegarder l'état de l'ancien écran
            screenInsideFolder[oldScreen] = _isInsideFolder.value
            screenFolderItems[oldScreen] = _currentFolderItems.value
            screenPlaylist[oldScreen] = _playlist.value
            screenFolderTitle[oldScreen] = _currentFolderTitle.value
            screenFolderStacks[oldScreen] = folderItemsStack.toList()

            if (addToStack) {
                navigationStack.push(oldScreen)
                screenQueries[oldScreen] = _searchQuery.value
                screenTmdbIds[oldScreen] = _searchTmdbId.value
                _searchQuery.value = ""
                _searchTmdbId.value = null
            } else {
                _searchQuery.value = screenQueries[s] ?: ""
                _searchTmdbId.value = screenTmdbIds[s]
            }

            // 2. Restaurer ou initialiser l'état du nouvel écran
            if (s == Screen.EPG_GUIDE) {
                // Conserver le contexte du dossier / playlist de l'écran précédent pour le guide EPG
                _isInsideFolder.value = screenInsideFolder[oldScreen] ?: _isInsideFolder.value
                _currentFolderItems.value = screenFolderItems[oldScreen] ?: _currentFolderItems.value
                _playlist.value = screenPlaylist[oldScreen] ?: _playlist.value
                _currentFolderTitle.value = screenFolderTitle[oldScreen] ?: _currentFolderTitle.value
            } else {
                _isInsideFolder.value = screenInsideFolder[s] ?: false
                _currentFolderItems.value = screenFolderItems[s] ?: emptyList()
                _playlist.value = screenPlaylist[s] ?: emptyList()
                _currentFolderTitle.value = screenFolderTitle[s] ?: ""
                folderItemsStack.clear()
                screenFolderStacks[s]?.forEach { folderItemsStack.push(it) }
            }
        }

        _currentScreen.value = s
        _isMenuVisible.value = true
        _isMenuContentVisible.value = true

        // Rafraîchir les tendances si vide
        if (s == Screen.HOME && _trendingMovies.value.isEmpty()) {
            fetchTrendingItems()
        }

        val acc = _currentAccount.value

        when (s) {
            Screen.CHANNELS -> {
                if (acc == null) return
                if (_playlist.value.isEmpty() || _playlist.value.none { it.group?.lowercase() == "live" }) {
                    when (acc.getAccountType()) {
                        AccountType.STALKER, AccountType.XTREAM -> loadFolders("live")
                        else -> loadPlaylistForAccount(acc, forceHome = false)
                    }
                }
            }
            Screen.MOVIES -> {
                if (acc == null || acc.getAccountType() == AccountType.M3U) return
                if (acc.getAccountType() == AccountType.ENIGMA && !acc.url.contains("enigma2.php")) return
                if (_playlist.value.isEmpty() || _playlist.value.none { it.group?.lowercase() == "vod" }) {
                    loadFolders("vod")
                }
            }
            Screen.SERIES -> {
                if (acc == null || acc.getAccountType() == AccountType.M3U) return
                if (acc.getAccountType() == AccountType.ENIGMA && !acc.url.contains("enigma2.php")) return
                if (_playlist.value.isEmpty() || _playlist.value.none { it.group?.lowercase() == "series" }) {
                    loadFolders("series")
                }
            }
            Screen.EPG_GUIDE -> {
                _upcomingEpg.value = emptyMap() // Vider immédiatement pour ne pas afficher l'EPG du précédent bouquet
                viewModelScope.launch {
                    epgRepository.refreshAllEnabledSources(force = false)
                    updateUpcomingEpg()
                }
            }
            else -> {}
        }
    }

    fun handleBack(): Boolean {
        // Si on est sur TV et qu'on est en Split Mode
        if (DeviceUtils.isTv(context) && _isSplitMode.value) {
            // Si une vidéo est en cours de lecture dans le coin, on l'arrête d'abord
            if (_currentChannel.value != null) {
                stopPlayback(shouldNavigateToHome = false)
                return true
            }

            if (isInsideFolder.value) {
                backToFolders()
                return true
            }
            if (navigationStack.isNotEmpty()) {
                val lastScreen = navigationStack.pop()
                navigateTo(lastScreen, addToStack = false)
                return true
            }
            // Si on est au niveau racine et qu'un canal est actif, on repasse en plein écran
            if (_currentChannel.value != null) {
                _isSplitMode.value = false
                _isMenuVisible.value = false
                _isMenuContentVisible.value = false
                return true
            }
        }
        // Specific behavior for Home Screen split mode: just close the video
        if (_currentScreen.value == Screen.HOME && _currentChannel.value != null) {
            stopAndShowMenu()
            return true
        }

        // 1. Si on a des détails affichés, on les ferme
        if (selectedMediaDetail.value != null) {
            val wasInEpisodes = _isDetailsExpanded.value
            dismissMediaDetail()
            if (!wasInEpisodes) {
                _pendingFocusId.value = getFocusForContext(_currentScreen.value.name)
            }
            return true
        }

        // 2. Si on est en train de lire une vidéo
        if (_currentChannel.value != null) {
            if (!isMenuVisible.value) {
                if (DeviceUtils.isTv(context) && _currentChannel.value?.let { isTvChannel(it) } == true) {
                    // Si c'est une chaîne TV sur TV, retour au mode split
                    _isSplitMode.value = true
                    _isMenuVisible.value = true
                    _isMenuContentVisible.value = true
                    return true
                }
                // Premier clic : afficher la barre de lecture
                showMenu()
                return true
            } else if (isMenuContentVisible.value) {
                // Si le menu complet est ouvert, on le réduit à la barre de lecture
                _isMenuContentVisible.value = false
                return true
            } else {
                // Si juste la barre de lecture est affichée, revenir à l'écran de contenu
                stopAndShowMenu()
                return true
            }
        }

        // 3. Navigation dans les menus
        if (isMenuVisible.value) {
            if (isInsideFolder.value) {
                backToFolders()
                return true
            }
            if (navigationStack.isNotEmpty()) {
                val lastScreen = navigationStack.pop()
                navigateTo(lastScreen, addToStack = false)
                return true
            }
            // Fermer le menu sur l'écran d'accueil est géré par la confirmation de sortie
            // si on est sur HOME, on ne masque pas le menu
            if (_currentScreen.value != Screen.HOME) {
                hideMenu()
                return true
            }
        }

        return false
    }

    private fun loadStalkerPlaylist(account: M3UAccount) {
        _playlist.value = emptyList()
        loadFolders("live")
    }

    private val activeFoldersLoading = mutableSetOf<String>()

    private fun loadFolders(type: String) {
        val account = _currentAccount.value ?: return

        // 1. Priorité à l'état restauré de l'écran (instantané lors du switch entre onglets)
        if (_playlist.value.isNotEmpty() && _playlist.value.any { it.group?.lowercase() == type.lowercase() }) {
             _playerState.value = PlayerUIState.Idle
             return
        }

        val cacheKey = "${account.id}_$type"

        // 2. Priorité au cache de dossiers (instantané lors de la navigation)
        cacheFolders[cacheKey]?.let {
            _playlist.value = it
            _playerState.value = PlayerUIState.Idle
            return
        }

        if (activeFoldersLoading.contains(cacheKey)) return
        activeFoldersLoading.add(cacheKey)

        // Sinon on vide pour éviter d'afficher les catégories de l'ancien onglet
        _playlist.value = emptyList()

        viewModelScope.launch {
            val loadingMsg = "Chargement des dossiers ${type.uppercase()}..."
            _isWorkInProgress.value = true
            _workMessage.value = loadingMsg
            try {
                val (effUser, effPass) = getEffectiveCredentials(account)

                val res = when {
                    account.getAccountType() == AccountType.STALKER -> {
                        stalkerRepository.getFolders(account.url, account.macAddress.orEmpty(), type)
                    }
                    account.getAccountType() == AccountType.XTREAM -> {
                        val baseUrl = extractBaseUrl(account.url) ?: ""
                        val user = effUser ?: ""
                        val pass = effPass ?: ""
                        val catsRes = when(type) {
                            "live" -> xtreamRepository.getLiveCategories(baseUrl, user, pass)
                            "vod" -> xtreamRepository.getVodCategories(baseUrl, user, pass)
                            else -> xtreamRepository.getSeriesCategories(baseUrl, user, pass)
                        }
                        
                        if (catsRes.isFailure) {
                            Result.failure(catsRes.exceptionOrNull() ?: Exception("Erreur réseau Xtream"))
                        } else {
                            Result.success(catsRes.getOrNull()?.map { cat ->
                                val rawId = cat.category_id?.toString() ?: ""
                                val cleanId = if (rawId.endsWith(".0")) rawId.substringBefore(".0") else rawId
                                val title = cat.category_name ?: "Dossier"
                                PlaylistItem(
                                    id = "folder_${type}_cat_${account.id}_$cleanId",
                                    title = title,
                                    url = "folder://$cleanId",
                                    group = type.uppercase(),
                                    isLocked = cat.parental_control == 1 || checkAdultKeywords(title, type.uppercase()),
                                    accountId = account.id,
                                    categoryId = cleanId
                                )
                            } ?: emptyList())
                        }
                    }
                    account.getAccountType() == AccountType.ENIGMA && account.url.contains("enigma2.php") -> {
                        val user = effUser ?: ""
                        val pass = effPass ?: ""
                        
                        val catsRes = when(type) {
                            "live" -> enigmaRepository.getLiveCategories(account.url, user, pass)
                            "vod" -> enigmaRepository.getVodCategories(account.url, user, pass)
                            else -> enigmaRepository.getSeriesCategories(account.url, user, pass)
                        }
                        
                        if (catsRes.isFailure) {
                            Result.failure(catsRes.exceptionOrNull() ?: Exception("Erreur réseau Enigma API"))
                        } else {
                            val rawCategories = catsRes.getOrNull() ?: emptyList()
                            val mappedCategories = rawCategories.mapNotNull { cat ->
                                try {
                                    val rawId = cat.category_id?.toString() ?: ""
                                    val cleanId = if (rawId.endsWith(".0")) rawId.substringBefore(".0") else rawId
                                    val title = cat.category_name ?: "Dossier"
                                    PlaylistItem(
                                        id = "folder_${type}_cat_${account.id}_$cleanId",
                                        title = title,
                                        url = "folder://$cleanId",
                                        group = type.uppercase(),
                                        isLocked = cat.parental_control == 1 || checkAdultKeywords(title, type.uppercase()),
                                        accountId = account.id,
                                        categoryId = cleanId
                                    )
                                } catch (e: Exception) { null }
                            }
                            Result.success(mappedCategories)
                        }
                    }
                    else -> Result.success(emptyList())
                }

                if (res.isSuccess) {
                    val list = res.getOrThrow()
                    if (list.isEmpty()) {
                         _statusMessage.emit("⚠️ Aucun dossier (catégorie) reçu du serveur.")
                    } else {
                        Log.d("PlayerViewModel", "Loaded ${list.size} folders for ${account.name}")
                        _statusMessage.emit("✅ ${list.size} dossiers chargés.")
                    }
                    cacheFolders[cacheKey] = list
                    _playlist.value = list
                    // S'assurer que le mode fusionné réagit
                    _screenStatuses.update { it - _currentScreen.value } 
                } else { 
                    val error = res.exceptionOrNull()?.message ?: "Erreur inconnue"
                    val label = if (account.getAccountType() == AccountType.ENIGMA) "Enigma" else "Xtream"
                    _statusMessage.emit("❌ Erreur $label : $error") 
                }
            } catch (e: Exception) { _statusMessage.emit("Exception dossiers ❌") }
            finally {
                activeFoldersLoading.remove(cacheKey)
                updateWorkProgressState()
            }
        }
    }

    fun playChannel(item: PlaylistItem, program: com.example.besoplayer.data.model.EpgProgram? = null, forceFullscreen: Boolean = false, isAutoPlay: Boolean = false) {
        currentRetryCount = 0 // Reset on user action
        if (!isAutoPlay) {
            currentConsecutiveEpisodesWatched = 0
        }

        if (item.isLocked && !_isParentalUnlocked.value) {
            _pendingLockedItem.value = item
            return
        }

        if (program != null) {
            val now = System.currentTimeMillis()
            if (program.startTime > now) {
                viewModelScope.launch {
                    _statusMessage.emit("Ce programme n'a pas encore commencé 📺")
                }
                return
            }
            if (program.startTime <= now) {
                viewModelScope.launch {
                    val account = getAccountForItem(item) ?: _currentAccount.value
                    val isSupportedAccount = account?.getAccountType() in listOf(AccountType.XTREAM, AccountType.STALKER, AccountType.ENIGMA)
                    val hasCatchup = isSupportedAccount || !item.catchup.isNullOrBlank() || (item.catchupDays != null && item.catchupDays > 0)
                    if (hasCatchup) {
                        val catchupUrl = getCatchupUrl(item, program)
                        if (catchupUrl != null) {
                            val replayItem = item.copy(
                                url = catchupUrl,
                                title = "[Replay] ${item.title} - ${program.title}"
                            )
                            playMediaDirectly(replayItem)
                        } else {
                            _statusMessage.emit("Erreur de génération du lien replay ⚠️")
                        }
                    } else {
                        _statusMessage.emit("Replay indisponible pour cette chaîne ⚠️")
                    }
                }
                return
            }
        }

        // 0. Éléments téléchargés -> Lecture directe
        if (item.id.startsWith("download_")) {
            startPlayback(item)
            return
        }

        // 1. Dossiers de comptes ou système
        if (item.url.startsWith("folder://account_root_")) {
            val accId = item.url.removePrefix("folder://account_root_").toLongOrNull()
            if (accId != null) {
                if (_expandedAccountIdInMergedMode.value == accId) {
                    _expandedAccountIdInMergedMode.value = null
                } else {
                    _expandedAccountIdInMergedMode.value = accId
                    val acc = _activeAccounts.value.find { it.id == accId }
                    if (acc != null) {
                        if (_currentAccount.value?.id != acc.id) {
                            selectAccountWithoutClosingMerged(acc)
                        }
                    }
                }
            }
            return
        }

        // 2. Séries ou Films -> Afficher vignette/détails pour les séries, lecture directe pour les films
        if (isSeriesItem(item) && !item.id.contains("_cat_")) {
            // Pour les séries, le clic affiche les détails et les saisons
            showMediaDetail(item)
            return
        }

        if (isMovieItem(item) && !item.id.contains("_cat_")) {
            playMediaDirectly(item, isAutoPlay = isAutoPlay)
            return
        }

        if (item.id.startsWith("folder_") || item.id.contains("_folder_")) {
            enterFolder(item)
            return
        }

        // 3. Chaînes TV ou Radios -> Lecture directe
        saveFocusForContext(_currentScreen.value.name, item.id)
        if (item.id.startsWith("radio_") || item.isRadio) {
            startPlayback(item, forceFullscreen = forceFullscreen)
        } else {
            if (DeviceUtils.isTv(context) && isTvChannel(item) && _currentChannel.value?.id == item.id && _isSplitMode.value && !forceFullscreen) {
                // Deuxième appui : plein écran
                _isSplitMode.value = false
                _isMenuVisible.value = false
                _isMenuContentVisible.value = false
                return
            }
            if (forceFullscreen) {
                startPlayback(item, forceFullscreen = true)
            } else {
                playWithExternalPlayer(item)
            }
        }
    }

    fun searchForItem(item: PlaylistItem) {
        val targetScreen = if (isSeriesItem(item)) Screen.SERIES else Screen.MOVIES

        // Fermer les détails si ouverts
        _selectedMediaDetail.value = null
        _isDetailsExpanded.value = false

        // Réinitialiser l'état de dossier pour l'écran cible afin de chercher dans tout le catalogue
        screenInsideFolder[targetScreen] = false
        screenFolderItems[targetScreen] = emptyList()
        screenFolderTitle[targetScreen] = ""
        screenFolderStacks[targetScreen] = emptyList()

        navigateTo(targetScreen, addToStack = true)

        // Utiliser le nom de la série ou le titre nettoyé du film pour la recherche
        val query = if (isSeriesItem(item)) {
            item.seriesTitle ?: parseSeriesName(item.title)
        } else {
            cleanTitle(item.title)
        }

        // On utilise l'ID TMDB pour une recherche précise si disponible
        val tmdbId = if (!item.tmdbId.isNullOrBlank() && item.tmdbId != "0") item.tmdbId else null
        setSearchQuery(query, tmdbId)
    }

    fun playMediaDirectlyWithPosition(item: PlaylistItem, position: Long, isAutoPlay: Boolean = false) {
        currentRetryCount = 0
        if (!isAutoPlay) {
            currentConsecutiveEpisodesWatched = 0
        }
        _isDetailsExpanded.value = false
        
        viewModelScope.launch {
            val defPlayer = settingsDataStore.defaultPlayer.first()
            if (defPlayer != "internal") {
                playWithExternalPlayer(item, defPlayer)
                return@launch
            }
            startPlayback(item, startPositionMs = position)
        }
    }

    fun playMediaDirectly(item: PlaylistItem, isAutoPlay: Boolean = false) {
        currentRetryCount = 0 // Reset on user action
        if (!isAutoPlay) {
            currentConsecutiveEpisodesWatched = 0
        }
        _isDetailsExpanded.value = false // Reset expansion state when opening new media

        if (item.isLocked && !_isParentalUnlocked.value) {
            _pendingLockedItem.value = item
            return
        }

        // Force l'affichage de l'activité sur TV (BesoLink / Cast)
        if (DeviceUtils.isTv(context)) {
            try {
                val intent = Intent(context, com.example.besoplayer.MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                }
                context.startActivity(intent)
            } catch (e: Exception) {
                Log.e("PlayerViewModel", "Failed to force MainActivity visibility", e)
            }
        }

        // Gérer les liens TMDB (Tendances) -> Rediriger vers la recherche
        if (item.url.startsWith("tmdb://")) {
            searchForItem(item)
            return
        }

        viewModelScope.launch {
            val defPlayer = settingsDataStore.defaultPlayer.first()
            if (defPlayer != "internal") {
                playWithExternalPlayer(item, defPlayer)
                return@launch
            }

            if (isMovieItem(item) || isSeriesItem(item)) {
                val universalId = getUniversalId(item)
                val progress = progressDao.getProgress(universalId) ?: progressDao.getProgress(item.id)
                if (progress != null && progress.positionMs > 30000 && (progress.durationMs - progress.positionMs) > 30000) {
                    _resumeRequest.value = item to progress.positionMs
                    return@launch
                }
                startPlayback(item)
            } else {
                startPlayback(item)
            }
        }
    }

    /**
     * Ouvre le Play Store pour installer VLC et donne l'astuce pour la TV
     */
    fun openVlcPlayStore() {
        viewModelScope.launch {
            _statusMessage.emit("Astuce : Sur le Play Store, cliquez sur 'Installer sur d'autres appareils' pour choisir votre TV.")
            val intent = Intent(Intent.ACTION_VIEW).apply {
                data = Uri.parse("https://play.google.com/store/apps/details?id=org.videolan.vlc")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                context.startActivity(intent)
            } catch (e: Exception) {
                _statusMessage.emit("Impossible d'ouvrir le Play Store ❌")
            }
        }
    }

    /**
     * Tente de lancer la lecture via un lecteur externe (VLC par défaut)
     * Très utile pour les problèmes de codecs sur Android TV ou Mobile
     */
    fun playWithExternalPlayer(item: PlaylistItem, packageName: String? = null) {
        viewModelScope.launch {
            val account = getAccountForItem(item) ?: _currentAccount.value
            // Arrêter le lecteur interne avant de lancer l'externe pour éviter le PiP
            withContext(Dispatchers.Main) {
                if (player.isPlaying || player.playbackState != Player.STATE_IDLE) {
                    player.stop()
                    player.clearMediaItems()
                }
            }

            val selectedPackage = packageName ?: settingsDataStore.defaultPlayer.first()

            if (selectedPackage == "internal" && packageName == null) {
                // Si on a appelé sans package et que c'est "internal", on fait la lecture normale
                if (isMovieItem(item) || isSeriesItem(item)) {
                    playMediaDirectly(item)
                } else {
                    startPlayback(item)
                }
                return@launch
            }

            _statusMessage.emit("Ouverture du lecteur externe...")

            val url = if (item.url.startsWith("stalker://")) {
                val parts = item.url.removePrefix("stalker://").split("|")
                callStalkerCreateStreamLink(parts).getOrNull()
            } else {
                item.url
            }

            if (!url.isNullOrBlank()) {
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(Uri.parse(url), "video/*")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    putExtra("title", item.title)
                    
                    val isXtream = account?.getAccountType() == AccountType.XTREAM
                    val userAgent = if (isXtream) "Dalvik/2.1.0 (Linux; U; Android 14; 22101320G Build/UKQ1.231003.002)" else "Lavf53.32.100"
                    putExtra("http-user-agent", userAgent)
                }

                if (selectedPackage == "chooser") {
                    try {
                        // Utilisation du sélecteur système direct pour permettre l'option "Toujours"
                        context.startActivity(intent)
                        addToHistory(item)
                    } catch (e: Exception) {
                        _statusMessage.emit("Aucun lecteur vidéo trouvé ❌")
                    }
                } else {
                    if (selectedPackage != "internal") {
                        intent.setPackage(selectedPackage)
                    }

                    try {
                        context.startActivity(intent)
                        addToHistory(item)
                    } catch (e: Exception) {
                        // Si le lecteur spécifié n'est pas là, on laisse le système proposer
                        intent.setPackage(null)
                        try {
                            val chooser = Intent.createChooser(intent, "Veuillez choisir un lecteur")
                            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            context.startActivity(chooser)
                            addToHistory(item)
                        } catch (e2: Exception) {
                            _statusMessage.emit("Aucun lecteur vidéo trouvé ❌")
                        }
                    }
                }
            } else {
                _statusMessage.emit("Impossible de récupérer le lien de streaming ❌")
            }
        }
    }

    val _justClosedDetail = MutableStateFlow(false)
    val justClosedDetail = _justClosedDetail.asStateFlow()

    private var _lastMediaDetailItemBeforePlayback: PlaylistItem? = null

    fun dismissMediaDetail(forPlayback: Boolean = false) {
        if (forPlayback) {
            _lastMediaDetailItemBeforePlayback = _selectedMediaDetail.value?.item
        } else {
            _lastMediaDetailItemBeforePlayback = null
        }
        _selectedMediaDetail.value = null
        _isDetailsExpanded.value = false
        _justClosedDetail.value = true
        viewModelScope.launch {
            kotlinx.coroutines.delay(500)
            _justClosedDetail.value = false
        }
    }

    fun toggleDetailsExpanded() {
        _isDetailsExpanded.value = !_isDetailsExpanded.value
    }

    fun switchDetailItem(index: Int) {
        if (_selectedMediaDetail.value == null) return

        val list = _detailPlaylist.value
        if (list.isNotEmpty() && index in list.indices) {
            showMediaDetail(list[index], list)
        }
    }

    fun showMediaDetail(item: PlaylistItem, list: List<PlaylistItem> = emptyList()) {
        detailFetchJob?.cancel()

        if (list.isNotEmpty()) {
            _detailPlaylist.value = list
            _detailCurrentIndex.value = list.indexOfFirst { it.id == item.id }.coerceAtLeast(0)
        } else {
            val currentList = _detailPlaylist.value
            val existingIndex = currentList.indexOfFirst { it.id == item.id }
            if (existingIndex >= 0) {
                _detailCurrentIndex.value = existingIndex
            } else {
                _detailPlaylist.value = listOf(item)
                _detailCurrentIndex.value = 0
            }
        }

        // On utilise la même logique que la preview pour charger les détails
        detailFetchJob = viewModelScope.launch {
            // Si on a déjà la preview chargée, on l'utilise immédiatement
            if (_previewDetail.value?.item?.id == item.id) {
                _selectedMediaDetail.value = _previewDetail.value
            } else {
                _selectedMediaDetail.value = MediaDetail(item = item, isSeasonsLoading = true)
            }

            val fullDetail = fetchMediaDetailInternal(item)
            _selectedMediaDetail.value = fullDetail
            _mediaDetailCache[item.id] = fullDetail
        }
    }

    suspend fun getSameSeasonEpisodes(item: PlaylistItem): List<PlaylistItem> {
        if (!isSeriesItem(item) && !isEpisode(item)) {
            return listOf(item)
        }
        return try {
            val detail = fetchMediaDetailInternal(item)
            val currentSeasonNum = (item.seasonNumber ?: parseSeasonNumber(item.title, item.group, item.id) ?: "1").trim()
            val cleanCurrentSeasonInt = currentSeasonNum.toIntOrNull() ?: 1

            // Chercher les épisodes de la saison actuelle uniquement
            var seasonEpisodes = detail.episodes.entries.firstOrNull { (seasonKey, _) ->
                val seasonNumFromKey = parseSeasonNumber(seasonKey) ?: seasonKey.replace(Regex("[^0-9]"), "")
                seasonNumFromKey.toIntOrNull() == cleanCurrentSeasonInt
            }?.value

            if (seasonEpisodes.isNullOrEmpty()) {
                seasonEpisodes = detail.episodes["Saison $cleanCurrentSeasonInt"]
                    ?: detail.episodes["Season $cleanCurrentSeasonInt"]
                    ?: detail.episodes["$cleanCurrentSeasonInt"]
                    ?: detail.episodes.values.flatten().filter { ep ->
                        val epSeason = ep.seasonNumber ?: parseSeasonNumber(ep.title, ep.group, ep.id)
                        (epSeason?.trim()?.toIntOrNull() ?: 1) == cleanCurrentSeasonInt
                    }
            }

            if (!seasonEpisodes.isNullOrEmpty()) {
                val currentIndex = seasonEpisodes.indexOfFirst { it.id == item.id || it.url == item.url }
                if (currentIndex != -1) {
                    // Prendre uniquement les épisodes à partir de l'épisode actuel jusqu'à la fin de la saison actuelle
                    seasonEpisodes.subList(currentIndex, seasonEpisodes.size)
                } else {
                    seasonEpisodes
                }
            } else {
                listOf(item)
            }
        } catch (e: Exception) {
            Log.e("PlayerViewModel", "Erreur récupération épisodes de la même saison", e)
            listOf(item)
        }
    }

    private suspend fun fetchMediaDetailInternal(item: PlaylistItem): MediaDetail {
        val allAccs = allAccounts.first()
        val isSeries = isSeriesItem(item) || item.id.contains("folder_series_info_") || item.id.contains("folder_m3u_series_name_")

        // 1. Initialiser avec les données de base
        var detail = _mediaDetailCache[item.id] ?: MediaDetail(
            item = item,
            plot = item.plot,
            rating = item.rating,
            genre = null,
            cast = item.cast,
            director = item.director,
            releaseDate = item.releaseDate,
            isSeasonsLoading = isSeries
        )

        // Résolution robuste du compte (une vidéo du téléphone n'appartient à aucun compte IPTV)
        val isLocalMedia = item.id.startsWith("local_") || item.url.startsWith("content://") || item.url.startsWith("file://") || item.url.startsWith("/")
        val account = if (isLocalMedia) null else (getAccountForItem(item) ?: _currentAccount.value)
  
        if (account != null && !item.url.startsWith("tmdb://")) {
            when (account.getAccountType()) {
                AccountType.XTREAM -> {
                    val baseUrl = extractBaseUrl(account.url) ?: ""
                    val (u, p) = getEffectiveCredentials(account)

                    if (isSeries) {
                        val seriesIdStr = when {
                            !item.seriesId.isNullOrBlank() -> item.seriesId.trim()
                            item.id.contains("folder_series_info_") -> extractTechnicalId(item.id, "folder_series_info_", account.id)
                            else -> item.id.substringAfterLast("_").trim()
                        }

                        xtreamRepository.getSeriesInfo(baseUrl, u ?: "", p ?: "", seriesIdStr).onSuccess { info ->
                            val seasonsList = mutableListOf<PlaylistItem>()
                            val episodesMap = mutableMapOf<String, List<PlaylistItem>>()

                            detail = detail.copy(
                                plot = info.info?.plot ?: detail.plot,
                                rating = info.info?.rating ?: detail.rating,
                                genre = info.info?.genre ?: detail.genre,
                                cast = info.info?.cast ?: detail.cast,
                                director = info.info?.director ?: detail.director,
                                releaseDate = info.info?.releaseDate ?: detail.releaseDate
                            )

                            info.seasons?.forEach { season ->
                                val sNumRaw = season.season_number?.toString() ?: ""
                                val sNum = if (sNumRaw.endsWith(".0")) sNumRaw.substringBefore(".0") else sNumRaw
                                if (sNum.isNotBlank()) {
                                    seasonsList.add(PlaylistItem(
                                        id = "folder_series_season_${account.id}_${seriesIdStr}_$sNum",
                                        title = season.name ?: "Saison $sNum",
                                        url = "folder://$sNum",
                                        logo = info.info?.cover,
                                        group = item.title,
                                        plot = info.info?.plot ?: detail.plot,
                                        rating = info.info?.rating ?: detail.rating,
                                        cast = info.info?.cast ?: detail.cast,
                                        director = info.info?.director ?: detail.director,
                                        releaseDate = info.info?.releaseDate ?: detail.releaseDate,
                                        tmdbId = item.tmdbId,
                                        seriesId = seriesIdStr,
                                        seriesTitle = item.seriesTitle ?: item.title,
                                        accountId = account.id,
                                        seasonNumber = sNum
                                    ))
                                }
                            }

                            info.episodes?.let { episodesElement ->
                                try {
                                    val episodesMapRaw: Map<String, List<com.example.besoplayer.data.remote.XtreamEpisode>> = if (episodesElement.isJsonObject) {
                                        gson.fromJson(episodesElement, object : TypeToken<Map<String, List<com.example.besoplayer.data.remote.XtreamEpisode>>>() {}.type)
                                    } else if (episodesElement.isJsonArray && episodesElement.asJsonArray.size() > 0) {
                                        val episodesList: List<com.example.besoplayer.data.remote.XtreamEpisode> = gson.fromJson(episodesElement, object : TypeToken<List<com.example.besoplayer.data.remote.XtreamEpisode>>() {}.type)
                                        episodesList.groupBy { ep ->
                                            val sNum = try {
                                                if (ep.info != null && ep.info.isJsonObject) {
                                                    ep.info.asJsonObject.get("season")?.asString ?: ep.info.asJsonObject.get("season_number")?.asString
                                                } else null
                                            } catch(e: Exception) { null } ?: "1"
                                            if (sNum.endsWith(".0")) sNum.substringBefore(".0") else sNum
                                        }
                                    } else emptyMap()

                                    episodesMapRaw.forEach { (sNum, eps) ->
                                        val cleanSNum = if (sNum.endsWith(".0")) sNum.substringBefore(".0") else sNum
                                        val matchingSeason = seasonsList.find { it.id.endsWith("_$cleanSNum") }
                                        val seasonTitle = matchingSeason?.title ?: "Saison $cleanSNum"

                                        episodesMap[seasonTitle] = eps.sortedBy { it.episode_num.toString().toFloatOrNull() ?: 0f }.map { ep ->
                                            val rawId = (ep.stream_id ?: ep.id)?.toString() ?: ""
                                            val epId = if (rawId.endsWith(".0")) rawId.substringBefore(".0") else rawId
                                            val epNumRaw = ep.episode_num?.toString() ?: "0"
                                            val epNum = if (epNumRaw.endsWith(".0")) epNumRaw.substringBefore(".0") else epNumRaw
                                            val epTitle = ep.title ?: "Épisode $epNum"
                                            val finalTitle = if (epTitle.contains(epNum)) epTitle else "$epNum. $epTitle"
                                            val extRaw = ep.container_extension?.toString()
                                            val extension = if (extRaw.isNullOrBlank() || extRaw == "null") "mp4" else if (extRaw.startsWith(".")) extRaw.substring(1) else extRaw
                                            val epLogo = try { if (ep.info != null && ep.info.isJsonObject) ep.info.asJsonObject.get("movie_image")?.asString else null } catch (e: Exception) { null } ?: info.info?.cover

                                            PlaylistItem(
                                                id = "xtream_series_ep_${account.id}_$epId",
                                                title = finalTitle,
                                                url = xtreamRepository.buildSeriesStreamUrl(baseUrl, u ?: "", p ?: "", epId, extension),
                                                logo = epLogo,
                                                group = seasonTitle,
                                                plot = info.info?.plot ?: detail.plot,
                                                rating = info.info?.rating ?: detail.rating,
                                                cast = info.info?.cast ?: detail.cast,
                                                director = info.info?.director ?: detail.director,
                                                releaseDate = info.info?.releaseDate ?: detail.releaseDate,
                                                tmdbId = item.tmdbId,
                                                seriesId = seriesIdStr,
                                                seriesTitle = item.seriesTitle ?: item.title,
                                                accountId = account.id,
                                                seasonNumber = cleanSNum
                                            )
                                        }
                                    }
                                } catch (e: Exception) {
                                    CrashJournal.note("Épisodes d'une série Xtream", e)
                                }
                            }

                            if (seasonsList.isEmpty()) seasonsList.add(PlaylistItem(
                                id = "folder_series_season_${seriesIdStr}_1",
                                title = "Saison 1",
                                url = "folder://1",
                                logo = info.info?.cover,
                                group = item.title,
                                plot = info.info?.plot,
                                rating = info.info?.rating,
                                cast = info.info?.cast,
                                director = info.info?.director,
                                releaseDate = info.info?.releaseDate,
                                seriesId = seriesIdStr,
                                seriesTitle = item.seriesTitle ?: item.title
                            ))
                            detail = detail.copy(seasons = seasonsList.distinctBy { it.id }.sortedBy { it.id.substringAfterLast("_").toIntOrNull() ?: 0 }, episodes = episodesMap)
                        }
                    } else if (isMovieItem(item)) {
                        val vodId = if (item.id.contains("xtream_vod_")) item.id.substringAfter("xtream_vod_").substringAfter("_") else item.id.substringAfterLast("_")
                        xtreamRepository.getVodInfo(baseUrl, u ?: "", p ?: "", vodId).onSuccess { res ->
                            detail = detail.copy(plot = res.info?.plot ?: detail.plot, rating = res.info?.rating ?: detail.rating, genre = res.info?.genre ?: detail.genre, cast = res.info?.cast ?: detail.cast, director = res.info?.director ?: detail.director, releaseDate = res.info?.releasedate ?: detail.releaseDate)
                        }
                    }
                }
                AccountType.M3U, AccountType.ENIGMA -> {
                    if (isSeries) {
                        val seriesName = item.seriesTitle ?: parseSeriesName(item.title)
                        val categoryName = item.group
                        
                        if (cacheLive[account.id] == null) {
                            loadPlaylist(account.url, account, shouldNavigate = false)
                        }
                        
                        val accountPlaylist = cacheLive[account.id] ?: _playlist.value
                        
                        val seasons = accountPlaylist.filter { isSeriesItem(it) && it.group == categoryName && parseSeriesName(it.title) == seriesName }
                            .groupBy { parseSeasonNumber(it.title) }
                            .map { (season, _) ->
                                PlaylistItem(
                                    id = "folder_m3u_series_season_${account.id}_${categoryName.hashCode()}_${seriesName.hashCode()}_$season",
                                    title = "Saison $season",
                                    url = "folder://season_$season",
                                    logo = item.logo,
                                    group = "$categoryName|$seriesName",
                                    plot = item.plot ?: detail.plot,
                                    rating = item.rating ?: detail.rating,
                                    seriesTitle = seriesName,
                                    accountId = account.id,
                                    seasonNumber = season
                                )
                            }.sortedBy { it.title }

                        val episodesMap = mutableMapOf<String, List<PlaylistItem>>()
                        seasons.forEach { seasonFolder ->
                            val seasonNum = seasonFolder.id.substringAfterLast("_")
                            episodesMap[seasonFolder.title] = accountPlaylist.filter { isSeriesItem(it) && it.group == categoryName && parseSeriesName(it.title) == seriesName && parseSeasonNumber(it.title) == seasonNum }
                                .sortedBy { parseEpisodeNumber(it.title).toFloatOrNull() ?: 0f }
                                .map { it.copy(accountId = account.id, plot = item.plot ?: detail.plot, seasonNumber = seasonNum) }
                        }
                        detail = detail.copy(seasons = seasons, episodes = episodesMap)
                    }
                }
                AccountType.STALKER -> {
                    val pin = if (_isParentalUnlocked.value) lastEnteredPin else "0000"
                    if (isSeries) {
                        val stalkerId = when {
                            !item.seriesId.isNullOrBlank() -> item.seriesId!!
                            item.id.contains("folder_series_info_") -> extractTechnicalId(item.id, "folder_series_info_", account.id)
                            else -> {
                                val raw = if (item.url.startsWith("folder://") && !item.url.contains("account_root")) item.url.removePrefix("folder://") else item.id
                                extractTechnicalId(raw, "folder_series_", account.id).removePrefix("info_")
                            }
                        }
                        
                        val finalStalkerId = if (stalkerId.startsWith("info_")) stalkerId else "info_$stalkerId"
                        
                        stalkerRepository.getItemsForFolder(account.url, account.macAddress.orEmpty(), "series", finalStalkerId, pin)
                            .onSuccess { seasonsList ->
                                val mappedSeasons = seasonsList.map { 
                                    it.copy(
                                        accountId = account.id,
                                        plot = detail.plot,
                                        rating = detail.rating,
                                        cast = detail.cast,
                                        director = detail.director,
                                        releaseDate = detail.releaseDate,
                                        seriesTitle = item.seriesTitle ?: item.title,
                                        seasonNumber = it.id.substringAfterLast("_")
                                    ) 
                                }
                                detail = detail.copy(seasons = mappedSeasons)
                                val episodesMap = java.util.concurrent.ConcurrentHashMap<String, List<PlaylistItem>>()
                                kotlinx.coroutines.coroutineScope {
                                    mappedSeasons.map { seasonFolder ->
                                        launch {
                                            val catId = seasonFolder.id.substringAfter("folder_series_")
                                            stalkerRepository.getItemsForFolder(account.url, account.macAddress.orEmpty(), "series", catId, pin)
                                                .onSuccess { eps -> 
                                                    val sNum = seasonFolder.id.substringAfterLast("_")
                                                    episodesMap[seasonFolder.title] = eps.map { 
                                                        it.copy(
                                                            accountId = account.id,
                                                            plot = detail.plot,
                                                            seriesTitle = item.seriesTitle ?: item.title,
                                                            seasonNumber = sNum
                                                        ) 
                                                    } 
                                                }
                                        }
                                    }
                                }
                                detail = detail.copy(episodes = episodesMap)
                            }
                    }
                }
            }
        }

        // TMDB FALLBACK & ENRICHMENT (Fetch missing details like Cast/Director)
        if (detail.plot.isNullOrBlank() || detail.plot == "N/A" ||
            detail.cast.isNullOrBlank() || detail.director.isNullOrBlank() ||
            (!item.tmdbId.isNullOrBlank() && isSeries)) {
            val tmdbRes = when {
                !item.tmdbId.isNullOrBlank() && item.tmdbId != "0" -> {
                    if (isSeries) tmdbRepository.getTvDetails(item.tmdbId!!)
                    else if (isMovieItem(item)) tmdbRepository.getMovieDetails(item.tmdbId!!)
                    else tmdbRepository.getTvDetails(item.tmdbId!!)
                }
                !item.imdbId.isNullOrBlank() && item.imdbId != "N/A" -> tmdbRepository.findMediaByImdbId(item.imdbId!!)
                // Vidéo du téléphone : même recherche prudente que pour son affiche
                isLocalMedia -> tmdbRepository.searchLocalMedia(com.example.besoplayer.util.LocalMediaTitle.parse(item.title))
                else -> {
                    val searchQuery = if (isSeries && !item.seriesTitle.isNullOrBlank()) item.seriesTitle!! else cleanTitle(item.title)
                    tmdbRepository.searchMedia(searchQuery)
                }
            }
            tmdbRes.onSuccess { tmdb ->
                tmdb?.let {
                    val actors = it.credits?.cast?.take(10)?.joinToString { c -> c.name }
                    val director = it.credits?.crew?.find { c -> c.job == "Director" || c.job == "Producer" }?.name
                    detail = detail.copy(
                        plot = it.overview ?: detail.plot,
                        rating = if (detail.rating.isNullOrBlank() || detail.rating == "0" || detail.rating == "N/A") String.format(java.util.Locale.US, "%.1f", it.voteAverage ?: 0.0) else detail.rating,
                        releaseDate = if (detail.releaseDate.isNullOrBlank() || detail.releaseDate == "N/A") (it.releaseDate ?: it.firstAirDate) else detail.releaseDate,
                        genre = if (detail.genre.isNullOrBlank()) "VOD" else detail.genre,
                        cast = actors ?: detail.cast,
                        director = director ?: detail.director
                    )
                }
            }
        }

        return detail.copy(isSeasonsLoading = false)
    }

    private fun startPlayback(item: PlaylistItem, startPositionMs: Long = 0, isRetry: Boolean = false, forceFullscreen: Boolean = false) {
        if (!isRetry) {
            currentRetryCount = 0
            retryJob?.cancel()
            hasAutoSkippedCurrentItem = false
            _showSkipIntro.value = false
            _showNextEpisodeSuggestion.value = null
        }

        // Mémoriser la liste actuelle pour Suivant/Précédent
        val currentFiltered = filteredPlaylist.value.filter { !it.id.startsWith("folder_") }
        if (currentFiltered.any { it.id == item.id }) {
            _playbackPlaylist.value = currentFiltered
        } else if (_playbackPlaylist.value.none { it.id == item.id }) {
            _playbackPlaylist.value = listOf(item)
            
            // Si c'est un épisode lancé depuis l'accueil ou hors-dossier, charger les épisodes de la même saison uniquement
            if (isEpisode(item)) {
                viewModelScope.launch {
                    val sameSeasonEpisodes = getSameSeasonEpisodes(item)
                    if (sameSeasonEpisodes.isNotEmpty()) {
                        _playbackPlaylist.value = sameSeasonEpisodes
                    }
                }
            }
        }

        val finalItem = if (!item.id.startsWith("folder_") && (isSeriesItem(item) || isMovieItem(item))) {
            var updatedItem = item.copy(title = getFormattedTitleForItem(item))
            
            // Toujours essayer de remplir le titre de la série et le numéro de saison pour le suivi de progression
            if (isSeriesItem(item) || isEpisode(item)) {
                if (updatedItem.seriesTitle.isNullOrBlank()) {
                    updatedItem = updatedItem.copy(seriesTitle = parseSeriesName(item.title))
                }
                if (updatedItem.seasonNumber.isNullOrBlank()) {
                    updatedItem = updatedItem.copy(seasonNumber = parseSeasonNumber(item.title, item.group, item.id))
                }
            }
            updatedItem
        } else {
            item
        }
        _currentChannel.value = finalItem

        // --- TRAKT SCROBBLING ---
        viewModelScope.launch {
            // 1. Arrêter le scrobble précédent avec la progression réelle
            if (currentTraktMovie != null || currentTraktEpisode != null) {
                val currentPos = player.currentPosition
                val duration = player.duration
                val progress = if (duration > 0) (currentPos.toFloat() / duration.toFloat()) * 100f else 0f
                val finalProgress = if (progress > 80f) 100f else progress

                Log.d("Trakt", "Stopping previous scrobble at ${finalProgress.toInt()}%")
                traktRepository.stopScrobble(movie = currentTraktMovie, show = currentTraktShow, episode = currentTraktEpisode, progress = finalProgress)
                currentTraktMovie = null
                currentTraktShow = null
                currentTraktEpisode = null
            }
            
            // Re-apply full screen if we were in full screen before
            if (forceFullscreen) {
                _isSplitMode.value = false
                _isMenuVisible.value = false
                _isMenuContentVisible.value = false
            }

            // 2. Attendre un court instant pour éviter de scrobbler lors d'un zapping rapide
            kotlinx.coroutines.delay(3000)

            val name = if (isMovieItem(finalItem)) cleanTitle(finalItem.title) else cleanTitle(finalItem.seriesTitle ?: parseSeriesName(finalItem.title))
            val year = extractYear(finalItem.title)
            val tmdbId = if (!finalItem.tmdbId.isNullOrBlank() && finalItem.tmdbId != "0") finalItem.tmdbId.toIntOrNull() else null
            val imdbId = if (!finalItem.imdbId.isNullOrBlank() && finalItem.imdbId != "N/A") finalItem.imdbId else null

            val isEpisode = finalItem.id.contains("_ep_") || finalItem.id.contains("series_ep_") ||
                            finalItem.id.contains("_season_") ||
                            finalItem.title.contains(Regex("(?i)S\\d{2} E\\d{2}"))

            if (isEpisode) {
                val seasonNum = (parseSeasonNumber(finalItem.title, finalItem.group, finalItem.id) ?: "1").toIntOrNull() ?: 1
                val epNum = parseEpisodeNumber(finalItem.title).toIntOrNull() ?: 1

                if (tmdbId != null || imdbId != null) {
                    // PERFORMANCE : Utilisation directe de l'ID TMDB/IMDB
                    val show = TraktShow(title = name, year = year, ids = TraktIds(tmdb = tmdbId, imdb = imdbId))
                    val ep = TraktEpisode(season = seasonNum, number = epNum, ids = TraktIds())
                    currentTraktShow = show
                    currentTraktEpisode = ep
                    Log.d("Trakt", "Scrobbling Episode using direct ID: $name S$seasonNum E$epNum (TMDB=$tmdbId)")
                    traktRepository.startScrobble(show = show, episode = ep, progress = 0f)
                } else {
                    Log.d("Trakt", "Searching for Show by title: '$name' ($year) S$seasonNum E$epNum")
                    var search = traktRepository.findItem(name, year = year, type = "show")

                    if (search == null) {
                        search = traktRepository.findItem(name, year = year, type = "movie")
                    }

                    if (search?.show != null) {
                        currentTraktShow = search.show
                        val ep = TraktEpisode(season = seasonNum, number = epNum, ids = search.show.ids)
                        currentTraktEpisode = ep
                        Log.d("Trakt", "Scrobbling Episode found by search: ${search.show.title}")
                        traktRepository.startScrobble(show = currentTraktShow, episode = ep, progress = 0f)
                    } else if (search?.movie != null) {
                        currentTraktMovie = search.movie
                        Log.d("Trakt", "Scrobbling Movie Fallback found by search: ${currentTraktMovie?.title}")
                        traktRepository.startScrobble(movie = currentTraktMovie, progress = 0f)
                    }
                }
            } else if (isMovieItem(finalItem)) {
                if (tmdbId != null || imdbId != null) {
                    // PERFORMANCE : Utilisation directe de l'ID TMDB/IMDB pour scrobbler sans recherche préalable
                    val movie = TraktMovie(title = name, year = year, ids = TraktIds(tmdb = tmdbId, imdb = imdbId))
                    currentTraktMovie = movie
                    Log.d("Trakt", "Scrobbling Movie using direct ID: $name (TMDB=$tmdbId, IMDB=$imdbId)")
                    traktRepository.startScrobble(movie = movie, progress = 0f)
                } else {
                    Log.d("Trakt", "Attempting Movie detection by title: '$name' ($year)")
                    var traktItem = traktRepository.findItem(name, year = year, type = "movie")

                    if (traktItem == null) {
                        traktItem = traktRepository.findItem(name, year = year, type = "show")
                    }

                    if (traktItem?.movie != null) {
                        currentTraktMovie = traktItem.movie
                        Log.d("Trakt", "Scrobbling Movie found by search: ${currentTraktMovie?.title}")
                        traktRepository.startScrobble(movie = currentTraktMovie, progress = 0f)
                    } else if (traktItem?.show != null) {
                        currentTraktShow = traktItem.show
                        val ep = TraktEpisode(season = 1, number = 1, ids = traktItem.show.ids)
                        currentTraktEpisode = ep
                        Log.d("Trakt", "Scrobbling Show Fallback found by search: ${currentTraktShow?.title}")
                        traktRepository.startScrobble(show = currentTraktShow, episode = ep, progress = 0f)
                    }
                }
            }
        }

            viewModelScope.launch {
                val account = getAccountForItem(finalItem)
                if (finalItem.url.startsWith("stalker://")) {
                    resolveStalkerStreamAndPlay(finalItem, startPositionMs, account = account)
                } else {
                    playStream(finalItem.url, startPositionMs, account = account)
                }
            }
        if (DeviceUtils.isTv(context) && isTvChannel(finalItem) && !forceFullscreen) {
            _isSplitMode.value = true
            _isMenuVisible.value = true
            _isMenuContentVisible.value = true
        } else {
            _isSplitMode.value = false
            _isMenuVisible.value = false
            _isMenuContentVisible.value = false
        }

        // Ajouter à l'historique (seulement si ce n'est pas un dossier)
        if (!finalItem.id.startsWith("folder_")) {
            addToHistory(finalItem)
        }
    }

    private fun enterFolder(folder: PlaylistItem) {
        saveFocusForContext(_currentScreen.value.name, folder.id)
        folderFocusStack.push(folder.id)
        _pendingFocusId.value = "first_item"
        _currentFolderTitle.value = folder.title

        viewModelScope.launch {
            try {
                if (folder.id == "folder_internal_category_favs") {
                    if (_isInsideFolder.value) { folderItemsStack.push(_currentFolderItems.value) }
                    _currentFolderItems.value = getFavoritesForCategory(currentScreen.value, filteredFavoritesList.value)
                    _isInsideFolder.value = true
                    return@launch
                }

                if (folder.id == "folder_internal_category_history") {
                    if (_isInsideFolder.value) { folderItemsStack.push(_currentFolderItems.value) }
                    _currentFolderItems.value = getHistoryForCategory(currentScreen.value, _history.value)
                    _isInsideFolder.value = true
                    return@launch
                }

                if (folder.id == "folder_internal_category_downloads") {
                    if (_isInsideFolder.value) { folderItemsStack.push(_currentFolderItems.value) }
                    _currentFolderItems.value = getDownloadedForCategory(currentScreen.value, _downloads.value)
                    _isInsideFolder.value = true
                    refreshDownloads()
                    return@launch
                }

                // GESTION DOSSIERS SÉRIES M3U VIRTUELS
                if (folder.id.startsWith("folder_m3u_series_")) {
                    handleM3uSeriesFolder(folder)
                    return@launch
                }

                val account = getAccountForItem(folder) ?: _currentAccount.value ?: return@launch
                val type = when {
                    folder.id.contains("_vod_") -> "vod"
                    folder.id.contains("_live_") -> "live"
                    folder.id.contains("_series_") -> "series"
                    _currentScreen.value == Screen.SERIES -> "series"
                    _currentScreen.value == Screen.MOVIES -> "vod"
                    else -> "live"
                }
                
                val cacheKey = "cache_folder_${account.id}_${folder.id}"
                cacheFolderContent[cacheKey]?.let { list ->
                    if (_isInsideFolder.value) { folderItemsStack.push(_currentFolderItems.value) }
                    _currentFolderItems.value = list
                    _isInsideFolder.value = true
                    _playerState.value = PlayerUIState.Idle
                    return@launch
                }

                if (activeFoldersLoading.contains(cacheKey)) return@launch
                activeFoldersLoading.add(cacheKey)

                _isWorkInProgress.value = true
                _workMessage.value = "Ouverture de ${folder.title}..."
                
                val (effUser, effPass) = getEffectiveCredentials(account)

                val listResult: List<PlaylistItem> = when {
                    account.getAccountType() == AccountType.XTREAM -> {
                        loadXtreamFolderItems(account, folder, type, effUser, effPass)
                    }
                    account.getAccountType() == AccountType.ENIGMA && account.url.contains("enigma2.php") -> {
                        loadEnigmaFolderItems(account, folder, type, effUser, effPass)
                    }
                    else -> {
                        loadStalkerFolderItems(account, folder, type)
                    }
                }

                if (_isInsideFolder.value) {
                    if (folderItemsStack.size >= 8) folderItemsStack.removeAt(0)
                    folderItemsStack.push(_currentFolderItems.value)
                }
                
                cacheFolderContent[cacheKey] = listResult
                _currentFolderItems.value = listResult
                _isInsideFolder.value = true
                _playerState.value = PlayerUIState.Idle

            } catch (e: Exception) {
                Log.e("PlayerViewModel", "Error entering folder: ${folder.id}", e)
                if (!MessageErreur.estAnnulation(e)) _statusMessage.emit("❌ Erreur : " + MessageErreur.pour(e))
            } finally {
                val account = getAccountForItem(folder) ?: _currentAccount.value
                val cacheKey = if (account != null) "cache_folder_${account.id}_${folder.id}" else null
                cacheKey?.let { activeFoldersLoading.remove(it) }
                updateWorkProgressState()
            }
        }
    }

    private suspend fun handleM3uSeriesFolder(folder: PlaylistItem) {
        if (_isInsideFolder.value) { folderItemsStack.push(_currentFolderItems.value) }
        val account = folder.accountId?.let { id -> _activeAccounts.value.find { it.id == id } } ?: _currentAccount.value ?: return
        
        if (cacheLive[account.id] == null && account.getAccountType() == AccountType.M3U) {
            loadPlaylist(account.url, account, shouldNavigate = false)
        }
        
        val accountPlaylist = cacheLive[account.id] ?: _playlist.value

        when {
            folder.id.startsWith("folder_m3u_series_cat_") -> {
                val categoryName = folder.title
                val seriesInCategory = accountPlaylist.filter { isSeriesItem(it) && it.group == categoryName }
                _currentFolderItems.value = seriesInCategory.groupBy { parseSeriesName(it.title) }
                    .map { (seriesName, episodes) ->
                        PlaylistItem(
                            id = "folder_m3u_series_name_${categoryName.hashCode()}_${seriesName.hashCode()}",
                            title = seriesName,
                            url = "folder://${seriesName}",
                            logo = episodes.firstOrNull { !it.logo.isNullOrBlank() }?.logo,
                            group = categoryName,
                            accountId = account.id
                        )
                    }.sortedBy { it.title }
            }
            folder.id.startsWith("folder_m3u_series_name_") -> {
                val seriesName = folder.title
                val categoryName = folder.group
                val seasons = accountPlaylist.filter { isSeriesItem(it) && it.group == categoryName && parseSeriesName(it.title) == seriesName }
                    .groupBy { parseSeasonNumber(it.title) }
                    .map { (season, episodes) ->
                        PlaylistItem(
                            id = "folder_m3u_series_season_${categoryName.hashCode()}_${seriesName.hashCode()}_$season",
                            title = "Saison $season",
                            url = "folder://season_$season",
                            logo = folder.logo,
                            group = "$categoryName|$seriesName",
                            seriesTitle = seriesName,
                            accountId = account.id,
                            seasonNumber = season
                        )
                    }.sortedBy { it.title }
                _currentFolderItems.value = seasons
            }
            folder.id.startsWith("folder_m3u_series_season_") -> {
                val composite = folder.group ?: ""
                val parts = composite.split("|")
                if (parts.size >= 2) {
                    val categoryName = parts[0]
                    val seriesName = parts[1]
                    val seasonNum = folder.id.substringAfterLast("_")
                    _currentFolderItems.value = accountPlaylist.filter {
                        isSeriesItem(it) && it.group == categoryName && parseSeriesName(it.title) == seriesName && parseSeasonNumber(it.title) == seasonNum
                    }.sortedBy { it.title }.map { it.copy(accountId = account.id, plot = folder.plot, seriesTitle = seriesName, seasonNumber = seasonNum) }
                }
            }
        }
        _isInsideFolder.value = true
    }

    private suspend fun loadXtreamFolderItems(account: M3UAccount, folder: PlaylistItem, type: String, user: String?, pass: String?): List<PlaylistItem> {
        val baseUrl = extractBaseUrl(account.url) ?: ""
        val u = user ?: ""
        val p = pass ?: ""
        
        return if (folder.id.contains("_cat_")) {
            val id = folder.categoryId ?: extractTechnicalId(folder.id, "_cat_", account.id)
            when (type) {
                "live" -> xtreamRepository.getLiveStreams(baseUrl, u, p, id).getOrThrow().map { s ->
                    val streamId = s.stream_id?.toString()?.substringBefore(".0") ?: "0"
                    PlaylistItem(
                        id = "xtream_live_${account.id}_$streamId",
                        title = s.name ?: "Chaîne",
                        url = xtreamRepository.buildLiveStreamUrl(baseUrl, u, p, streamId.toIntOrNull() ?: 0),
                        logo = s.stream_icon, group = folder.title, tvgId = s.epg_channel_id,
                        accountId = account.id, categoryId = id,
                        catchup = if (s.tvArchive?.toString()?.substringBefore(".0") == "1") "default" else null,
                        catchupDays = s.tvArchiveDuration?.toString()?.substringBefore(".0")?.toIntOrNull()
                    )
                }
                "vod" -> xtreamRepository.getVodStreams(baseUrl, u, p, id).getOrThrow().map { s ->
                    val streamId = s.stream_id?.toString()?.substringBefore(".0") ?: "0"
                    PlaylistItem(
                        id = "xtream_vod_${account.id}_$streamId",
                        title = s.name ?: "Film",
                        url = xtreamRepository.buildVodStreamUrl(baseUrl, u, p, streamId.toIntOrNull() ?: 0, s.container_extension ?: "mp4"),
                        logo = s.stream_icon, group = folder.title, accountId = account.id, categoryId = id
                    )
                }
                else -> xtreamRepository.getSeries(baseUrl, u, p, id).getOrThrow().map { s ->
                    val sId = s.series_id?.toString()?.substringBefore(".0") ?: ""
                    PlaylistItem(
                        id = "folder_series_info_${account.id}_$sId",
                        title = s.name ?: "Série", url = "folder://$sId",
                        logo = s.cover, group = folder.title, seriesId = sId, accountId = account.id, categoryId = id
                    )
                }
            }
        } else if (folder.id.contains("_info_")) {
            val seriesIdStr = folder.seriesId ?: extractTechnicalId(folder.id, "folder_series_info_", account.id)
            val info = xtreamRepository.getSeriesInfo(baseUrl, u, p, seriesIdStr).getOrThrow()
            info.seasons?.mapNotNull { season ->
                val sNum = season.season_number?.toString()?.substringBefore(".0") ?: ""
                if (sNum.isNotBlank()) {
                    PlaylistItem(
                        id = "folder_series_season_${account.id}_${seriesIdStr}_$sNum",
                        title = season.name ?: "Saison $sNum", url = "folder://$sNum",
                        logo = info.info?.cover ?: folder.logo, group = folder.title,
                        plot = info.info?.plot ?: folder.plot, rating = info.info?.rating ?: folder.rating,
                        cast = info.info?.cast ?: folder.cast, director = info.info?.director ?: folder.director,
                        releaseDate = info.info?.releaseDate ?: folder.releaseDate,
                        seriesId = seriesIdStr, seriesTitle = folder.seriesTitle ?: folder.title,
                        accountId = account.id, seasonNumber = sNum
                    )
                } else null
            } ?: emptyList()
        } else if (folder.id.contains("_season_")) {
            val seriesIdStr = folder.seriesId ?: extractTechnicalId(folder.id, "folder_series_season_", account.id)
            val seasonNum = folder.id.substringAfterLast("_")
            val info = xtreamRepository.getSeriesInfo(baseUrl, u, p, seriesIdStr).getOrThrow()
            val episodesList = mutableListOf<PlaylistItem>()
            info.episodes?.let { episodesElement ->
                val episodesMapRaw: Map<String, List<com.example.besoplayer.data.remote.XtreamEpisode>> = if (episodesElement.isJsonObject) {
                    gson.fromJson(episodesElement, object : TypeToken<Map<String, List<com.example.besoplayer.data.remote.XtreamEpisode>>>() {}.type)
                } else if (episodesElement.isJsonArray && episodesElement.asJsonArray.size() > 0) {
                    val list: List<com.example.besoplayer.data.remote.XtreamEpisode> = gson.fromJson(episodesElement, object : TypeToken<List<com.example.besoplayer.data.remote.XtreamEpisode>>() {}.type)
                    list.groupBy { ep ->
                        val s = try { if (ep.info?.isJsonObject == true) ep.info.asJsonObject.get("season")?.asString else null } catch(e:Exception){null} ?: "1"
                        if (s.endsWith(".0")) s.substringBefore(".0") else s
                    }
                } else emptyMap()

                episodesMapRaw[seasonNum]?.forEach { ep ->
                    val rawId = (ep.stream_id ?: ep.id)?.toString() ?: ""
                    val epId = if (rawId.endsWith(".0")) rawId.substringBefore(".0") else rawId
                    val epNum = ep.episode_num?.toString()?.substringBefore(".0") ?: "0"
                    val extRaw = ep.container_extension?.toString()
                    val extension = if (extRaw.isNullOrBlank() || extRaw == "null") "mp4" else if (extRaw.startsWith(".")) extRaw.substring(1) else extRaw
                    val epLogo = try { if (ep.info != null && ep.info.isJsonObject) ep.info.asJsonObject.get("movie_image")?.asString else null } catch (e: Exception) { null } ?: info.info?.cover

                    episodesList.add(PlaylistItem(
                        id = "xtream_series_ep_${account.id}_$epId",
                        title = ep.title ?: "Épisode $epNum",
                        url = xtreamRepository.buildSeriesStreamUrl(baseUrl, u, p, epId, extension),
                        logo = epLogo ?: folder.logo, group = folder.title,
                        plot = try { ep.info?.asJsonObject?.get("plot")?.asString } catch(e: Exception){null} ?: info.info?.plot ?: folder.plot,
                        rating = info.info?.rating ?: folder.rating, cast = info.info?.cast ?: folder.cast,
                        director = info.info?.director ?: folder.director, releaseDate = info.info?.releaseDate ?: folder.releaseDate,
                        seriesId = seriesIdStr, seriesTitle = folder.seriesTitle ?: folder.title,
                        accountId = account.id, seasonNumber = seasonNum
                    ))
                }
            }
            episodesList
        } else emptyList()
    }

    private suspend fun loadStalkerFolderItems(account: M3UAccount, folder: PlaylistItem, type: String): List<PlaylistItem> {
        val pin = if (_isParentalUnlocked.value) lastEnteredPin else null
        return if (folder.id.contains("_cat_")) {
            val rawId = folder.id.substringAfter("_cat_")
            val catId = if (rawId.endsWith(".0")) rawId.substringBefore(".0") else rawId
            val cachedItems = when(type) {
                "live" -> cacheAllLivePerAccount[account.id]
                "vod" -> cacheAllVodPerAccount[account.id]
                else -> cacheAllSeriesPerAccount[account.id]
            }
            val filtered = cachedItems?.filter { it.categoryId?.substringBefore(".0") == catId }
            if (!filtered.isNullOrEmpty()) {
                filtered.map { it.copy(title = it.title.replace("[${account.name}] ", ""), group = folder.title) }
            } else {
                stalkerRepository.getItemsForFolder(account.url, account.macAddress.orEmpty(), type, "cat_$catId", pin, folder.title).getOrThrow()
            }
        } else {
            val rawStalkerId = extractTechnicalId(folder.id, "folder_series_", account.id)
            val finalStalkerId = if (rawStalkerId.startsWith("info_") || rawStalkerId.startsWith("episodes_")) rawStalkerId else "info_$rawStalkerId"
            val currentSNum = if (folder.id.contains("_episodes_") || folder.id.contains("_season_") || folder.id.contains("_saison_")) {
                val detected = folder.seasonNumber ?: parseSeasonNumber(folder.title, folder.group, folder.id)
                if (detected != null && detected.length <= 2 && detected.all { it.isDigit() }) detected else null
            } else null

            stalkerRepository.getItemsForFolder(account.url, account.macAddress.orEmpty(), type, finalStalkerId, pin, folder.title, parentFolder = folder).getOrThrow().map { 
                val isDeepFolder = it.id.contains("_episodes_") || it.id.contains("_season_") || it.id.contains("_saison_")
                it.copy(
                    accountId = account.id, plot = it.plot ?: folder.plot, rating = it.rating ?: folder.rating,
                    cast = it.cast ?: folder.cast, director = it.director ?: folder.director,
                    releaseDate = it.releaseDate ?: folder.releaseDate,
                    seriesTitle = it.seriesTitle ?: folder.seriesTitle ?: folder.title,
                    seasonNumber = if (!isDeepFolder) (currentSNum ?: it.seasonNumber) else it.seasonNumber
                ) 
            }
        }
    }

    private suspend fun loadEnigmaFolderItems(
        account: M3UAccount,
        folder: PlaylistItem,
        type: String,
        user: String?,
        pass: String?
    ): List<PlaylistItem> = withContext(Dispatchers.IO) {
        val u = user ?: ""
        val p = pass ?: ""
        val baseUrl = account.url.substringBefore("enigma2.php")
        val id = folder.categoryId ?: extractTechnicalId(folder.id, "_cat_", account.id)

        try {
            when (type) {
                "live" -> {
                    val streams = enigmaRepository.getLiveStreams(account.url, u, p, id).getOrNull() ?: emptyList()
                    streams.mapNotNull { s ->
                        try {
                            val streamId = s.stream_id?.toString()?.substringBefore(".0") ?: "0"
                            PlaylistItem(
                                id = "enigma_live_${account.id}_$streamId",
                                title = s.name ?: "Chaîne",
                                url = s.url ?: "${baseUrl}live/$u/$p/$streamId.ts",
                                logo = s.stream_icon,
                                group = folder.title,
                                tvgId = s.epg_channel_id,
                                accountId = account.id,
                                categoryId = id
                            )
                        } catch (e: Exception) { null }
                    }
                }
                "vod" -> {
                    val streams = enigmaRepository.getVodStreams(account.url, u, p, id).getOrNull() ?: emptyList()
                    streams.mapNotNull { s ->
                        try {
                            val streamId = s.stream_id?.toString()?.substringBefore(".0") ?: "0"
                            val ext = s.container_extension ?: "mp4"
                            PlaylistItem(
                                id = "enigma_vod_${account.id}_$streamId",
                                title = s.name ?: "Film",
                                url = s.url ?: "${baseUrl}movie/$u/$p/$streamId.$ext",
                                logo = s.stream_icon,
                                group = folder.title,
                                accountId = account.id,
                                categoryId = id
                            )
                        } catch (e: Exception) { null }
                    }
                }
                else -> {
                    val streams = enigmaRepository.getSeries(account.url, u, p, id).getOrNull() ?: emptyList()
                    streams.mapNotNull { s ->
                        try {
                            val sId = s.series_id?.toString()?.substringBefore(".0") ?: ""
                            PlaylistItem(
                                id = "folder_series_info_${account.id}_$sId",
                                title = s.name ?: "Série",
                                url = s.url ?: "folder://$sId",
                                logo = s.cover,
                                group = folder.title,
                                seriesId = sId,
                                accountId = account.id,
                                categoryId = id
                            )
                        } catch (e: Exception) { null }
                    }
                }
            }
        } catch (e: Exception) {
            Log.e("PlayerViewModel", "Error loading Enigma items", e)
            emptyList()
        }
    }

    fun backToFolders() {
        if (folderFocusStack.isNotEmpty()) {
            _pendingFocusId.value = folderFocusStack.pop()
        }

        if (folderItemsStack.isNotEmpty()) {
            val previousItems = folderItemsStack.pop()
            if (previousItems.isEmpty()) {
                _isInsideFolder.value = false
                _currentFolderItems.value = emptyList()
                _currentFolderTitle.value = ""
                // Retourner à la liste des comptes si plusieurs actifs
                if (_activeAccounts.value.size > 1 && (_currentScreen.value == Screen.CHANNELS || _currentScreen.value == Screen.MOVIES || _currentScreen.value == Screen.SERIES)) {
                    _isShowingMergedAccounts.value = true
                }
            } else {
                _currentFolderItems.value = previousItems
            }
        } else {
            _isInsideFolder.value = false
            _currentFolderItems.value = emptyList()
            _currentFolderTitle.value = ""
            // Retourner à la liste des comptes si plusieurs actifs
            if (_activeAccounts.value.size > 1 && (_currentScreen.value == Screen.CHANNELS || _currentScreen.value == Screen.MOVIES || _currentScreen.value == Screen.SERIES)) {
                _isShowingMergedAccounts.value = true
            }
        }
    }

    fun playStream(url: String, startPositionMs: Long = 0, forceLocal: Boolean = false, account: com.example.besoplayer.data.model.M3UAccount? = null, mac: String? = null) {
        lastResolvedUrl = url
        viewModelScope.launch(Dispatchers.Main) {
            _isWorkInProgress.value = true
            _workMessage.value = "Démarrage du flux..."

            // Si on est en train de caster, on envoie au Chromecast (sauf si on force le local)
            val session = castContext?.sessionManager?.currentCastSession
            if (!forceLocal && session != null && session.isConnected) {
                loadCurrentMediaToCast(session, startPositionMs)
                _playerState.value = PlayerUIState.Playing
                return@launch
            }

            player.stop(); player.clearMediaItems()
            val effectiveAccount = account ?: _currentAccount.value

            val accountType = effectiveAccount?.getAccountType()
            val isXtream = accountType == AccountType.XTREAM
            val isStalker = accountType == AccountType.STALKER || url.contains("/portal.php") || mac != null

            val isEnigma = accountType == AccountType.ENIGMA
            
            // On utilise un User-Agent plus compatible
            val userAgent = if (isEnigma) "Lavf/60.16.100" else when {
                isXtream -> "Dalvik/2.1.0 (Linux; U; Android 14; 22101320G Build/UKQ1.231003.002)"
                else -> "Lavf/60.16.100"
            }

            // Client OkHttp partagé avec DNS personnalisé pour une lecture fluide
            val okHttpClient = OkHttpClient.Builder()
                .connectionPool(playerConnectionPool)
                .dispatcher(playerDispatcher)
                .connectTimeout(45, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(60, java.util.concurrent.TimeUnit.SECONDS)
                .writeTimeout(60, java.util.concurrent.TimeUnit.SECONDS)
                .dns(dnsManager)
                .retryOnConnectionFailure(true)
                .followRedirects(true)
                .followSslRedirects(true)
                .addInterceptor { chain ->
                    val originalRequest = chain.request()
                    
                    if (isEnigma) {
                        // Pour Enigma, on force les headers STRICTEMENT demandés
                        val newRequest = originalRequest.newBuilder()
                            .header("User-Agent", userAgent)
                            .header("Connection", "close")
                            .header("Accept-Encoding", "identity")
                            .header("Accept", "*/*")
                            .header("icy-metadata", "1")
                            .removeHeader("Accept-Language")
                            .removeHeader("Referer")
                            .build()
                        chain.proceed(newRequest)
                    } else {
                        val host = originalRequest.url.host
                        val scheme = originalRequest.url.scheme
                        val referer = "$scheme://$host/"

                        val request = originalRequest.newBuilder()
                        request.header("Referer", referer)
                        chain.proceed(request.build())
                    }
                }
                .build()

            val dataSourceFactory = androidx.media3.datasource.okhttp.OkHttpDataSource.Factory(okHttpClient)
                .setUserAgent(userAgent)
                .setDefaultRequestProperties(mutableMapOf<String, String>().apply {
                    if (isEnigma) {
                        put("Connection", "close")
                        put("Accept-Encoding", "identity")
                        put("Accept", "*/*")
                        put("icy-metadata", "1")
                    } else {
                        put("Accept", "*/*")
                        put("Connection", "keep-alive")
                        put("Accept-Language", "en-US,en;q=0.5")

                        if (isStalker) {
                            val urlObj = try { java.net.URL(url) } catch (e: Exception) { null }
                            val hostHeader = urlObj?.let { if (it.port != -1) "${it.host}:${it.port}" else it.host } ?: ""
                            val macAddress = mac ?: effectiveAccount?.macAddress ?: ""

                            put("Icy-MetaData", "1")
                            if (hostHeader.isNotBlank()) put("Host", hostHeader)
                            if (macAddress.isNotBlank()) put("Cookie", "mac=${java.net.URLEncoder.encode(macAddress, "UTF-8")}")
                        }
                    }
                })

            val isRadioItem = _currentChannel.value?.id?.startsWith("radio_") == true || _currentChannel.value?.isRadio == true
            
            // S'il s'agit d'un flux Live (non VOD / film / série), on optimise la configuration Live
            val isLive = _currentChannel.value?.let { !isMovieItem(it) && !isSeriesItem(it) } ?: true

            val mediaItemBuilder = MediaItem.Builder()
                .setUri(Uri.parse(url.trim()))
                .setMediaId(_currentChannel.value?.id ?: url)
                .setMediaMetadata(androidx.media3.common.MediaMetadata.Builder()
                    .setTitle(_currentChannel.value?.title ?: "BesoPlayer")
                    .setArtist(_currentChannel.value?.group ?: "")
                    .setArtworkUri(_currentChannel.value?.logo?.let { Uri.parse(it) })
                    .setExtras(android.os.Bundle().apply { putBoolean("is_radio", isRadioItem) })
                    .build())

            if (isLive && !isRadioItem) {
                mediaItemBuilder.setLiveConfiguration(
                    MediaItem.LiveConfiguration.Builder()
                        .setTargetOffsetMs(5000) // 5 secondes de décalage par rapport au direct pour absorber le lag
                        .setMinPlaybackSpeed(1.0f) // Fixé à 1.0f pour éviter le ré-échantillonnage de vitesse sur le décodeur matériel TV (cause de saccades)
                        .setMaxPlaybackSpeed(1.0f)
                        .build()
                )
            }
            val mediaItem = mediaItemBuilder.build()

            // Utilisation d'une Factory optimisée avec tolérance pour les flux IPTV imparfaits
            val tsFlags = androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES or
                    androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS

            val trimmedUrl = url.trim()
            val isLocalFile = trimmedUrl.startsWith("content://") || trimmedUrl.startsWith("file://") || trimmedUrl.startsWith("/")
            val isHls = trimmedUrl.endsWith(".m3u8", ignoreCase = true) || trimmedUrl.contains(".m3u8?") || trimmedUrl.contains("/mono.m3u8")

            val mediaSource = if (isLocalFile) {
                val extractorsFactory = androidx.media3.extractor.DefaultExtractorsFactory()
                    .setTsExtractorFlags(tsFlags)
                DefaultMediaSourceFactory(context, extractorsFactory)
                    .createMediaSource(mediaItem)
            } else if (isHls) {
                val hlsExtractorFactory = androidx.media3.exoplayer.hls.DefaultHlsExtractorFactory(tsFlags, true)
                androidx.media3.exoplayer.hls.HlsMediaSource.Factory(dataSourceFactory)
                    .setExtractorFactory(hlsExtractorFactory)
                    .createMediaSource(mediaItem)
            } else {
                val extractorsFactory = androidx.media3.extractor.DefaultExtractorsFactory()
                    .setTsExtractorFlags(tsFlags)
                DefaultMediaSourceFactory(context, extractorsFactory)
                    .setDataSourceFactory(dataSourceFactory)
                    .createMediaSource(mediaItem)
            }

            player.setMediaSource(mediaSource)
            if (startPositionMs > 0) player.seekTo(startPositionMs)
            player.prepare()
            player.playWhenReady = true

            updateWorkProgressState()

            if (isRadioItem) {
                androidx.core.content.ContextCompat.startForegroundService(context, android.content.Intent(context, PlaybackService::class.java))
            }
        }
    }

    private suspend fun callStalkerCreateStreamLink(parts: List<String>): Result<String> {
        val baseUrl = parts[0]
        val mac = parts[1]
        val cmd = parts[2]
        val rawId = parts[3]
        val contentType = parts.getOrNull(4) ?: "itv"
        
        return if (contentType == "archive" && parts.size >= 7) {
            val archiveTime = parts[5].toLongOrNull()
            val archiveDuration = parts[6].toLongOrNull()
            stalkerRepository.createStreamLink(
                baseUrl = baseUrl,
                mac = mac,
                cmd = cmd,
                rawId = rawId,
                contentType = "archive",
                archiveTime = archiveTime,
                archiveDuration = archiveDuration
            )
        } else {
            stalkerRepository.createStreamLink(baseUrl, mac, cmd, rawId, contentType)
        }
    }

    private fun resolveStalkerStreamAndPlay(
        item: PlaylistItem, 
        startPositionMs: Long = 0, 
        forceFullscreen: Boolean = false,
        account: M3UAccount? = null
    ) {
        retryJob?.cancel()
        retryJob = viewModelScope.launch {
            _isWorkInProgress.value = true
            _workMessage.value = "Résolution du lien..."
            try {
                val parts = item.url.removePrefix("stalker://").split("|")
                val mac = parts[1]
                val effectiveAccount = account ?: _activeAccounts.value.find { it.macAddress == mac } ?: _currentAccount.value

                val res = callStalkerCreateStreamLink(parts)
                if (res.isSuccess) {
                    playStream(res.getOrThrow(), startPositionMs, account = effectiveAccount, mac = mac)
                    if (forceFullscreen) {
                        _isSplitMode.value = false
                        _isMenuVisible.value = false
                        _isMenuContentVisible.value = false
                    }
                } else {
                    val e = res.exceptionOrNull()
                    val code = extractHttpStatusCode(e)
                    val prefix = if (code != null) "[$code] " else ""

                    if (currentRetryCount < MAX_RETRIES) {
                        currentRetryCount++
                        _statusMessage.emit("⚠️ ${prefix}Erreur de lien. Tentative $currentRetryCount/$MAX_RETRIES...")
                        kotlinx.coroutines.delay(2000)
                        resolveStalkerStreamAndPlay(item, startPositionMs, forceFullscreen)
                    } else {
                        _statusMessage.emit("${prefix}Échec de récupération du lien ❌")
                        currentRetryCount = 0
                        kotlinx.coroutines.delay(2000)
                        stopAndShowMenu()
                    }
                }
            } finally {
                updateWorkProgressState()
            }
        }
    }

    fun loadPlaylist(url: String, account: M3UAccount? = null, shouldNavigate: Boolean = true) {
        viewModelScope.launch {
            val effectiveUrl = if (url.startsWith("enigma2://")) {
                buildEnigmaM3uUrl(url, account)
            } else {
                url.trim()
            }
            
            val trimmed = effectiveUrl.trim()

            // 1. FICHIER LOCAL (file:// ou content://)
            if (trimmed.startsWith("file://") || trimmed.startsWith("content://")) {
                _isWorkInProgress.value = true
                _workMessage.value = "Chargement du fichier local..."
                try {
                    val uri = Uri.parse(trimmed)
                    val list = withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            M3UParser.parse(input.bufferedReader().lineSequence()).map { enrichItemWithTmdbId(it) }
                        } ?: throw Exception("Impossible d'ouvrir le fichier local")
                    }
                    
                    account?.let { acc ->
                        cacheLive[acc.id] = list
                        viewModelScope.launch(Dispatchers.IO) {
                            playlistSearchRepository.indexItems(acc.id, "m3u", list)
                        }
                    }
                    withContext(Dispatchers.Main) {
                        _playlist.value = list
                        if (shouldNavigate && _currentScreen.value == Screen.ACCOUNTS) {
                            navigateTo(Screen.HOME)
                        }
                    }
                } catch (e: Exception) {
                    Log.e("PlayerViewModel", "Erreur fichier local", e)
                } finally {
                    updateWorkProgressState()
                }
                return@launch
            }

            // 2. GESTION DU CACHE DISQUE M3U
            val cacheFileName = "playlist_${trimmed.hashCode()}.m3u"
            val cacheFile = File(context.cacheDir, cacheFileName)

            val now = System.currentTimeMillis()
            val cacheExists = cacheFile.exists() && cacheFile.length() > 0
            val isCacheValid = cacheExists && (now - cacheFile.lastModified() < 24 * 60 * 60 * 1000L) // < 24h

            fun parseCacheFile(file: File): List<PlaylistItem> {
                val parsed = file.bufferedReader().use { reader ->
                    M3UParser.parse(reader.lineSequence()).map { enrichItemWithTmdbId(it) }
                }
                return if (url.startsWith("enigma2://")) {
                    val uri = Uri.parse(url)
                    val useTranscode = uri.getQueryParameter("transcode") == "true"
                    val streamPort = uri.getQueryParameter("streamPort") ?: "8001"
                    if (useTranscode) {
                        parsed.map { item ->
                            if (item.url.contains(":$streamPort/")) {
                                item.copy(url = item.url.replace(":$streamPort/", ":8002/"))
                            } else item
                        }
                    } else parsed
                } else parsed
            }

            // Si le cache existe et date de moins de 24h, on l'utilise directement sans rien télécharger sur le réseau
            if (isCacheValid) {
                Log.d("PlayerViewModel", "Chargement depuis le cache disque M3U (<24h) : $cacheFileName")
                val list = withContext(Dispatchers.IO) { parseCacheFile(cacheFile) }
                account?.let { acc ->
                    cacheLive[acc.id] = list
                    viewModelScope.launch(Dispatchers.IO) {
                        playlistSearchRepository.indexItems(acc.id, "m3u", list)
                    }
                }
                withContext(Dispatchers.Main) {
                    _playlist.value = list
                    if (shouldNavigate && _currentScreen.value == Screen.ACCOUNTS) {
                        navigateTo(Screen.HOME)
                    }
                }
                return@launch
            }

            // Si le cache a plus de 24h (ou pas encore de cache) :
            // Si un cache existait déjà, on l'affiche immédiatement pour l'utilisateur
            if (cacheExists) {
                try {
                    Log.d("PlayerViewModel", "Affichage immédiat de l'ancien cache M3U (>24h) avant re-téléchargement...")
                    val cachedList = withContext(Dispatchers.IO) { parseCacheFile(cacheFile) }
                    account?.let { acc -> cacheLive[acc.id] = cachedList }
                    withContext(Dispatchers.Main) {
                        _playlist.value = cachedList
                        if (shouldNavigate && _currentScreen.value == Screen.ACCOUNTS) {
                            navigateTo(Screen.HOME)
                        }
                    }
                } catch (e: Exception) {
                    Log.e("PlayerViewModel", "Erreur lecture ancien cache M3U", e)
                }
            }

            val isBackgroundDownload = cacheExists

            if (!isBackgroundDownload) {
                _isWorkInProgress.value = true
                _workMessage.value = "Téléchargement du fichier M3U (cela peut prendre du temps)..."
            }

            try {
                withContext(Dispatchers.IO) {
                    val urlObj = java.net.URL(trimmed)
                    val host = if (urlObj.port != -1 && urlObj.port != 80 && urlObj.port != 443) { "${urlObj.host}:${urlObj.port}" } else { urlObj.host }

                    val client = OkHttpClient.Builder()
                        .connectTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
                        .readTimeout(300, java.util.concurrent.TimeUnit.SECONDS)
                        .retryOnConnectionFailure(true)
                        .protocols(listOf(okhttp3.Protocol.HTTP_1_1))
                        .dns(dnsManager)
                        .build()

                    val request = Request.Builder()
                        .url(trimmed)
                        .header("Accept", "*/*")
                        .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
                        .header("Accept-Encoding", "gzip, deflate")
                        .header("Accept-Language", "en-US,en;q=0.5")
                        .header("Host", host)
                        .header("Connection", "Close")
                        .build()

                    client.newCall(request).execute().use { resp ->
                        if (!resp.isSuccessful) throw Exception("HTTP ${resp.code}")
                        val body = resp.body ?: throw Exception("Fichier inaccessible")
                        val encoding = resp.header("Content-Encoding")

                        val source = if (encoding != null && encoding.contains("gzip", ignoreCase = true)) {
                            GzipSource(body.source()).buffer()
                        } else {
                            body.source()
                        }

                        // Sauvegarde sur disque
                        source.use { input ->
                            cacheFile.sink().buffer().use { output ->
                                output.writeAll(input)
                            }
                        }

                        val freshList = parseCacheFile(cacheFile)

                        account?.let { acc ->
                            cacheLive[acc.id] = freshList
                            viewModelScope.launch(Dispatchers.IO) {
                                playlistSearchRepository.indexItems(acc.id, "m3u", freshList)
                            }
                            updateAccountIndexTime(acc, "live")
                        }

                        withContext(Dispatchers.Main) {
                            _playlist.value = freshList
                            if (!isBackgroundDownload && shouldNavigate && _currentScreen.value == Screen.ACCOUNTS) {
                                navigateTo(Screen.HOME)
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e("PlayerViewModel", "Erreur téléchargement M3U", e)
                if (!isBackgroundDownload) {
                    withContext(Dispatchers.Main) {
                        _statusMessage.emit("Erreur réseau : " + MessageErreur.pour(e) + " ❌")
                    }
                }
            } finally {
                if (!isBackgroundDownload) {
                    updateWorkProgressState()
                }
            }
        }
    }

    private fun loadXtreamPlaylist(account: M3UAccount) {
        viewModelScope.launch {
            _playerState.value = PlayerUIState.Loading()
            _playerState.value = PlayerUIState.Idle
        }
    }

    fun toggleFavorite(item: PlaylistItem) {
        val currentList = _favorites.value.toMutableList()
        val existing = currentList.find { it.id == item.id }
        if (existing != null) {
            currentList.remove(existing)
        } else {
            val account = _currentAccount.value
            val accountName = account?.name
            val itemWithAccount = if (!accountName.isNullOrBlank() && !item.title.startsWith("[")) {
                item.copy(title = "[$accountName] ${item.title}", accountId = account?.id)
            } else {
                item.copy(accountId = account?.id)
            }
            currentList.add(itemWithAccount)
        }
        _favorites.value = currentList
        saveFavorites(currentList)
    }

    fun unlockParental(pin: String): Boolean {
        // On accepte 0000 par défaut ou n'importe quel code pour tenter le déverrouillage serveur
        _isParentalUnlocked.value = true
        lastEnteredPin = pin
        _pendingLockedItem.value?.let { item ->
            // On vide le cache de ce dossier spécifique pour forcer un rechargement avec le nouveau PIN
            val account = _currentAccount.value
            if (account?.getAccountType() == AccountType.STALKER) {
                val cacheKey = "cache_folder_${account.id}_${item.id}"
                cacheFolderContent.remove(cacheKey)
            }
            playChannel(item)
        }
        _pendingLockedItem.value = null
        return true
    }

    fun cancelUnlock() {
        _pendingLockedItem.value = null
    }

    fun lockParental() {
        _isParentalUnlocked.value = false
    }

    fun cancelResume() {
        _resumeRequest.value?.let { (item, _) ->
            _resumeRequest.value = null
            startPlayback(item, 0)
        }
    }

    fun confirmResume() {
        _resumeRequest.value?.let { (item, pos) ->
            _resumeRequest.value = null
            startPlayback(item, pos)
        }
    }

    private fun savePlaybackProgress() {
        val item = _currentChannel.value ?: return
        if (!isMovieItem(item) && !isSeriesItem(item)) return

        val pos = player.currentPosition
        val duration = player.duration
        if (duration <= 0) return

        viewModelScope.launch {
            val universalId = getUniversalId(item)
            progressDao.saveProgress(com.example.besoplayer.data.model.PlaybackProgress(
                mediaId = universalId,
                positionMs = pos,
                durationMs = duration,
                seriesTitle = item.seriesTitle,
                tmdbId = item.tmdbId
            ))
        }
    }

    fun getFormattedTitleForItem(item: PlaylistItem): String {
        val isEp = isEpisode(item)

        return if (isSeriesItem(item) || isEp) {
            val sRawName = item.seriesTitle ?: parseSeriesName(item.title)
            val sName = cleanTitle(sRawName)
            val year = extractYear(item.title)
            
            // On ne fait confiance à item.seasonNumber que s'il est cohérent avec le titre
            // Sinon on préfère le parsing strict du titre
            val detectedSNum = parseSeasonNumber(item.title, null, null)
            val sNumRaw = detectedSNum ?: item.seasonNumber ?: parseSeasonNumber(item.title, item.group, null)
            
            val sNum = if (sNumRaw != null && sNumRaw.length <= 2 && sNumRaw.all { it.isDigit() }) {
                sNumRaw.toInt().toString()
            } else {
                "1"
            }
            
            val eNum = parseEpisodeNumber(item.title).trim().toIntOrNull()?.toString() ?: "1"
            val sNumPad = sNum.padStart(2, '0')
            val eNumPad = eNum.padStart(2, '0')

            if (year != null) {
                "$sName ($year) S$sNumPad E$eNumPad"
            } else {
                "$sName S$sNumPad E$eNumPad"
            }
        } else if (item.id.startsWith("local_")) {
            // Vidéo du téléphone : « Eden (2025) » plutôt que le nom complet du fichier
            com.example.besoplayer.util.LocalMediaTitle.parse(item.title).displayTitle()
        } else if (isMovieItem(item)) {
            val name = cleanTitle(item.title)
            val year = extractYear(item.title)
            if (year != null && !name.contains(year.toString())) {
                "$name ($year)"
            } else {
                name
            }
        } else {
            item.title
        }
    }

    fun downloadItem(item: PlaylistItem) {
        viewModelScope.launch {
            _statusMessage.emit("Préparation du téléchargement...")

            // S'assurer que le dossier existe avant de lancer le téléchargement
            val downloadDir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "BesoPlayer")
            if (!downloadDir.exists()) {
                downloadDir.mkdirs()
            }

            val downloadUrl = if (item.url.startsWith("stalker://")) {
                val parts = item.url.removePrefix("stalker://").split("|")
                callStalkerCreateStreamLink(parts).getOrNull()
            } else {
                item.url
            }

            if (!downloadUrl.isNullOrBlank() && (downloadUrl.startsWith("http") || downloadUrl.startsWith("https"))) {
                try {
                    val finalTitle = getFormattedTitleForItem(item)
                    val fileName = finalTitle.replace(Regex("[^a-zA-Z0-9.]"), ".")
                        .replace(Regex("\\.+"), ".")
                        .trim('.')

                    val request = DownloadManager.Request(Uri.parse(downloadUrl.trim()))
                        .setTitle("Téléchargement: $finalTitle")
                        .setDescription("BesoPlayer")
                        .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                        .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "BesoPlayer/$fileName.mp4")
                        .setAllowedOverMetered(true)
                        .setAllowedOverRoaming(true)
                        .addRequestHeader("User-Agent", "Lavf53.32.100")

                    // Ajouter le Cookie MAC pour Stalker si nécessaire
                    if (item.url.startsWith("stalker://")) {
                        val mac = item.url.split("|").getOrNull(1) ?: ""
                        if (mac.isNotBlank()) {
                            request.addRequestHeader("Cookie", "mac=${java.net.URLEncoder.encode(mac, "UTF-8")}")
                        }
                    }

                    val downloadManager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                    downloadManager.enqueue(request)
                    _statusMessage.emit("Téléchargement lancé : $finalTitle 📥")

                    // Rafraîchir immédiatement la liste des téléchargements pour faire apparaître le dossier
                    refreshDownloads()
                } catch (e: Exception) {
                    Log.e("PlayerViewModel", "Download error", e)
                    _statusMessage.emit("Erreur lors du téléchargement ❌")
                }
            } else {
                _statusMessage.emit("Fichier non accessible pour le téléchargement ❌")
            }
        }
    }

    fun importRadiosFromLocal() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val downloadDir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "BesoPlayer")
                if (!downloadDir.exists()) {
                    _statusMessage.emit("Dossier Downloads/BesoPlayer introuvable ❌")
                    return@launch
                }
                val files = downloadDir.listFiles { _, name -> name.endsWith(".m3u", ignoreCase = true) || name.endsWith(".m3u8", ignoreCase = true) }
                if (files.isNullOrEmpty()) {
                    _statusMessage.emit("Aucun fichier .m3u dans Downloads/BesoPlayer ❌")
                    return@launch
                }

                val file = files.maxByOrNull { it.lastModified() } ?: files.first()
                _statusMessage.emit("Importation de ${file.name}...")
                file.inputStream().use { input ->
                    val reader = input.bufferedReader()
                    val items = M3UParser.parse(reader.lineSequence())
                    items.forEach { item ->
                        radioRepository.addRadio(item.title, item.url, item.logo, item.group)
                    }
                    _statusMessage.emit("${items.size} radios importées ✅")
                }
            } catch (e: Exception) {
                _statusMessage.emit("Erreur import radio local ❌")
            }
        }
    }

    fun toggleMenu() {
        if (_isMenuVisible.value) hideMenu() else showMenu()
    }
    fun hideMenu() {
        _isMenuVisible.value = false
        _isMenuContentVisible.value = false
    }
    fun showMenu() {
        _isMenuVisible.value = true
        // Si aucune vidéo n'est lancée, on affiche le contenu (Accueil) par défaut
        // Si une vidéo tourne, on n'affiche que les barres (content = false)
        _isMenuContentVisible.value = (_currentChannel.value == null)
    }
    fun showFullMenu() {
        _isMenuVisible.value = true
        _isMenuContentVisible.value = true
    }
    fun showAccountMenu() { _showAccountMenu.value = true }
    fun hideAccountMenu() { _showAccountMenu.value = false }
    fun stopAndShowMenu() {
        stopPlayback(shouldNavigateToHome = false)
    }

    fun stopPlayback(shouldNavigateToHome: Boolean = false) {
        _isSplitMode.value = false
        retryJob?.cancel()
        currentRetryCount = 0

        // Nettoyer les messages de statut liés à la lecture sur tous les écrans
        _screenStatuses.update { map ->
            map.filterNot { it.value.contains("reconnexion", true) ||
                            it.value.contains("Flux coupé", true) ||
                            it.value.contains("Flux interrompu", true) ||
                            it.value.contains("Erreur de lien", true) }
        }

        val currentPos = player.currentPosition
        val duration = player.duration
        val progress = if (duration > 0) (currentPos.toFloat() / duration.toFloat()) * 100f else 0f

        if (_isCasting.value) stopCasting()

        player.stop()
        player.clearMediaItems()
        _currentChannel.value = null

        val itemToReopen = _lastMediaDetailItemBeforePlayback
        _lastMediaDetailItemBeforePlayback = null

        if (shouldNavigateToHome) {
            // Retour automatique à l'accueil
            navigateTo(Screen.HOME, addToStack = false)
        } else if (itemToReopen != null) {
            showMediaDetail(itemToReopen)
        }

        _isMenuVisible.value = true
        _isMenuContentVisible.value = true // S'assurer que le menu est visible après l'arrêt

        viewModelScope.launch {
            if (currentTraktMovie != null || currentTraktEpisode != null) {
                // Si on a regardé plus de 80%, on considère comme fini (100%)
                val finalProgress = if (progress > 80f) 100f else progress
                traktRepository.stopScrobble(movie = currentTraktMovie, show = currentTraktShow, episode = currentTraktEpisode, progress = finalProgress)
                currentTraktMovie = null
                currentTraktShow = null
                currentTraktEpisode = null
            }
        }
    }
    fun clearError() { _playerState.value = PlayerUIState.Idle }

    fun cancelReconnection() {
        retryJob?.cancel()
        currentRetryCount = 0
        _playerState.value = PlayerUIState.Idle
        // Nettoyer sur tous les écrans pour être sûr que le message disparaisse
        _screenStatuses.update { map ->
            map.filterNot { it.value.contains("reconnexion", true) ||
                            it.value.contains("Flux coupé", true) ||
                            it.value.contains("Flux interrompu", true) ||
                            it.value.contains("Erreur de lien", true) }
        }
        player.stop()
    }

    fun clearStatus(screen: Screen) {
        _screenStatuses.update { it - screen }
    }

    fun dismissWorkProgress() {
        _isWorkInProgress.value = false
        _workMessage.value = null
        _screenStatuses.update { it - _currentScreen.value }
    }

    fun clearPreviewItem() {
        _previewDetail.value = null
    }

    /**
     * Met à jour la vignette de prévisualisation (vignette) lors de la navigation (focus).
     * Désormais, elle charge également les saisons et épisodes pour les séries en arrière-plan.
     */
    fun updatePreviewItem(item: PlaylistItem) {
        saveFocusForContext(_currentScreen.value.name, item.id)
        if (!isMovieItem(item) && !isSeriesItem(item)) {
            _previewDetail.value = null
            return
        }

        if (_previewDetail.value?.item?.id == item.id) return

        previewJob?.cancel()

        // Affichage immédiat des infos de base disponibles dans l'item
        val currentPreview = _previewDetail.value
        val seriesTitle = item.seriesTitle ?: parseSeriesName(item.title)
        val currentSeriesTitle = currentPreview?.let { it.item.seriesTitle ?: parseSeriesName(it.item.title) }
        val isSameSeries = currentSeriesTitle != null && seriesTitle == currentSeriesTitle

        // Si l'item focused est une saison ou un épisode de la série actuellement affichée,
        // on garde le synopsis de la série si l'item n'en a pas.
        val inheritedPlot = if (item.plot.isNullOrBlank() && isSameSeries) {
            currentPreview?.plot
        } else {
            item.plot
        }

        _previewDetail.value = MediaDetail(
            item = item,
            plot = inheritedPlot ?: item.plot,
            rating = item.rating ?: (if (isSameSeries) currentPreview?.rating else null),
            genre = item.group,
            cast = item.cast ?: (if (isSameSeries) currentPreview?.cast else null),
            director = item.director ?: (if (isSameSeries) currentPreview?.director else null),
            releaseDate = item.releaseDate ?: (if (isSameSeries) currentPreview?.releaseDate else null),
            isSeasonsLoading = isSeriesItem(item) || item.id.contains("folder_series_info_")
        )

        previewJob = viewModelScope.launch {
            kotlinx.coroutines.delay(300) // Plus réactif pour l'affichage à droite (vignette)

            // Chargement complet (Synopsis, Acteurs, Saisons, Épisodes)
            val fullDetail = fetchMediaDetailInternal(item)
            _previewDetail.value = fullDetail
            _mediaDetailCache[item.id] = fullDetail

            // On synchronise avec selectedMediaDetail si nécessaire, mais ici on se contente de la preview
            // _selectedMediaDetail.value = fullDetail
        }
    }

    fun setSearchQuery(q: String, tmdbId: String? = null) {
        if (_searchQuery.value == q) return
        _searchQuery.value = q
        _searchTmdbId.value = tmdbId

        if (q.isNotBlank()) {
            viewModelScope.launch {
                _activeAccounts.value.forEach { account ->
                    val type = account.getAccountType()
                    if (type != AccountType.M3U && type != AccountType.ENIGMA && !_isInsideFolder.value) {
                        when (_currentScreen.value) {
                            Screen.CHANNELS -> if (!cacheAllLivePerAccount.containsKey(account.id)) loadAllItems("live", specificAccount = account)
                            Screen.MOVIES -> if (!cacheAllVodPerAccount.containsKey(account.id)) loadAllItems("vod", specificAccount = account)
                            Screen.SERIES -> if (!cacheAllSeriesPerAccount.containsKey(account.id)) loadAllItems("series", specificAccount = account)
                            else -> {}
                        }
                    }
                }
            }
        }
    }

    fun syncRemoteText(text: String) {
        _remoteText.tryEmit(text)
        // Auto-sync search query if we are in a searchable screen
        if (_currentScreen.value == Screen.CHANNELS || _currentScreen.value == Screen.MOVIES || _currentScreen.value == Screen.SERIES) {
            setSearchQuery(text)
        }
    }

    private val _isImeActive = MutableStateFlow(false)
    val isImeActive = _isImeActive.asStateFlow()

    fun setImeActive(active: Boolean) {
        _isImeActive.value = active
    }

    fun updateCurrentInputText(text: String) {
        if (_currentInputText.value == text) return
        _currentInputText.value = text
    }

    private fun saveMappedItemsToDisk(accountId: Long, type: String, items: List<PlaylistItem>) {
        val key = "mapped_${type}_$accountId"
        cacheManager.saveCacheStream(key, items)
        viewModelScope.launch(Dispatchers.IO) {
            playlistSearchRepository.indexItems(accountId, type, items)
        }
    }

    private fun loadMappedItemsFromDisk(accountId: Long, type: String): List<PlaylistItem>? {
        val key = "mapped_${type}_$accountId"
        return cacheManager.loadCacheStream(key, object : com.google.gson.reflect.TypeToken<List<PlaylistItem>>() {})
    }

    private suspend fun loadAllItems(type: String, force: Boolean = false, specificAccount: M3UAccount? = null, enrichTmdb: Boolean = true) {
        val account = specificAccount ?: _currentAccount.value ?: return

        // Éviter de re-charger si déjà en cours
        val indexingKey = "${account.id}_$type"
        if (activeIndexingTypes.contains(indexingKey)) return

        val lastIndexed = when(type) {
            "live" -> account.lastIndexedLive
            "vod" -> account.lastIndexedVod
            "series" -> account.lastIndexedSeries
            else -> 0L
        }

        val now = System.currentTimeMillis()
        val isExpired = lastIndexed == 0L || (now - lastIndexed >= 24 * 60 * 60 * 1000L) // 24h

        // 1. Si moins de 24h et non forcé : charger le contenu depuis RAM/disque sans re-télécharger
        if (!force && !isExpired) {
            val alreadyInRam = when(type) {
                "live" -> cacheAllLivePerAccount.containsKey(account.id)
                "vod" -> cacheAllVodPerAccount.containsKey(account.id)
                "series" -> cacheAllSeriesPerAccount.containsKey(account.id)
                else -> false
            }
            if (alreadyInRam) return

            val cachedItems = withContext(Dispatchers.IO) { loadMappedItemsFromDisk(account.id, type) }
            if (cachedItems != null && cachedItems.isNotEmpty()) {
                Log.d("PlayerViewModel", "LOADED MAPPED CACHE (<24h) from disk for ${account.name} $type")
                when(type) {
                    "live" -> cacheAllLivePerAccount[account.id] = cachedItems
                    "vod" -> cacheAllVodPerAccount[account.id] = cachedItems
                    "series" -> cacheAllSeriesPerAccount[account.id] = cachedItems
                }
                updateCombinedItems()
                return // Pas de téléchargement réseau !
            }
        }

        // 2. Si 24h sont écoulées (ou force == true) :
        activeIndexingTypes.add(indexingKey)

        val targetScreen = when(type) {
            "live" -> Screen.CHANNELS
            "vod" -> Screen.MOVIES
            "series" -> Screen.SERIES
            else -> Screen.HOME
        }

        // Tenter de charger le cache existant pour affichage immédiat de l'ancien contenu
        val memoryCache = when(type) {
            "live" -> cacheAllLivePerAccount[account.id]
            "vod" -> cacheAllVodPerAccount[account.id]
            "series" -> cacheAllSeriesPerAccount[account.id]
            else -> null
        }
        val existingCachedItems = memoryCache ?: withContext(Dispatchers.IO) { loadMappedItemsFromDisk(account.id, type) }

        if (existingCachedItems != null && existingCachedItems.isNotEmpty()) {
            when(type) {
                "live" -> cacheAllLivePerAccount[account.id] = existingCachedItems
                "vod" -> cacheAllVodPerAccount[account.id] = existingCachedItems
                "series" -> cacheAllSeriesPerAccount[account.id] = existingCachedItems
            }
            updateCombinedItems()
        }

        // S'il y a déjà un cache, la mise à jour 24h se fait en arrière-plan sans bloquer l'IHM
        val isBackgroundUpdate = (existingCachedItems != null && existingCachedItems.isNotEmpty() && !force)

        try {
            // S'assurer que le handshake est terminé ou en cours
            if (account.id == _currentAccount.value?.id) {
                val job = handshakeJob
                if (job != null && job.isActive) {
                    job.join()
                }
            }

            if (!isBackgroundUpdate) {
                _isWorkInProgress.value = true
                _workMessage.value = "[${account.name}] Indexation ${type.uppercase()}..."
                val statusText = "[${account.name}] Indexation ${type.uppercase()}..."
                _screenStatuses.update { it + (targetScreen to statusText) }
            } else {
                Log.d("PlayerViewModel", "Re-téléchargement silencieux en arrière-plan pour ${account.name} $type")
            }

                val (effUser, effPass) = getEffectiveCredentials(account)
                val pin = if (_isParentalUnlocked.value) lastEnteredPin else "0000"

                val accountPrefix = "[${account.name}] "

                if (account.getAccountType() == AccountType.XTREAM) {
                    val baseUrl = extractBaseUrl(account.url) ?: ""
                    val user = effUser ?: ""
                    val pass = effPass ?: ""

                    when (type) {
                        "live" -> {
                            val res = xtreamRepository.getLiveStreams(baseUrl, user, pass, "0")
                            val streams = res.getOrNull() ?: xtreamRepository.getLiveStreams(baseUrl, user, pass, null).getOrNull()
                            streams?.let { sList: List<com.example.besoplayer.data.remote.XtreamLiveStream> ->
                                val mapped = withContext(Dispatchers.Default) {
                                    sList.map { s ->
                                        val title = s.name ?: "Chaîne"
                                        val streamId = s.stream_id?.toString()?.trim()?.substringBefore(".0") ?: "0"
                                        val item = PlaylistItem(
                                            id = "xtream_live_${account.id}_$streamId",
                                            title = accountPrefix + title,
                                            url = xtreamRepository.buildLiveStreamUrl(baseUrl, user, pass, streamId.toIntOrNull() ?: 0),
                                            logo = s.stream_icon,
                                            group = "Live",
                                            tvgId = s.epg_channel_id,
                                            isLocked = checkAdultKeywords(title, "Live"),
                                            categoryId = s.category_id?.toString()?.trim()?.substringBefore(".0"),
                                            accountId = account.id,
                                            catchup = if (s.tvArchive?.toString()?.substringBefore(".0") == "1") "default" else null,
                                            catchupDays = s.tvArchiveDuration?.toString()?.substringBefore(".0")?.toIntOrNull()
                                        )
                                        if (enrichTmdb) enrichItemWithTmdbId(item) else item
                                    }
                                }
                                cacheAllLivePerAccount[account.id] = mapped
                                saveMappedItemsToDisk(account.id, "live", mapped)
                                updateAccountIndexTime(account, "live")
                            }
                        }
                        "vod" -> {
                            val res = xtreamRepository.getVodStreams(baseUrl, user, pass, "0")
                            val streams = res.getOrNull() ?: xtreamRepository.getVodStreams(baseUrl, user, pass, null).getOrNull()
                            streams?.let { sList: List<com.example.besoplayer.data.remote.XtreamVodStream> ->
                                val mapped = withContext(Dispatchers.Default) {
                                    sList.map { s ->
                                        val title = s.name ?: "Film"
                                        val streamId = s.stream_id?.toString()?.trim()?.substringBefore(".0") ?: "0"
                                        val item = PlaylistItem(
                                            id = "xtream_vod_${account.id}_$streamId",
                                            title = accountPrefix + title,
                                            url = xtreamRepository.buildVodStreamUrl(baseUrl, user, pass, streamId.toIntOrNull() ?: 0, s.container_extension ?: "mp4"),
                                            logo = s.stream_icon,
                                            group = "VOD",
                                            isLocked = checkAdultKeywords(title, "VOD"),
                                            tmdbId = s.tmdb_id?.toString()?.trim()?.substringBefore(".0"),
                                            accountId = account.id,
                                            categoryId = s.category_id?.toString()?.trim()?.substringBefore(".0")
                                        )
                                        if (enrichTmdb) enrichItemWithTmdbId(item) else item
                                    }
                                }
                                cacheAllVodPerAccount[account.id] = mapped
                                saveMappedItemsToDisk(account.id, "vod", mapped)
                                updateAccountIndexTime(account, "vod")
                            }
                        }
                        "series" -> {
                            var res = xtreamRepository.getSeries(baseUrl, user, pass, "0")
                            if (res.isFailure || res.getOrNull()?.isEmpty() == true) {
                                res = xtreamRepository.getSeries(baseUrl, user, pass, null)
                            }

                            res.getOrNull()?.let { series: List<com.example.besoplayer.data.remote.XtreamSeries> ->
                                val mapped = withContext(Dispatchers.Default) {
                                    series.map { s ->
                                        val title = s.name ?: "Série"
                                        val sIdRaw = s.series_id?.toString()?.trim() ?: ""
                                        val cleanSId = if (sIdRaw.endsWith(".0")) sIdRaw.substringBefore(".0") else sIdRaw
                                        val item = PlaylistItem(
                                            id = "folder_series_info_${account.id}_$cleanSId",
                                            title = accountPrefix + title,
                                            url = "folder://$cleanSId",
                                            logo = s.cover,
                                            group = "Séries",
                                            seriesId = cleanSId,
                                            isLocked = checkAdultKeywords(title, "Séries"),
                                            tmdbId = s.tmdb_id?.toString()?.trim()?.substringBefore(".0"),
                                            seriesTitle = s.name,
                                            accountId = account.id,
                                            categoryId = s.category_id?.toString()?.trim()?.substringBefore(".0")
                                        )
                                        if (enrichTmdb) enrichItemWithTmdbId(item) else item
                                    }
                                }
                                cacheAllSeriesPerAccount[account.id] = mapped
                                saveMappedItemsToDisk(account.id, "series", mapped)
                                updateAccountIndexTime(account, "series")
                            }
                        }
                    }
                } else if (account.getAccountType() == AccountType.STALKER) {
                    when (type) {
                        "live" -> {
                            val res = stalkerRepository.getItemsForFolder(
                                baseUrl = account.url,
                                mac = account.macAddress.orEmpty(),
                                type = "live",
                                catId = "all",
                                pin = pin,
                                categoryName = "Live"
                            )
                            res.getOrNull()?.let { list: List<PlaylistItem> ->
                                cacheAllLivePerAccount[account.id] = list.map { it.copy(
                                    id = "stalker_live_${account.id}_${it.id.substringAfterLast("_")}",
                                    title = accountPrefix + it.title,
                                    group = "Live",
                                    accountId = account.id
                                ) }.also { saveMappedItemsToDisk(account.id, "live", it) }
                                updateAccountIndexTime(account, "live")
                            }
                        }
                        "vod", "series" -> {
                            var resStalker = stalkerRepository.getItemsForFolder(account.url, account.macAddress.orEmpty(), type, "cat_0", pin)
                            var isAlreadyMapped = false
                            if (resStalker.isFailure || resStalker.getOrNull()?.isEmpty() == true) {
                                val cats = stalkerRepository.getFolders(account.url, account.macAddress.orEmpty(), type).getOrNull()
                                val allItems = java.util.Collections.synchronizedList(mutableListOf<PlaylistItem>())
                                kotlinx.coroutines.coroutineScope {
                                    cats?.forEach { cat ->
                                        launch {
                                            val catId = cat.id.substringAfter("_cat_").substringBefore(".0")
                                            stalkerRepository.getItemsForFolder(account.url, account.macAddress.orEmpty(), type, catId, pin).getOrNull()?.let { items ->
                                                val mapped = items.map { item ->
                                                    val rawId = item.id.removePrefix("stalker_vod_").removePrefix("stalker_series_")
                                                    val finalId = if (type == "series") "folder_series_info_${account.id}_$rawId" else "stalker_vod_${account.id}_$rawId"
                                                    item.copy(
                                                        id = finalId,
                                                        title = accountPrefix + item.title,
                                                        url = if (type == "series") "folder://${item.id}" else item.url,
                                                        group = if (type == "series") "Séries" else "VOD",
                                                        seriesId = item.seriesId ?: if (type == "series") rawId else null,
                                                        seriesTitle = if (type == "series") item.title else null,
                                                        accountId = account.id,
                                                        categoryId = catId
                                                    )
                                                }
                                                allItems.addAll(mapped)
                                            }
                                        }
                                    }
                                }
                                resStalker = Result.success(allItems)
                                isAlreadyMapped = true
                            }
                            resStalker.getOrNull()?.let { list: List<PlaylistItem> ->
                                val mapped = if (isAlreadyMapped) list else list.map {
                                    val rawId = it.id.removePrefix("stalker_vod_").removePrefix("stalker_series_")
                                    val finalId = if (type == "series") "folder_series_info_${account.id}_$rawId" else "stalker_vod_${account.id}_$rawId"
                                    val enrichedItem = it.copy(
                                        id = finalId,
                                        title = accountPrefix + it.title,
                                        url = if (type == "series") "folder://${it.id}" else it.url,
                                        group = if (type == "series") "Séries" else "VOD",
                                        seriesId = it.seriesId ?: if (type == "series") rawId else null,
                                        seriesTitle = if (type == "series") it.title else null,
                                        categoryId = it.categoryId ?: "0"
                                    )
                                    enrichItemWithTmdbId(enrichedItem)
                                }
                                if (type == "vod") {
                                    cacheAllVodPerAccount[account.id] = mapped
                                    saveMappedItemsToDisk(account.id, "vod", mapped)
                                    updateAccountIndexTime(account, "vod")
                                } else {
                                    cacheAllSeriesPerAccount[account.id] = mapped
                                    saveMappedItemsToDisk(account.id, "series", mapped)
                                    updateAccountIndexTime(account, "series")
                                }
                            }
                        }
                    }
                }

                updateCombinedItems()
                if (!isBackgroundUpdate) {
                    _screenStatuses.update { it + (targetScreen to "[${account.name}] Indexation terminée ✅") }

                    coroutineScope {
                        launch {
                            kotlinx.coroutines.delay(10000)
                            _screenStatuses.update { if (it[targetScreen]?.contains("Indexation terminée") == true) it - targetScreen else it }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e("PlayerViewModel", "Erreur recherche globale ${account.name} $type", e)
                if (!isBackgroundUpdate) {
                    _screenStatuses.update { it + (targetScreen to "Erreur indexation ${account.name} ❌") }
                }
            } finally {
                activeIndexingTypes.remove(indexingKey)
                updateWorkProgressState()
            }
    }

    private suspend fun preloadAccountContent(specificAccount: M3UAccount? = null, force: Boolean = false) {
        val account = specificAccount ?: _currentAccount.value ?: return
        
        if (account.id == _currentAccount.value?.id) {
            handshakeJob?.join()
        }

        // On lance les indexations de manière séquentielle pour économiser la RAM
        // On désactive l'enrichissement TMDB immédiat pour fluidifier le démarrage
        loadAllItems("live", force = force, specificAccount = account, enrichTmdb = false)
        kotlinx.coroutines.delay(5000)
        loadAllItems("vod", force = force, specificAccount = account, enrichTmdb = false)
        kotlinx.coroutines.delay(5000)
        loadAllItems("series", force = force, specificAccount = account, enrichTmdb = false)
        
        // Une fois que tout est indexé, on peut lancer l'enrichissement en arrière-plan basse priorité
        kotlinx.coroutines.delay(15000)
        enrichAllCachedItems()
    }
    fun addRadio(name: String, url: String) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val trimmedUrl = url.trim()
                val isM3u = trimmedUrl.lowercase().endsWith(".m3u") || trimmedUrl.lowercase().endsWith(".m3u8")

                if (isM3u) {
                    _statusMessage.emit("Analyse de la playlist radio...")
                    val client = OkHttpClient()
                    val request = Request.Builder().url(trimmedUrl).build()
                    client.newCall(request).execute().use { response ->
                        if (response.isSuccessful) {
                            val content = response.body?.string() ?: ""
                            if (content.contains("#EXTINF")) {
                                val items = M3UParser.parse(content.lineSequence())
                                items.forEach { item ->
                                    radioRepository.addRadio(item.title, item.url, item.logo, item.group)
                                }
                                _statusMessage.emit("${items.size} radios ajoutées ✅")
                            } else {
                                // Pas de tags M3U, on ajoute comme un lien simple
                                radioRepository.addRadio(name, trimmedUrl)
                                _statusMessage.emit("Radio ajoutée ✅")
                            }
                        } else {
                            radioRepository.addRadio(name, trimmedUrl)
                            _statusMessage.emit("Lien ajouté (Erreur accès playlist) ✅")
                        }
                    }
                } else {
                    radioRepository.addRadio(name, trimmedUrl)
                    _statusMessage.emit("Radio ajoutée ✅")
                }
            } catch (e: Exception) {
                Log.e("PlayerViewModel", "Error adding radio", e)
                _statusMessage.emit("Erreur lors de l'ajout ❌")
            }
        }
    }

    fun importRadiosFromM3uUri(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                _statusMessage.emit("Importation du fichier radio...")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    val reader = input.bufferedReader()
                    val lines = reader.lineSequence()
                    val items = M3UParser.parse(lines)
                    items.forEach { item ->
                        radioRepository.addRadio(item.title, item.url, item.logo, item.group)
                    }
                    _statusMessage.emit("${items.size} radios importées ✅")
                }
            } catch (e: Exception) {
                Log.e("PlayerViewModel", "Error importing radio file", e)
                _statusMessage.emit("Erreur lors de l'importation ❌")
            }
        }
    }
    fun updateRadio(radioId: String, name: String, url: String) {
        val idLong = radioId.removePrefix("radio_").toLongOrNull() ?: return
        viewModelScope.launch { _radios.value.find { it.id == idLong }?.let { radioRepository.updateRadio(it.copy(name = name, url = url)) } }
    }
    fun deleteRadio(radioId: String) {
        val idLong = radioId.removePrefix("radio_").toLongOrNull() ?: return
        viewModelScope.launch { _radios.value.find { it.id == idLong }?.let { radioRepository.deleteRadio(it) } }
    }
    fun deleteRadioGroup(groupName: String) {
        viewModelScope.launch {
            radioRepository.deleteRadiosByGroup(groupName)
            _statusMessage.emit("Liste \"$groupName\" supprimée ✅")
        }
    }
    fun playNext() {
        val list = _playbackPlaylist.value
        if (list.isEmpty()) return
        val currentId = _currentChannel.value?.id ?: return
        val idx = list.indexOfFirst { it.id == currentId }
        if (idx != -1) playChannel(list[(idx + 1) % list.size])
    }
    fun playPrevious() {
        val list = _playbackPlaylist.value
        if (list.isEmpty()) return
        val currentId = _currentChannel.value?.id ?: return
        val idx = list.indexOfFirst { it.id == currentId }
        if (idx != -1) playChannel(list[if (idx == 0) list.size - 1 else idx - 1])
    }
    fun pause() { player.pause() }
    fun resume() { player.play() }

    private val audioManager by lazy { context.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager }
    private var isInSleepMode = false
    private var originalVolume = 0

    fun setSleepTimer(minutes: Int?) {
        if (minutes != null && minutes > 0) _lastSleepDurationMinutes.value = minutes
        sleepTimerJob?.cancel(); applySleepMode(false)
        if (minutes == null || minutes <= 0) { _sleepTimerRemaining.value = null; _lastSleepDurationMinutes.value = null; return }
        val durationMs = minutes * 60 * 1000L
        _sleepTimerRemaining.value = durationMs
        sleepTimerJob = viewModelScope.launch {
            var remaining = durationMs
            while (remaining > 0) {
                kotlinx.coroutines.delay(1000); remaining -= 1000; _sleepTimerRemaining.value = remaining
                if (remaining in 1..60000) applySleepMode(true) else applySleepMode(false)
            }
            _sleepTimerRemaining.value = 0; android.os.Process.killProcess(android.os.Process.myPid())
        }
    }

    fun resetSleepTimer() { _lastSleepDurationMinutes.value?.let { setSleepTimer(it) } }

    private fun applySleepMode(enable: Boolean) {
        if (enable && !isInSleepMode) {
            isInSleepMode = true
            originalVolume = audioManager.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
            audioManager.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, 0, 0)
            _isForceDimmed.value = true
        } else if (!enable && isInSleepMode) {
            isInSleepMode = false
            audioManager.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, originalVolume, 0)
            _isForceDimmed.value = false
        }
    }

    private fun loadFavorites(): List<PlaylistItem> {
        val json = context.getSharedPreferences("besoplayer_favorites", Context.MODE_PRIVATE)
            .getString("favorite_items_json", null) ?: return emptyList()
        return try {
            gson.fromJson(json, object : TypeToken<List<PlaylistItem>>() {}.type)
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun saveFavorites(favs: List<PlaylistItem>) {
        val json = gson.toJson(favs)
        context.getSharedPreferences("besoplayer_favorites", Context.MODE_PRIVATE)
            .edit()
            .putString("favorite_items_json", json)
            .apply()
    }

    private fun loadHistory(): List<PlaylistItem> {
        val json = context.getSharedPreferences("besoplayer_history", Context.MODE_PRIVATE)
            .getString("history_items_json", null) ?: return emptyList()
        return try {
            gson.fromJson(json, object : TypeToken<List<PlaylistItem>>() {}.type)
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun saveHistory(items: List<PlaylistItem>) {
        val json = gson.toJson(items)
        context.getSharedPreferences("besoplayer_history", Context.MODE_PRIVATE)
            .edit()
            .putString("history_items_json", json)
            .apply()
    }

    fun addToHistory(item: PlaylistItem) {
        if (item.isLocked || checkAdultKeywords(item.title, item.group)) {
            Log.d("PlayerViewModel", "Skipping history for locked or adult item: ${item.title}")
            return
        }
        Log.d("PlayerViewModel", "Adding to history: ${item.title}")
        val current = _history.value.toMutableList()
        current.removeAll { it.id == item.id }
        current.add(0, item)
        // Limiter à 50 par catégorie
        val limited = current.take(200)
        _history.value = limited
        saveHistory(limited)

        if (item.logo.isNullOrBlank() || item.tmdbId.isNullOrBlank()) {
            enrichItemWithTmdbAndPoster(item)
        }
    }

    /**
     * Seuls les films, les épisodes et les vidéos du téléphone reçoivent une affiche TMDB.
     * Les chaînes en direct et les radios gardent leur logo et ne sont jamais envoyées à TMDB.
     */
    private fun canEnrichWithTmdb(item: PlaylistItem): Boolean {
        if (item.isLive || item.isRadio || item.id.startsWith("radio_")) return false
        if (item.id.startsWith("folder_") || item.id.contains("_folder_")) return false
        return isMovieItem(item) || isEpisode(item)
    }

    fun enrichItemWithTmdbAndPoster(item: PlaylistItem) {
        if (!item.logo.isNullOrBlank() && !item.tmdbId.isNullOrBlank()) return
        if (!canEnrichWithTmdb(item)) return

        viewModelScope.launch(Dispatchers.IO) {
            val cleaned = cleanTitle(item.title)
            val isLocalUrl = item.url.startsWith("content://") || item.url.startsWith("file://") || item.url.startsWith("/")

            var foundPoster: String? = null
            var foundTmdbId: String? = null
            var foundPlot: String? = null
            var foundRating: String? = null

            // Vidéo du téléphone : seuls le titre et l'année tirés du nom du fichier partent vers TMDB,
            // et rien du tout pour une vidéo personnelle (voir LocalMediaTitle)
            val localTitle = if (isLocalUrl) com.example.besoplayer.util.LocalMediaTitle.parse(item.title) else null
            val tmdbMatch = when {
                localTitle != null -> tmdbRepository.searchLocalMedia(localTitle).getOrNull()
                cleaned.isNotBlank() -> tmdbRepository.searchMedia(cleaned).getOrNull()
                else -> null
            }
            if (tmdbMatch != null) {
                foundPoster = tmdbMatch.getFullPosterUrl()
                // Pour un épisode du téléphone, TMDB renvoie la série : on garde son affiche, pas son identifiant
                foundTmdbId = if (localTitle?.isEpisode == true) null else tmdbMatch.id.toString()
                foundPlot = tmdbMatch.overview
                foundRating = tmdbMatch.voteAverage?.let { String.format(java.util.Locale.US, "%.1f", it) }
            }

            // Si TMDB n'a rien trouvé et que c'est une vidéo locale, la source d'image par défaut est la vidéo elle-même (Coil VideoFrameDecoder)
            if (foundPoster.isNullOrBlank() && isLocalUrl) {
                foundPoster = item.url
            }

            if (!foundPoster.isNullOrBlank() || !foundTmdbId.isNullOrBlank()) {
                val enrichedItem = item.copy(
                    logo = if (item.logo.isNullOrBlank() || item.logo == item.url) (foundPoster ?: item.logo) else item.logo, // complète une affiche manquante ou l'image tirée de la vidéo, sans remplacer celle du fournisseur
                    tmdbId = foundTmdbId ?: item.tmdbId,
                    plot = if (item.plot.isNullOrBlank()) foundPlot else item.plot,
                    rating = if (item.rating.isNullOrBlank() || item.rating == "0" || item.rating == "N/A") foundRating else item.rating
                )

                withContext(Dispatchers.Main) {
                    if (_currentChannel.value?.id == item.id) {
                        _currentChannel.value = enrichedItem
                    }
                    val currentHist = _history.value.toMutableList()
                    val idx = currentHist.indexOfFirst { it.id == item.id }
                    if (idx != -1) {
                        currentHist[idx] = enrichedItem
                        _history.value = currentHist
                        saveHistory(currentHist)
                    }
                }
            }
        }
    }

    fun enrichHistoryItemsMissingPosters() {
        viewModelScope.launch(Dispatchers.IO) {
            val itemsToEnrich = _history.value.filter { (it.logo.isNullOrBlank() || (it.logo == it.url && it.tmdbId.isNullOrBlank())) && canEnrichWithTmdb(it) } // sans affiche, ou vidéo du téléphone qui n'a que son image tirée de la vidéo
            for (item in itemsToEnrich.take(20)) {
                enrichItemWithTmdbAndPoster(item)
            }
        }
    }

    fun removeFromHistory(item: PlaylistItem) {
        val current = _history.value.toMutableList()
        current.removeAll { it.id == item.id }
        _history.value = current
        saveHistory(current)

        // Rafraîchir l'affichage si on est dans le dossier historique
        if (_isInsideFolder.value && _currentFolderTitle.value.contains("HISTORIQUE")) {
            _currentFolderItems.value = getHistoryForCategory(_currentScreen.value, current)
        }

        viewModelScope.launch {
            _statusMessage.emit("Élément supprimé de l'historique ✅")
        }
    }

    fun clearHistoryForCategory(screen: Screen, silent: Boolean = false) {
        val current = _history.value.toMutableList()
        val toRemove = getHistoryForCategory(screen, current)
        if (toRemove.isEmpty()) return

        val idsToRemove = toRemove.map { it.id }.toSet()
        current.removeAll { it.id in idsToRemove }
        _history.value = current
        saveHistory(current)

        // Rafraîchir l'affichage
        if (_isInsideFolder.value && _currentFolderTitle.value.contains("HISTORIQUE")) {
            _currentFolderItems.value = getHistoryForCategory(_currentScreen.value, current)
        }

        if (!silent) {
            viewModelScope.launch {
                _statusMessage.emit("Historique vidé ✅")
            }
        }
    }

    fun addToSearchHistory(query: String) {
        if (query.isBlank()) return
        val current = _searchHistory.value.toMutableList()
        current.removeAll { it.equals(query, ignoreCase = true) }
        current.add(0, query)
        val limited = current.take(50)
        _searchHistory.value = limited
        saveSearchHistory(limited)
    }

    fun clearSearchHistory() {
        _searchHistory.value = emptyList()
        saveSearchHistory(emptyList())
    }

    private fun loadSearchHistory(): List<String> {
        return context.getSharedPreferences("besoplayer_prefs", Context.MODE_PRIVATE)
            .getString("search_history", null)?.split("|||")?.filter { it.isNotBlank() } ?: emptyList()
    }

    private fun saveSearchHistory(history: List<String>) {
        context.getSharedPreferences("besoplayer_prefs", Context.MODE_PRIVATE)
            .edit()
            .putString("search_history", history.joinToString("|||"))
            .apply()
    }

    private fun buildEnigmaM3uUrl(enigmaConfigUrl: String, account: M3UAccount?): String {
        if (enigmaConfigUrl.contains("enigma2.php")) return enigmaConfigUrl // déjà l'URL complète
        val uri = Uri.parse(enigmaConfigUrl)
        val host = uri.authority
        val user = account?.username
        val pass = account?.password
        
        val baseUrl = if (!user.isNullOrBlank() && !pass.isNullOrBlank()) {
            "http://$user:$pass@$host"
        } else {
            "http://$host"
        }
        
        return "$baseUrl/web/services.m3u"
    }

    private fun extractBaseUrl(m3uUrl: String): String? {
        return try {
            val url = java.net.URL(m3uUrl)
            "${url.protocol}://${url.host}${if (url.port != -1 && url.port != 80 && url.port != 443) ":${url.port}" else ""}"
        } catch (e: Exception) { null }
    }

    private fun updateAccountIndexTime(account: M3UAccount, type: String) {
        viewModelScope.launch {
            val updated = when(type) {
                "live" -> account.copy(lastIndexedLive = System.currentTimeMillis())
                "vod" -> account.copy(lastIndexedVod = System.currentTimeMillis())
                "series" -> account.copy(lastIndexedSeries = System.currentTimeMillis())
                else -> account
            }
            accountRepository.updateAccount(updated)

            // Mettre à jour _currentAccount si c'est celui qui est actif
            if (_currentAccount.value?.id == updated.id) {
                _currentAccount.value = updated
            }
        }
    }

    fun importM3UFromUri(uri: Uri) {
        viewModelScope.launch {
            _playerState.value = PlayerUIState.Loading("Importation...")
            _isWorkInProgress.value = true
            _workMessage.value = "Importation du fichier local..."
            try {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        val localFile = File(context.filesDir, "playlist_${System.currentTimeMillis()}.m3u")
                        FileOutputStream(localFile).use { output -> input.copyTo(output) }
                        val lines = localFile.bufferedReader().lineSequence()
                        val list = M3UParser.parse(lines)
                        withContext(Dispatchers.Main) { _playlist.value = list; _playerState.value = PlayerUIState.Idle }
                    } ?: throw Exception("Fichier inaccessible")
                }
            } catch (e: Exception) { 
                _playerState.value = PlayerUIState.Error("Erreur import") 
            } finally {
                updateWorkProgressState()
            }
        }
    }

    private suspend fun fetchSeriesFromNetwork(
        baseUrl: String, user: String, pass: String, id: String,
        account: M3UAccount, folder: PlaylistItem
    ): Result<List<PlaylistItem>> {
        val seriesRes = xtreamRepository.getSeries(baseUrl, user, pass, id)
        val finalSeriesRes = if (seriesRes.isSuccess && seriesRes.getOrNull()?.isEmpty() == true) {
            xtreamRepository.getSeries(baseUrl, user, pass, null).map { allSeries ->
                allSeries.filter { it.category_id?.toString()?.substringBefore(".0") == id }
            }
        } else seriesRes

        return finalSeriesRes.map { series ->
            series.filter { it.series_id != null }.map { s ->
                val sIdRaw = s.series_id.toString()
                val cleanSId = if (sIdRaw.endsWith(".0")) sIdRaw.substringBefore(".0") else sIdRaw
                val title = s.name ?: "Série"
                PlaylistItem(
                    id = "folder_series_info_$cleanSId",
                    title = title,
                    url = "folder://$cleanSId",
                    logo = s.cover,
                    group = folder.title,
                    tmdbId = s.tmdb_id?.toString()?.substringBefore(".0"),
                    seriesTitle = s.name,
                    isLocked = folder.isLocked || checkAdultKeywords(title, folder.title)
                )
            }
        }
    }

    private suspend fun updateEpgSnapshot() {
        val items = withContext(Dispatchers.Default) {
            // Uniquement ce qui est potentiellement visible ou dans la playlist active
            val base = if (_isInsideFolder.value) _currentFolderItems.value else _playlist.value
            base.filter { !it.id.startsWith("folder_") && !it.id.startsWith("radio_") }
                .distinctBy { it.id }
                .take(2000) // Augmentation de la limite pour les bouquets massifs
        }

        if (items.isEmpty()) {
            // Ne pas vider si on a déjà des données, on garde l'ancien snapshot
            return
        }

        val newEpgMap = mutableMapOf<String, com.example.besoplayer.data.model.EpgProgram>()

        withContext(Dispatchers.IO) {
            for (item in items) {
                val channelId = item.tvgId ?: item.title
                epgRepository.getCurrentProgram(channelId)?.let { program ->
                    newEpgMap[item.id] = program
                }
            }
        }
        _epgMap.value = newEpgMap
    }

    private suspend fun updateUpcomingEpg() {
        // Attendre explicitement que les éléments du dossier soient chargés si on est dans un dossier (jusqu'à 2 secondes max)
        var attempts = 0
        while (_isInsideFolder.value && _currentFolderItems.value.isEmpty() && attempts < 20) {
            kotlinx.coroutines.delay(100)
            attempts++
        }

        val account = _currentAccount.value
        val currentAccId = account?.id
        
        val baseItems = when {
            _isInsideFolder.value && _currentFolderItems.value.isNotEmpty() -> {
                val title = _currentFolderTitle.value
                if (!title.isNullOrBlank()) {
                    val matching = _currentFolderItems.value.filter { 
                        it.group.equals(title, ignoreCase = true) || it.group?.contains(title, ignoreCase = true) == true 
                    }
                    if (matching.isNotEmpty()) matching else _currentFolderItems.value
                } else {
                    _currentFolderItems.value
                }
            }
            _isInsideFolder.value && !_currentFolderTitle.value.isNullOrBlank() -> {
                _playlist.value.filter { 
                    it.group.equals(_currentFolderTitle.value, ignoreCase = true) ||
                    it.group?.contains(_currentFolderTitle.value, ignoreCase = true) == true
                }
            }
            else -> _playlist.value
        }
        val rawItems = if (baseItems.isNotEmpty()) baseItems else _allLiveItems.value

        val activeItems = if (currentAccId != null) {
            rawItems.filter { it.accountId == currentAccId || it.accountId == null || it.accountId == 0L }
        } else {
            rawItems
        }
            
        val fallbackItems = if (activeItems.isNotEmpty()) activeItems else rawItems
        val playing = _currentChannel.value

        var itemsToCheck = (if (playing != null) listOf(playing) else emptyList()) + 
                          fallbackItems + 
                          _allLiveItems.value
        
        itemsToCheck = itemsToCheck
            .filter { !it.id.startsWith("folder_") && !it.id.startsWith("radio_") }
            .distinctBy { it.id }
            .take(1000)

        if (itemsToCheck.isEmpty()) {
            if (_upcomingEpg.value.isEmpty()) {
                _upcomingEpg.value = emptyMap()
            }
            return
        }

        val calendar = java.util.Calendar.getInstance().apply {
            add(java.util.Calendar.DAY_OF_YEAR, -3)
            set(java.util.Calendar.HOUR_OF_DAY, 0)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        val weekStart = calendar.timeInMillis

        // Récupération groupée pour performance maximale
        val channelIds = itemsToCheck.map { it.tvgId ?: it.title }
        val epgData = withContext(Dispatchers.IO) {
            epgRepository.getProgramsForMultipleChannels(channelIds, weekStart)
        }

        val newUpcomingMap = mutableMapOf<PlaylistItem, List<com.example.besoplayer.data.model.EpgProgram>>()
        for (item in itemsToCheck) {
            val key = item.tvgId ?: item.title
            val programs = epgData[key] ?: epgData[item.title] ?: epgData[normalizeNameForEpg(item.title)] ?: emptyList()
            newUpcomingMap[item] = programs
        }

        if (newUpcomingMap.isNotEmpty()) {
            _upcomingEpg.value = newUpcomingMap
        }
    }

    private fun normalizeNameForEpg(name: String): String {
        var n = name.lowercase().trim()
        n = n.replace(Regex("""^\[.*?\]\s*"""), "")
        n = n.replace(Regex("""^[a-z]{2,3}\s*[:|\\-]\s*"""), "")
        n = n.replace(Regex("""\s+"""), "").replace(Regex("""[:\-|]"""), "")
        return n
    }

    private fun loadCurrentMediaToCast(session: CastSession, startPositionMs: Long? = null) {
        val channel = _currentChannel.value ?: return
        val finalUrl = lastResolvedUrl ?: channel.url

        if (finalUrl.startsWith("stalker://")) {
            Log.d("Cast", "Cannot cast unresolved stalker URL")
            return
        }

        // Déterminer la position de départ (soit celle passée, soit la position actuelle du player local)
        val position = startPositionMs ?: player.currentPosition

        val isLive = !isMovieItem(channel) && !isSeriesItem(channel)
        val streamType = if (isLive) MediaInfo.STREAM_TYPE_LIVE else MediaInfo.STREAM_TYPE_BUFFERED

        val uri = Uri.parse(finalUrl)
        val path = uri.path?.lowercase() ?: ""

        val contentType = when {
            path.endsWith(".m3u8") || finalUrl.contains(".m3u8") -> "application/vnd.apple.mpegurl"
            path.endsWith(".mpd") -> "application/dash+xml"
            path.endsWith(".mp4") -> "video/mp4"
            path.endsWith(".mkv") -> "video/x-matroska"
            path.endsWith(".ts") || finalUrl.contains(".ts") -> "video/mp2t"
            path.endsWith(".mp3") -> "audio/mpeg"
            else -> if (isLive) "application/vnd.apple.mpegurl" else "video/mp4"
        }

        Log.d("Cast", "Casting URL: $finalUrl with type $contentType at position $position")

        val metadata = MediaMetadata(if (isLive) MediaMetadata.MEDIA_TYPE_GENERIC else MediaMetadata.MEDIA_TYPE_MOVIE)
        metadata.putString(MediaMetadata.KEY_TITLE, channel.title)
        metadata.putString(MediaMetadata.KEY_SUBTITLE, channel.group ?: "")
        channel.logo?.let { metadata.addImage(WebImage(Uri.parse(it))) }

        val mediaInfo = MediaInfo.Builder(finalUrl)
            .setStreamType(streamType)
            .setContentType(contentType)
            .setMetadata(metadata)
            .build()

        val remoteMediaClient = session.remoteMediaClient

        if (isEpisode(channel) || isSeriesItem(channel)) {
            viewModelScope.launch(Dispatchers.IO) {
                val sameSeasonEpisodes = getSameSeasonEpisodes(channel)
                if (sameSeasonEpisodes.size > 1) {
                    val queueItems = sameSeasonEpisodes.mapIndexed { index, ep ->
                        val epUrl = ep.url
                        val epUri = Uri.parse(epUrl)
                        val epPath = epUri.path?.lowercase() ?: ""
                        val epContentType = when {
                            epPath.endsWith(".m3u8") || epUrl.contains(".m3u8") -> "application/vnd.apple.mpegurl"
                            epPath.endsWith(".mpd") -> "application/dash+xml"
                            epPath.endsWith(".mp4") -> "video/mp4"
                            epPath.endsWith(".mkv") -> "video/x-matroska"
                            epPath.endsWith(".ts") || epUrl.contains(".ts") -> "video/mp2t"
                            else -> "video/mp4"
                        }
                        val epMeta = MediaMetadata(MediaMetadata.MEDIA_TYPE_MOVIE).apply {
                            putString(MediaMetadata.KEY_TITLE, ep.title)
                            putString(MediaMetadata.KEY_SUBTITLE, ep.group ?: "")
                            ep.logo?.let { addImage(WebImage(Uri.parse(it))) }
                        }
                        val epMediaInfo = MediaInfo.Builder(epUrl)
                            .setStreamType(MediaInfo.STREAM_TYPE_BUFFERED)
                            .setContentType(epContentType)
                            .setMetadata(epMeta)
                            .build()

                        com.google.android.gms.cast.MediaQueueItem.Builder(epMediaInfo)
                            .setAutoplay(true)
                            .setPreloadTime(10.0)
                            .build()
                    }.toTypedArray()

                    withContext(Dispatchers.Main) {
                        remoteMediaClient?.queueLoad(
                            queueItems,
                            0,
                            com.google.android.gms.cast.MediaStatus.REPEAT_MODE_REPEAT_OFF,
                            position,
                            null
                        )
                    }
                } else {
                    withContext(Dispatchers.Main) {
                        remoteMediaClient?.load(MediaLoadRequestData.Builder()
                            .setMediaInfo(mediaInfo)
                            .setAutoplay(true)
                            .setCurrentTime(position)
                            .build())
                    }
                }
            }
        } else {
            remoteMediaClient?.load(MediaLoadRequestData.Builder()
                .setMediaInfo(mediaInfo)
                .setAutoplay(true)
                .setCurrentTime(position)
                .build())
        }

        // On arrête le player local si on cast
        player.stop()
    }

    fun stopCasting() {
        castContext?.sessionManager?.endCurrentSession(true)
        viewModelScope.launch {
            val tvToStop = besoLink.discoveredTvs.value.firstOrNull()
            if (tvToStop != null) {
                besoLink.sendRemoteCommand(tvToStop, "STOP")
            } else {
                val savedIp = settingsDataStore.lastTvIp.first()
                val savedPort = settingsDataStore.lastTvPort.first() ?: 8080
                if (!savedIp.isNullOrBlank()) {
                    besoLink.sendRemoteCommandToHost(savedIp, savedPort, "STOP")
                }
            }
        }
        _isCasting.value = false
    }

    fun dismissCastingOverlay() {
        _isCasting.value = false
    }

    fun startDiscovery() {
        besoLink.startDiscovery()
    }

    fun stopDiscovery() {
        besoLink.stopDiscovery()
    }

    fun saveLastTvInfo(ip: String, port: Int, name: String = "TV") {
        viewModelScope.launch(Dispatchers.IO) {
            val mac = com.example.besoplayer.util.DeviceUtils.getMacAddressFromIp(ip)
            settingsDataStore.saveLastTv(ip, port, name, mac)
            updateWidgetBroadcast()
        }
    }

    fun updateWidgetBroadcast() {
        try {
            val widgetIntent = Intent(android.appwidget.AppWidgetManager.ACTION_APPWIDGET_UPDATE).apply {
                val component = android.content.ComponentName(context, com.example.besoplayer.widget.RemoteWidgetProvider::class.java)
                val ids = android.appwidget.AppWidgetManager.getInstance(context).getAppWidgetIds(component)
                putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
            }
            context.sendBroadcast(widgetIntent)
        } catch (e: Exception) {
            Log.e("PlayerViewModel", "Error updating widget broadcast", e)
        }
    }

    fun castToBesoLink(tv: android.net.nsd.NsdServiceInfo, item: PlaylistItem) {
        viewModelScope.launch {
            _statusMessage.emit("🔗 Connexion à ${tv.serviceName}...")
            tv.host?.hostAddress?.let { ip ->
                saveLastTvInfo(ip, tv.port, tv.serviceName ?: "TV")
            }
            val currentPos = if (_currentChannel.value?.id == item.id) player.currentPosition else 0L
            val sameSeasonQueue = if (isEpisode(item) || isSeriesItem(item)) {
                getSameSeasonEpisodes(item)
            } else null

            besoLink.sendPlayCommand(tv, item, position = currentPos, queue = sameSeasonQueue)
            // On peut aussi arrêter le player local ici
            player.stop()
            _isCasting.value = true
        }
    }

    fun pullFromTv(targetTv: android.net.nsd.NsdServiceInfo? = null) {
        val state = _tvPlaybackState.value
        val item = state?.item ?: _currentChannel.value ?: return
        viewModelScope.launch {
            _statusMessage.emit("📥 Récupération de la lecture...")

            // Envoyer la commande STOP à la TV pour couper la lecture distante
            val tvToStop = targetTv ?: besoLink.discoveredTvs.value.firstOrNull()
            if (tvToStop != null) {
                besoLink.sendRemoteCommand(tvToStop, "STOP")
            } else {
                val savedIp = settingsDataStore.lastTvIp.first()
                val savedPort = settingsDataStore.lastTvPort.first() ?: 8080
                if (!savedIp.isNullOrBlank()) {
                    besoLink.sendRemoteCommandToHost(savedIp, savedPort, "STOP")
                }
            }

            // Desactiver le mode cast
            _isCasting.value = false
            castContext?.sessionManager?.endCurrentSession(true)

            // Réinitialiser le StateFlow d'état distant local
            _tvPlaybackState.value = null

            // Si on était dans la télécommande, on revient à l'écran principal pour afficher le lecteur
            if (_currentScreen.value == Screen.REMOTE_CONTROL) {
                _currentScreen.value = Screen.HOME
            }

            // On lance la lecture locale à la position reçue de la TV
            val pos = state?.position ?: 0L
            if (isMovieItem(item) || isSeriesItem(item)) {
                startPlayback(item, startPositionMs = pos)
            } else {
                startPlayback(item)
            }
        }
    }

    fun sendBackupToTv(tv: android.net.nsd.NsdServiceInfo) {
        val host = tv.host?.hostAddress ?: return
        saveLastTvInfo(host, tv.port, tv.serviceName ?: "TV")
        syncAllData(host, tv.port, tv.serviceName ?: "TV")
    }

    fun syncAllData(ip: String, port: Int, name: String = "TV") {
        saveLastTvInfo(ip, port, name)
        viewModelScope.launch(Dispatchers.IO) {
            try {
                _statusMessage.emit("Préparation de la synchronisation complète...")

                // Exporter tout
                val allAccounts = accountRepository.allAccounts.first()
                val json = backupRepository.createBackupJson(
                    selectedAccountIds = allAccounts.map { it.id }.toSet(),
                    includeEpg = true,
                    includeFavorites = true,
                    includeDns = true,
                    includeTrakt = true,
                    includeTmdb = true,
                    includeRadios = true,
                    includeProgress = true,
                    includeHistory = true
                )

                besoLink.sendBackupToIp(ip, port, json)
                _statusMessage.emit("Synchronisation envoyée avec succès ✅")
            } catch (e: Exception) {
                Log.e("PlayerViewModel", "Error syncAllData", e)
                _statusMessage.emit("Erreur synchronisation ❌")
            }
        }
    }

    fun sendSingleAccountToIp(account: M3UAccount, ip: String, port: Int = 8080, name: String = "TV") {
        saveLastTvInfo(ip, port, name)
        viewModelScope.launch(Dispatchers.IO) {
            try {
                _statusMessage.emit("Envoi du compte '${account.name}' vers la TV ($ip)...")
                val json = backupRepository.createSingleAccountBackupJson(account)
                besoLink.sendBackupToIp(ip, port, json)
                _statusMessage.emit("Compte '${account.name}' envoyé avec succès ✅")
            } catch (e: Exception) {
                Log.e("PlayerViewModel", "Error sending single account via BesoLink", e)
                val errorMsg = when {
                    e is java.net.ConnectException -> "Connexion refusée par la TV ❌"
                    e is java.net.SocketTimeoutException -> "Délai dépassé (TV introuvable) ❌"
                    else -> "Erreur: ${e.message}"
                }
                _statusMessage.emit(errorMsg)
            }
        }
    }

    fun scanQrCodeSendAccount(account: M3UAccount) {
        val scanner = GmsBarcodeScanning.getClient(context)
        scanner.startScan()
            .addOnSuccessListener { barcode ->
                val rawValue = barcode.rawValue ?: return@addOnSuccessListener
                if (rawValue.startsWith("besolink://sync")) {
                    val uri = Uri.parse(rawValue)
                    val ip = uri.getQueryParameter("ip")
                    val port = uri.getQueryParameter("port")?.toIntOrNull() ?: 8080
                    val name = uri.getQueryParameter("name") ?: "TV"
                    if (ip != null) {
                        saveLastTvInfo(ip, port, name)
                        sendSingleAccountToIp(account, ip, port, name)
                    } else {
                        viewModelScope.launch { _statusMessage.emit("❌ QR Code invalide : informations manquantes") }
                    }
                } else {
                    viewModelScope.launch { _statusMessage.emit("❌ QR Code non reconnu") }
                }
            }
            .addOnFailureListener { e ->
                viewModelScope.launch { _statusMessage.emit("❌ Échec du scan : " + MessageErreur.pour(e)) }
            }
    }

    fun scanQrCodeSync() {
        val scanner = GmsBarcodeScanning.getClient(context)
        scanner.startScan()
            .addOnSuccessListener { barcode ->
                val rawValue = barcode.rawValue ?: return@addOnSuccessListener
                if (rawValue.startsWith("besolink://sync")) {
                    val uri = Uri.parse(rawValue)
                    val ip = uri.getQueryParameter("ip")
                    val port = uri.getQueryParameter("port")?.toIntOrNull() ?: 8080
                    val name = uri.getQueryParameter("name") ?: "TV"
                    if (ip != null) {
                        saveLastTvInfo(ip, port, name)
                        syncAllData(ip, port, name)
                    } else {
                        viewModelScope.launch { _statusMessage.emit("❌ QR Code invalide") }
                    }
                } else {
                    viewModelScope.launch { _statusMessage.emit("❌ QR Code non reconnu") }
                }
            }
            .addOnFailureListener { e ->
                viewModelScope.launch { _statusMessage.emit("❌ Échec du scan : " + MessageErreur.pour(e)) }
            }
    }

    fun skipIntro() {
        val item = _currentChannel.value ?: return
        val seriesTitle = item.seriesTitle ?: parseSeriesName(item.title)
        val duration = _introDurations.value[seriesTitle] ?: 90000L // 90s fallback
        
        viewModelScope.launch(Dispatchers.Main) {
            player.seekTo(duration)
            _statusMessage.emit("⏩ Intro passée")
            _showSkipIntro.value = false
        }
    }

    fun setIntroDurationForCurrentSeries() {
        val item = _currentChannel.value ?: return
        val seriesTitle = item.seriesTitle ?: parseSeriesName(item.title)
        val currentPos = player.currentPosition
        
        if (currentPos < 10000L) return // Trop court pour être une intro
        
        viewModelScope.launch(Dispatchers.IO) {
            val newMap = _introDurations.value.toMutableMap()
            newMap[seriesTitle] = currentPos
            _introDurations.value = newMap
            
            val json = gson.toJson(newMap)
            settingsDataStore.setSeriesIntroDurations(json)
            _statusMessage.emit("💾 Fin d'intro enregistrée pour $seriesTitle")
        }
    }

    fun setAutoSkipIntros(enabled: Boolean) {
        viewModelScope.launch {
            settingsDataStore.setAutoSkipIntros(enabled)
        }
    }

    fun setAutoPlayNext(enabled: Boolean) {
        viewModelScope.launch {
            settingsDataStore.setAutoPlayNext(enabled)
        }
    }

    fun setConsecutiveEpisodesCountLimit(count: Int) {
        viewModelScope.launch {
            settingsDataStore.setConsecutiveEpisodesCount(count)
        }
    }

    fun resetConsecutiveEpisodesCounter() {
        currentConsecutiveEpisodesWatched = 0
    }

    private fun handleBesoLinkCommand(command: com.example.besoplayer.service.BesoLinkManager.BesoLinkCommand) {
        viewModelScope.launch {
            when (command) {
                is com.example.besoplayer.service.BesoLinkManager.BesoLinkCommand.Play -> {
                    _statusMessage.emit("🔗 Lecture reçue via BesoLink : ${command.item.title}")
                    if (!command.queue.isNullOrEmpty()) {
                        _playbackPlaylist.value = command.queue
                    }
                    playMediaDirectlyWithPosition(command.item, command.position)
                }
                is com.example.besoplayer.service.BesoLinkManager.BesoLinkCommand.Backup -> {
                    _pendingBackupData.value = command.data
                }
                is com.example.besoplayer.service.BesoLinkManager.BesoLinkCommand.Remote -> {
                    // Handled by MainActivity for key injection
                }
                is com.example.besoplayer.service.BesoLinkManager.BesoLinkCommand.Seek -> {
                    player.seekTo(command.position)
                }
                is com.example.besoplayer.service.BesoLinkManager.BesoLinkCommand.State -> {
                    _tvPlaybackState.value = command
                    if (!com.example.besoplayer.util.DeviceUtils.isTv(context)) {
                        val titleToSave = command.title ?: command.item?.title
                        viewModelScope.launch {
                            settingsDataStore.savePlaybackState(
                                title = titleToSave,
                                position = command.position,
                                duration = command.duration
                            )
                        }
                        com.example.besoplayer.widget.RemoteWidgetProvider.updateWidgetsNow(
                            context = context,
                            title = titleToSave,
                            positionMs = command.position,
                            durationMs = command.duration,
                            isPlaying = command.isPlaying
                        )
                    }
                }
                is com.example.besoplayer.service.BesoLinkManager.BesoLinkCommand.GetState -> {
                    if (com.example.besoplayer.util.DeviceUtils.isTv(context)) {
                        try {
                            val localMac = com.example.besoplayer.util.DeviceUtils.getLocalMacAddress()
                            val ch = _currentChannel.value
                            val currentTitle = if (ch != null && !ch.title.isNullOrBlank()) {
                                ch.title
                            } else if (ch != null) {
                                getFormattedTitleForItem(ch)
                            } else {
                                player.currentMediaItem?.mediaMetadata?.title?.toString()
                                    ?: player.currentMediaItem?.localConfiguration?.uri?.lastPathSegment
                            }
                            val currentItem = ch ?: player.currentMediaItem?.let { mediaItem ->
                                PlaylistItem(
                                    title = currentTitle ?: "Flux TV",
                                    url = mediaItem.localConfiguration?.uri?.toString() ?: "",
                                    id = if (mediaItem.mediaId.isNotBlank()) mediaItem.mediaId else (mediaItem.localConfiguration?.uri?.toString() ?: "tv_stream")
                                )
                            }
                            
                            val cleanItem = currentItem?.copy(plot = null, cast = null, director = null)
                            
                            besoLink.sendPlaybackState(
                                position = player.currentPosition,
                                duration = player.duration,
                                isPlaying = player.isPlaying,
                                title = currentTitle,
                                item = cleanItem,
                                mac = localMac
                            )
                        } catch (e: Exception) {
                            android.util.Log.e("BesoLink", "Error sending state on GetState", e)
                        }
                    }
                }
                is com.example.besoplayer.service.BesoLinkManager.BesoLinkCommand.Text -> {
                    // Handled by MainActivity
                }
                is com.example.besoplayer.service.BesoLinkManager.BesoLinkCommand.KeyboardState -> {
                    // Handled by MainActivity/RemoteControl
                }
            }
        }
    }

    fun scanQrCode() {
        val scanner = GmsBarcodeScanning.getClient(context)
        scanner.startScan()
            .addOnSuccessListener { barcode ->
                val rawValue = barcode.rawValue ?: return@addOnSuccessListener
                if (rawValue.startsWith("besolink://sync")) {
                    val uri = Uri.parse(rawValue)
                    val ip = uri.getQueryParameter("ip")
                    val port = uri.getQueryParameter("port")?.toIntOrNull() ?: 8080
                    if (ip != null) {
                        syncAllData(ip, port)
                    } else {
                        viewModelScope.launch { _statusMessage.emit("❌ QR Code invalide : informations manquantes") }
                    }
                } else {
                    viewModelScope.launch { _statusMessage.emit("❌ QR Code non reconnu") }
                }
            }
            .addOnFailureListener { e ->
                viewModelScope.launch { _statusMessage.emit("❌ Échec du scan : " + MessageErreur.pour(e)) }
            }
    }

    private fun fetchTrendingItems() {
        Log.d("TMDB_DEBUG", "fetchTrendingItems: Démarrage de la récupération...")
        viewModelScope.launch {
            tmdbRepository.getTrendingMovies().onSuccess {
                Log.d("TMDB_DEBUG", "Films tendances récupérés : ${it.size} items")
                _trendingMovies.value = it
                enrichAllCachedItems()
            }.onFailure { e ->
                Log.e("TMDB_DEBUG", "Erreur lors de la récupération des films tendances", e)
                _statusMessage.emit("⚠️ TMDB (films) : " + MessageErreur.pour(e))
            }

            tmdbRepository.getTrendingSeries().onSuccess {
                Log.d("TMDB_DEBUG", "Séries tendances récupérées : ${it.size} items")
                _trendingSeries.value = it
                enrichAllCachedItems()
            }.onFailure { e ->
                Log.e("TMDB_DEBUG", "Erreur lors de la récupération des séries tendances", e)
                _statusMessage.emit("⚠️ TMDB (séries) : " + MessageErreur.pour(e))
            }
        }
    }

    private suspend fun getCatchupUrl(item: PlaylistItem, program: com.example.besoplayer.data.model.EpgProgram): String? {
        val account = getAccountForItem(item) ?: _currentAccount.value ?: return null
        val (effUser, effPass) = getEffectiveCredentials(account)
        val username = effUser ?: ""
        val password = effPass ?: ""

        if (item.url.startsWith("stalker://")) {
            val parts = item.url.removePrefix("stalker://").split("|")
            val baseUrl = parts[0]
            val mac = parts[1]
            val cmd = parts[2]
            val rawId = parts[3]
            val startSec = program.startTime / 1000
            val durationSec = (program.endTime - program.startTime) / 1000
            
            // Format: stalker://baseUrl|mac|cmd|rawId|archive|startSec|durationSec
            return "stalker://$baseUrl|$mac|$cmd|$rawId|archive|$startSec|$durationSec"
        }

        // Case 1: M3U with catchupSource
        if (!item.catchupSource.isNullOrBlank()) {
            val startSec = program.startTime / 1000
            val endSec = program.endTime / 1000
            val durationSec = (program.endTime - program.startTime) / 1000
            val nowSec = System.currentTimeMillis() / 1000
            val offsetSec = nowSec - startSec

            var resolved = item.catchupSource
                .replace("\${start}", startSec.toString())
                .replace("{utc}", startSec.toString())
                .replace("\${end}", endSec.toString())
                .replace("{utcend}", endSec.toString())
                .replace("\${duration}", durationSec.toString())
                .replace("{duration}", durationSec.toString())
                .replace("\${offset}", offsetSec.toString())
                .replace("{offset}", offsetSec.toString())
                .replace("\${timestamp}", nowSec.toString())
                .replace("\${now}", nowSec.toString())

            val cal = java.util.Calendar.getInstance().apply { timeInMillis = program.startTime }
            val year = cal.get(java.util.Calendar.YEAR).toString()
            val month = String.format("%02d", cal.get(java.util.Calendar.MONTH) + 1)
            val day = String.format("%02d", cal.get(java.util.Calendar.DAY_OF_MONTH))
            val hour = String.format("%02d", cal.get(java.util.Calendar.HOUR_OF_DAY))
            val minute = String.format("%02d", cal.get(java.util.Calendar.MINUTE))
            val second = String.format("%02d", cal.get(java.util.Calendar.SECOND))

            resolved = resolved
                .replace("{Y}", year)
                .replace("{m}", month)
                .replace("{d}", day)
                .replace("{H}", hour)
                .replace("{M}", minute)
                .replace("{S}", second)

            resolved = resolved.replace("\${username}", username)
            resolved = resolved.replace("\${password}", password)
            
            val streamId = extractQueryParam(item.url, "stream_id") 
            ?: extractQueryParam(item.url, "id") 
            ?: item.url.substringAfterLast("/").substringBefore(".").takeIf { it.toIntOrNull() != null } 
            ?: "0"
            resolved = resolved.replace("\${id}", streamId).replace("{id}", streamId)

            return if (resolved.startsWith("?")) {
                item.url + resolved
            } else {
                resolved
            }
        }

        // Case 2: Xtream Codes account (and no specific catchupSource)
        if (account.getAccountType() == AccountType.XTREAM) {
            val baseUrl = extractBaseUrl(account.url) ?: ""
            val streamId = extractQueryParam(item.url, "stream_id") 
            ?: extractQueryParam(item.url, "id") 
            ?: item.url.substringAfterLast("/").substringBefore(".").takeIf { it.toIntOrNull() != null } 
            ?: "0"
            val durationMin = (program.endTime - program.startTime) / 60000
            
            val dateFormat = java.text.SimpleDateFormat("yyyy-MM-dd:HH-mm", java.util.Locale.US)
            dateFormat.timeZone = java.util.TimeZone.getTimeZone("UTC") // UTC time for Xtream servers
            val startTimeStr = dateFormat.format(java.util.Date(program.startTime))
            
            return "${baseUrl.removeSuffix("/")}/timeshift/$username/$password/$durationMin/$startTimeStr/$streamId.ts"
        }

        // Case 3: Standard M3U fallback
        val type = account.getAccountType()
        if ((type == AccountType.M3U || type == AccountType.ENIGMA) && item.url.contains("username=") && item.url.contains("password=")) {
            val u = extractQueryParam(item.url, "username") ?: extractQueryParam(account.url, "username") ?: ""
            val p = extractQueryParam(item.url, "password") ?: extractQueryParam(account.url, "password") ?: ""
            val baseUrl = extractBaseUrl(item.url) ?: extractBaseUrl(account.url) ?: ""
            val streamId = extractQueryParam(item.url, "stream_id") 
            ?: extractQueryParam(item.url, "id") 
            ?: item.url.substringAfterLast("/").substringBefore(".").takeIf { it.toIntOrNull() != null } 
            ?: "0"
            val durationMin = (program.endTime - program.startTime) / 60000
            
            val dateFormat = java.text.SimpleDateFormat("yyyy-MM-dd:HH-mm", java.util.Locale.US)
            dateFormat.timeZone = java.util.TimeZone.getDefault()
            val startTimeStr = dateFormat.format(java.util.Date(program.startTime))
            
            return "${baseUrl.removeSuffix("/")}/timeshift/$u/$p/$durationMin/$startTimeStr/$streamId.ts"
        }

        return null
    }

    private fun extractQueryParam(url: String, param: String): String? {
        return try {
            val uri = android.net.Uri.parse(url)
            uri.getQueryParameter(param)
        } catch (e: Exception) { null }
    }

    fun clearMemoryCaches() {
        cacheLive.clear()
        cacheFolders.clear()
        cacheFolderContent.clear()
        _mediaDetailCache.clear()
        cacheAllLivePerAccount.clear()
        cacheAllVodPerAccount.clear()
        cacheAllSeriesPerAccount.clear()
        _playlist.value = emptyList()
        _currentFolderItems.value = emptyList()
        _allLiveItems.value = emptyList()
        _allVodItems.value = emptyList()
        _allSeriesItems.value = emptyList()
        System.gc() // Suggérer au système de libérer la mémoire
        Log.d("PlayerViewModel", "Memory caches cleared due to system request")
    }

    override fun onCleared() {
        super.onCleared()
        clearMemoryCaches()
        castContext?.sessionManager?.removeSessionManagerListener(sessionManagerListener, CastSession::class.java)
        try {
            context.unregisterReceiver(downloadReceiver)
        } catch (e: Exception) {}
    }

    fun clearPendingFocus() {
        _pendingFocusId.value = null
    }
}

data class MediaDetail(
    val item: PlaylistItem,
    val plot: String? = null,
    val rating: String? = null,
    val genre: String? = null,
    val cast: String? = null,
    val director: String? = null,
    val releaseDate: String? = null,
    val seasons: List<PlaylistItem> = emptyList(),
    val episodes: Map<String, List<PlaylistItem>> = emptyMap(), // Season ID -> Episodes
    val isSeasonsLoading: Boolean = false
)

data class PlayerAppInfo(
    val name: String,
    val packageName: String,
    val icon: android.graphics.drawable.Drawable? = null
)

val LocalPlayerViewModel = androidx.compose.runtime.staticCompositionLocalOf<PlayerViewModel?> { null }
