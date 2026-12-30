package be.sebo.besoplayer.viewmodel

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
import be.sebo.besoplayer.data.model.AccountType
import be.sebo.besoplayer.data.model.M3UAccount
import be.sebo.besoplayer.data.model.PlaylistItem
import be.sebo.besoplayer.data.model.RadioItem
import be.sebo.besoplayer.data.parser.M3UParser
import be.sebo.besoplayer.data.repository.M3UAccountRepository
import be.sebo.besoplayer.data.repository.RadioRepository
import be.sebo.besoplayer.data.repository.StalkerRepository
import be.sebo.besoplayer.data.repository.XtreamRepository
import be.sebo.besoplayer.data.repository.EpgRepository
import be.sebo.besoplayer.data.remote.XtreamEpisode
import be.sebo.besoplayer.service.PlaybackService
import be.sebo.besoplayer.data.trakt.TraktMovie
import be.sebo.besoplayer.data.trakt.TraktShow
import be.sebo.besoplayer.data.trakt.TraktEpisode
import be.sebo.besoplayer.data.trakt.TraktIds
import be.sebo.besoplayer.data.trakt.TraktRepository
import be.sebo.besoplayer.data.trakt.TraktAuthManager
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
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.sync.withLock
import androidx.media3.datasource.HttpDataSource
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.GzipSource
import okio.buffer
import okio.sink
import java.io.File
import java.io.FileOutputStream
import be.sebo.besoplayer.util.DeviceUtils
import be.sebo.besoplayer.util.CacheManager
import be.sebo.besoplayer.util.CrashJournal
import be.sebo.besoplayer.util.Identifiants
import be.sebo.besoplayer.util.MessageErreur
import be.sebo.besoplayer.util.TitresMedia
import be.sebo.besoplayer.util.PositionDepart
import be.sebo.besoplayer.util.RetourEnPause
import be.sebo.besoplayer.util.GuideProgrammes
import be.sebo.besoplayer.util.NomChaine
import be.sebo.besoplayer.util.Rattrapage
import be.sebo.besoplayer.util.FicheEnigma
import be.sebo.besoplayer.util.RechercheTmdb
import be.sebo.besoplayer.util.FileSaison
import be.sebo.besoplayer.util.FenetresLecture
import be.sebo.besoplayer.util.RechercheComptes
import be.sebo.besoplayer.util.ProgrammeEnCours
import be.sebo.besoplayer.util.RappelsEmissions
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
    val accountId: Long? = null,
    // Gardés à l'épinglage (07/12/2026, sebo1982 : « il enregistrera l'id tmdb ce qui lui permettra d'avoir l'image et
    // le synopsis ») : la carte et la bulle de l'accueil s'affichent sans rien chercher. Toujours en dernier et null par
    // défaut : Gson n'écrit pas les null, le texte enregistré d'un dossier épinglé avant ne change donc pas.
    val tmdbId: String? = null,
    val affiche: String? = null,
    val resume: String? = null,
    val date: String? = null,
    val note: Double? = null,
    // Un film épinglé (pas un dossier) : le film lui-même, pour ouvrir sa fiche depuis l'accueil
    val element: PlaylistItem? = null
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
    val epgPrograms: List<be.sebo.besoplayer.data.model.EpgProgram> = emptyList(),
    val isLoading: Boolean = false,
    // Acteurs et réalisateurs (10/12/2026, util/RechercheActeur) : l'onglet « Acteurs », et la carte « Avec … » en tête
    val personnes: List<be.sebo.besoplayer.util.RechercheActeur.Personne> = emptyList(),
    val personneEnTete: be.sebo.besoplayer.util.RechercheActeur.Personne? = null
) {
    val isEmpty: Boolean get() = channels.isEmpty() && movies.isEmpty() && series.isEmpty() && epgPrograms.isEmpty() && personnes.isEmpty()
    val totalCount: Int get() = channels.size + movies.size + series.size + epgPrograms.size + personnes.size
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
    private val enigmaRepository: be.sebo.besoplayer.data.repository.EnigmaRepository,
    private val epgRepository: EpgRepository,
    private val traktRepository: TraktRepository,
    private val traktAuth: TraktAuthManager,
    private val dnsManager: be.sebo.besoplayer.data.network.DnsManager,
    private val dnsSettings: be.sebo.besoplayer.data.network.DnsSettingsManager,
    private val tmdbRepository: be.sebo.besoplayer.data.repository.TmdbRepository,
    private val tmdbSettings: be.sebo.besoplayer.data.tmdb.TmdbSettingsManager,
    private val progressDao: be.sebo.besoplayer.data.local.PlaybackProgressDao,
    private val cacheManager: CacheManager,
    val settingsDataStore: be.sebo.besoplayer.data.preferences.SettingsDataStore,
    val besoLink: be.sebo.besoplayer.service.BesoLinkManager,
    private val backupRepository: be.sebo.besoplayer.data.repository.BackupRepository,
    private val playlistSearchRepository: be.sebo.besoplayer.data.repository.PlaylistSearchRepository,
    private val traktVuEnvoi: be.sebo.besoplayer.data.trakt.TraktVuEnvoi,
    private val miseAJour: be.sebo.besoplayer.service.MiseAJourManager
) : ViewModel() {

    private val gson = Gson()
    private val isTvDevice = DeviceUtils.isTv(context)

    // Listes refusées par un serveur (util/EchecsListes, 07/12/2026) : nouvel essai 24 h après un refus, compte en
    // erreur après 2 refus de suite. Noté dans un fichier de réglages à part, lu par chaque écran qui l'écoute (l'écran
    // Comptes peut avoir son propre exemplaire de ce ViewModel).
    private val prefsEchecs = context.getSharedPreferences(be.sebo.besoplayer.util.EchecsListes.FICHIER, Context.MODE_PRIVATE)

    /** Comptes en erreur (listes refusées 2 fois de suite, raison, depuis quand), pour l'écran Comptes. */
    val listesEnErreur: StateFlow<Map<Long, be.sebo.besoplayer.util.EchecsListes.Erreur>> = callbackFlow {
        fun lire(): Map<Long, be.sebo.besoplayer.util.EchecsListes.Erreur> =
            be.sebo.besoplayer.util.EchecsListes.erreursDetaillees(prefsEchecs.all.mapValues { it.value as? String })
        val ecoute = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> trySend(lire()) }
        trySend(lire())
        prefsEchecs.registerOnSharedPreferenceChangeListener(ecoute)
        awaitClose { prefsEchecs.unregisterOnSharedPreferenceChangeListener(ecoute) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    // Pool de connexions et dispatcher partagés pour éviter les fuites de threads et de sockets OkHttp lors des changements de chaînes
    private val playerConnectionPool = okhttp3.ConnectionPool(8, 5, java.util.concurrent.TimeUnit.MINUTES)
    private val playerDispatcher = okhttp3.Dispatcher().apply {
        maxRequests = 16
        maxRequestsPerHost = 8
    }

    private val _isCasting = MutableStateFlow(false)
    val isCasting: StateFlow<Boolean> = _isCasting.asStateFlow()

    // Travaux en cours (carte en bas à droite) : chaque travail prend un jeton et le rend dans un finally.
    // Avant le 21/11/2026, une seule case de message, vidée seulement quand plus rien ne tournait (TravauxEnCours).
    private val travaux = be.sebo.besoplayer.util.TravauxEnCours()
    val workMessage: StateFlow<String?> = travaux.message
    val isWorkInProgress: StateFlow<Boolean> = travaux.actif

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
            // Chromecast : l'écran d'envoi montre la vidéo du téléphone, plus celle d'un envoi BesoLink d'avant
            oublierEnvoiTele()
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

    // Messages « en cours » (« ... ») partis par _statusMessage, par écran ; lus et écrits par leur seule écoute
    private var messagesEnCoursEmis: Map<Screen, String> = emptyMap()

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
    // Clé personnelle (saisie dans les réglages) et clé intégrée à BesoPlayer : seule la personnelle se montre.
    val traktHasCustomKey = traktAuth.hasCustomCredentials
    val traktHasBuiltInKey: Boolean get() = traktAuth.aCleIntegree
    val traktClientIdHint: Flow<String?> = traktAuth.customClientId.map { it?.takeLast(4) }
    private val traktClientIdCache = traktAuth.clientId.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val traktAuthUrl: String get() = traktAuth.getAuthUrl(traktClientIdCache.value ?: "")

    private val _traktDeviceCode = MutableStateFlow<be.sebo.besoplayer.data.trakt.TraktDeviceCodeResponse?>(null)
    val traktDeviceCode: StateFlow<be.sebo.besoplayer.data.trakt.TraktDeviceCodeResponse?> = _traktDeviceCode.asStateFlow()

    // Image du code Trakt, fabriquée sur l'appareil (CodeQr) : le code d'activation ne part plus à un service en ligne.
    private val _traktQrCode = MutableStateFlow<android.graphics.Bitmap?>(null)
    val traktQrCode: StateFlow<android.graphics.Bitmap?> = _traktQrCode.asStateFlow()

    // Texte de la télécommande pour le champ sélectionné. S'il en arrive plusieurs d'affilée, le plus récent l'emporte
    // (chacun contient tout le champ du téléphone) ; avant, le plus récent était perdu si la place était prise.
    private val _remoteText = MutableSharedFlow<String>(extraBufferCapacity = 1, onBufferOverflow = kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST)
    val remoteText = _remoteText.asSharedFlow()

    private val _currentInputText = MutableStateFlow("")
    val currentInputText = _currentInputText.asStateFlow()

    val syncQrCode = besoLink.syncQrCode
    val isBesoLinkServerActive = besoLink.isServerActive

    private val _tvPlaybackState = MutableStateFlow<be.sebo.besoplayer.service.BesoLinkManager.BesoLinkCommand.State?>(null)
    val tvPlaybackState = _tvPlaybackState.asStateFlow()

    // Téléphone, écran « Lecture sur votre TV » après un envoi BesoLink (22/11/2026) : il suit ce que la télé dit
    // lire, et se ferme quand elle ne lit plus rien (voir util/EcranEnvoi). Heures sur l'horloge monotone.
    private var envoiTele: PlaylistItem? = null
    private var envoiTeleCible: android.net.nsd.NsdServiceInfo? = null
    private var envoiTeleA = 0L
    private var etatTeleRecuA = 0L
    private var revoirEnvoiJob: kotlinx.coroutines.Job? = null
    private val _titreEnvoi = MutableStateFlow<String?>(null)
    /** Titre de l'écran d'envoi : ce que la télé dit lire, sinon la vidéo envoyée ; nul hors envoi BesoLink. */
    val titreEnvoi: StateFlow<String?> = _titreEnvoi.asStateFlow()

    private val _pendingBackupData = MutableStateFlow<String?>(null)
    val pendingBackupData: StateFlow<String?> = _pendingBackupData.asStateFlow()

    // Nom de l'appareil appairé qui a envoyé la sauvegarde en attente (24/11/2026)
    private val _pendingBackupFrom = MutableStateFlow<String?>(null)
    val pendingBackupFrom: StateFlow<String?> = _pendingBackupFrom.asStateFlow()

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
            _pendingBackupFrom.value = null
        }
    }

    fun cancelImport() {
        _pendingBackupData.value = null
        _pendingBackupFrom.value = null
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

                _traktQrCode.value = kotlinx.coroutines.withContext(Dispatchers.Default) {
                    be.sebo.besoplayer.util.CodeQr.image(fullUrl)
                }
                Log.d("TraktAuth", "Full Verification URL: $fullUrl")

                // Démarrer le polling
                pollTraktDeviceToken(response)
            } else {
                _statusMessage.emit("Erreur lors de la génération du code ❌")
            }
        }
    }

    private fun pollTraktDeviceToken(deviceCodeRes: be.sebo.besoplayer.data.trakt.TraktDeviceCodeResponse) {
        viewModelScope.launch {
            val interval = (deviceCodeRes.interval.toLong() * 1000).coerceAtLeast(5000L)
            val expiresAt = System.currentTimeMillis() + (deviceCodeRes.expiresIn * 1000)

            while (System.currentTimeMillis() < expiresAt && _traktDeviceCode.value?.deviceCode == deviceCodeRes.deviceCode) {
                kotlinx.coroutines.delay(interval)
                val tokenRes = traktRepository.getDeviceToken(deviceCodeRes.deviceCode)
                if (tokenRes != null) {
                    // Avec son échéance (24/11/2026) : l'accès Trakt ne vaut que 7 jours et se renouvelle seul.
                    traktRepository.enregistrerConnexion(tokenRes)
                    _traktDeviceCode.value = null
                    _traktQrCode.value = null
                    _statusMessage.emit("Trakt.tv : Connecté ✅")
                    break
                }
            }
            // Code expiré sans validation (23/11/2026) : on l'efface. La fenêtre du code QR peut être fermée
            // pendant l'attente puis rouverte depuis les réglages ; sans cela, elle rouvrirait un code mort.
            if (_traktDeviceCode.value?.deviceCode == deviceCodeRes.deviceCode) {
                _traktDeviceCode.value = null
                _traktQrCode.value = null
                _statusMessage.emit("Code Trakt expiré : relancez la connexion rapide")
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

    // Clé active (personnelle, sinon intégrée) pour les appels et l'accueil ; seule la personnelle s'affiche.
    val tmdbApiKey = tmdbSettings.apiKey
    val tmdbCustomKey = tmdbSettings.customApiKey
    val tmdbHasBuiltInKey: Boolean get() = tmdbSettings.aCleIntegree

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
            if (tmdbSettings.aCleIntegree) {
                // BesoPlayer reprend sa clé : les tendances se rechargent avec elle.
                _statusMessage.emit("Clé personnelle supprimée : BesoPlayer reprend sa clé TMDB")
                tmdbRepository.getTrendingMovies().onSuccess {
                    _trendingMovies.value = it
                    enrichAllCachedItems()
                }
                tmdbRepository.getTrendingSeries().onSuccess {
                    _trendingSeries.value = it
                    enrichAllCachedItems()
                }
            } else {
                _trendingMovies.value = emptyList()
                _trendingSeries.value = emptyList()
                _statusMessage.emit("Clé TMDB supprimée")
            }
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
            _traktQrCode.value = null
            traktAuth.clearClientCredentials()
            _statusMessage.emit(if (traktAuth.aCleIntegree) "Clé personnelle supprimée : BesoPlayer reprend sa clé Trakt" else "Clé Trakt supprimée")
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
            settingsDataStore.setMenuPosition(be.sebo.besoplayer.data.preferences.MenuPosition.valueOf(position.name))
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
            val travail = travaux.commencer("Restauration des données en cours...")
            try {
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
                            if (info.progressionsReprises > 0) details.add("${info.progressionsReprises} progression(s) reprise(s)")
                        }

                        if (details.isNotEmpty()) {
                            append(" : ")
                            append(details.joinToString(", "))
                        } else {
                            append(" (Aucune nouvelle donnée)")
                        }
                        // 24/11/2026 : une rubrique en échec ne bloque plus les autres, mais elle se dit.
                        if (info != null && info.nonRepris.isNotEmpty()) {
                            append(". Non repris : ")
                            append(info.nonRepris.joinToString(", "))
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
                travaux.terminer(travail)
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
            val travail = travaux.commencer("Réinitialisation de l'application...")
            try {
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
                travaux.terminer(travail)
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
            val newSource = be.sebo.besoplayer.data.model.EpgSource(name = name, url = trimmedUrl)
            // On tente un premier rafraîchissement
            forceRefreshEpg(newSource)
        }
    }

    fun deleteEpgSource(source: be.sebo.besoplayer.data.model.EpgSource) {
        viewModelScope.launch { epgRepository.deleteSource(source) }
    }

    fun updateEpgSource(source: be.sebo.besoplayer.data.model.EpgSource) {
        viewModelScope.launch { epgRepository.updateSource(source) }
    }

    fun forceRefreshEpg(source: be.sebo.besoplayer.data.model.EpgSource) {
        viewModelScope.launch {
            val travail = travaux.commencer("Mise à jour EPG : ${source.name}...")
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
                travaux.terminer(travail)
            }
        }
    }

    fun forceRefreshEpgGuide() {
        viewModelScope.launch {
            val travail = travaux.commencer("Mise à jour du Guide EPG...")
            try {
                epgRepository.refreshAllEnabledSources(force = true)
                updateEpgSnapshot()
                updateUpcomingEpg()
                _statusMessage.emit("Guide EPG mis à jour ✅")
            } catch (e: Exception) {
                _statusMessage.emit("Erreur EPG : " + MessageErreur.pour(e) + " ❌")
            } finally {
                travaux.terminer(travail)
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

    // Télé : menus ouverts par la touche retour par-dessus un film ou un épisode en pause (RetourEnPause,
    // 22/11/2026). Déclarés AVANT init : l'écoute du lecteur (onPlayWhenReadyChanged), posée dans init, les lit.
    private val _menusSurVideoEnPause = MutableStateFlow(false)
    val menusSurVideoEnPause: StateFlow<Boolean> = _menusSurVideoEnPause.asStateFlow()
    /** Fiche d'où venait la vidéo en pause : rendue à l'arrêt même si elle a été refermée pendant la navigation. */
    private var ficheVideoEnPause: PlaylistItem? = null

    fun isTvChannel(item: PlaylistItem): Boolean = TitresMedia.isTvChannel(item)

    val userProfiles: StateFlow<List<be.sebo.besoplayer.data.model.UserProfile>> = settingsDataStore.userProfiles
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), listOf(be.sebo.besoplayer.data.model.UserProfile.DEFAULT_USER))

    val activeProfileId: StateFlow<String> = settingsDataStore.activeProfileId
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), be.sebo.besoplayer.data.model.UserProfile.DEFAULT_USER.id)

    val activeProfile: StateFlow<be.sebo.besoplayer.data.model.UserProfile> = combine(userProfiles, activeProfileId) { profiles, id ->
        profiles.find { it.id == id } ?: profiles.firstOrNull() ?: be.sebo.besoplayer.data.model.UserProfile.DEFAULT_USER
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), be.sebo.besoplayer.data.model.UserProfile.DEFAULT_USER)

    val askProfileOnStartup: StateFlow<Boolean> = settingsDataStore.askProfileOnStartup
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    fun setAskProfileOnStartup(ask: Boolean) {
        viewModelScope.launch {
            settingsDataStore.setAskProfileOnStartup(ask)
        }
    }

    fun switchProfile(profileId: String) {
        viewModelScope.launch {
            settingsDataStore.setActiveProfileId(profileId)
            _favorites.value = loadFavorites(profileId)
            _history.value = loadHistory(profileId)
        }
    }

    fun addProfile(name: String, iconName: String = "Person", colorHex: String = "#3F51B5") {
        viewModelScope.launch {
            val currentProfiles = userProfiles.value.toMutableList()
            val newProfile = be.sebo.besoplayer.data.model.UserProfile(
                id = "profile_" + System.currentTimeMillis(),
                name = name.ifBlank { "Profil ${currentProfiles.size + 1}" },
                iconName = iconName,
                avatarColorHex = colorHex
            )
            currentProfiles.add(newProfile)
            settingsDataStore.saveUserProfiles(currentProfiles)
            switchProfile(newProfile.id)
        }
    }

    fun renameProfile(profileId: String, newName: String, iconName: String? = null, colorHex: String? = null) {
        viewModelScope.launch {
            val updated = userProfiles.value.map { profile ->
                if (profile.id == profileId) {
                    profile.copy(
                        name = newName.ifBlank { profile.name },
                        iconName = iconName ?: profile.iconName,
                        avatarColorHex = colorHex ?: profile.avatarColorHex
                    )
                } else profile
            }
            settingsDataStore.saveUserProfiles(updated)
        }
    }

    fun deleteProfile(profileId: String) {
        if (profileId == be.sebo.besoplayer.data.model.UserProfile.DEFAULT_USER.id) return
        viewModelScope.launch {
            val current = userProfiles.value.filterNot { it.id == profileId }
            settingsDataStore.saveUserProfiles(current)
            if (activeProfileId.value == profileId) {
                switchProfile(be.sebo.besoplayer.data.model.UserProfile.DEFAULT_USER.id)
            }
        }
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val playbackProgressMap: StateFlow<Map<String, be.sebo.besoplayer.data.model.PlaybackProgress>> = activeProfile
        .flatMapLatest { profile -> progressDao.getAllProgressForProfile(profile.id) }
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

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val seriesProgressMap: StateFlow<Map<String, List<be.sebo.besoplayer.data.model.PlaybackProgress>>> = activeProfile
        .flatMapLatest { profile -> progressDao.getAllProgressForProfile(profile.id) }
        .map { list -> 
            list.filter { it.seriesTitle != null }
                .groupBy { it.seriesTitle!!.uppercase(java.util.Locale.ROOT) } 
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    private val _isFullscreen = MutableStateFlow(false)
    val isFullscreen: StateFlow<Boolean> = _isFullscreen.asStateFlow()

    // Guide : ce que l'émission en cours doit couvrir selon ce que l'écran montre (26/11/2026, util/RythmeGuide).
    // L'activité dit si elle est à l'écran (MainActivity.onStart / onStop). Déclaré avant init, qui lance la boucle.
    private val _appliVisible = MutableStateFlow(true)
    private val porteeGuide: StateFlow<be.sebo.besoplayer.util.PorteeGuide> = combine(
        _appliVisible, _currentChannel, _isSplitMode, _isMenuVisible, _isMenuContentVisible
    ) { visible, chaine, scinde, menu, contenu ->
        be.sebo.besoplayer.util.RythmeGuide.portee(visible, chaine != null, scinde, menu, contenu)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, be.sebo.besoplayer.util.PorteeGuide.LISTE)

    /** L'activité est à l'écran (onStart) ou cachée (onStop) : le guide ne travaille pas pour un écran caché. */
    fun appliVisible(visible: Boolean) {
        _appliVisible.value = visible
        // Mise à jour (16/12/2026) : chaque retour à l'écran peut faire proposer une nouvelle version
        miseAJour.noterVisibilite(visible)
        // Réveil de la télé (06/12/2026) : la Bravia remet BesoPlayer au premier plan quelques secondes après l'accueil
        if (visible) relancerApresReveil()
    }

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

    private val _trendingMovies = MutableStateFlow<List<be.sebo.besoplayer.data.model.TmdbItem>>(emptyList())
    val trendingMovies = _trendingMovies.asStateFlow()

    private val _trendingSeries = MutableStateFlow<List<be.sebo.besoplayer.data.model.TmdbItem>>(emptyList())
    val trendingSeries = _trendingSeries.asStateFlow()

    /**
     * Comptes actifs où se trouve une tendance de l'accueil (fenêtre flottante de la télé, sebo1982 07/12/2026 13:31) :
     * titres de l'index qui portent son numéro TheMovieDB, films et séries à part (un même numéro désigne un film ET une
     * série différente). Noms des comptes, dans l'ordre des comptes actifs. Une liste vide ne prouve pas l'absence : la
     * plupart des comptes ne notent pas ces numéros (Prime : 99 %), d'où « Sur … » affiché seulement quand c'est trouvé.
     */
    suspend fun comptesDeLaTendance(tmdbId: Int, serie: Boolean): List<String> {
        val comptes = _activeAccounts.value
        if (comptes.isEmpty() || tmdbId <= 0) return emptyList()
        val section = if (serie) "series" else "vod"
        val trouves = playlistSearchRepository.parNumerosTmdb(
            RechercheComptes.numerosPourIndex(listOf(tmdbId.toString())), comptes.map { it.id }, RechercheComptes.typesIndex(section), 50
        ) { type, item -> RechercheComptes.garderPourSection(type, section, isMovieItem(item), isSeriesItem(item), item.isRadio) }
        val ids = trouves.mapNotNull { it.accountId }.toSet()
        return comptes.filter { it.id in ids }.map { it.name }
    }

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
            val debut = System.currentTimeMillis()

            // 29/11/2026 (util/RechercheComptes) : TOUS les comptes actifs, par l'index de l'appareil, sans charger de
            // liste. Avant : les films et séries du compte affiché étaient chargés en mémoire s'ils n'y étaient pas, le
            // complément « flou » parcourait toutes les listes en mémoire, et seul le 1er résultat TheMovieDB servait,
            // cherché dans la mémoire (3 comptes au plus sur la télé) et sans distinguer films et séries.
            val comptes = _activeAccounts.value.map { it.id }

            // 0. Acteurs et réalisateurs (10/12/2026, util/RechercheActeur) : demandés à TheMovieDB en même temps que
            // les numéros des titres, sans les retarder
            val personnesAttendues = if (RechercheComptes.interrogerTmdb(trimmed)) {
                async { tmdbRepository.chercherPersonnes(trimmed) }
            } else null

            // 1. Numéros TheMovieDB : films et séries à part (un même numéro désigne un film ET une série différente)
            val numeroTape = RechercheComptes.numeroTape(trimmed)
            val (numerosFilms, numerosSeries) = when {
                numeroTape != null -> listOf(numeroTape) to listOf(numeroTape)
                RechercheComptes.interrogerTmdb(trimmed) -> coroutineScope {
                    val films = async { tmdbRepository.numerosRecherche(trimmed, serie = false) }
                    val series = async { tmdbRepository.numerosRecherche(trimmed, serie = true) }
                    films.await() to series.await()
                }
                else -> emptyList<String>() to emptyList<String>()
            }

            // 2. Par le titre, dans l'index de tous les comptes actifs
            val dbMatches = playlistSearchRepository.rechercherDansComptes(trimmed, comptes, RechercheComptes.TOUS_LES_TYPES, limit = 500)

            // 3. Complément en mémoire seulement si l'index ne trouve rien, et seulement sur la liste affichée
            val memoryMatches = if (dbMatches.isEmpty()) {
                _playlist.value.asSequence()
                    .map { Pair(it, be.sebo.besoplayer.util.FuzzySearchUtils.calculateScore(trimmed, it.title, it.group)) }
                    .filter { it.second > 0 }
                    .sortedByDescending { it.second }
                    .map { it.first }
                    .take(300)
                    .toList()
            } else emptyList()

            val combinedMatches = (dbMatches + memoryMatches).distinctBy { it.id }

            // 4. Par numéro TheMovieDB, dans l'index de tous les comptes actifs : en tête des films et des séries
            val filmsParNumero = playlistSearchRepository.parNumerosTmdb(
                RechercheComptes.numerosPourIndex(numerosFilms), comptes, RechercheComptes.typesIndex("vod")
            ) { type, item -> RechercheComptes.garderPourSection(type, "vod", isMovieItem(item), isSeriesItem(item), item.isRadio) }
            val seriesParNumero = playlistSearchRepository.parNumerosTmdb(
                RechercheComptes.numerosPourIndex(numerosSeries), comptes, RechercheComptes.typesIndex("series")
            ) { type, item -> RechercheComptes.garderPourSection(type, "series", isMovieItem(item), isSeriesItem(item), item.isRadio) }

            val channels = combinedMatches.filter { !isMovieItem(it) && !isSeriesItem(it) && !it.isRadio && !it.id.startsWith("folder_") }.take(100)
            val movies = RechercheComptes.fusionner(filmsParNumero, combinedMatches.filter { isMovieItem(it) }, 100)
            val series = RechercheComptes.fusionner(seriesParNumero, combinedMatches.filter { isSeriesItem(it) }, 100)
            val personnes = be.sebo.besoplayer.util.RechercheActeur.pourOnglet(trimmed, personnesAttendues?.await().orEmpty())
            val personneEnTete = be.sebo.besoplayer.util.RechercheActeur.enTete(trimmed, personnes)
            be.sebo.besoplayer.util.BoiteNoire.evenement(
                "Recherche générale : ${channels.size} chaînes, ${movies.size} films (${filmsParNumero.size} par TheMovieDB), " +
                    "${series.size} séries (${seriesParNumero.size} par TheMovieDB), ${personnes.size} personnes" +
                    (personneEnTete?.let { " (en tête : ${it.nom})" } ?: "") + ", ${comptes.size} comptes, " +
                    be.sebo.besoplayer.util.BoiteNoireTexte.secondes(System.currentTimeMillis() - debut)
            )

            _globalSearchResults.update {
                it.copy(
                    channels = channels,
                    movies = movies,
                    series = series,
                    personnes = personnes,
                    personneEnTete = personneEnTete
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

    // ── RECHERCHE PAR ACTEUR (10/12/2026, util/RechercheActeur) ─────────────────────────────────────────────────────
    // La page d'un acteur ou d'un réalisateur s'ouvre depuis un visage de la fiche, la carte « Avec … » ou l'onglet
    // « Acteurs » de la recherche générale. Elle se dessine par-dessus tout. Un titre choisi ouvre sa fiche : la page
    // est alors cachée dessous, Retour sur la fiche la rend ; Retour sur la page la ferme et rouvre la fiche d'où elle
    // venait, si un titre l'avait remplacée. Une vidéo qui démarre ferme tout.
    private val _pageActeur = MutableStateFlow<be.sebo.besoplayer.util.RechercheActeur.Page?>(null)
    val pageActeur: StateFlow<be.sebo.besoplayer.util.RechercheActeur.Page?> = _pageActeur.asStateFlow()

    private val _pageActeurMasquee = MutableStateFlow(false)
    val pageActeurMasquee: StateFlow<Boolean> = _pageActeurMasquee.asStateFlow()

    // Titre de la page dont la fiche a été ouverte : le curseur y revient quand la page réapparaît
    private val _retourActeur = MutableStateFlow<String?>(null)
    val retourActeur: StateFlow<String?> = _retourActeur.asStateFlow()

    private data class FicheAvantActeur(val item: PlaylistItem, val liste: List<PlaylistItem>, val depliee: Boolean)
    private var ficheAvantActeur: FicheAvantActeur? = null
    private var pageActeurJob: kotlinx.coroutines.Job? = null

    /** Film (faux), série (vrai) ou ni l'un ni l'autre (null) : mêmes règles que la recherche générale. */
    private fun natureTitre(typeIndex: String, item: PlaylistItem): Boolean? = when {
        RechercheComptes.garderPourSection(typeIndex, "series", isMovieItem(item), isSeriesItem(item), item.isRadio) -> true
        RechercheComptes.garderPourSection(typeIndex, "vod", isMovieItem(item), isSeriesItem(item), item.isRadio) -> false
        else -> null
    }

    /** Ouvre la page d'une personne : sa filmographie chez TheMovieDB, puis ce que les comptes actifs en proposent. */
    fun ouvrirActeur(personne: be.sebo.besoplayer.util.RechercheActeur.Personne) {
        pageActeurJob?.cancel()
        ficheAvantActeur = _selectedMediaDetail.value?.let { FicheAvantActeur(it.item, _detailPlaylist.value, _isDetailsExpanded.value) }
        _retourActeur.value = null
        _pageActeurMasquee.value = false
        _pageActeur.value = be.sebo.besoplayer.util.RechercheActeur.Page(personne)
        Log.w("Acteurs", "Page : « ${personne.nom} » (${personne.id})")
        pageActeurJob = viewModelScope.launch(Dispatchers.IO) {
            val debut = System.currentTimeMillis()
            val credits = tmdbRepository.filmographie(personne.id)
            if (credits == null) {
                _pageActeur.update { p ->
                    if (p != null && p.personne.id == personne.id) p.copy(chargement = false, erreur = "TheMovieDB ne répond pas : réessayez dans un moment") else p
                }
                return@launch
            }
            val oeuvres = be.sebo.besoplayer.util.RechercheActeur.oeuvres(credits.cast, credits.crew)
            val comptes = _activeAccounts.value
            val noms = comptes.associate { it.id to it.name }
            val rang = comptes.withIndex().associate { (i, c) -> c.id to i }
            val trouves = playlistSearchRepository.titresDesOeuvres(oeuvres, comptes.map { it.id }) { type, item -> natureTitre(type, item) }
            val page = be.sebo.besoplayer.util.RechercheActeur.page(
                personne, oeuvres, trouves.paires,
                { id -> id?.let { noms[it] } },
                { id -> id?.let { rang[it] } ?: Int.MAX_VALUE }
            )
            _pageActeur.update { p -> if (p?.personne?.id == personne.id) page else p }
            be.sebo.besoplayer.util.BoiteNoire.evenement(
                "Acteur « ${personne.nom} » : ${oeuvres.size} œuvres, ${page.films.size} films et ${page.series.size} séries " +
                    "dans les comptes (${trouves.parNumero} par numéro, ${trouves.parTitre} par titre), ${comptes.size} comptes, " +
                    be.sebo.besoplayer.util.BoiteNoireTexte.secondes(System.currentTimeMillis() - debut)
            )
        }
    }

    /** Un visage de la fiche : sa page ; un nom donné par le serveur seulement est d'abord cherché chez TheMovieDB. */
    fun ouvrirVisage(visage: be.sebo.besoplayer.util.RechercheActeur.Visage) {
        be.sebo.besoplayer.util.RechercheActeur.depuisVisage(visage)?.let { ouvrirActeur(it); return }
        viewModelScope.launch {
            val trouvee = withContext(Dispatchers.IO) {
                be.sebo.besoplayer.util.RechercheActeur.pourOnglet(visage.nom, tmdbRepository.chercherPersonnes(visage.nom)).firstOrNull()
            }
            if (trouvee == null) _statusMessage.emit("« ${visage.nom} » introuvable chez TheMovieDB 🎭")
            else ouvrirActeur(trouvee)
        }
    }

    /** Un titre de la page : sa fiche, la page cachée dessous (Retour la rend). [liste] = sa rangée, pour passer d'un titre à l'autre. */
    fun ouvrirTitreActeur(item: PlaylistItem, liste: List<PlaylistItem>) {
        if (_pageActeur.value == null) return
        _retourActeur.value = item.id
        _pageActeurMasquee.value = true
        showMediaDetail(item, liste)
    }

    /**
     * Une œuvre grisée de la page (absente des comptes actifs) : sa fiche TheMovieDB, comme une tendance (résumé,
     * visages, « Rechercher dans mon catalogue »). Vu sur le banc le 10/12/2026 : un petit message ne s'affichait pas
     * par-dessus la page sur la télé.
     */
    fun ouvrirAbsenteActeur(
        oeuvre: be.sebo.besoplayer.util.RechercheActeur.Oeuvre,
        rangee: List<be.sebo.besoplayer.util.RechercheActeur.Oeuvre>
    ) {
        ouvrirTitreActeur(
            be.sebo.besoplayer.util.RechercheActeur.elementTmdb(oeuvre),
            rangee.map { be.sebo.besoplayer.util.RechercheActeur.elementTmdb(it) }
        )
    }

    /** Ferme la page ; [rouvrirFiche] : la fiche d'où elle venait revient si un titre de la page l'avait remplacée. */
    fun fermerPageActeur(rouvrirFiche: Boolean = true) {
        if (_pageActeur.value == null) return
        pageActeurJob?.cancel()
        _pageActeur.value = null
        _pageActeurMasquee.value = false
        _retourActeur.value = null
        val avant = ficheAvantActeur
        ficheAvantActeur = null
        if (rouvrirFiche && avant != null && _selectedMediaDetail.value?.item?.id != avant.item.id) {
            showMediaDetail(avant.item, avant.liste)
            if (avant.depliee) _isDetailsExpanded.value = true
        }
    }

    /** Statut affiché en bas (dictée indisponible…), depuis l'écran. */
    fun signalerRecherche(message: String) {
        viewModelScope.launch { _statusMessage.emit(message) }
    }

    // ── RAPPELS D'ÉMISSIONS (08/12/2026, util/RappelsEmissions) ─────────────────────────────────────────────────────
    // Une émission à venir de la recherche générale peut recevoir un rappel. La carte s'affiche 2 minutes avant le
    // début, en bas à droite, si BesoPlayer est ouvert ; « Y aller » propose les chaînes de tous les comptes actifs qui
    // la diffusent. Rappels propres à cet appareil (choix de sebo1982, 08/12/2026 11:05).
    private val prefsRappels = context.getSharedPreferences("besoplayer_rappels", Context.MODE_PRIVATE)

    private val _rappels = MutableStateFlow(
        try { RappelsEmissions.depuisTexte(prefsRappels.getString("rappels", null)) } catch (e: Exception) { emptyList() }
    )
    val rappels: StateFlow<List<RappelsEmissions.Rappel>> = _rappels.asStateFlow()

    private val _rappelAffiche = MutableStateFlow<RappelsEmissions.Rappel?>(null)
    val rappelAffiche: StateFlow<RappelsEmissions.Rappel?> = _rappelAffiche.asStateFlow()

    private val _choixRappel = MutableStateFlow<RappelsEmissions.Choix?>(null)
    val choixRappel: StateFlow<RappelsEmissions.Choix?> = _choixRappel.asStateFlow()

    private var choixRappelJob: kotlinx.coroutines.Job? = null

    init {
        // Commence par attendre : aucun autre état n'est lu avant que l'écran soit posé
        viewModelScope.launch {
            while (isActive) {
                kotlinx.coroutines.delay(RappelsEmissions.VERIFICATION_MS)
                try { verifierRappels() } catch (e: Exception) { Log.e("Rappels", "Vérification impossible", e) }
            }
        }
    }

    private fun enregistrerRappels(liste: List<RappelsEmissions.Rappel>) {
        prefsRappels.edit().putString("rappels", RappelsEmissions.enTexte(liste)).apply()
    }

    /** Pose le rappel d'une émission à venir, ou le retire s'il existe déjà. */
    fun basculerRappel(programme: be.sebo.besoplayer.data.model.EpgProgram) {
        val maintenant = System.currentTimeMillis()
        val dejaPose = _rappels.value.any { it.cle == RappelsEmissions.cle(programme) }
        if (!dejaPose && !RappelsEmissions.peutRappeler(programme, maintenant)) {
            viewModelScope.launch { _statusMessage.emit("Cette émission a déjà commencé 📺") }
            return
        }
        val (liste, pose) = RappelsEmissions.basculer(_rappels.value, programme, maintenant)
        _rappels.value = liste
        enregistrerRappels(liste)
        Log.w("Rappels", "${if (pose) "Posé" else "Retiré"} : « ${programme.title} » ${programme.channelId} ${programme.startTime} (${liste.size} rappels)")
        viewModelScope.launch { _statusMessage.emit(RappelsEmissions.messageBascule(programme, pose, maintenant)) }
    }

    /** Toutes les 10 s : la carte du rappel le plus proche, 2 minutes avant le début ; les rappels passés sont oubliés. */
    private fun verifierRappels() {
        val maintenant = System.currentTimeMillis()
        _rappelAffiche.value?.let { affiche ->
            if (!RappelsEmissions.estPasse(affiche, maintenant)) return
            Log.w("Rappels", "Carte retirée sans réponse : « ${affiche.titre} »")
            _rappelAffiche.value = null
        }
        val avant = _rappels.value
        if (avant.isEmpty()) return
        val tri = RappelsEmissions.prochain(avant, maintenant)
        if (tri.restants.size != avant.size) {
            _rappels.value = tri.restants
            enregistrerRappels(tri.restants)
        }
        tri.aAfficher?.let { rappel ->
            _rappelAffiche.value = rappel
            Log.w("Rappels", "Carte : « ${rappel.titre} » sur ${rappel.chaine}")
            be.sebo.besoplayer.util.BoiteNoire.evenement("Rappel affiché : « ${rappel.titre} » sur ${rappel.chaine}")
        }
    }

    /** Retour (télé) ou « Fermer » (téléphone) : la carte disparaît, le rappel est fini. */
    fun fermerRappel() {
        _rappelAffiche.value?.let { Log.w("Rappels", "Carte fermée : « ${it.titre} »") }
        _rappelAffiche.value = null
    }

    /** OK (télé) ou « Y aller » (téléphone) : les chaînes qui diffusent l'émission, sur tous les comptes actifs. */
    fun allerAuRappel() {
        val rappel = _rappelAffiche.value ?: return
        _rappelAffiche.value = null
        proposerChaines(rappel.chaine, rappel.titre)
    }

    /**
     * Cherche les chaînes [chaine] (nom affiché par le guide) sur tous les comptes actifs, sans charger de liste :
     * aucune = recherche générale du nom ; une seule = elle joue ; plusieurs = fenêtre du choix, une ligne par chaîne.
     */
    fun proposerChaines(chaine: String, titre: String) {
        if (chaine.isBlank()) return
        choixRappelJob?.cancel()
        _choixRappel.value = RappelsEmissions.Choix(titre, chaine, chargement = true)
        choixRappelJob = viewModelScope.launch {
            val debut = System.currentTimeMillis()
            val comptes = _activeAccounts.value
            val trouvees = withContext(Dispatchers.IO) {
                val guide = epgRepository.nomsDuGuide(chaine)
                playlistSearchRepository.chainesDuGuide(guide, comptes.map { it.id }, RappelsEmissions.TYPES_CHAINES)
                    .filter { !isMovieItem(it) && !isSeriesItem(it) && !it.isRadio && !it.isFolder && !it.id.startsWith("folder_") }
            }
            val rang = comptes.withIndex().associate { (i, c) -> c.id to i }
            val noms = comptes.associate { it.id to it.name }
            val proposees = RappelsEmissions.ranger(trouvees, { rang[it.accountId] ?: Int.MAX_VALUE }, { it.title })
                .take(RappelsEmissions.MAX_CHAINES)
                .map { RappelsEmissions.ChaineProposee(it, RappelsEmissions.libelle(it.title, noms[it.accountId])) }
            be.sebo.besoplayer.util.BoiteNoire.evenement(
                "Rappel « $titre » : ${proposees.size} chaînes « $chaine » (${trouvees.size} trouvées), ${comptes.size} comptes, " +
                    be.sebo.besoplayer.util.BoiteNoireTexte.secondes(System.currentTimeMillis() - debut)
            )
            when (proposees.size) {
                0 -> {
                    _choixRappel.value = null
                    _statusMessage.emit("Aucune chaîne « $chaine » reliée au guide : recherche du nom")
                    openGlobalSearch()
                    setGlobalSearchQuery(chaine)
                }
                1 -> choisirChaineRappel(proposees[0].item)
                else -> _choixRappel.value = RappelsEmissions.Choix(titre, chaine, chargement = false, chaines = proposees)
            }
        }
    }

    /** Une chaîne du choix : la recherche et la fiche se ferment, la chaîne joue. */
    fun choisirChaineRappel(item: PlaylistItem) {
        choixRappelJob = null
        _choixRappel.value = null
        Log.w("Rappels", "Chaîne choisie : ${item.title} (compte ${item.accountId})")
        fermerPageActeur(rouvrirFiche = false)
        if (_isGlobalSearchOpen.value) closeGlobalSearch()
        if (_selectedMediaDetail.value != null) dismissMediaDetail(forPlayback = true)
        playChannel(item)
    }

    fun fermerChoixRappel() {
        choixRappelJob?.cancel()
        choixRappelJob = null
        _choixRappel.value = null
    }

    @OptIn(kotlinx.coroutines.FlowPreview::class)
    private val debouncedSearchQuery = _searchQuery
        .debounce(400)
        .distinctUntilChanged()

    private val _hiddenGroups = MutableStateFlow<Set<String>>(emptySet())
    val hiddenGroups: StateFlow<Set<String>> = _hiddenGroups.asStateFlow()

    private val _pinnedHomeFolders = MutableStateFlow<List<PinnedFolder>>(emptyList())
    val pinnedHomeFolders: StateFlow<List<PinnedFolder>> = _pinnedHomeFolders.asStateFlow()

    // Texte enregistré de chaque épinglé, par clé (compte|numéro) : le retrait enlève exactement ce qui est enregistré,
    // même un ancien texte écrit avant un changement de PinnedFolder, et un nouvel épinglage remplace l'ancien
    private val textesEpingles = java.util.concurrent.ConcurrentHashMap<String, Set<String>>()

    /**
     * Épingle un dossier, une série ou un film à l'accueil. [element] = le titre lui-même (dossier d'une série, film) :
     * sa fiche est gardée avec lui (sebo1982, 07/12/2026 23:33 : « lorsque j'épinglerai un ou une film/série il
     * enregistrera l'id tmdb ce qui lui permettra d'avoir l'image et le synopsis ») : numéro TheMovieDB, affiche,
     * résumé, année et note. Gardés aussi quand TheMovieDB ne connaît pas le titre (« Power : Nemesis »).
     */
    fun pinFolderToHome(title: String, id: String, screen: String, group: String?, accountId: Long? = null, element: PlaylistItem? = null) {
        viewModelScope.launch(Dispatchers.IO) {
            val f = be.sebo.besoplayer.util.FichesDossiers
            val radio = f.estRadio(element)
            // Une radio à soi n'a pas de compte : sa clé ne dépend pas du compte affiché au moment de l'épinglage
            val compte = if (radio && element != null && f.radioASoi(element)) null
                else element?.accountId ?: accountId ?: _currentAccount.value?.id
            val base = PinnedFolder(id, title, screen, group, compte)
            val film = !radio && element != null && !f.aUneFiche(id) && isMovieItem(element)
            val folder = if (radio && element != null) {
                // Une radio (sebo1982, 07/12/2026 23:46 : « tu peux épingler une radio aussi ») : son logo et la radio
                // elle-même, pour la lancer depuis l'accueil ; rien à chercher (ni liste, ni TheMovieDB)
                base.copy(affiche = f.utile(element.logo), element = element)
            } else if (element != null && (film || f.aUneFiche(id))) {
                val fiche = try {
                    ficheDossier(base, element, film)
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    Log.w("PlayerViewModel", "Fiche de « $title » à l'épinglage : ${e.message}")
                    null
                }
                fiche?.let { fi -> _fichesDossiers.update { it + (cleFicheDossier(base) to fi) } }
                base.copy(
                    tmdbId = fiche?.tmdbId,
                    affiche = fiche?.affiche,
                    resume = fiche?.resume?.takeIf { it.isNotBlank() },
                    date = fiche?.date,
                    note = fiche?.note,
                    element = if (film) element else null
                )
            } else base
            settingsDataStore.replacePinnedHomeFolder(textesEpingles[cleFicheDossier(folder)].orEmpty(), gson.toJson(folder))
            _statusMessage.emit("« ${be.sebo.besoplayer.util.BarreLecture.sansParenthesesVides(title)} » ajouté à l'accueil ✅")
        }
    }

    fun unpinFolderFromHome(folder: PinnedFolder) {
        viewModelScope.launch(Dispatchers.IO) {
            val textes = textesEpingles[cleFicheDossier(folder)] ?: setOf(gson.toJson(folder))
            settingsDataStore.removePinnedHomeFolders(textes)
            _statusMessage.emit("« ${be.sebo.besoplayer.util.BarreLecture.sansParenthesesVides(folder.title)} » retiré de l'accueil")
        }
    }

    /** Ce film est-il épinglé à l'accueil ? (menu de l'appui long) */
    fun filmEpingle(item: PlaylistItem): PinnedFolder? =
        _pinnedHomeFolders.value.firstOrNull { it.element != null && it.id == item.id && (it.accountId == null || item.accountId == null || it.accountId == item.accountId) }

    /** Appui long sur un film ou une radio : l'ajoute à l'accueil, ou l'en retire s'il y est déjà (07/12/2026). */
    fun basculerFilmAccueil(item: PlaylistItem) {
        val deja = filmEpingle(item)
        val ecran = if (be.sebo.besoplayer.util.FichesDossiers.estRadio(item)) Screen.RADIO else Screen.MOVIES
        if (deja != null) unpinFolderFromHome(deja)
        else pinFolderToHome(item.title, item.id, ecran.name, item.group, item.accountId, item)
    }

    /**
     * Radio épinglée telle qu'elle est aujourd'hui : une radio à soi modifiée depuis l'épinglage (nom, adresse) est
     * reprise de la table des radios ; sinon celle gardée à l'épinglage (radio d'un compte, radio supprimée depuis).
     */
    private fun radioActuelle(gardee: PlaylistItem): PlaylistItem =
        _radios.value.firstOrNull { "radio_${it.id}" == gardee.id }?.toPlaylistItem()
            ?: _playlist.value.firstOrNull { it.id == gardee.id && it.isRadio }
            ?: gardee

    fun openPinnedFolder(folder: PinnedFolder) {
        folder.element?.let { e ->
            if (be.sebo.besoplayer.util.FichesDossiers.estRadio(e)) {
                // Une radio épinglée se lance tout de suite, comme depuis la liste des radios ; Suivant et Précédent
                // passent aux radios de sa liste quand elle y est encore (sinon la radio seule)
                val radio = radioActuelle(e)
                val sesRadios = _radios.value.map { it.toPlaylistItem() }.takeIf { l -> l.any { it.id == radio.id } }
                    ?: _playlist.value.filter { it.isRadio }.takeIf { l -> l.any { it.id == radio.id } }
                if (sesRadios != null) _playbackPlaylist.value = sesRadios
                playChannel(radio)
                return
            }
            // Un film épinglé : sa fiche, comme les tendances de l'accueil (Visionner, Reprendre, bande-annonce)
            showMediaDetail(e, listOf(e))
            return
        }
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

    // Affiche et bulle des dossiers épinglés qui sont des séries (télé, sebo1982 07/12/2026 : « mettre l'image sur les
    // dossiers ajoutés à l'écran d'accueil avec la bulle comme sur les films/tendances »). Une fiche par dossier, gardée
    // tant que l'appli tourne ; un dossier sans fiche (pas d'internet, rien trouvé) est redemandé au prochain accueil.
    private val _fichesDossiers = MutableStateFlow<Map<String, be.sebo.besoplayer.util.FichesDossiers.Fiche>>(emptyMap())
    val fichesDossiers: StateFlow<Map<String, be.sebo.besoplayer.util.FichesDossiers.Fiche>> = _fichesDossiers.asStateFlow()
    private val fichesDossiersEnCours = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** Clé de la fiche d'un dossier : son numéro et son compte (deux comptes peuvent avoir le même numéro). */
    fun cleFicheDossier(folder: PinnedFolder): String = "${folder.accountId ?: 0}|${folder.id}"

    /** Prépare, en arrière-plan, la fiche des séries et films épinglés qui n'en ont pas encore. */
    fun preparerFichesDossiers(dossiers: List<PinnedFolder>) {
        val aFaire = dossiers.filter { d ->
            // Une radio épinglée n'a pas de fiche à chercher : son logo est gardé avec elle
            (be.sebo.besoplayer.util.FichesDossiers.aUneFiche(d.id) ||
                (d.element != null && !be.sebo.besoplayer.util.FichesDossiers.estRadio(d.element))) &&
                cleFicheDossier(d) !in _fichesDossiers.value &&
                fichesDossiersEnCours.add(cleFicheDossier(d))
        }
        if (aFaire.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            for (d in aFaire) {
                val cle = cleFicheDossier(d)
                try {
                    val fiche = ficheDossier(d)
                    if (fiche != null) _fichesDossiers.update { it + (cle to fiche) }
                    else Log.w("PlayerViewModel", "Dossier épinglé sans affiche ni résumé pour l'instant : ${d.title}")
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    Log.w("PlayerViewModel", "Fiche du dossier épinglé « ${d.title} » : ${e.message}")
                } finally {
                    fichesDossiersEnCours.remove(cle)
                }
            }
        }
    }

    /**
     * Fiche d'un dossier épinglé : affiche, résumé, année et note de la liste du compte (index de recherche), puis du
     * fournisseur Xtream (sa liste des séries ne garde pas le résumé), sinon de TheMovieDB (par son numéro s'il est
     * connu, sinon par son nom sans « |FR| » ni « (MULTI) »). Null si rien d'utile.
     * Correction du 07/12/2026 23:00 (sebo1982 : « le dossier épinglé n'a pas d'affiche et de synopsis en bulle ») :
     * la liste range ses titres avec « [compte] » devant, le compte du dossier peut avoir changé de numéro depuis son
     * épinglage, et TheMovieDB ne connaît pas toutes les séries (« Power : Nemesis » : 0 résultat).
     */
    private suspend fun ficheDossier(
        d: PinnedFolder,
        element: PlaylistItem? = d.element,
        film: Boolean = d.element != null
    ): be.sebo.besoplayer.util.FichesDossiers.Fiche? {
        val f = be.sebo.besoplayer.util.FichesDossiers
        val enLigne = { s: String? -> f.utile(s)?.takeIf { it.startsWith("http", ignoreCase = true) } }
        val comptes = allAccounts.first()
        // Le compte du dossier, s'il existe encore : un dossier épinglé avant l'import d'une sauvegarde garde l'ancien
        // numéro de son compte, que plus aucun compte ne porte (comptes recréés avec d'autres numéros)
        val compteDossier = d.accountId?.let { id -> comptes.find { it.id == id } }
        // 0. Ce qui a été gardé à l'épinglage, puis le titre épinglé lui-même et sa fiche si elle a été ouverte
        val ouverte = element?.let { _mediaDetailCache[it.id] }
        var tmdbId = f.numeroTmdb(d.tmdbId) ?: f.numeroTmdb(element?.tmdbId) ?: f.numeroTmdb(ouverte?.item?.tmdbId)
        var affiche = enLigne(d.affiche) ?: enLigne(element?.logo) ?: enLigne(ouverte?.item?.logo)
        var resume = f.utile(d.resume) ?: f.utile(element?.plot) ?: f.utile(ouverte?.plot)
        var date = f.utile(d.date) ?: f.utile(element?.releaseDate) ?: f.utile(ouverte?.releaseDate)
        var note = d.note?.takeIf { it > 0.0 } ?: f.note(element?.rating) ?: f.note(ouverte?.rating)
        var entite: be.sebo.besoplayer.data.model.PlaylistItemEntity? = null
        var compteSerie = compteDossier
        var liste = "non lue"
        var fournisseur = "non demandé"
        var historique = "non lu"
        var tmdb = "non demandé"
        // 1. La liste du compte (index de recherche)
        if (affiche == null || resume == null) {
            entite = playlistSearchRepository.titreDuDossier(
                d.id, d.title, compteDossier?.id, RechercheComptes.typesIndex(if (film) "vod" else "series")
            )
            liste = if (entite != null) "trouvée (compte ${entite.accountId})" else "rien"
            compteSerie = entite?.accountId?.let { id -> comptes.find { it.id == id } } ?: compteDossier
            tmdbId = tmdbId ?: f.numeroTmdb(entite?.tmdbId)
            affiche = affiche ?: enLigne(entite?.logo)
            resume = resume ?: f.utile(entite?.plot)
            date = date ?: f.utile(entite?.releaseDate)
            note = note ?: f.note(entite?.rating)
        }
        // 2. Fournisseur Xtream : la même demande que la fiche (get_series_info, get_vod_info), une seule fois
        val xtream = compteSerie?.takeIf { it.getAccountType() == AccountType.XTREAM }
        if ((affiche == null || resume == null) && xtream != null) {
            val (u, p) = getEffectiveCredentials(xtream)
            val adresse = extractBaseUrl(xtream.url) ?: ""
            if (film) {
                val idFilm = element?.id ?: d.id
                val vodId = if (idFilm.contains("xtream_vod_")) idFilm.substringAfter("xtream_vod_").substringAfter("_") else idFilm.substringAfterLast("_")
                val info = xtreamRepository.getVodInfo(adresse, u ?: "", p ?: "", vodId).getOrNull()?.info
                fournisseur = if (info == null) "sans réponse" else "réponse reçue"
                if (info != null) {
                    affiche = affiche ?: enLigne(info.movie_image)
                    resume = resume ?: f.utile(info.plot)
                    date = date ?: f.utile(info.releasedate)
                    note = note ?: f.note(info.rating)
                }
            } else {
                val serieId = f.utile(entite?.seriesId) ?: f.utile(element?.seriesId)
                    ?: extractTechnicalId(entite?.id ?: d.id, "folder_series_info_", xtream.id).takeIf { it.isNotBlank() }
                if (serieId != null) {
                    val info = xtreamRepository.getSeriesInfo(adresse, u ?: "", p ?: "", serieId).getOrNull()?.info
                    fournisseur = if (info == null) "sans réponse" else "réponse reçue"
                    if (info != null) {
                        affiche = affiche ?: enLigne(info.cover)
                        resume = resume ?: f.utile(info.plot)
                        date = date ?: f.utile(info.releaseDate)
                        note = note ?: f.note(info.rating)
                    }
                }
            }
        }
        // 3. Historique de lecture : un épisode ou un film déjà regardé garde l'image et le résumé, pour tous les
        // comptes et sans rien demander à un serveur (les séries d'un serveur Enigma ou d'une liste M3U ne sont pas dans
        // la liste ; vu le 07/12/2026 23:09 : « Power : Nemesis », compte 31, liste rien, fournisseur non demandé)
        if (affiche == null || resume == null) {
            val serieId = if (film) null else f.utile(entite?.seriesId) ?: f.utile(element?.seriesId)
                ?: compteSerie?.let { c -> extractTechnicalId(d.id, "folder_series_info_", c.id).takeIf { it.isNotBlank() } }
            val vus = f.depuisHistorique(_history.value, d.title, serieId, compteSerie?.id, if (film) d.id else null)
            historique = "${vus.size} trouvé(s)"
            affiche = affiche ?: vus.firstNotNullOfOrNull { e -> enLigne(e.logo) }
            resume = resume ?: vus.firstNotNullOfOrNull { e -> f.utile(e.plot) }
            date = date ?: vus.firstNotNullOfOrNull { e -> f.utile(e.releaseDate) }
            note = note ?: vus.firstNotNullOfOrNull { e -> f.note(e.rating) }
            if (tmdbId == null) tmdbId = vus.firstNotNullOfOrNull { e -> f.numeroTmdb(e.tmdbId) }
        }
        // 4. TheMovieDB : par son numéro s'il est connu (sûr), sinon par son nom ; le numéro trouvé est gardé
        if (affiche == null || resume == null || (tmdbId != null && (date == null || note == null))) {
            val numero = tmdbId
            val trouve = if (numero != null) {
                (if (film) tmdbRepository.getMovieDetails(numero) else tmdbRepository.getTvDetails(numero)).getOrNull()
            } else if (affiche == null || resume == null) {
                tmdbRepository.chercherFiche(RechercheTmdb.requete(element?.title ?: d.title), serie = !film).getOrNull()
            } else null
            tmdb = if (trouve != null) "trouvé (${trouve.id})" else if (numero != null) "numéro $numero sans réponse" else "rien"
            if (trouve != null) {
                tmdbId = tmdbId ?: trouve.id.takeIf { it > 0 }?.toString()
                affiche = affiche ?: trouve.getFullPosterUrl()
                resume = resume ?: f.utile(trouve.overview)
                date = date ?: f.utile(if (film) trouve.releaseDate ?: trouve.firstAirDate else trouve.firstAirDate ?: trouve.releaseDate)
                note = note ?: trouve.voteAverage?.takeIf { it > 0.0 }
            }
        }
        Log.w(
            "PlayerViewModel",
            "Fiche de l'épinglé « ${d.title} » (${if (film) "film" else "série"}) : compte du dossier ${d.accountId} " +
                (if (compteDossier != null) "trouvé (${compteDossier.getAccountType()})" else "introuvable") +
                ", gardée à l'épinglage ${d.affiche != null || d.resume != null}, liste $liste, fournisseur $fournisseur" +
                ", historique $historique, TheMovieDB $tmdb, numéro ${tmdbId ?: "aucun"}" +
                ", affiche ${affiche != null}, résumé ${resume != null}"
        )
        if (affiche == null && resume == null) return null
        return be.sebo.besoplayer.util.FichesDossiers.Fiche(
            affiche = affiche,
            resume = resume.orEmpty(),
            infos = be.sebo.besoplayer.util.FenetreTendance.infos(date, note),
            compte = compteSerie?.name,
            tmdbId = tmdbId,
            date = date,
            note = note
        )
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

    private val _epgMap = MutableStateFlow<Map<String, be.sebo.besoplayer.data.model.EpgProgram>>(emptyMap())
    val epgMap: StateFlow<Map<String, be.sebo.besoplayer.data.model.EpgProgram>> = _epgMap.asStateFlow()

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

    private val _upcomingEpg = MutableStateFlow<Map<PlaylistItem, List<be.sebo.besoplayer.data.model.EpgProgram>>>(emptyMap())
    val upcomingEpg: StateFlow<Map<PlaylistItem, List<be.sebo.besoplayer.data.model.EpgProgram>>> = _upcomingEpg.asStateFlow()

    // Émission en cours envoyée par un serveur Enigma dans le nom de la chaîne (23/11/2026, util/NomChaine),
    // par identifiant de chaîne : secours quand le guide n'a rien pour elle.
    private val emissionsServeur = java.util.concurrent.ConcurrentHashMap<String, be.sebo.besoplayer.data.model.EpgProgram>()

    private val _introDurations = MutableStateFlow<Map<String, Long>>(emptyMap())
    val autoSkipIntros = settingsDataStore.autoSkipIntros
    /** Fenêtre du rapport de plantage au démarrage (Réglages > Options avancées), propre à l'appareil. */
    val showCrashReportOnStartup = settingsDataStore.showCrashReportOnStartup

    private val _showSkipIntro = MutableStateFlow(false)
    val showSkipIntro: StateFlow<Boolean> = _showSkipIntro.asStateFlow()

    private val _showNextEpisodeSuggestion = MutableStateFlow<PlaylistItem?>(null)
    val showNextEpisodeSuggestion: StateFlow<PlaylistItem?> = _showNextEpisodeSuggestion.asStateFlow()

    private var hasAutoSkippedCurrentItem = false

    // Vidéo pour laquelle Retour a masqué la fenêtre « passer l'intro » ou « épisode suivant » sur la télé : la boucle
    // de lecture ne la remet pas (24/11/2026, util/FenetresLecture). Déclarées avant init, qui lance cette boucle.
    private var introMasqueePour: String? = null
    private var suivantMasquePour: String? = null

    val currentChannelEpgPrograms: StateFlow<List<be.sebo.besoplayer.data.model.EpgProgram>> = combine(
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
        val channelId = GuideProgrammes.cleCanal(channel)
        val now = System.currentTimeMillis()
        val sixHoursAgo = now - (6 * 3600 * 1000L)
        val duGuide = try {
            epgRepository.getProgramsSince(channelId, sixHoursAgo)
        } catch (e: Exception) {
            emptyList()
        }
        duGuide.ifEmpty { listOfNotNull(NomChaine.enCours(emissionsServeur[channel.id], now)) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Émission en cours de la chaîne qui joue, pour la barre de lecture (télé et téléphone) et la notification du
    // téléphone (sebo1982, 01/12/2026 : « voir le titre joué dans la barre de lecture (le programme joué pour une
    // chaîne) »). Une lecture du guide au changement de chaîne, puis à la fin de chaque émission (util/ProgrammeEnCours),
    // même appli cachée puisque la notification et l'écran verrouillé la montrent : pas de boucle à la minute.
    // Même règle que les listes (updateEpgSnapshot) : le guide d'abord, sinon l'émission annoncée par le serveur Enigma.
    // Valeur = identifiant de la chaîne -> émission, pour qu'un écran n'affiche jamais l'émission d'une autre chaîne.
    // Déclaré après _currentChannel, emissionsServeur et isTvDevice, que le suivi lit dès sa création.
    private val _programmeEnCours = MutableStateFlow<Pair<String, be.sebo.besoplayer.data.model.EpgProgram>?>(null)
    val programmeEnCours: StateFlow<Pair<String, be.sebo.besoplayer.data.model.EpgProgram>?> = _programmeEnCours.asStateFlow()

    @Suppress("unused")
    private val suiviProgrammeEnCours = viewModelScope.launch {
        _currentChannel.collectLatest { chaine ->
            _programmeEnCours.value = null
            if (chaine == null || !ProgrammeEnCours.concerne(chaine)) return@collectLatest
            val cle = GuideProgrammes.cleCanal(chaine)
            while (true) {
                val maintenant = System.currentTimeMillis()
                val duGuide = try {
                    epgRepository.getCurrentPrograms(listOf(cle), maintenant)[cle]
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w("PlayerViewModel", "Émission en cours de ${chaine.title} : ${e.message}")
                    null
                }
                val emission = duGuide ?: NomChaine.enCours(emissionsServeur[chaine.id], maintenant)
                val avant = _programmeEnCours.value?.second
                _programmeEnCours.value = emission?.let { chaine.id to it }
                if (emission != avant) majNotificationProgramme(chaine, emission)
                kotlinx.coroutines.delay(ProgrammeEnCours.delaiAvantRelecture(emission, System.currentTimeMillis()))
            }
        }
    }

    /**
     * Notification et écran verrouillé du téléphone : l'émission en cours à la place de la catégorie (01/12/2026).
     * Seul le texte change : dans Media3 1.9.4 (ExoPlayerImpl.replaceMediaItems, puis canUpdateMediaItem de
     * ProgressiveMediaSource et HlsMediaSource, lus dans les sources), une vidéo dont l'adresse et le réglage du direct
     * ne changent pas est mise à jour sans rouvrir le flux ; buildUpon de la vidéo en cours les garde tels quels.
     * Jamais sur la télé (pas de notification : sa lecture reste intacte), ni sur un lecteur arrêté ou une autre vidéo.
     */
    private fun majNotificationProgramme(chaine: PlaylistItem, emission: be.sebo.besoplayer.data.model.EpgProgram?) {
        if (isTvDevice) return
        val enCours = player.currentMediaItem ?: return
        if (enCours.mediaId != chaine.id || player.playbackState == Player.STATE_IDLE) return
        val artiste = ProgrammeEnCours.artisteNotification(chaine, emission, estTele = false)
        if (enCours.mediaMetadata.artist?.toString() == artiste) return
        try {
            player.replaceMediaItem(
                player.currentMediaItemIndex,
                enCours.buildUpon()
                    .setMediaMetadata(enCours.mediaMetadata.buildUpon().setArtist(artiste).build())
                    .build()
            )
        } catch (e: Exception) {
            Log.w("PlayerViewModel", "Notification de l'émission : ${e.message}")
        }
    }

    private var isFetchingContent = false

    // Historiques pour le bouton Retour
    private val navigationStack = Stack<Screen>()
    // Un niveau de la pile des dossiers : ses lignes ET son titre (06/12/2026, sebo1982 : « remonter d'un
    // sous-dossier laisse le titre du sous-dossier »). Avant, seules les lignes étaient gardées : backToFolders
    // rendait la liste du dossier parent sous le titre du sous-dossier qu'on venait de quitter.
    private data class NiveauDossier(val lignes: List<PlaylistItem>, val titre: String)
    private val folderItemsStack = Stack<NiveauDossier>()
    private val folderFocusStack = Stack<String>()

    // Écrans qui montrent une liste (ChannelListScreen) : seuls à appliquer la consigne du curseur
    private val ecransDeListe = setOf(Screen.CHANNELS, Screen.MOVIES, Screen.SERIES, Screen.RADIO, Screen.FAVORITES)

    /** Garde le dossier affiché (lignes et titre) avant d'ouvrir un sous-dossier. */
    private fun empilerDossierCourant() {
        folderItemsStack.push(NiveauDossier(_currentFolderItems.value, _currentFolderTitle.value))
    }
    // Consigne du curseur de la télé pour la liste (ouverture d'un dossier, retour au parent, fiche refermée) :
    // appliquée une fois par ChannelListScreen, quand la liste qu'elle vise est à l'écran (util/CurseurListe, 06/12/2026)
    private val _consigneCurseur = MutableStateFlow<be.sebo.besoplayer.util.CurseurListe.Consigne?>(null)
    val consigneCurseur = _consigneCurseur.asStateFlow()
    private var numeroConsigne = 0L

    private fun poserConsigneCurseur(ligne: String?, dossierQuitte: String? = null, attendListe: Boolean = false) {
        _consigneCurseur.value = ligne?.let {
            be.sebo.besoplayer.util.CurseurListe.Consigne(it, dossierQuitte, attendListe, ++numeroConsigne)
        }
    }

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
    // Dernière liste pleine (dossiers, contenu d'un dossier) des comptes Enigma, qui n'ont pas de copie sur l'appareil,
    // avec l'instant où elle a été reçue : une réponse vide ne la remplace pas (util/ListesGardees, 14/12/2026). Les
    // comptes Stalker et Xtream gardent la leur sur l'appareil. « Actualiser » ne la vide pas. Même plafond que le cache.
    private val listesPleinesEnigma = Collections.synchronizedMap(object : LinkedHashMap<String, Pair<List<PlaylistItem>, Long>>(50, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<List<PlaylistItem>, Long>>?): Boolean = size > (if (isTvDevice) 100 else 500)
    })
    // Numéro TheMovieDB des films d'un serveur Enigma, lu dans leur description (23/11/2026), par identifiant de film.
    // Gardé à part, pas dans le film : PlaylistItem.tmdbId changerait son identifiant de progression
    // (TitresMedia.getUniversalId) et ferait perdre la reprise des films déjà commencés.
    private val tmdbFilmsEnigma = java.util.concurrent.ConcurrentHashMap<String, String>()
    // Séries Enigma déjà lues en entier (saisons et épisodes), redemandées au serveur seulement après 30 minutes, et
    // jamais plus de deux demandes à la fois (23/11/2026) : un fournisseur peut bloquer une adresse qui l'interroge
    // trop souvent (crainte de sebo1982), et la fiche, son aperçu et l'épisode suivant relisent la même série.
    private val seriesEnigmaLues = Collections.synchronizedMap(object : LinkedHashMap<String, SerieEnigma>(20, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, SerieEnigma>?): Boolean = size > 30
    })
    private val limiteEnigma = Semaphore(2)
    private val DUREE_SERIE_ENIGMA_MS = 30 * 60_000L
    private val screenQueries = mutableMapOf<Screen, String>()
    private val screenTmdbIds = mutableMapOf<Screen, String?>()

    // États de navigation persistants par écran
    private val screenInsideFolder = mutableMapOf<Screen, Boolean>()
    private val screenFolderItems = mutableMapOf<Screen, List<PlaylistItem>>()
    private val screenPlaylist = mutableMapOf<Screen, List<PlaylistItem>>()
    private val screenFolderTitle = mutableMapOf<Screen, String>()
    private val screenFolderStacks = mutableMapOf<Screen, List<NiveauDossier>>()
    // Avec plusieurs comptes : vue « toutes les sources » et compte déplié de chaque section (25/11/2026)
    private val screenMergedMode = mutableMapOf<Screen, Boolean>()
    private val screenExpandedAccount = mutableMapOf<Screen, Long?>()
    // Nombre de comptes actifs vu la dernière fois : la vue des sources ne revient que s'il change (MemoireSections)
    private var nombreComptesActifsVus: Int? = null
    // Comptes déjà préchargés pendant cette session (téléphone, util/RechercheComptes.aPrecharger, 29/11/2026)
    private val comptesPrecharges: MutableSet<Long> = Collections.synchronizedSet(mutableSetOf())
    // Une date d'indexation à la fois, écrite sur le compte relu en base (updateAccountIndexTime)
    private val verrouIndexation = kotlinx.coroutines.sync.Mutex()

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
    // Indexation lancée après la connexion d'un compte (loadPlaylistForAccount), annulée avec elle au compte suivant
    private var prechargementJob: kotlinx.coroutines.Job? = null
    private var retryJob: kotlinx.coroutines.Job? = null
    // Enregistrement régulier de la progression pendant la lecture (suivreProgression)
    private var progressionJob: kotlinx.coroutines.Job? = null
    // Arrêt différé après une erreur de lecture : annulé dès qu'une nouvelle lecture démarre,
    // sinon il coupait la vidéo relancée entre-temps (cas de la reprise depuis la TV)
    private var autoStopJob: kotlinx.coroutines.Job? = null
    // Incrémenté à chaque arrêt : une lecture lancée avant l'arrêt ne démarre plus après lui
    private var playbackGeneration = 0
    // Écarte le second exemplaire d'un ordre « lire » du téléphone (voir lireDepuisBesoLink)
    private val filtreEnvoisBesoLink = be.sebo.besoplayer.util.FiltreDoublons(5_000)
    // État de la télé poussé au téléphone : seulement ses changements (voir util/EtatTelecommande.kt).
    // Déclarés ici, avant la boucle d'envoi lancée plus bas dans init, pour exister dès son premier tour.
    private val decisionEnvoiEtat = be.sebo.besoplayer.util.DecisionEnvoiEtat()
    // Adresse matérielle de la télé (réveil à distance depuis le téléphone) : lue une fois, plus à chaque envoi
    private var macLocaleTele: String? = null
    private var detailFetchJob: kotlinx.coroutines.Job? = null

    private var currentRetryCount = 0
    private val MAX_RETRIES = 5

    // Vidéo en cours (lecture demandée, image prête ou en chargement) : les mises à jour de fond de la télé
    // l'attendent (27/11/2026, loadAllItems). Une vidéo en pause sous les menus ne compte pas.
    private val _videoEnCours = MutableStateFlow(false)
    // Garde-fou d'un direct resté en attente sans image (27/11/2026, util/GardeFouDirect)
    private var gardeFouDirectJob: kotlinx.coroutines.Job? = null

    // Réveil de la télé (06/12/2026, util/RepriseReveil) : le direct qui jouait à la mise en veille repart quand
    // l'appli revient à l'écran. Déclarés avant init, qui pose l'écoute de l'écran et celle du lecteur.
    private val repriseReveil = be.sebo.besoplayer.util.RepriseReveil()
    // Réglage « Relancer la chaîne au réveil de la télé » (Réglages > Options > Lecture, 07/12/2026), allumé par
    // défaut ; lu sans attendre dans l'écoute de l'écran, d'où la copie tenue à jour en permanence.
    val relanceReveilTele: StateFlow<Boolean> =
        settingsDataStore.relanceReveilTele.stateIn(viewModelScope, SharingStarted.Eagerly, true)
    // Réglage « Paysage pendant les vidéos » (téléphone, Réglages > Options > Lecture, 11/12/2026, util/PaysageVideo),
    // allumé par défaut ; null tant qu'il n'est pas lu : l'écran ne bascule pas pour rien au démarrage s'il est coupé.
    val paysageVideo: StateFlow<Boolean?> =
        settingsDataStore.paysageVideo.stateIn<Boolean?>(viewModelScope, SharingStarted.Eagerly, null)

    // ── MISE À JOUR PROPOSÉE À L'OUVERTURE (11/12/2026 ; à l'ouverture depuis le 16/12/2026 : util/MiseAJour,
    // service/MiseAJourManager, ui/components/FenetreMiseAJour) ─────────────────────────────────────────────────────────
    // Source : le dépôt public sebo1982/BesoPlayer (depuis la 1.0.19). Contrôle à l'ouverture et à chaque retour dans
    // l'appli (au plus un toutes les 15 min), jamais pendant une lecture (vidéo ou radio : _videoEnCours suit le
    // lecteur) : la fenêtre attend 5 s de suite sans lecture, appli à l'écran. Rien ne se télécharge ni ne s'installe
    // sans « Mettre à jour » ; « Plus tard » = plus de fenêtre avant le lendemain. Placé après _videoEnCours.
    /** Où en est la mise à jour, pour la fenêtre et Réglages > À propos. */
    val etatMiseAJour: StateFlow<be.sebo.besoplayer.util.MiseAJour.Etat> = miseAJour.etat
    /** Réglage « Proposer les mises à jour à l'ouverture » (À propos), allumé par défaut. */
    val majAuto: StateFlow<Boolean> = miseAJour.auto
    /** Faux dans les versions d'essai et du banc : la section Mises à jour n'est pas affichée. */
    val majPossible: Boolean get() = miseAJour.actif
    /** Android 12+ et BesoPlayer autorisé à installer des applis : installation sans confirmation. */
    val majSansConfirmation: Boolean get() = miseAJour.sansConfirmationPossible
    /** Fenêtre de mise à jour (proposition, ou ce qui a changé après l'installation), affichée par l'activité. */
    val fenetreMiseAJour: StateFlow<be.sebo.besoplayer.util.MiseAJour.Fenetre?> = miseAJour.fenetre
    fun dernierControleMiseAJour(): Long = miseAJour.dernierControle

    /** Ce que la fenêtre annonce avant « Mettre à jour » : fermeture, confirmation d'Android, réouverture. */
    fun texteInstallationMiseAJour(tele: Boolean): String = be.sebo.besoplayer.util.MiseAJour.texteInstallation(
        sansConfirmation = miseAJour.sansConfirmationPossible,
        sdk = android.os.Build.VERSION.SDK_INT,
        tele = tele,
        notifications = miseAJour.notificationsPermises
    )

    init {
        if (miseAJour.actif && miseAJour.prendreLaMain(this)) {
            viewModelScope.launch {
                miseAJour.preparer()
                launch { miseAJour.messages.collect { _statusMessage.emit(it) } }
                // L'écran se pose d'abord
                kotlinx.coroutines.delay(4_000)
                // Première ouverture après une mise à jour : ce qui a changé (fenêtre), sinon un message court
                miseAJour.apresMiseAJour()?.let { apres ->
                    val note = apres.fenetre
                    if (note == null) {
                        _statusMessage.emit(apres.message)
                    } else {
                        attendreMomentFenetreMiseAJour()
                        miseAJour.montrer(note)
                    }
                }
                while (isActive) {
                    miseAJour.fenetre.first { it == null }
                    attendreMomentFenetreMiseAJour()
                    if (miseAJour.auto.value && !miseAJour.reporteeAujourdhui()) {
                        if (be.sebo.besoplayer.util.MiseAJour.doitControler(miseAJour.dernierControle, System.currentTimeMillis())) {
                            miseAJour.verifier()
                        }
                        // Le contrôle a pu durer : l'écran et la lecture sont regardés de nouveau
                        val moment = miseAJour.visible.value && !_videoEnCours.value && miseAJour.fenetre.value == null
                        if (moment && !miseAJour.reporteeAujourdhui()) {
                            miseAJour.fenetreProposition()?.let { miseAJour.montrer(it) }
                        }
                    }
                    // Jusqu'au prochain retour dans l'appli
                    val retour = miseAJour.retours.value
                    miseAJour.retours.first { it != retour }
                }
            }
        }
    }

    /** Appli à l'écran et rien ne joue depuis 5 s (un changement de chaîne ne suffit pas). */
    private suspend fun attendreMomentFenetreMiseAJour() {
        while (true) {
            miseAJour.visible.first { it }
            be.sebo.besoplayer.util.HorsVideo.attendreCalme(_videoEnCours, be.sebo.besoplayer.util.MiseAJour.CALME_MS)
            if (miseAJour.visible.value) return
        }
    }

    /** Fenêtre : « Mettre à jour » (ou « Réessayer ») : télécharge, vérifie, installe. */
    fun accepterMiseAJour() {
        viewModelScope.launch {
            // Écran « Installer » d'Android déjà reçu (télé) : on le remontre
            if (miseAJour.ouvrirConfirmation()) return@launch
            if (miseAJour.telechargerVersion()) miseAJour.installer()
        }
    }

    /** Fenêtre : « Plus tard » (ou Retour) : plus de fenêtre avant demain, Réglages > À propos reste possible. */
    fun reporterMiseAJour() {
        miseAJour.reporter()
        miseAJour.fermerFenetre()
        viewModelScope.launch {
            _statusMessage.emit("Mise à jour reportée à demain · Réglages > À propos pour l'installer avant")
        }
    }

    /** Fenêtre de ce qui a changé : « OK ». */
    fun fermerFenetreMiseAJour() = miseAJour.fermerFenetre()

    /** Réglages > À propos : « Rechercher une mise à jour » : contrôle tout de suite, fenêtre s'il y a du neuf. */
    fun verifierMiseAJour() {
        viewModelScope.launch {
            if (miseAJour.verifier()) miseAJour.fenetreProposition()?.let { miseAJour.montrer(it) }
        }
    }

    /** Réglages > À propos : « Installer la version … » : la fenêtre, et le téléchargement commence tout de suite. */
    fun installerMiseAJour() {
        viewModelScope.launch {
            val fenetre = miseAJour.fenetreProposition()
                ?: if (miseAJour.verifier()) miseAJour.fenetreProposition() else null
            fenetre?.let { miseAJour.montrer(it) }
            if (miseAJour.ouvrirConfirmation()) return@launch
            if (miseAJour.telechargerVersion()) miseAJour.installer()
        }
    }

    fun setMajAuto(valeur: Boolean) = miseAJour.setAuto(valeur)
    private val ecouteEcranTele = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> noterVeilleTele()
                Intent.ACTION_SCREEN_ON -> noterReveilTele()
            }
        }
    }

    /** Une chaîne en direct (radio comprise), pas un film ni un épisode : comme le garde-fou du direct. */
    private fun estDirect(item: PlaylistItem): Boolean = !isMovieItem(item) && !isSeriesItem(item)

    private fun noterVeilleTele() {
        if (!relanceReveilTele.value) {
            repriseReveil.oublier()
            Log.w("PlayerViewModel", "Veille de la télé : relance au réveil désactivée dans les réglages")
            be.sebo.besoplayer.util.BoiteNoire.evenement("Veille de la télé : relance au réveil désactivée dans les réglages")
            return
        }
        val video = _currentChannel.value
        val direct = video?.takeIf { estDirect(it) }
        val enCours = direct?.takeIf { _videoEnCours.value }?.id
        val retenu = repriseReveil.veille(enCours, video?.id, android.os.SystemClock.elapsedRealtime())
        val texte = if (retenu != null && direct != null) "Veille de la télé pendant « ${direct.title} » : relance au réveil"
            else "Veille de la télé : aucun direct à reprendre"
        Log.w("PlayerViewModel", texte)
        be.sebo.besoplayer.util.BoiteNoire.evenement(texte)
    }

    private fun noterReveilTele() {
        repriseReveil.reveil(android.os.SystemClock.elapsedRealtime())
        val retenu = repriseReveil.retenu
        if (retenu != null) {
            Log.w("PlayerViewModel", "Réveil de la télé, direct à reprendre : $retenu (appli à l'écran : ${_appliVisible.value})")
            be.sebo.besoplayer.util.BoiteNoire.evenement("Réveil de la télé : relance dès que l'appli est à l'écran")
        }
        if (_appliVisible.value) relancerApresReveil()
    }

    /** Télé réveillée et appli à l'écran : le direct retenu à la veille repart, une seule fois (util/RepriseReveil). */
    private fun relancerApresReveil() {
        if (!isTvDevice) return
        // Réglage éteint entre la veille et le retour dans l'appli : rien ne repart
        if (!relanceReveilTele.value) { repriseReveil.oublier(); return }
        val video = _currentChannel.value
        val id = repriseReveil.aRelancer(video?.id, _videoEnCours.value, android.os.SystemClock.elapsedRealtime()) ?: return
        if (video == null || video.id != id) return
        Log.w("PlayerViewModel", "Réveil de la télé : je relance ${video.title}")
        be.sebo.besoplayer.util.BoiteNoire.evenement("Réveil de la télé : je relance « ${video.title} »")
        currentRetryCount = 0
        retryJob?.cancel()
        // Même chemin que le garde-fou du direct : nouveau lien demandé au serveur, écran laissé tel quel
        startPlayback(video, isRetry = true, forceFullscreen = !_isSplitMode.value)
    }

    private fun majVideoEnCours() {
        val etat = player.playbackState
        val avant = _videoEnCours.value
        _videoEnCours.value = player.playWhenReady && (etat == Player.STATE_READY || etat == Player.STATE_BUFFERING)
        // Réveil de la télé : un direct qui cesse de jouer juste avant l'écran éteint compte comme regardé à la veille
        // (l'arrêt envoyé par la télé peut précéder l'annonce de l'écran éteint)
        if (isTvDevice && avant && !_videoEnCours.value) {
            _currentChannel.value?.takeIf { estDirect(it) }?.let {
                repriseReveil.directInterrompu(it.id, android.os.SystemClock.elapsedRealtime())
            }
        }
        // Boîte noire de la télé (util/BoiteNoire, 28/11/2026)
        be.sebo.besoplayer.util.BoiteNoire.etatLecture = when {
            etat == Player.STATE_READY && player.playWhenReady -> "lit"
            etat == Player.STATE_BUFFERING && player.playWhenReady -> "recharge"
            etat == Player.STATE_READY || etat == Player.STATE_BUFFERING -> "pause"
            else -> "arrêt"
        }
    }

    // Dernier état du lecteur vu par l'écoute : un passage de « lit » à « en attente » est un rechargement
    // (boîte noire, 28/11/2026). Le premier chargement d'une vidéo, lui, n'en est pas un.
    private var dernierEtatLecteur = Player.STATE_IDLE

    /**
     * Direct en attente depuis 20 s : on le relance, avec le même compteur que la reprise sur erreur (27/11/2026).
     * Le 27/11 de 18:03 à 18:08, TF1 est restée figée 5 minutes sur la Bravia : lecteur en attente, aucune connexion
     * ouverte, aucune erreur. La reprise sur erreur ne se déclenchait donc jamais ; il a fallu changer de chaîne.
     * Films et épisodes ne sont pas concernés (une attente y est souvent un saut dans la vidéo).
     */
    private fun surveillerDirect(etat: Int) {
        if (etat != Player.STATE_BUFFERING || !player.playWhenReady) {
            gardeFouDirectJob?.cancel()
            gardeFouDirectJob = null
            return
        }
        if (gardeFouDirectJob?.isActive == true) return
        val item = _currentChannel.value ?: return
        if (isMovieItem(item) || isSeriesItem(item)) return
        val debut = android.os.SystemClock.elapsedRealtime()
        gardeFouDirectJob = viewModelScope.launch {
            kotlinx.coroutines.delay(be.sebo.besoplayer.util.GardeFouDirect.ATTENTE_MAX_MS)
            val toujoursEnAttente = player.playbackState == Player.STATE_BUFFERING && player.playWhenReady &&
                _currentChannel.value?.id == item.id
            if (!toujoursEnAttente) return@launch
            if (!be.sebo.besoplayer.util.GardeFouDirect.doitRelancer(
                    enAttenteDepuisMs = debut,
                    maintenantMs = android.os.SystemClock.elapsedRealtime(),
                    relancesFaites = currentRetryCount,
                    relancesMax = MAX_RETRIES
                )) {
                Log.w("PlayerViewModel", "Garde-fou direct : ${item.title} toujours en attente, plus de relance ($currentRetryCount/$MAX_RETRIES)")
                return@launch
            }
            currentRetryCount++
            Log.w("PlayerViewModel", "Garde-fou direct : ${item.title} en attente depuis 20 s, relance $currentRetryCount/$MAX_RETRIES")
            be.sebo.besoplayer.util.BoiteNoire.evenement("Garde-fou : chaîne figée 20 s, relance $currentRetryCount/$MAX_RETRIES")
            _statusMessage.emit("⚠️ Chaîne figée. Relance $currentRetryCount/$MAX_RETRIES...")
            retryJob?.cancel()
            // La relance repasse par « en attente » : la surveillance suivante doit pouvoir démarrer (et ne pas
            // annuler celle-ci en cours de route)
            gardeFouDirectJob = null
            startPlayback(item, isRetry = true, forceFullscreen = !_isSplitMode.value)
        }
    }

    private var currentTraktMovie: be.sebo.besoplayer.data.trakt.TraktMovie? = null
    private var currentTraktShow: be.sebo.besoplayer.data.trakt.TraktShow? = null
    private var currentTraktEpisode: be.sebo.besoplayer.data.trakt.TraktEpisode? = null

    val allAccounts = accountRepository.allAccounts

    // Numéros TheMovieDB de la recherche en cours (29/11/2026, util/RechercheComptes) : films dans Films, séries dans
    // Séries. Calculés à part : la liste montre d'abord les résultats trouvés par le titre, puis, dès leur arrivée,
    // ceux trouvés par numéro, en tête. Une nouvelle recherche annule la demande précédente (mapLatest).
    private data class NumerosRecherche(val requete: String, val ecran: Screen, val numeros: List<String>)

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val numerosTmdbRecherche: StateFlow<NumerosRecherche> =
        combine(debouncedSearchQuery, _currentScreen) { q, s -> q to s }
            .distinctUntilChanged()
            .mapLatest { (q, s) ->
                val serie = when (s) {
                    Screen.MOVIES -> false
                    Screen.SERIES -> true
                    else -> null
                }
                val tape = RechercheComptes.numeroTape(q)
                val numeros = when {
                    serie == null -> emptyList()
                    tape != null -> listOf(tape)
                    RechercheComptes.interrogerTmdb(q) -> tmdbRepository.numerosRecherche(q, serie)
                    else -> emptyList()
                }
                NumerosRecherche(q, s, numeros)
            }
            .flowOn(Dispatchers.IO)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), NumerosRecherche("", Screen.HOME, emptyList()))

    // 29/11/2026 : les listes complètes des comptes (_allLiveItems, _allVodItems, _allSeriesItems) ne font plus partie
    // de ce calcul : la recherche passe par l'index. Avant, chaque liste chargée en fond (8 comptes sur la télé)
    // relançait tout le calcul de la liste affichée.
    @Suppress("UNCHECKED_CAST")
    val filteredPlaylist: StateFlow<List<PlaylistItem>> = combine(
        _playlist, _radios, _currentFolderItems, _isInsideFolder, _currentScreen, filteredFavoritesList, _history, debouncedSearchQuery, _currentAccount,
        numerosTmdbRecherche, _hiddenGroups, _activeAccounts, _isShowingMergedAccounts, _expandedAccountIdInMergedMode,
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
        val tmdbNumeros = args[9] as NumerosRecherche
        val hidden = args[10] as Set<String>
        val activeAccs = args[11] as List<M3UAccount>
        val showingMerged = args[12] as Boolean
        val expandedAccId = args[13] as Long?
        val downloadItems = args[14] as List<PlaylistItem>
        val searchTmdbId = args[15] as String?
        // _uiRefreshSignal est args[16], on ne l'utilise pas directement, sa simple présence force le recalcul

        // Calculer le filtrage sur un thread de calcul (Default) pour éviter les lags/crashs UI
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val baseList = when {
                inside -> folderItems
                showingMerged && query.isBlank() && activeAccs.size > 1 && (screen == Screen.CHANNELS || screen == Screen.MOVIES || screen == Screen.SERIES) -> {
                    val resultList = mutableListOf<PlaylistItem>()
                    activeAccs.forEach { acc ->
                        resultList.add(PlaylistItem(
                            id = be.sebo.besoplayer.util.RetourServeur.ligne(acc.id),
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
                // (29/11/2026) Plus de branche « recherche globale » sur les listes complètes en mémoire : la recherche
                // passe par l'index de tous les comptes actifs, plus bas ; la liste affichée ne sert qu'au repli.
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

                // 1. Index de l'appareil. Chaînes, films et séries (29/11/2026, util/RechercheComptes) : TOUS les comptes
                // actifs (règle de sebo1982), par le titre et, pour les films et les séries, par les numéros
                // TheMovieDB en tête. Avant : l'index du seul compte affiché, et à chaque lettre le chargement en
                // mémoire des listes complètes des autres comptes (setSearchQuery), pour le repli ci-dessous.
                val sectionIndex = categoryType?.takeIf { it == "live" || it == "vod" || it == "series" }
                val ftsResults = if (sectionIndex != null) {
                    val debut = System.currentTimeMillis()
                    val comptes = activeAccs.map { it.id }
                    val types = RechercheComptes.typesIndex(sectionIndex)
                    val garder: (String, PlaylistItem) -> Boolean = { type, item ->
                        RechercheComptes.garderPourSection(type, sectionIndex, isMovieItem(item), isSeriesItem(item), item.isRadio)
                    }
                    val numeros: List<String> = when {
                        sectionIndex == "live" -> emptyList()
                        searchTmdbId != null -> listOf(searchTmdbId)
                        tmdbNumeros.requete == query && tmdbNumeros.ecran == screen -> tmdbNumeros.numeros
                        else -> emptyList()
                    }
                    val parNumero = playlistSearchRepository.parNumerosTmdb(
                        RechercheComptes.numerosPourIndex(numeros), comptes, types, 300, garder
                    )
                    val parTitre = playlistSearchRepository.rechercherDansComptes(query, comptes, types, 500, garder)
                    val resultats = RechercheComptes.fusionner(parNumero, parTitre, 500)
                    be.sebo.besoplayer.util.BoiteNoire.evenement(
                        "Recherche $sectionIndex : ${resultats.size} résultats (${parNumero.size} par TheMovieDB), " +
                            "${comptes.size} comptes, " + be.sebo.besoplayer.util.BoiteNoireTexte.secondes(System.currentTimeMillis() - debut)
                    )
                    resultats
                } else if (searchTmdbId == null) {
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
                            val score = be.sebo.besoplayer.util.FuzzySearchUtils.calculateScore(query, item.title, item.group)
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

    // Lecture des titres, classement et identifiants de progression : util/TitresMedia
    // (sortis d'ici le 16/11/2026, à l'identique). Ces relais gardent les noms utilisés partout.
    private fun cleanTitle(title: String): String = TitresMedia.cleanTitle(title)

    private fun extractYear(title: String): Int? = TitresMedia.extractYear(title)

    private fun parseSeriesName(title: String): String = TitresMedia.parseSeriesName(title)

    private fun parseSeasonNumber(title: String, group: String? = null, id: String? = null): String? =
        TitresMedia.parseSeasonNumber(title, group, id)

    private fun parseEpisodeNumber(title: String): String = TitresMedia.parseEpisodeNumber(title)

    fun getUniversalId(item: PlaylistItem): String = TitresMedia.getUniversalId(item)

    /**
     * Tente d'assigner un TMDB ID à un item en le comparant aux tendances actuelles
     * Améliore la précision de recherche en mémorisant l'ID dès l'indexation.
     */
    /** Une tendance TheMovieDB prête à comparer : titre en minuscules et année calculés une seule fois. */
    private class TendancePreparee(val source: be.sebo.besoplayer.data.model.TmdbItem, val titre: String, val annee: Int?)
    private class TendancesPreparees(val liste: List<be.sebo.besoplayer.data.model.TmdbItem>, val entrees: List<TendancePreparee>)
    @Volatile private var tendancesSeriesPreparees: TendancesPreparees? = null
    @Volatile private var tendancesFilmsPreparees: TendancesPreparees? = null

    /** Reprend la préparation tant que la liste des tendances est la même (même objet), sinon la refait. */
    private fun preparerTendances(
        liste: List<be.sebo.besoplayer.data.model.TmdbItem>,
        actuelle: TendancesPreparees?
    ): TendancesPreparees =
        if (actuelle != null && actuelle.liste === liste) actuelle
        else TendancesPreparees(liste, liste.map { t ->
            TendancePreparee(t, t.getDisplayName().lowercase(), (t.releaseDate ?: t.firstAirDate)?.take(4)?.toIntOrNull())
        })

    private fun enrichItemWithTmdbId(item: PlaylistItem): PlaylistItem {
        if (!item.tmdbId.isNullOrBlank() && item.tmdbId != "0") return item

        val isMovie = isMovieItem(item)
        val isSeries = isSeriesItem(item)

        if (!isMovie && !isSeries) return item

        val trending = if (isSeries) _trendingSeries.value else _trendingMovies.value
        if (trending.isEmpty()) return item
        // Tendances préparées une seule fois par liste (27/11/2026) : avant, chaque série d'une mise à jour recalculait
        // le nom et l'année de chaque tendance, puis les comparait sans tenir compte de la casse, caractère par
        // caractère. Sur la Bravia, la mise à jour des séries de Prime occupait la télé 4 minutes pendant une chaîne.
        val tendances = if (isSeries) {
            preparerTendances(trending, tendancesSeriesPreparees).also { tendancesSeriesPreparees = it }
        } else {
            preparerTendances(trending, tendancesFilmsPreparees).also { tendancesFilmsPreparees = it }
        }

        val cleanedTitle = cleanTitle(item.title).lowercase()
        val year = extractYear(item.title)

        val match = tendances.entrees.find { t ->
            val tTitle = t.titre

            // Match exact cleaned title ou forte contenance (les deux titres sont déjà en minuscules)
            val titleMatch = cleanedTitle == tTitle ||
                            (cleanedTitle.length > 3 && tTitle.contains(cleanedTitle)) ||
                            (tTitle.length > 3 && cleanedTitle.contains(tTitle))

            if (titleMatch) {
                if (year != null && t.annee != null) {
                    year == t.annee // Précision par année si disponible
                } else true
            } else false
        }?.source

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

    fun isMovieItem(item: PlaylistItem): Boolean = TitresMedia.isMovieItem(item)

    fun isSeriesItem(item: PlaylistItem): Boolean = TitresMedia.isSeriesItem(item)

    fun isEpisode(item: PlaylistItem): Boolean = TitresMedia.isEpisode(item)

    private fun checkAdultKeywords(title: String?, group: String?): Boolean = TitresMedia.checkAdultKeywords(title, group)

    private fun updateCombinedItems() {
        viewModelScope.launch(Dispatchers.Default) {
            val activeIds = _activeAccounts.value.map { it.id }.toSet()

            // Parcours sous le verrou de chaque mémoire (Collections.synchronizedMap ne protège pas un parcours) :
            // en ordre d'accès, une simple lecture ailleurs (get) la modifie. C'était la cause des
            // ConcurrentModificationException de la TV (11 plantages du 13 au 18/11/2026). Les listes elles-mêmes
            // ne changent pas (remplacées en bloc) : on les aplatit hors du verrou.
            fun listesActives(cache: MutableMap<Long, List<PlaylistItem>>): List<List<PlaylistItem>> =
                synchronized(cache) { cache.entries.filter { it.key in activeIds }.map { it.value } }

            val newLive = listesActives(cacheAllLivePerAccount).flatten()
            if (_allLiveItems.value.size != newLive.size) {
                _allLiveItems.value = newLive
            }

            val newVod = listesActives(cacheAllVodPerAccount).flatten()
            if (_allVodItems.value.size != newVod.size) {
                _allVodItems.value = newVod
            }

            val newSeries = listesActives(cacheAllSeriesPerAccount).flatten()
            if (_allSeriesItems.value.size != newSeries.size) {
                _allSeriesItems.value = newSeries
            }
        }
    }

    fun toggleAccountActivation(account: M3UAccount) {
        viewModelScope.launch {
            // Réactiver un compte désactivé par ses refus : il repart de zéro (07/12/2026)
            if (!account.isActive) effacerRefus(account.id)
            accountRepository.toggleAccountActive(account.id, !account.isActive)
        }
    }

    init {
        val sessionToken = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        MediaController.Builder(context, sessionToken).buildAsync().addListener({}, MoreExecutors.directExecutor())

        viewModelScope.launch {
            settingsDataStore.pinnedHomeFolders.collect { set ->
                val lus = set.mapNotNull { json ->
                    try {
                        gson.fromJson(json, PinnedFolder::class.java)?.let { it to json }
                    } catch (e: Exception) {
                        null
                    }
                }
                // Le texte enregistré de chaque épinglé, pour le retirer ou le remplacer tel quel (07/12/2026)
                val textes = lus.groupBy({ cleFicheDossier(it.first) }, { it.second }).mapValues { it.value.toSet() }
                textesEpingles.keys.retainAll(textes.keys)
                textesEpingles.putAll(textes)
                // Un même titre épinglé deux fois (avant le 07/12/2026) : une seule carte
                _pinnedHomeFolders.value = lus.map { it.first }.distinctBy { cleFicheDossier(it) }
            }
        }

        // Connexion Trakt perdue (renouvellement refusé, 24/11/2026) : on le dit au lieu de se taire.
        viewModelScope.launch {
            traktRepository.messages.collect { _statusMessage.emit(it) }
        }

        // « Vu » marqués qui n'ont pas pu partir vers Trakt (réseau, Trakt en panne) : renvoyés une fois l'appli
        // installée, loin du démarrage (02/12/2026). Quelques petites demandes réseau, rien sur le fil de l'écran.
        viewModelScope.launch {
            kotlinx.coroutines.delay(90_000)
            traktVuEnvoi.reprendre()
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

        // Réveil de la télé (06/12/2026, util/RepriseReveil) : écran éteint = mise en veille, écran rallumé = réveil.
        // Annonces du système, reçues tant que l'appli vit (elle reste en mémoire pendant la veille : 6 et 12 h vues).
        if (isTvDevice) {
            ContextCompat.registerReceiver(
                context,
                ecouteEcranTele,
                IntentFilter().apply {
                    addAction(Intent.ACTION_SCREEN_OFF)
                    addAction(Intent.ACTION_SCREEN_ON)
                },
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
        }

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
                // Le message part sur l'écran affiché ; un message « en cours » resté sur un autre écran est retiré
                // (sa suite tombait souvent ailleurs et il restait pour toujours, 21/11/2026 : MessagesEcrans)
                var enCours = messagesEnCoursEmis
                _screenStatuses.update { statuts ->
                    val r = be.sebo.besoplayer.util.MessagesEcrans.apresMessage(statuts, messagesEnCoursEmis, screen, msg)
                    enCours = r.enCoursEmis
                    r.statuts
                }
                messagesEnCoursEmis = enCours

                // Chaque message a une durée : 3,5 s pour un message final, comme avant ; au plus 15 s pour un
                // message « en cours » (avant : aucune). On ne retire que s'il n'a pas été remplacé entre-temps.
                launch {
                    kotlinx.coroutines.delay(be.sebo.besoplayer.util.MessagesEcrans.duree(msg))
                    _screenStatuses.update { be.sebo.besoplayer.util.MessagesEcrans.retirerSiInchange(it, screen, msg) }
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

        // Guide (différé au démarrage) : émission en cours recalculée chaque minute, et aussitôt que l'écran en montre
        // plus (sortie du plein écran, retour dans l'appli). Plein écran : la seule chaîne en cours ; appli cachée :
        // rien (26/11/2026, util/RythmeGuide ; avant, toute la liste chaque minute, même en plein écran).
        viewModelScope.launch {
            kotlinx.coroutines.delay(8000)
            while (true) {
                val portee = porteeGuide.value
                updateEpgSnapshot(portee)
                kotlinx.coroutines.withTimeoutOrNull(60_000L) {
                    porteeGuide.first { be.sebo.besoplayer.util.RythmeGuide.plusLarge(it, portee) }
                }
            }
        }

        // Lancer l'initialisation des comptes de manière différée
        viewModelScope.launch {
            kotlinx.coroutines.delay(3000)
            accountRepository.activeAccounts.collect { accounts ->
                _activeAccounts.value = accounts
                enregistrerIdentitesStalker(accounts)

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

                // Ajuster automatiquement le mode fusionné si le nombre de comptes change. Seulement alors : avant le
                // 25/11/2026, chaque mise à jour d'un compte en base (date d'indexation toutes les 15 min, échéance)
                // remettait la liste des sources à la place de la catégorie choisie (util/MemoireSections).
                val nombreAvant = nombreComptesActifsVus
                nombreComptesActifsVus = accounts.size
                when (be.sebo.besoplayer.util.MemoireSections.fusionApresComptes(nombreAvant, accounts.size)) {
                    be.sebo.besoplayer.util.MemoireSections.Fusion.ACTIVER -> {
                        if (!_isInsideFolder.value) {
                            _isShowingMergedAccounts.value = true
                        }
                    }
                    be.sebo.besoplayer.util.MemoireSections.Fusion.DESACTIVER -> {
                        _isShowingMergedAccounts.value = false
                        // Si un seul compte reste, on le sélectionne s'il n'y en avait pas
                        if (accounts.size == 1 && _currentAccount.value == null) {
                            _currentAccount.value = accounts.first()
                            loadPlaylistForAccount(accounts.first(), shouldNavigate = false)
                        }
                    }
                    be.sebo.besoplayer.util.MemoireSections.Fusion.GARDER -> {}
                }

                // Préchargement des listes complètes des autres comptes (util/RechercheComptes.aPrecharger, 29/11/2026).
                // Télé : plus du tout (le compte affiché se charge à son ouverture, loadPlaylistForAccount). Le 29/11,
                // les 8 comptes étaient relus l'un après l'autre à chaque ouverture (6 min de calcul pendant la vidéo,
                // de 20:54 à 21:00) et 5 étaient jetés aussitôt, la mémoire de la télé n'en gardant que 3 ; le tour
                // recommençait à chaque mise à jour d'un compte en base (7 à 15 min après chaque mise à jour de listes).
                // Téléphone : une seule fois par compte et par session (après un manque de mémoire, rien n'est relu
                // d'office), et l'enrichissement TheMovieDB une seule fois à la fin, au lieu d'une fois par compte.
                var unComptePrecharge = false
                for (acc in accounts) {
                    if (RechercheComptes.aPrecharger(isTvDevice, acc.id, comptesPrecharges)) {
                        comptesPrecharges.add(acc.id)
                        preloadAccountContent(acc, enrichir = false)
                        unComptePrecharge = true
                        // Laisser un peu de répit au CPU entre chaque compte
                        kotlinx.coroutines.delay(2000)
                    }
                }
                if (unComptePrecharge) enrichAllCachedItems()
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
                    // Liste refusée (util/EchecsListes, 07/12/2026) : plus redemandée toutes les 15 min, mais 24 h après
                    // le refus, et plus du tout après 2 refus de suite (compte en erreur). Regardé ICI aussi, avant de
                    // relire l'ancienne liste sur le disque, pour ne pas la relire toutes les 15 min pour rien.
                    if (type == AccountType.XTREAM || type == AccountType.STALKER) {
                        if (acc.lastIndexedLive > 0L && now - acc.lastIndexedLive >= twentyFourHours && peutMettreAJour(acc.id, "live")) {
                            loadAllItems("live", force = false, specificAccount = acc)
                        }
                        if (acc.lastIndexedVod > 0L && now - acc.lastIndexedVod >= twentyFourHours && peutMettreAJour(acc.id, "vod")) {
                            loadAllItems("vod", force = false, specificAccount = acc)
                        }
                        if (acc.lastIndexedSeries > 0L && now - acc.lastIndexedSeries >= twentyFourHours && peutMettreAJour(acc.id, "series")) {
                            loadAllItems("series", force = false, specificAccount = acc)
                        }
                    } else if (type == AccountType.M3U || type == AccountType.ENIGMA) {
                        if (acc.lastIndexedLive > 0L && now - acc.lastIndexedLive >= twentyFourHours &&
                            peutMettreAJour(acc.id, be.sebo.besoplayer.util.EchecsListes.TYPE_M3U)) {
                            // Télé : comme pour Xtream et Stalker (loadAllItems), pas pendant une vidéo (27/11/2026),
                            // et seulement après 30 s sans vidéo (28/11/2026 : un changement de chaîne ne suffit plus).
                            // Pas d'interruption en route ici : la liste M3U s'écrit sur le disque pendant son
                            // téléchargement, l'arrêter laisserait un fichier coupé.
                            if (isTvDevice) {
                                if (_videoEnCours.value) {
                                    Log.w("PlayerViewModel", "Mise à jour de ${acc.name} reportée : vidéo en cours")
                                    be.sebo.besoplayer.util.BoiteNoire.evenement("Mise à jour M3U de ${acc.name} : reportée, vidéo en cours")
                                }
                                be.sebo.besoplayer.util.HorsVideo.attendreCalme(_videoEnCours)
                                be.sebo.besoplayer.util.BoiteNoire.evenement("Mise à jour M3U de ${acc.name} : je la fais")
                            }
                            loadPlaylist(acc.url, acc, shouldNavigate = false)
                        }
                    }
                }
                // Serveurs Enigma : index de recherche refait après 24 h (30/12/2026), à côté pour ne pas retenir la boucle
                viewModelScope.launch { indexerServeursEnigma() }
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

        // Réparation de l'index de recherche (07/12/2026, télé et téléphone), puis boîte noire de la télé (29/11/2026) :
        // pour chaque compte, combien de titres l'index contient et quelle part porte un numéro TheMovieDB (ce que la
        // recherche par TheMovieDB peut trouver). Une fois par ouverture, 2 minutes après, hors vidéo sur la télé.
        viewModelScope.launch {
            kotlinx.coroutines.delay(120_000)
            if (isTvDevice) be.sebo.besoplayer.util.HorsVideo.attendreCalme(_videoEnCours)
            reparerIndexRecherche()
            rattraperListesStalker()
            // Serveurs Enigma (30/12/2026) : rangés dans l'index s'il n'a rien pour eux, puis toutes les 24 h
            // (boucle des 15 min) ; sans cela la recherche ne trouvait aucun de leurs titres
            indexerServeursEnigma()
            if (isTvDevice) {
                val noms = try {
                    accountRepository.allAccounts.first().associate { it.id to it.name }
                } catch (e: Exception) { emptyMap() }
                playlistSearchRepository.comptageNumeros()
                    .filter { it.total > 0 }
                    .groupBy { it.accountId }
                    .forEach { (id, lignes) ->
                        val detail = lignes.sortedBy { it.categoryType }.joinToString(" ; ") {
                            // Part des titres avec acteurs (10/12/2026) : décide si un index des acteurs vaut un
                            // changement de la base (étage 2 de la recherche par acteur, util/RechercheActeur)
                            "${it.categoryType} ${it.total} dont ${RechercheComptes.part(it.avecNumero, it.total)} numérotés, " +
                                "${RechercheComptes.part(it.avecActeurs, it.total)} avec acteurs"
                        }
                        be.sebo.besoplayer.util.BoiteNoire.evenement("Index de recherche, ${id?.let { noms[it] } ?: "compte $id"} : $detail")
                    }
            }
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

        // BesoLink : état de la télé pour la télécommande du téléphone. Le téléphone le redemande lui-même
        // (toutes les 15 s à 1 min, util/RythmeBesoLink) et fait avancer la progression chaque seconde : la télé ne
        // pousse que les changements, et seulement vers un téléphone qui l'écoute (util/EtatTelecommande.kt, 20-21/11/2026).
        if (DeviceUtils.isTv(context)) {
            viewModelScope.launch {
                
                while (true) {
                    try {
                        val currentPos = player.currentPosition
                        val currentState = player.playbackState
                        val currentIsPlaying = player.isPlaying
                        
                        // Pousser seulement un changement (lecture, pause, mise en mémoire, autre chaîne, saut),
                        // et seulement si un téléphone a écrit à la télé récemment (RythmeBesoLink.ECOUTE_TELE_MS)
                        val doitEnvoyer = (currentState == Player.STATE_READY || currentState == Player.STATE_BUFFERING) &&
                            besoLink.telephoneALEcoute() &&
                            decisionEnvoiEtat.aChange(currentState, currentIsPlaying, elementTelecommande(), currentPos, android.os.SystemClock.elapsedRealtime())
                        
                        if (doitEnvoyer) {
                            envoyerEtatTelecommande()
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
                        // Masquée par Retour sur la télé : elle ne revient pas pour cette vidéo (24/11/2026)
                        val shouldShowSkip = pos < 300000L && pos < (duration - 2000L) &&
                            FenetresLecture.peutAfficher(item.id, introMasqueePour)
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
                                    // Masquée par Retour sur la télé : elle ne revient pas pour cette vidéo (24/11/2026)
                                    if (idx != -1 && idx < list.size - 1 && FenetresLecture.peutAfficher(item.id, suivantMasquePour)) {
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

        // Boîte noire de la télé (util/BoiteNoire, 28/11/2026) : images affichées et perdues par le décodeur vidéo,
        // relevées toutes les 10 s sur le fil principal (le lecteur ne se lit que là). 0 et 0 sans vidéo.
        if (isTvDevice) {
            viewModelScope.launch {
                while (true) {
                    kotlinx.coroutines.delay(10_000)
                    try {
                        val compteurs = player.videoDecoderCounters
                        if (compteurs != null) {
                            compteurs.ensureUpdated()
                            be.sebo.besoplayer.util.BoiteNoire.noterImages(
                                compteurs.renderedOutputBufferCount.toLong(),
                                compteurs.droppedBufferCount.toLong()
                            )
                        } else {
                            be.sebo.besoplayer.util.BoiteNoire.noterImages(0L, 0L)
                        }
                    } catch (e: Exception) {
                        if (MessageErreur.estAnnulation(e)) throw e
                    }
                }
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
                be.sebo.besoplayer.util.BoiteNoire.noterErreur(
                    "Erreur de lecture ${error.errorCodeName}" + (statusCode?.let { " (HTTP $it)" } ?: "") +
                        " · reprise ${currentRetryCount + 1}/$MAX_RETRIES"
                )

                val item = _currentChannel.value
                if (item != null && currentRetryCount < MAX_RETRIES) {
                    currentRetryCount++
                    retryJob?.cancel()
                    retryJob = viewModelScope.launch {
                        _statusMessage.emit("⚠️ ${statusPrefix}Flux interrompu. Tentative de reconnexion $currentRetryCount/$MAX_RETRIES...")
                        kotlinx.coroutines.delay(2000)
                        // On retente la lecture complète (nouvelle résolution de lien).
                        // Un direct repart au direct : une position y ferait ouvrir deux connexions (PositionDepart)
                        startPlayback(item, PositionDepart.depart(item, player.currentPosition), isRetry = true, forceFullscreen = !_isSplitMode.value)
                    }
                } else {
                    CrashJournal.note("Lecture", error, error.errorCodeName)
                    montrerErreur("Erreur : " + MessageErreur.lecture(error.errorCode, statusCode))
                    currentRetryCount = 0
                    if (item != null) {
                        autoStopJob?.cancel()
                        autoStopJob = viewModelScope.launch {
                            // On ne fait plus d'emit ici car l'UI affiche déjà l'erreur via PlayerUIState.Error
                            // de manière plus discrète dans le coin droit, évitant le double emploi.
                            // _statusMessage.emit("${statusPrefix}Impossible de charger le flux ❌")
                            kotlinx.coroutines.delay(3000)
                            // Ne pas couper une lecture qui a repris entre-temps
                            if (_currentChannel.value?.id == item.id && !player.isPlaying) {
                                stopAndShowMenu()
                            }
                        }
                    }
                }
            }

            override fun onPlaybackStateChanged(state: Int) {
                majVideoEnCours()
                surveillerDirect(state)
                // Boîte noire (28/11/2026) : rechargement en pleine lecture, et titre de ce qui joue
                if (state == Player.STATE_BUFFERING && dernierEtatLecteur == Player.STATE_READY && player.playWhenReady) {
                    be.sebo.besoplayer.util.BoiteNoire.noterRecharge()
                }
                if (state == Player.STATE_READY) {
                    be.sebo.besoplayer.util.BoiteNoire.titre = _currentChannel.value?.title.orEmpty()
                }
                dernierEtatLecteur = state
                if (state == Player.STATE_READY) {
                    _playerState.value = PlayerUIState.Playing
                    if (currentRetryCount > 0) {
                        viewModelScope.launch { _statusMessage.emit("Flux rétabli ✅") }
                    }
                    currentRetryCount = 0 // Réinitialiser en cas de succès
                }
                else if (state == Player.STATE_BUFFERING) _playerState.value = PlayerUIState.Loading("Mise en mémoire tampon...")
                // Lecteur arrêté ou vidéo finie pendant une mise en mémoire tampon : le message n'a plus lieu d'être
                // (avant le 21/11/2026, « Mise en mémoire tampon... » restait sur les menus jusqu'à la vidéo suivante).
                // Une erreur, elle, reste le temps prévu par montrerErreur.
                else if ((state == Player.STATE_IDLE || state == Player.STATE_ENDED) && _playerState.value is PlayerUIState.Loading) {
                    _playerState.value = PlayerUIState.Idle
                }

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

            // Progression enregistrée aussi pendant la lecture et à chaque pause (21/11/2026, voir suivreProgression)
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                majVideoEnCours()
                suivreProgression(isPlaying)
            }

            // Télé : la vidéo en pause sous les menus reprend (touche lecture, télécommande du téléphone, widget) :
            // on revient à elle en plein écran, au lieu de la laisser tourner derrière les menus (22/11/2026)
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                majVideoEnCours()
                surveillerDirect(player.playbackState)
                if (playWhenReady && _menusSurVideoEnPause.value) quitterMenusPourLaVideo()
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

    private fun extractTechnicalId(id: String, prefix: String, accountId: Long?): String =
        TitresMedia.extractTechnicalId(id, prefix, accountId)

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

    // (updateWorkProgressState retiré le 21/11/2026 : chaque travail rend maintenant son jeton, voir travaux)

    private var effacerErreurJob: kotlinx.coroutines.Job? = null

    /**
     * Carte rouge d'erreur, effacée d'elle-même après MessagesEcrans.DUREE_ERREUR_LECTURE_MS si rien ne l'a
     * remplacée. Avant le 21/11/2026, elle restait sur les menus jusqu'à la vidéo suivante (l'arrêt automatique
     * après une erreur ne remettait pas l'état à zéro).
     */
    private fun montrerErreur(message: String) {
        val erreur = PlayerUIState.Error(message)
        _playerState.value = erreur
        effacerErreurJob?.cancel()
        effacerErreurJob = viewModelScope.launch {
            kotlinx.coroutines.delay(be.sebo.besoplayer.util.MessagesEcrans.DUREE_ERREUR_LECTURE_MS)
            if (_playerState.value === erreur) _playerState.value = PlayerUIState.Idle
        }
    }

    /**
     * Déclare au dépôt Stalker l'identité de la box (sn, device_id, device_id2, stb_type ; connexion et agent depuis le
     * 21/12/2026) de chaque compte Stalker actif.
     */
    private fun enregistrerIdentitesStalker(accounts: List<M3UAccount>) {
        accounts.forEach { c ->
            if (c.getAccountType() == be.sebo.besoplayer.data.model.AccountType.STALKER) {
                stalkerRepository.enregistrerCompte(c)
            }
        }
    }

    fun refreshUi() {
        viewModelScope.launch(Dispatchers.IO) {
            val accounts = accountRepository.activeAccounts.first()
            _activeAccounts.value = accounts
            enregistrerIdentitesStalker(accounts)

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
        screenMergedMode.clear()
        screenExpandedAccount.clear()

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
            prechargementJob?.cancel()
            // 1. HANDSHAKE / CONNEXION (Essentiel avant tout chargement), montrée par la carte des travaux le temps
            // qu'elle dure (plus de message d'écran « Connexion au serveur... », qui restait affiché après elle).
            val connexion = viewModelScope.launch {
                travaux.pendant("Connexion au serveur ${account.name}...") {
                    if (account.getAccountType() == AccountType.STALKER) {
                        stalkerRepository.testConnection(account.url, account.macAddress.orEmpty())
                        val currentExpiry = stalkerRepository.getExpirationDate()
                        if (currentExpiry.isNotBlank() && currentExpiry != account.expiryDate) {
                            accountRepository.updateAccount(account.copy(expiryDate = currentExpiry))
                        }
                    }
                }
            }
            handshakeJob = connexion

            // 2. DÉMARRAGE DU CHARGEMENT SÉQUENTIEL, une fois connecté, À PART de la connexion.
            // Avant le 21/11/2026, il tournait DANS la connexion, alors que preloadAccountContent et loadAllItems
            // attendent la fin de la connexion (handshakeJob.join()) : la connexion s'attendait elle-même et ne
            // finissait jamais. D'où le « travail en cours » allumé en permanence (message figé en bas à droite),
            // l'indexation de plus de 24 h bloquée pour le compte courant, et l'écoute des comptes figée au démarrage.
            prechargementJob = viewModelScope.launch {
                connexion.join()
                if (!connexion.isCancelled) preloadAccountContent(account)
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
        // 0. « Actualiser » efface les refus notés et sort le compte de l'erreur (util/EchecsListes, 07/12/2026) ; un
        // compte désactivé par ses refus est réactivé (sinon le message partirait et le compte resterait éteint).
        // La réactivation se fait plus bas, dans la même écriture que les dates remises à zéro : une écriture à part
        // serait écrasée par celle-ci, faite avec l'ancien état du compte.
        val desactiveParRefus = !account.isActive && compteEnErreur(account.id)
        effacerRefus(account.id)

        // 1. Les copies gardées du compte ne servent plus sans redemander au serveur, et la session Stalker est oubliée ;
        // rien n'est effacé avant d'avoir mieux (util/ListesGardees, règle de sebo1982 du 14/12/2026). Avant, un
        // testConnection lancé à part ne changeait rien aux copies : « Actualiser » relisait les mêmes pendant 24 h.
        // Lancé tout de suite (Main.immediate) : les copies sont marquées avant que le rechargement ne parte.
        when (account.getAccountType()) {
            AccountType.STALKER -> viewModelScope.launch { stalkerRepository.actualiser(account.url, account.macAddress.orEmpty()) }
            AccountType.XTREAM -> {
                val (u, p) = getEffectiveCredentials(account)
                xtreamRepository.actualiser(extractBaseUrl(account.url) ?: "", u ?: "", p ?: "")
            }
            else -> {}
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

        // 3. Pour M3U & ENIGMA, la liste gardée sur le disque est marquée ancienne au lieu d'être effacée (14/12/2026) :
        // elle reste affichée pendant le téléchargement, et une liste vide ne la remplace pas (util/EchecsListes). Si
        // Android refuse de changer sa date, elle est effacée comme avant.
        if (account.getAccountType() == AccountType.M3U || account.getAccountType() == AccountType.ENIGMA) {
            val cacheFileName = "playlist_${account.url.trim().hashCode()}.m3u"
            val cacheFile = File(context.cacheDir, cacheFileName)
            if (cacheFile.exists() && !cacheFile.setLastModified(1_000L)) cacheFile.delete()
        }

        // Réinitialiser les horodatages pour forcer l'indexation complète
        val resetAccount = account.copy(
            lastIndexedLive = 0L, lastIndexedVod = 0L, lastIndexedSeries = 0L,
            isActive = account.isActive || desactiveParRefus
        )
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
            val plusieursComptes = _activeAccounts.value.size > 1
            val ecranDeContenu = s == Screen.CHANNELS || s == Screen.MOVIES || s == Screen.SERIES

            // 1. Sauvegarder l'état de l'ancien écran TEL QU'IL EST. Avant le 25/11/2026, avec plusieurs comptes, la
            // catégorie ouverte était refermée (et le compte replié) AVANT cette sauvegarde quand on allait vers
            // Chaînes, Films ou Séries : en revenant, la section montrait la liste des sources et la catégorie était
            // perdue (sebo1982 : « je dois revenir en arrière et recliquer dessus »). Voir util/MemoireSections.
            screenInsideFolder[oldScreen] = _isInsideFolder.value
            screenFolderItems[oldScreen] = _currentFolderItems.value
            screenPlaylist[oldScreen] = _playlist.value
            screenFolderTitle[oldScreen] = _currentFolderTitle.value
            screenFolderStacks[oldScreen] = folderItemsStack.toList()
            screenMergedMode[oldScreen] = _isShowingMergedAccounts.value
            screenExpandedAccount[oldScreen] = _expandedAccountIdInMergedMode.value
            val arrivee = be.sebo.besoplayer.util.MemoireSections.arrivee(
                dejaVisitee = screenInsideFolder.containsKey(s),
                plusieursComptes = plusieursComptes,
                ecranDeContenu = ecranDeContenu
            )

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
                when (arrivee) {
                    // Déjà vue : le compte déplié et la vue des sources reviennent aussi
                    be.sebo.besoplayer.util.MemoireSections.Arrivee.RESTAURER -> {
                        if (ecranDeContenu) {
                            _isShowingMergedAccounts.value = plusieursComptes && (screenMergedMode[s] ?: true)
                            _expandedAccountIdInMergedMode.value = screenExpandedAccount[s]
                        }
                    }
                    // Première visite avec plusieurs comptes : la liste des sources, comme avant
                    be.sebo.besoplayer.util.MemoireSections.Arrivee.RACINE_DES_COMPTES -> {
                        _isShowingMergedAccounts.value = true
                        _isInsideFolder.value = false
                        _expandedAccountIdInMergedMode.value = null
                    }
                    be.sebo.besoplayer.util.MemoireSections.Arrivee.ORDINAIRE -> {}
                }
            }
            if (!plusieursComptes) _isShowingMergedAccounts.value = false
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

    /**
     * Télé : referme le serveur déplié de la liste des sources et pose le curseur sur sa ligne (sebo1982, 07/12/2026 :
     * « un appui retour pour fermer la liste d'un serveur avant qu'un autre appui retour ne dirige vers le menu
     * latéral »). Faux si le Retour doit suivre son chemin habituel (util/RetourServeur).
     */
    private fun refermerServeurAuRetour(curseurDansLaListe: Boolean): Boolean {
        val ecran = _currentScreen.value
        val compte = be.sebo.besoplayer.util.RetourServeur.aRefermer(
            estTele = DeviceUtils.isTv(context),
            ecranDesSources = ecran == Screen.CHANNELS || ecran == Screen.MOVIES || ecran == Screen.SERIES,
            dansUnDossier = isInsideFolder.value,
            vueDesSources = _isShowingMergedAccounts.value,
            plusieursComptes = _activeAccounts.value.size > 1,
            recherche = _searchQuery.value.isNotBlank(),
            curseurDansLaListe = curseurDansLaListe,
            deplie = _expandedAccountIdInMergedMode.value
        ) ?: return false
        _expandedAccountIdInMergedMode.value = null
        poserConsigneCurseur(be.sebo.besoplayer.util.RetourServeur.ligne(compte), attendListe = true)
        Log.w("TV", "Retour : serveur $compte refermé, curseur sur sa ligne")
        return true
    }

    /**
     * Touche Retour. [curseurDansLaListe] : le curseur de la télé est dans le contenu (pas dans le menu de gauche) ;
     * seul l'écran de la télé le sait et le passe (MainPlayerScreenTv). Les autres appels gardent leur effet habituel.
     */
    fun handleBack(curseurDansLaListe: Boolean = false): Boolean {
        // 0. La page d'un acteur, dessinée par-dessus tout, se ferme d'abord (10/12/2026). Elle a son propre retour
        // (BackHandler) ; ceci est le filet si un autre retour passait avant.
        if (_pageActeur.value != null && (!_pageActeurMasquee.value || _selectedMediaDetail.value == null)) {
            fermerPageActeur()
            return true
        }
        // 1. Une fiche ouverte se ferme d'abord : elle est dessinée par-dessus tout, lecteur compris. Avant, sur la
        // télé, le retour arrêtait d'abord la vidéo (écran scindé, ou accueil) et laissait la fiche à l'écran ;
        // il fallait un deuxième appui pour la quitter (21/11/2026).
        if (selectedMediaDetail.value != null) {
            val wasInEpisodes = _isDetailsExpanded.value
            // Fiche ouverte depuis la page d'un acteur : la page revient, le curseur y retrouve son titre
            val versPageActeur = _pageActeur.value != null
            dismissMediaDetail()
            if (!wasInEpisodes && !versPageActeur) {
                poserConsigneCurseur(getFocusForContext(_currentScreen.value.name))
            }
            return true
        }

        // 1 bis. Télé, film ou épisode en pause : le retour mène aux menus sans arrêter la vidéo, puis y ramène
        // (sebo1982, 21/11/2026 : « impossible de mettre en pause puis revenir aux menus », il fallait faire stop).
        val enCours = _currentChannel.value
        when (RetourEnPause.decider(
            estTele = DeviceUtils.isTv(context),
            videoALaDemande = enCours != null && !isTvChannel(enCours),
            enPause = videoEnPause(),
            ecranScinde = _isSplitMode.value,
            barreOuMenus = _isMenuVisible.value,
            menus = _isMenuContentVisible.value,
            menusSurLaVideo = _menusSurVideoEnPause.value,
            dansUnDossier = isInsideFolder.value
        )) {
            RetourEnPause.Geste.BARRE -> { showMenu(); return true }
            RetourEnPause.Geste.MENUS -> { ouvrirMenusSurVideoEnPause(); return true }
            RetourEnPause.Geste.DOSSIER_PARENT -> { backToFolders(); return true }
            RetourEnPause.Geste.VIDEO -> { revenirAVideoEnPause(); return true }
            RetourEnPause.Geste.HABITUEL -> {}
        }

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
            // Liste des sources avec un serveur déplié : il se referme avant d'aller plus loin (07/12/2026)
            if (refermerServeurAuRetour(curseurDansLaListe)) return true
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
        // Télé seulement : sur le téléphone, l'Accueil suit la règle des autres listes (point 2), le retour ramène
        // d'abord la barre de lecture, cachée sous les listes depuis le 23/11/2026, au lieu de couper la radio.
        // Sauf une chaîne en direct passée en plein écran (menus discrets effacés après 10 s, ou 2e appui sur OK,
        // 05/12/2026) : le retour rouvre les menus, comme depuis les autres écrans (point 2), au lieu de couper la chaîne.
        val directEnPleinEcran = !_isMenuVisible.value && _currentChannel.value?.let { isTvChannel(it) } == true
        if (DeviceUtils.isTv(context) && _currentScreen.value == Screen.HOME && _currentChannel.value != null && !directEnPleinEcran) {
            stopAndShowMenu()
            return true
        }

        // 2. Si on est en train de lire une vidéo
        if (_currentChannel.value != null) {
            if (!isMenuVisible.value) {
                if (DeviceUtils.isTv(context) && _currentChannel.value?.let { isTvChannel(it) } == true) {
                    // Le curseur revient sur la chaîne qui joue, même changée en plein écran (sebo1982, 06/12/2026
                    // 22:47 : « il pourrait se rendre sur la chaîne lue directement »). Seulement dans une liste :
                    // l'Accueil n'applique pas de consigne, elle y resterait posée. Absente de la liste ouverte : la
                    // liste prend sa ligne habituelle (CurseurListe.cible).
                    if (_currentScreen.value in ecransDeListe) poserConsigneCurseur(_currentChannel.value?.id)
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
            // Liste des sources avec un serveur déplié : il se referme avant d'aller plus loin (07/12/2026)
            if (refermerServeurAuRetour(curseurDansLaListe)) return true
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
            val travail = travaux.commencer("Chargement des dossiers ${type.uppercase()}...")
            try {
                val (effUser, effPass) = getEffectiveCredentials(account)
                // Listes gardées (util/ListesGardees, 14/12/2026) : date de l'ancienne copie montrée à la place d'une
                // réponse vide (ou d'une erreur), et l'erreur s'il y en a eu une
                var gardeeDu: Long? = null
                var erreurServeur: Exception? = null
                val siGardee: (Long, Exception?) -> Unit = { date, erreur -> gardeeDu = date; erreurServeur = erreur }

                val res = when {
                    account.getAccountType() == AccountType.STALKER -> {
                        stalkerRepository.getFolders(account.url, account.macAddress.orEmpty(), type, siGardee = siGardee)
                    }
                    account.getAccountType() == AccountType.XTREAM -> {
                        val baseUrl = extractBaseUrl(account.url) ?: ""
                        val user = effUser ?: ""
                        val pass = effPass ?: ""
                        val catsRes = when(type) {
                            "live" -> xtreamRepository.getLiveCategories(baseUrl, user, pass, siGardee = siGardee)
                            "vod" -> xtreamRepository.getVodCategories(baseUrl, user, pass, siGardee = siGardee)
                            else -> xtreamRepository.getSeriesCategories(baseUrl, user, pass, siGardee = siGardee)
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
                    var list = res.getOrThrow()
                    // Enigma n'a pas de copie sur l'appareil : la dernière liste pleine de la session reste (14/12/2026)
                    if (account.getAccountType() == AccountType.ENIGMA) {
                        val cleEnigma = "dossiers_${account.id}_$type"
                        if (list.isNotEmpty()) listesPleinesEnigma[cleEnigma] = list to System.currentTimeMillis()
                        else listesPleinesEnigma[cleEnigma]?.let { (ancienne, le) -> list = ancienne; gardeeDu = le }
                    }
                    val ecranDuType = when (type) { "live" -> Screen.CHANNELS; "vod" -> Screen.MOVIES; else -> Screen.SERIES }
                    val cause = erreurServeur?.let { MessageErreur.pour(it) }
                        ?: if (account.getAccountType() == AccountType.STALKER) stalkerRepository.raisonBox(account.url, account.macAddress.orEmpty()) else null
                    if (list.isEmpty()) {
                        // Un message clair au lieu d'un écran vide (14/12/2026) ; avant : « ⚠️ Aucun dossier (catégorie) reçu du serveur. »
                        val message = be.sebo.besoplayer.util.ListesGardees.message(account.name, be.sebo.besoplayer.util.ListesGardees.Quoi.DOSSIERS, null, cause)
                        Log.w("PlayerViewModel", "Dossiers $type de ${account.name} : aucun reçu")
                        afficherPendant(ecranDuType, "⚠️ $message", be.sebo.besoplayer.util.ListesGardees.DUREE_MESSAGE_MS)
                    } else {
                        Log.d("PlayerViewModel", "Loaded ${list.size} folders for ${account.name}")
                        val date = gardeeDu
                        if (date != null) {
                            val message = be.sebo.besoplayer.util.ListesGardees.message(account.name, be.sebo.besoplayer.util.ListesGardees.Quoi.DOSSIERS, date, cause)
                            Log.w("PlayerViewModel", "Dossiers $type de ${account.name} : ancienne liste gardée")
                            afficherPendant(ecranDuType, "⚠️ $message", be.sebo.besoplayer.util.ListesGardees.DUREE_MESSAGE_MS)
                        } else {
                            _statusMessage.emit("✅ ${list.size} dossiers chargés.")
                        }
                    }
                    // Une liste vide ou gardée n'est plus mise en mémoire : revenir sur l'onglet repasse par la copie, et le
                    // serveur est redemandé 30 min après la réponse vide (Stalker et Xtream, util/ListesGardees)
                    if (list.isNotEmpty() && gardeeDu == null) cacheFolders[cacheKey] = list
                    _playlist.value = list
                    // S'assurer que le mode fusionné réagit (le message d'une liste vide ou gardée reste affiché)
                    if (list.isNotEmpty() && gardeeDu == null) _screenStatuses.update { it - _currentScreen.value }
                } else {
                    val error = res.exceptionOrNull()?.let { MessageErreur.pour(it) } ?: "Erreur inconnue"
                    val label = when (account.getAccountType()) {
                        AccountType.ENIGMA -> "Enigma"
                        AccountType.STALKER -> "Stalker"
                        else -> "Xtream"
                    }
                    _statusMessage.emit("❌ Erreur $label : $error")
                }
            } catch (e: Exception) { if (!MessageErreur.estAnnulation(e)) _statusMessage.emit("Exception dossiers ❌") }
            finally {
                activeFoldersLoading.remove(cacheKey)
                travaux.terminer(travail)
            }
        }
    }

    fun playChannel(item: PlaylistItem, program: be.sebo.besoplayer.data.model.EpgProgram? = null, forceFullscreen: Boolean = false, isAutoPlay: Boolean = false) {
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
            if (program.endTime <= now) { // Émission terminée : replay. En cours : direct (lot 4b2)
                viewModelScope.launch {
                    val account = getAccountForItem(item) ?: _currentAccount.value
                    val isSupportedAccount = account?.getAccountType() in listOf(AccountType.XTREAM, AccountType.STALKER)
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

        // Fermer les détails si ouverts, et la page d'un acteur cachée dessous (10/12/2026)
        fermerPageActeur(rouvrirFiche = false)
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

    // Un ordre « lire » du téléphone arrive deux fois sur la TV : par PlaybackService (intent vers MainActivity,
    // qui ramène l'appli au premier plan) et par l'écoute directe de handleBesoLinkCommand. Les deux passent ici,
    // et le second est écarté par filtreEnvoisBesoLink (mesuré le 20/11/2026 : deux connexions chez le fournisseur).
    /** Vidéo envoyée depuis le téléphone (BesoLink) : lancée une seule fois, en plein écran. */
    fun lireDepuisBesoLink(item: PlaylistItem, position: Long) {
        val instant = android.os.SystemClock.elapsedRealtime()
        if (filtreEnvoisBesoLink.estDoublon(item.id to position, instant)) {
            Log.w("BesoLink", "Ordre de lecture reçu en double, ignoré")
            return
        }
        libererEcranPourEnvoi()
        // Le téléphone envoie sa position même pour une chaîne en direct : appliquée à un direct, elle fait
        // rouvrir le flux une seconde fois chez le fournisseur (mesure du 20/11/2026, voir PositionDepart)
        val positionTelephone = PositionDepart.depart(item, position)
        if (!PositionDepart.chercherProgressionTele(item)) {
            playMediaDirectlyWithPosition(item, positionTelephone, forceFullscreen = true)
            return
        }
        // Film ou épisode : le téléphone envoie la position de son propre lecteur, souvent le début s'il vient de
        // le lancer pour l'envoyer. La télé reprend alors là où elle s'était arrêtée (21/11/2026, PositionDepart).
        viewModelScope.launch {
            val progression = try {
                progressionTele(item)
            } catch (e: Exception) {
                Log.w("BesoLink", "Progression de la télé illisible, position du téléphone gardée", e)
                null
            }
            val depart = PositionDepart.avecProgressionTele(positionTelephone, progression?.positionMs, progression?.durationMs)
            if (depart != positionTelephone) {
                // En avertissement : la version finale retire les journaux d'information, et cette trace sert au diagnostic
                Log.w("BesoLink", "Reprise à la position de la télé : ${depart / 1000} s (téléphone : ${positionTelephone / 1000} s)")
                // Les messages de statut de la télé ne s'affichent que dans la liste des chaînes, pas par-dessus
                // une vidéo en plein écran (constaté le 21/11/2026) : un message système reste visible partout.
                android.widget.Toast.makeText(
                    context,
                    "⏩ Reprise à ${PositionDepart.libelle(depart)}, là où la télé s'était arrêtée",
                    android.widget.Toast.LENGTH_LONG
                ).show()
            }
            playMediaDirectlyWithPosition(item, depart, forceFullscreen = true)
        }
    }

    /**
     * Une vidéo envoyée par le téléphone passe devant tout. La fiche d'un film ou d'une série et la recherche globale
     * sont dessinées par-dessus le lecteur : restées ouvertes sur la télé, elles cachaient la vidéo, le curseur
     * restait coincé dessous et le retour arrêtait la vidéo au lieu de fermer la fiche (21/11/2026).
     * La fiche ne se rouvre pas à l'arrêt de cette vidéo, même si la télé lisait avant un épisode lancé depuis une
     * fiche : la vidéo du téléphone remplace ce qu'elle faisait.
     */
    private fun libererEcranPourEnvoi() {
        fermerPageActeur(rouvrirFiche = false)
        if (_isGlobalSearchOpen.value) closeGlobalSearch()
        if (_selectedMediaDetail.value != null) dismissMediaDetail(forPlayback = false)
        _lastMediaDetailItemBeforePlayback = null
    }

    /**
     * Progression gardée par la télé pour ce film ou cet épisode (savePlaybackProgress : profil actif, identifiant
     * universel). Le profil enregistré et le profil affiché sont essayés tous les deux, au cas où la liste des
     * profils n'était pas encore chargée au moment de l'enregistrement.
     */
    private suspend fun progressionTele(item: PlaylistItem): be.sebo.besoplayer.data.model.PlaybackProgress? {
        val profils = listOf(settingsDataStore.activeProfileId.first(), activeProfile.value.id).distinct()
        val ids = listOf(getUniversalId(item), item.id).distinct()
        for (profil in profils) for (id in ids) {
            progressDao.getProgressForProfile(profil, id)?.let { return it }
        }
        return null
    }

    // forceFullscreen : une vidéo envoyée depuis le téléphone (BesoLink) s'ouvre directement en plein écran
    // sur la TV, au lieu de l'écran scindé réservé aux chaînes choisies dans la liste de la TV.
    // Retour depuis le plein écran : écran scindé avec la liste, comme d'habitude (handleBack).
    fun playMediaDirectlyWithPosition(item: PlaylistItem, position: Long, isAutoPlay: Boolean = false, forceFullscreen: Boolean = false) {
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
            startPlayback(item, startPositionMs = position, forceFullscreen = forceFullscreen)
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
                val intent = Intent(context, be.sebo.besoplayer.MainActivity::class.java).apply {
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

    /**
     * La fiche entière (saisons et épisodes compris) au lancement d'une vidéo depuis elle (17/12/2026, util/FicheGardee).
     * À part de la mémoire des fiches, qu'Android peut faire vider pendant un épisode (clearMemoryCaches) : la fiche
     * rouverte à l'arrêt se montre aussitôt avec ses saisons et ses épisodes. Gardée jusqu'à la vidéo suivante lancée
     * depuis une fiche (la reprise d'une vidéo en pause sous les menus passe par une fermeture ordinaire de la fiche).
     */
    private var ficheAvantLecture: MediaDetail? = null

    fun dismissMediaDetail(forPlayback: Boolean = false) {
        // Page d'un acteur cachée sous cette fiche (10/12/2026) : Retour la rend ; une vidéo lancée la ferme
        if (_pageActeur.value != null) {
            if (forPlayback) fermerPageActeur(rouvrirFiche = false) else _pageActeurMasquee.value = false
        }
        if (forPlayback) {
            _lastMediaDetailItemBeforePlayback = _selectedMediaDetail.value?.item
            _selectedMediaDetail.value?.let { ficheAvantLecture = it }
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
            // Fiche déjà connue avec ses saisons (mémoire, fiche gardée au lancement de la vidéo, aperçu) : montrée tout
            // de suite, puis mise à jour. Avant le 17/12/2026 : l'aperçu seul, sinon « Chargement » ; à la fin d'un
            // épisode, la fiche rouverte attendait le fournisseur et restait vide s'il répondait vide (util/FicheGardee).
            val connue = ficheConnue(item)
            _selectedMediaDetail.value = when {
                connue != null -> connue
                _previewDetail.value?.item?.id == item.id -> _previewDetail.value
                else -> MediaDetail(item = item, isSeasonsLoading = true)
            }

            val fullDetail = garderSaisons(connue, fetchMediaDetailInternal(item))
            // Seulement si la fiche est encore ouverte : la fiche connue montre « Visionner » aussitôt, et une vidéo
            // lancée avant la réponse a fermé la fiche ; la réponse ne doit pas la rouvrir par-dessus la vidéo
            if (_selectedMediaDetail.value?.item?.id == item.id) _selectedMediaDetail.value = fullDetail
            _mediaDetailCache[item.id] = fullDetail
            if (ficheAvantLecture?.item?.id == item.id) ficheAvantLecture = fullDetail
            // Visages de TheMovieDB pas encore demandés pour cette fiche (serveur complet) : à part (10/12/2026)
            if (!fullDetail.visagesCherches && fullDetail.visages.none { it.id != null }) chargerVisages(item)
        }
    }

    /**
     * Fiche déjà connue de cet élément, la plus complète (le plus d'épisodes, puis de saisons ; à égalité, la mémoire
     * des fiches) : mémoire des fiches, fiche gardée au lancement de la vidéo (elle survit au ménage de mémoire
     * d'Android), puis aperçu. Null si aucune n'a de saisons ni d'épisodes (film, série jamais ouverte).
     */
    private fun ficheConnue(item: PlaylistItem): MediaDetail? =
        listOfNotNull(_mediaDetailCache[item.id], ficheAvantLecture, _previewDetail.value)
            .filter { it.item.id == item.id && (it.seasons.isNotEmpty() || it.episodes.isNotEmpty()) }
            .maxWithOrNull(compareBy<MediaDetail>({ be.sebo.besoplayer.util.FicheGardee.nombreEpisodes(it.episodes) }, { it.seasons.size }))

    /**
     * Réponse du fournisseur pour une fiche, sans jamais perdre les saisons et les épisodes déjà connus
     * (util/FicheGardee, 17/12/2026). [noter] : trace au journal et dans la boîte noire de la télé quand l'ancienne
     * fiche a servi ; pas pour l'aperçu, qui sur un serveur Enigma ne lit jamais les épisodes.
     */
    private fun garderSaisons(ancienne: MediaDetail?, recue: MediaDetail, noter: Boolean = true): MediaDetail {
        if (ancienne == null || ancienne.item.id != recue.item.id) return recue
        val f = be.sebo.besoplayer.util.FicheGardee.fusionner(
            be.sebo.besoplayer.util.FicheGardee.Contenu(ancienne.seasons, ancienne.episodes, ancienne.isSeasonsLoading),
            be.sebo.besoplayer.util.FicheGardee.Contenu(recue.seasons, recue.episodes, recue.isSeasonsLoading)
        )
        if (!f.gardes) return recue
        if (noter) {
            val texte = "Fiche « ${recue.item.title} » : réponse incomplète du fournisseur, saisons et épisodes gardés " +
                "(${f.contenu.saisons.size} saisons, ${be.sebo.besoplayer.util.FicheGardee.nombreEpisodes(f.contenu.episodes)} épisodes)"
            Log.w("PlayerViewModel", texte)
            be.sebo.besoplayer.util.BoiteNoire.evenement(texte)
        }
        return recue.copy(seasons = f.contenu.saisons, episodes = f.contenu.episodes, isSeasonsLoading = f.contenu.enChargement)
    }

    /**
     * Épisodes de la saison d'un épisode, de celui-ci jusqu'à la fin de sa saison : la file de « épisode suivant »,
     * envoyée aussi à la télé avec la vidéo (castToBesoLink). Voir util/FileSaison (24/11/2026).
     */
    suspend fun getSameSeasonEpisodes(item: PlaylistItem): List<PlaylistItem> {
        if (!isSeriesItem(item) && !isEpisode(item)) {
            return listOf(item)
        }
        // 1. La saison est souvent déjà là : fiche ouverte, aperçu ou fiche gardée. Aucune demande au fournisseur.
        saisonDejaConnue(item)?.let { return FileSaison.aPartirDe(item, it) }
        return try {
            // 2. Un épisode Xtream n'a pas de saisons : c'est la fiche de sa série qu'il faut lire. Avant le 24/11/2026,
            // la fiche de l'épisode était demandée comme celle d'un film, et la file restait à un seul épisode.
            val serieXtream = serieXtreamDeLEpisode(item)
            if (serieXtream == null && item.id.contains("xtream_series_ep_")) {
                Log.w("PlayerViewModel", "Saison introuvable : aucun compte Xtream de cet appareil ne sert cet épisode")
                return listOf(item)
            }
            val detail = fetchMediaDetailInternal(serieXtream ?: item)
            // La saison qui contient vraiment l'épisode (identifiant ou adresse), sinon celle de son numéro
            FileSaison.saisonDe(item, detail.episodes)?.let { return FileSaison.aPartirDe(item, it) }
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

    /** Saison de cet épisode dans les fiches que l'appareil a déjà : ouverte, aperçu, puis gardées (récentes d'abord). */
    private fun saisonDejaConnue(item: PlaylistItem): List<PlaylistItem>? {
        val fiches = ArrayList<Map<String, List<PlaylistItem>>>()
        _selectedMediaDetail.value?.let { fiches.add(it.episodes) }
        _previewDetail.value?.let { fiches.add(it.episodes) }
        // Mémoire rangée par ordre d'accès : la fiche lue en dernier est au bout, d'où la lecture à l'envers
        val gardees = synchronized(_mediaDetailCache) { _mediaDetailCache.values.toList() }
        for (i in gardees.indices.reversed()) fiches.add(gardees[i].episodes)
        return FileSaison.saisonDans(item, fiches)
    }

    /**
     * Fiche de la série d'un épisode Xtream, pour lire sa saison ; null si ce n'en est pas un. Le compte est celui qui
     * sert l'adresse de l'épisode : venu du téléphone, son numéro de compte peut désigner ici un autre compte, car
     * l'import d'une sauvegarde recrée les comptes avec d'autres numéros (BackupRepository).
     */
    private suspend fun serieXtreamDeLEpisode(item: PlaylistItem): PlaylistItem? {
        if (isSeriesItem(item) || !item.id.contains("xtream_series_ep_")) return null
        val serieId = item.seriesId?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val comptes = allAccounts.first().filter { it.getAccountType() == AccountType.XTREAM }
        val compte = FileSaison.comptePour(comptes.find { it.id == item.accountId }, comptes) { servirEpisodeXtream(it, item.url) }
            ?: return null
        return item.copy(
            id = "folder_series_info_${compte.id}_$serieId",
            title = item.seriesTitle ?: parseSeriesName(item.title),
            isSeries = true,
            accountId = compte.id,
            seriesId = serieId
        )
    }

    /** Ce compte Xtream sert-il cette adresse d'épisode (même serveur, même utilisateur) ? */
    private fun servirEpisodeXtream(compte: M3UAccount, adresse: String?): Boolean {
        if (adresse.isNullOrBlank()) return false
        val serveur = extractBaseUrl(compte.url) ?: return false
        val utilisateur = getEffectiveCredentials(compte).first
        return if (utilisateur.isNullOrBlank()) adresse.startsWith("$serveur/") else adresse.startsWith("$serveur/series/$utilisateur/")
    }

    /** [apercu] : aperçu à droite d'une liste ; pour un serveur Enigma, seules les saisons sont lues (23/11/2026). */
    private suspend fun fetchMediaDetailInternal(item: PlaylistItem, apercu: Boolean = false): MediaDetail {
        // Aperçu d'une série Enigma : les épisodes viendront avec la fiche, la saison reste donc « en chargement »
        var episodesEnigmaAVenir = false
        val allAccs = allAccounts.first()
        // Même règle que l'affichage de la fiche, pour tous les comptes (util/InfosFiche.estSerie, 07/12/2026)
        val isSeries = be.sebo.besoplayer.util.InfosFiche.estSerie(item)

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
                                    val episodesMapRaw: Map<String, List<be.sebo.besoplayer.data.remote.XtreamEpisode>> = if (episodesElement.isJsonObject) {
                                        gson.fromJson(episodesElement, object : TypeToken<Map<String, List<be.sebo.besoplayer.data.remote.XtreamEpisode>>>() {}.type)
                                    } else if (episodesElement.isJsonArray && episodesElement.asJsonArray.size() > 0) {
                                        val episodesList: List<be.sebo.besoplayer.data.remote.XtreamEpisode> = gson.fromJson(episodesElement, object : TypeToken<List<be.sebo.besoplayer.data.remote.XtreamEpisode>>() {}.type)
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
                            detail = detail.copy(seasons = seasonsList.distinctBy { it.id }.sortedWith(be.sebo.besoplayer.util.OrdreSaisons.plusRecenteDabord), episodes = episodesMap)
                        }
                    } else if (isMovieItem(item)) {
                        val vodId = if (item.id.contains("xtream_vod_")) item.id.substringAfter("xtream_vod_").substringAfter("_") else item.id.substringAfterLast("_")
                        xtreamRepository.getVodInfo(baseUrl, u ?: "", p ?: "", vodId).onSuccess { res ->
                            detail = detail.copy(plot = res.info?.plot ?: detail.plot, rating = res.info?.rating ?: detail.rating, genre = res.info?.genre ?: detail.genre, cast = res.info?.cast ?: detail.cast, director = res.info?.director ?: detail.director, releaseDate = res.info?.releasedate ?: detail.releaseDate)
                        }
                    }
                }
                AccountType.M3U, AccountType.ENIGMA -> {
                    if (account.getAccountType() == AccountType.ENIGMA && account.url.contains("enigma2.php")) {
                        // Serveur Enigma (fournisseur) : saisons et épisodes demandés au serveur, comme Xtream (23/11/2026).
                        // Avant : rangé avec les listes M3U, saisons cherchées dans une liste qui n'existe pas pour ce
                        // compte, et l'adresse du serveur téléchargée comme un fichier M3U à chaque fiche de série.
                        // Les films n'ont pas de demande de fiche : TheMovieDB les complète plus bas, par leur numéro.
                        val serieId = seriesIdEnigma(item, account.id)
                        if ((isSeries || isEpisode(item)) && serieId != null) {
                            val lecture = when {
                                !isSeries -> LectureEnigma.SAISON_DE_L_EPISODE
                                apercu -> LectureEnigma.SAISONS_SEULES
                                else -> LectureEnigma.TOUT
                            }
                            chargerSerieEnigma(account, item, serieId, lecture)?.let { serie ->
                                episodesEnigmaAVenir = lecture == LectureEnigma.SAISONS_SEULES && serie.episodes.isEmpty() && serie.saisons.isNotEmpty()
                                detail = detail.copy(
                                    // La liste des séries de ce serveur n'a pas d'image : celle des épisodes sert d'affiche
                                    item = if (isSeries && detail.item.logo.isNullOrBlank() && serie.affiche != null) detail.item.copy(logo = serie.affiche) else detail.item,
                                    seasons = serie.saisons,
                                    episodes = serie.episodes
                                )
                            }
                        }
                    } else if (isSeries) {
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
                            }.sortedWith(be.sebo.besoplayer.util.OrdreSaisons.plusRecenteDabord)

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
                                        // Le numéro lu par StalkerRepository (nom « Season 3 », sinon la place dans
                                        // la réponse). Avant le 07/12/2026 : la fin de l'identifiant, qui est le numéro
                                        // de la CATÉGORIE, le même pour toutes les saisons = saisons mélangées.
                                        // Les épisodes gardent le leur plus bas (il entre dans l'identifiant de progression).
                                        seasonNumber = it.seasonNumber?.takeIf { n -> n.isNotBlank() } ?: it.id.substringAfterLast("_")
                                    )
                                }
                                val sortedStalkerSeasons = mappedSeasons.sortedWith(be.sebo.besoplayer.util.OrdreSaisons.plusRecenteDabord)
                                detail = detail.copy(seasons = sortedStalkerSeasons)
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
        // Numéro TheMovieDB : celui de l'élément, sinon celui qu'un serveur Enigma donne pour ses films (23/11/2026)
        val tmdbIdFiche = item.tmdbId?.takeIf { it.isNotBlank() && it != "0" } ?: tmdbFilmsEnigma[item.id]
        var visagesCherches = false
        if (detail.plot.isNullOrBlank() || detail.plot == "N/A" ||
            detail.cast.isNullOrBlank() || detail.director.isNullOrBlank() ||
            (tmdbIdFiche != null && isSeries)) {
            visagesCherches = true
            val tmdbRes = when {
                tmdbIdFiche != null -> {
                    if (isSeries) tmdbRepository.getTvDetails(tmdbIdFiche)
                    else if (isMovieItem(item)) tmdbRepository.getMovieDetails(tmdbIdFiche)
                    else tmdbRepository.getTvDetails(tmdbIdFiche)
                }
                !item.imdbId.isNullOrBlank() && item.imdbId != "N/A" -> tmdbRepository.findMediaByImdbId(item.imdbId!!)
                // Vidéo du téléphone : même recherche prudente que pour son affiche
                isLocalMedia -> tmdbRepository.searchLocalMedia(be.sebo.besoplayer.util.LocalMediaTitle.parse(item.title))
                else -> {
                    // Recherche ciblée, sans « |FR| » et avec l'année à part (23/11/2026) ; un épisode cherche sa série
                    val titreRecherche = if ((isSeries || isEpisode(item)) && !item.seriesTitle.isNullOrBlank()) item.seriesTitle!! else cleanTitle(item.title)
                    tmdbRepository.chercherFiche(RechercheTmdb.requete(titreRecherche), serie = isSeries || isEpisode(item))
                }
            }
            tmdbRes.onSuccess { tmdb ->
                tmdb?.let {
                    val actors = it.credits?.cast?.take(10)?.joinToString { c -> c.name }
                    val director = it.credits?.crew?.find { c -> c.job == "Director" || c.job == "Producer" }?.name
                    detail = detail.copy(
                        // Élément sans image (séries d'un serveur Enigma) : l'affiche de TheMovieDB (23/11/2026)
                        item = if (detail.item.logo.isNullOrBlank() && it.getFullPosterUrl() != null) detail.item.copy(logo = it.getFullPosterUrl()) else detail.item,
                        // Un résumé vide de TheMovieDB (série sans texte en français) ne remplace pas celui qu'on a
                        plot = it.overview?.takeIf { o -> o.isNotBlank() } ?: detail.plot,
                        rating = if (detail.rating.isNullOrBlank() || detail.rating == "0" || detail.rating == "N/A") String.format(java.util.Locale.US, "%.1f", it.voteAverage ?: 0.0) else detail.rating,
                        releaseDate = if (detail.releaseDate.isNullOrBlank() || detail.releaseDate == "N/A") (it.releaseDate ?: it.firstAirDate) else detail.releaseDate,
                        genre = if (detail.genre.isNullOrBlank()) "VOD" else detail.genre,
                        cast = actors ?: detail.cast,
                        director = director ?: detail.director,
                        visages = be.sebo.besoplayer.util.RechercheActeur.visagesTmdb(it.credits, it.createdBy).ifEmpty { detail.visages }
                    )
                }
            }
        }

        // Visages du casting (10/12/2026) : sans ceux de TheMovieDB, les noms donnés par le serveur, sans photo
        if (detail.visages.none { it.id != null }) {
            detail = detail.copy(visages = be.sebo.besoplayer.util.RechercheActeur.visagesTexte(detail.cast, detail.director))
        }

        return detail.copy(isSeasonsLoading = episodesEnigmaAVenir, visagesCherches = visagesCherches || detail.visagesCherches)
    }

    private var visagesJob: kotlinx.coroutines.Job? = null

    /**
     * Visages de TheMovieDB pour une fiche dont le serveur a déjà donné résumé, acteurs et réalisateur (10/12/2026) :
     * la fiche ne les demandait pas. Demandés à part, une fois la fiche affichée, pour ne pas la retarder ; ils
     * remplacent les noms sans photo quand ils arrivent. Rien pour une vidéo du téléphone (rien de plus n'en part).
     */
    private fun chargerVisages(item: PlaylistItem) {
        val local = item.id.startsWith("local_") || item.url.startsWith("content://") || item.url.startsWith("file://") || item.url.startsWith("/")
        if (local || item.url.startsWith("tmdb://")) return
        visagesJob?.cancel()
        visagesJob = viewModelScope.launch(Dispatchers.IO) {
            val estSerie = be.sebo.besoplayer.util.InfosFiche.estSerie(item)
            val numero = item.tmdbId?.trim()?.removeSuffix(".0")?.takeIf { it.isNotBlank() && it != "0" } ?: tmdbFilmsEnigma[item.id]
            val res = when {
                numero != null ->
                    if (estSerie) tmdbRepository.getTvDetails(numero)
                    else if (isMovieItem(item)) tmdbRepository.getMovieDetails(numero)
                    else tmdbRepository.getTvDetails(numero)
                else -> {
                    val serie = estSerie || isEpisode(item)
                    val titre = if (serie && !item.seriesTitle.isNullOrBlank()) item.seriesTitle!! else cleanTitle(item.title)
                    tmdbRepository.chercherFiche(RechercheTmdb.requete(titre), serie = serie)
                }
            }
            val tmdb = res.getOrNull() ?: return@launch
            val visages = be.sebo.besoplayer.util.RechercheActeur.visagesTmdb(tmdb.credits, tmdb.createdBy)
            if (visages.isEmpty()) return@launch
            _selectedMediaDetail.update { d -> if (d != null && d.item.id == item.id) d.copy(visages = visages, visagesCherches = true) else d }
            _mediaDetailCache[item.id]?.let { d -> _mediaDetailCache[item.id] = d.copy(visages = visages, visagesCherches = true) }
            Log.w("Acteurs", "Visages de la fiche : ${visages.size} (${item.title})")
        }
    }

    private fun startPlayback(item: PlaylistItem, startPositionMs: Long = 0, isRetry: Boolean = false, forceFullscreen: Boolean = false) {
        autoStopJob?.cancel()
        // Une autre vidéo (ou une relance) remplace celle qui attendait en pause sous les menus (22/11/2026)
        _menusSurVideoEnPause.value = false
        ficheVideoEnPause = null
        val generation = playbackGeneration
        if (!isRetry) {
            currentRetryCount = 0
            retryJob?.cancel()
            hasAutoSkippedCurrentItem = false
            _showSkipIntro.value = false
            _showNextEpisodeSuggestion.value = null
            // Une vidéo relancée retrouve ses fenêtres
            introMasqueePour = null
            suivantMasquePour = null
        }

        // Mémoriser la liste actuelle pour Suivant/Précédent
        val currentFiltered = filteredPlaylist.value.filter { !it.id.startsWith("folder_") }
        if (currentFiltered.any { it.id == item.id }) {
            _playbackPlaylist.value = currentFiltered
        } else if (_playbackPlaylist.value.none { it.id == item.id } ||
            // Épisode seul dans sa file (file d'un seul épisode reçue du téléphone) : sa saison est cherchée aussi
            (!isRetry && isEpisode(item) && _playbackPlaylist.value.size <= 1)) {
            _playbackPlaylist.value = listOf(item)

            // Si c'est un épisode lancé depuis l'accueil ou hors-dossier, charger les épisodes de la même saison uniquement
            if (isEpisode(item)) {
                viewModelScope.launch {
                    val sameSeasonEpisodes = getSameSeasonEpisodes(item)
                    // Rien n'est écrasé si une autre vidéo a été lancée entre-temps, ou si une file complète est arrivée
                    // pendant la recherche (envoi du téléphone : 24/11/2026). La file elle-même sert de repère, pas
                    // _currentChannel : saison déjà en mémoire, ce bloc s'exécute avant la fin de startPlayback.
                    val fileActuelle = _playbackPlaylist.value
                    if (FileSaison.aUnSuivant(sameSeasonEpisodes, item.id) && fileActuelle.all { it.id == item.id }) {
                        _playbackPlaylist.value = sameSeasonEpisodes
                        // En avertissement : la version finale retire les journaux d'information (diagnostic)
                        Log.w("PlayerViewModel", "File de la saison : ${sameSeasonEpisodes.size} épisode(s) à partir de celui-ci")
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
                // Numéros lus comme pour le « vu » (util/TraktVu.numeros, 02/12/2026) : saison de la fiche ou du titre,
                // sinon 1 ; sans numéro d'épisode lisible, rien n'est signalé (avant : l'épisode 1, au hasard).
                val numeros = be.sebo.besoplayer.util.TraktVu.numeros(finalItem)
                if (numeros == null) {
                    Log.w("Trakt", "Épisode sans numéro lisible : rien signalé à Trakt")
                    return@launch
                }
                val seasonNum = numeros.saison
                val epNum = numeros.numero

                if (tmdbId != null || imdbId != null) {
                    // PERFORMANCE : Utilisation directe de l'ID TMDB/IMDB
                    val show = TraktShow(title = name, year = year, ids = TraktIds(tmdb = tmdbId, imdb = imdbId))
                    val ep = TraktEpisode(season = seasonNum, number = epNum)
                    currentTraktShow = show
                    currentTraktEpisode = ep
                    Log.d("Trakt", "Scrobbling Episode using direct ID: $name S$seasonNum E$epNum (TMDB=$tmdbId)")
                    traktRepository.startScrobble(show = show, episode = ep, progress = 0f)
                } else {
                    Log.d("Trakt", "Searching for Show by title: '$name' ($year) S$seasonNum E$epNum")
                    val search = traktRepository.findItem(name, year = year, type = "show")

                    // Avant le 02/12/2026 : l'épisode partait avec les numéros de la SÉRIE dans ses « ids », et une
                    // série introuvable était signalée comme un film du même nom. Maintenant : la série, puis
                    // l'épisode par sa saison et son numéro seulement (doc Trakt, Scrobble), ou rien.
                    if (search?.show != null) {
                        currentTraktShow = search.show
                        val ep = TraktEpisode(season = seasonNum, number = epNum)
                        currentTraktEpisode = ep
                        Log.d("Trakt", "Scrobbling Episode found by search: ${search.show.title}")
                        traktRepository.startScrobble(show = currentTraktShow, episode = ep, progress = 0f)
                    } else {
                        Log.w("Trakt", "Série introuvable sur Trakt : épisode non signalé")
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
                    val traktItem = traktRepository.findItem(name, year = year, type = "movie")

                    // Avant le 02/12/2026 : un film introuvable était signalé comme l'épisode 1 de la saison 1 d'une
                    // série du même nom. Maintenant : le film, ou rien.
                    if (traktItem?.movie != null) {
                        currentTraktMovie = traktItem.movie
                        Log.d("Trakt", "Scrobbling Movie found by search: ${currentTraktMovie?.title}")
                        traktRepository.startScrobble(movie = currentTraktMovie, progress = 0f)
                    } else {
                        Log.w("Trakt", "Film introuvable sur Trakt : non signalé")
                    }
                }
            }
        }

            viewModelScope.launch {
                val account = getAccountForItem(finalItem)
                if (generation != playbackGeneration) return@launch // arrêtée entre-temps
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

    /**
     * Montre le dossier ouvert : ses lignes, son titre et la consigne du curseur (1re ligne) ENSEMBLE (06/12/2026,
     * util/CurseurListe). Avant, le titre et la consigne partaient dès l'appui sur OK et la liste environ 1 s plus
     * tard (réseau) : la télé posait le curseur sur la 1re ligne de l'ANCIENNE liste, puis le perdait quand elle
     * disparaissait (détour par le menu de gauche, filmé). Pendant le chargement, le curseur reste maintenant sur le
     * dossier ouvert ; en cas d'erreur, l'ancien titre reste (avant, le titre du dossier restait sur l'ancienne liste).
     */
    private fun montrerDossier(folder: PlaylistItem, lignes: List<PlaylistItem>) {
        _currentFolderItems.value = lignes
        _currentFolderTitle.value = folder.title
        poserConsigneCurseur(be.sebo.besoplayer.util.CurseurListe.PREMIERE_LIGNE, dossierQuitte = folder.id, attendListe = true)
        _isInsideFolder.value = true
    }

    private fun enterFolder(folder: PlaylistItem) {
        saveFocusForContext(_currentScreen.value.name, folder.id)
        folderFocusStack.push(folder.id)

        viewModelScope.launch {
            var travail: Long? = null
            try {
                if (folder.id == "folder_internal_category_favs") {
                    if (_isInsideFolder.value) { empilerDossierCourant() }
                    montrerDossier(folder, getFavoritesForCategory(currentScreen.value, filteredFavoritesList.value))
                    return@launch
                }

                if (folder.id == "folder_internal_category_history") {
                    if (_isInsideFolder.value) { empilerDossierCourant() }
                    montrerDossier(folder, getHistoryForCategory(currentScreen.value, _history.value))
                    return@launch
                }

                if (folder.id == "folder_internal_category_downloads") {
                    if (_isInsideFolder.value) { empilerDossierCourant() }
                    montrerDossier(folder, getDownloadedForCategory(currentScreen.value, _downloads.value))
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
                    if (_isInsideFolder.value) { empilerDossierCourant() }
                    montrerDossier(folder, list)
                    _playerState.value = PlayerUIState.Idle
                    return@launch
                }

                if (activeFoldersLoading.contains(cacheKey)) return@launch
                activeFoldersLoading.add(cacheKey)

                travail = travaux.commencer("Ouverture de ${folder.title}...")

                val (effUser, effPass) = getEffectiveCredentials(account)
                // Listes gardées (util/ListesGardees, 14/12/2026) : date de l'ancienne copie montrée à la place d'une
                // réponse vide (ou d'une erreur), et l'erreur s'il y en a eu une
                var gardeeDu: Long? = null
                var erreurServeur: Exception? = null
                val siGardee: (Long, Exception?) -> Unit = { date, erreur -> gardeeDu = date; erreurServeur = erreur }

                var listeBrute: List<PlaylistItem> = when {
                    account.getAccountType() == AccountType.XTREAM -> {
                        loadXtreamFolderItems(account, folder, type, effUser, effPass, siGardee)
                    }
                    account.getAccountType() == AccountType.ENIGMA && account.url.contains("enigma2.php") -> {
                        loadEnigmaFolderItems(account, folder, type, effUser, effPass)
                    }
                    else -> {
                        loadStalkerFolderItems(account, folder, type, siGardee)
                    }
                }
                // Enigma n'a pas de copie sur l'appareil : la dernière liste pleine de ce dossier reste (14/12/2026)
                if (account.getAccountType() == AccountType.ENIGMA) {
                    if (listeBrute.isNotEmpty()) listesPleinesEnigma[cacheKey] = listeBrute to System.currentTimeMillis()
                    else listesPleinesEnigma[cacheKey]?.let { (ancienne, le) -> listeBrute = ancienne; gardeeDu = le }
                }
                // Deux éléments au même identifiant font planter la liste de l'écran (plantage du 19/11/2026)
                val listResult = Identifiants.sansDoublons(listeBrute, "Ouverture du dossier ${folder.id}")

                if (_isInsideFolder.value) {
                    if (folderItemsStack.size >= 8) folderItemsStack.removeAt(0)
                    empilerDossierCourant()
                }

                // Une liste vide ou gardée n'est plus mise en mémoire : rouvrir le dossier repasse par la copie, et le
                // serveur est redemandé 30 min après la réponse vide (14/12/2026)
                if (listResult.isNotEmpty() && gardeeDu == null) cacheFolderContent[cacheKey] = listResult
                montrerDossier(folder, listResult)
                _playerState.value = PlayerUIState.Idle
                // Un message clair quand le dossier est vide ou montré tel qu'il était (14/12/2026)
                val date = gardeeDu
                if (listResult.isEmpty() || date != null) {
                    val cause = erreurServeur?.let { MessageErreur.pour(it) }
                        ?: if (account.getAccountType() == AccountType.STALKER) stalkerRepository.raisonBox(account.url, account.macAddress.orEmpty()) else null
                    val quoi = if (folder.id.contains("_cat_")) be.sebo.besoplayer.util.ListesGardees.quoiPourType(type) else be.sebo.besoplayer.util.ListesGardees.Quoi.TITRES
                    val message = be.sebo.besoplayer.util.ListesGardees.message(account.name, quoi, date, cause)
                    Log.w("PlayerViewModel", "Dossier ${folder.id} de ${account.name} : ${if (date != null) "ancienne liste gardée" else "vide"}")
                    afficherPendant(_currentScreen.value, "⚠️ $message", be.sebo.besoplayer.util.ListesGardees.DUREE_MESSAGE_MS)
                }

            } catch (e: Exception) {
                Log.e("PlayerViewModel", "Error entering folder: ${folder.id}", e)
                if (!MessageErreur.estAnnulation(e)) _statusMessage.emit("❌ Erreur : " + MessageErreur.pour(e))
            } finally {
                val account = getAccountForItem(folder) ?: _currentAccount.value
                val cacheKey = if (account != null) "cache_folder_${account.id}_${folder.id}" else null
                cacheKey?.let { activeFoldersLoading.remove(it) }
                travail?.let { travaux.terminer(it) }
            }
        }
    }

    private suspend fun handleM3uSeriesFolder(folder: PlaylistItem) {
        if (_isInsideFolder.value) { empilerDossierCourant() }
        val account = folder.accountId?.let { id -> _activeAccounts.value.find { it.id == id } } ?: _currentAccount.value ?: return
        
        if (cacheLive[account.id] == null && account.getAccountType() == AccountType.M3U) {
            loadPlaylist(account.url, account, shouldNavigate = false)
        }
        
        val accountPlaylist = cacheLive[account.id] ?: _playlist.value

        // Lignes du dossier, montrées d'un coup avec son titre et la consigne du curseur (montrerDossier, 06/12/2026).
        // Saison au nom illisible : les lignes affichées restent, comme avant.
        val lignes: List<PlaylistItem>? = when {
            folder.id.startsWith("folder_m3u_series_cat_") -> {
                val categoryName = folder.title
                val seriesInCategory = accountPlaylist.filter { isSeriesItem(it) && it.group == categoryName }
                seriesInCategory.groupBy { parseSeriesName(it.title) }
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
                    }.sortedWith(be.sebo.besoplayer.util.OrdreSaisons.plusRecenteDabord)
                seasons
            }
            folder.id.startsWith("folder_m3u_series_season_") -> {
                val composite = folder.group ?: ""
                val parts = composite.split("|")
                if (parts.size >= 2) {
                    val categoryName = parts[0]
                    val seriesName = parts[1]
                    val seasonNum = folder.id.substringAfterLast("_")
                    accountPlaylist.filter {
                        isSeriesItem(it) && it.group == categoryName && parseSeriesName(it.title) == seriesName && parseSeasonNumber(it.title) == seasonNum
                    }.sortedBy { it.title }.map { it.copy(accountId = account.id, plot = folder.plot, seriesTitle = seriesName, seasonNumber = seasonNum) }
                } else null
            }
            else -> null
        }
        montrerDossier(folder, lignes ?: _currentFolderItems.value)
    }

    private suspend fun loadXtreamFolderItems(
        account: M3UAccount, folder: PlaylistItem, type: String, user: String?, pass: String?,
        siGardee: ((Long, Exception?) -> Unit)? = null
    ): List<PlaylistItem> {
        val baseUrl = extractBaseUrl(account.url) ?: ""
        val u = user ?: ""
        val p = pass ?: ""

        return if (folder.id.contains("_cat_")) {
            val id = folder.categoryId ?: extractTechnicalId(folder.id, "_cat_", account.id)
            when (type) {
                "live" -> xtreamRepository.getLiveStreams(baseUrl, u, p, id, siGardee = siGardee).getOrThrow().map { s ->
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
                "vod" -> xtreamRepository.getVodStreams(baseUrl, u, p, id, siGardee = siGardee).getOrThrow().map { s ->
                    val streamId = s.stream_id?.toString()?.substringBefore(".0") ?: "0"
                    PlaylistItem(
                        id = "xtream_vod_${account.id}_$streamId",
                        title = s.name ?: "Film",
                        url = xtreamRepository.buildVodStreamUrl(baseUrl, u, p, streamId.toIntOrNull() ?: 0, s.container_extension ?: "mp4"),
                        logo = s.stream_icon, group = folder.title, accountId = account.id, categoryId = id
                    )
                }
                else -> xtreamRepository.getSeries(baseUrl, u, p, id, siGardee = siGardee).getOrThrow().map { s ->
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
            }?.sortedWith(be.sebo.besoplayer.util.OrdreSaisons.plusRecenteDabord) ?: emptyList()
        } else if (folder.id.contains("_season_")) {
            val seriesIdStr = folder.seriesId ?: extractTechnicalId(folder.id, "folder_series_season_", account.id)
            val seasonNum = folder.id.substringAfterLast("_")
            val info = xtreamRepository.getSeriesInfo(baseUrl, u, p, seriesIdStr).getOrThrow()
            val episodesList = mutableListOf<PlaylistItem>()
            info.episodes?.let { episodesElement ->
                val episodesMapRaw: Map<String, List<be.sebo.besoplayer.data.remote.XtreamEpisode>> = if (episodesElement.isJsonObject) {
                    gson.fromJson(episodesElement, object : TypeToken<Map<String, List<be.sebo.besoplayer.data.remote.XtreamEpisode>>>() {}.type)
                } else if (episodesElement.isJsonArray && episodesElement.asJsonArray.size() > 0) {
                    val list: List<be.sebo.besoplayer.data.remote.XtreamEpisode> = gson.fromJson(episodesElement, object : TypeToken<List<be.sebo.besoplayer.data.remote.XtreamEpisode>>() {}.type)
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

    private suspend fun loadStalkerFolderItems(
        account: M3UAccount, folder: PlaylistItem, type: String,
        siGardee: ((Long, Exception?) -> Unit)? = null
    ): List<PlaylistItem> {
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
                stalkerRepository.getItemsForFolder(account.url, account.macAddress.orEmpty(), type, "cat_$catId", pin, folder.title, siGardee = siGardee).getOrThrow()
            }
        } else {
            val rawStalkerId = extractTechnicalId(folder.id, "folder_series_", account.id)
            val finalStalkerId = if (rawStalkerId.startsWith("info_") || rawStalkerId.startsWith("episodes_")) rawStalkerId else "info_$rawStalkerId"
            val currentSNum = if (folder.id.contains("_episodes_") || folder.id.contains("_season_") || folder.id.contains("_saison_")) {
                val detected = folder.seasonNumber ?: parseSeasonNumber(folder.title, folder.group, folder.id)
                if (detected != null && detected.length <= 2 && detected.all { it.isDigit() }) detected else null
            } else null

            stalkerRepository.getItemsForFolder(account.url, account.macAddress.orEmpty(), type, finalStalkerId, pin, folder.title, parentFolder = folder, siGardee = siGardee).getOrThrow().map {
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
            // Une série, ou une de ses saisons, ouverte comme un dossier (23/11/2026). Avant, l'appli redemandait la
            // liste de la catégorie (la série garde le numéro de sa catégorie) et la réaffichait.
            if (folder.id.contains("folder_series_info_") || folder.id.contains("folder_series_season_")) {
                val serieId = seriesIdEnigma(folder, account.id) ?: return@withContext emptyList()
                val serie = chargerSerieEnigma(account, folder, serieId, LectureEnigma.TOUT) ?: return@withContext emptyList()
                return@withContext if (folder.id.contains("folder_series_season_")) {
                    val n = folder.seasonNumber?.takeIf { it.isNotBlank() } ?: folder.id.substringAfterLast("_")
                    serie.episodes[FicheEnigma.titreSaison(n)].orEmpty()
                } else serie.saisons
            }
            when (type) {
                "live" -> {
                    val streams = enigmaRepository.getLiveStreams(account.url, u, p, id).getOrNull() ?: emptyList()
                    val lueA = System.currentTimeMillis()
                    streams.mapNotNull { s ->
                        try {
                            val streamId = s.stream_id?.toString()?.substringBefore(".0") ?: "0"
                            // Le serveur colle l'émission en cours au nom : « |FR| TF1 HD [10:00 - 10:55] + 34.6 min … ».
                            // La chaîne garde son nom seul (le guide la retrouve), l'émission sert de secours (23/11/2026).
                            val separe = NomChaine.separer(s.name ?: "Chaîne")
                            val chaine = PlaylistItem(
                                id = "enigma_live_${account.id}_$streamId",
                                title = separe.nom,
                                url = s.url ?: "${baseUrl}live/$u/$p/$streamId.ts",
                                logo = s.stream_icon,
                                group = folder.title,
                                tvgId = s.epg_channel_id,
                                accountId = account.id,
                                categoryId = id
                            )
                            val emission = separe.emission?.let { NomChaine.programme(it, GuideProgrammes.cleCanal(chaine), lueA) }
                            if (emission != null) emissionsServeur[chaine.id] = emission else emissionsServeur.remove(chaine.id)
                            chaine
                        } catch (e: Exception) { null }
                    }
                }
                "vod" -> {
                    val streams = enigmaRepository.getVodStreams(account.url, u, p, id).getOrNull() ?: emptyList()
                    streams.mapNotNull { s ->
                        try {
                            val streamId = s.stream_id?.toString()?.substringBefore(".0") ?: "0"
                            val ext = s.container_extension ?: "mp4"
                            val filmId = "enigma_vod_${account.id}_$streamId"
                            // Numéro TheMovieDB donné par le serveur : gardé à part pour la fiche (voir tmdbFilmsEnigma)
                            s.tmdb_id?.toString()?.takeIf { it.isNotBlank() }?.let { tmdbFilmsEnigma[filmId] = it }
                            PlaylistItem(
                                id = filmId,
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

    /** Ce que l'appli demande au serveur Enigma pour une série : le moins possible (23/11/2026). */
    private enum class LectureEnigma {
        SAISONS_SEULES,       // aperçu à droite d'une liste : une demande
        SAISON_DE_L_EPISODE,  // épisode lancé depuis l'accueil (épisode suivant) : une demande
        TOUT                  // fiche ou dossier de la série : les saisons, puis chaque saison
    }

    /** Saisons et épisodes d'une série Enigma, l'affiche donnée par ses épisodes, et l'heure de lecture. */
    private data class SerieEnigma(
        val saisons: List<PlaylistItem>,
        val episodes: Map<String, List<PlaylistItem>>,
        val affiche: String?,
        val lueA: Long
    )

    /** Numéro de série du serveur Enigma : celui de l'élément, sinon celui de son identifiant de fiche. */
    private fun seriesIdEnigma(item: PlaylistItem, accountId: Long): String? =
        item.seriesId?.takeIf { it.isNotBlank() }
            ?: if (item.id.contains("folder_series_info_")) extractTechnicalId(item.id, "folder_series_info_", accountId).takeIf { it.isNotBlank() } else null

    /**
     * Saisons puis épisodes d'une série d'un serveur Enigma (23/11/2026), rangés comme ceux d'Xtream :
     * saisons « folder_series_season_<compte>_<série>_<n> » titrées « Saison n », épisodes
     * « enigma_series_ep_<compte>_<numéro du flux> » avec leur saison, leur série et son numéro (progression :
     * TitresMedia.getUniversalId lit seriesId, seasonNumber et le « 01x01 » du titre donné par le serveur).
     * Suit les adresses que le serveur donne lui-même (<playlist_url>), sinon les refait sur le même modèle.
     * Une saison qui ne répond pas reste vide et la série n'est pas gardée en mémoire : elle sera redemandée.
     */
    private suspend fun chargerSerieEnigma(account: M3UAccount, serie: PlaylistItem, serieId: String, lecture: LectureEnigma): SerieEnigma? {
        val cle = "${account.id}_$serieId"
        seriesEnigmaLues[cle]?.takeIf { System.currentTimeMillis() - it.lueA < DUREE_SERIE_ENIGMA_MS }?.let { return it }

        val (u, p) = getEffectiveCredentials(account)
        val utilisateur = u ?: ""
        val motDePasse = p ?: ""
        val titreSerie = serie.seriesTitle ?: serie.title
        fun adresseSaison(n: String) =
            FicheEnigma.adresse(account.url, utilisateur, motDePasse, "get_series_streams", "series_id" to serieId, "season" to n)

        // Saisons à lire : celle de l'épisode seulement, ou la liste donnée par le serveur
        val saisonsLues: List<Pair<String, String>> = if (lecture == LectureEnigma.SAISON_DE_L_EPISODE) {
            val n = (serie.seasonNumber?.takeIf { it.isNotBlank() } ?: parseSeasonNumber(serie.title, serie.group, serie.id))
                ?.trim()?.trimStart('0')?.ifEmpty { "0" }
                ?: return null
            listOf(n to adresseSaison(n))
        } else {
            val adresseSaisons = serie.url.takeIf { it.contains("enigma2.php") && it.contains("type=get_seasons") }
                ?: FicheEnigma.adresse(account.url, utilisateur, motDePasse, "get_seasons", "series_id" to serieId)
            val canaux = limiteEnigma.withPermit { enigmaRepository.lireDossier(adresseSaisons) }.getOrElse { e ->
                if (!MessageErreur.estAnnulation(e)) CrashJournal.note("Saisons d'une série Enigma", e)
                return null
            }
            canaux.mapNotNull { c ->
                val n = FicheEnigma.numeroSaison(c.titre, c.adresseDossier) ?: return@mapNotNull null
                n to (c.adresseDossier ?: adresseSaison(n))
            }.distinctBy { it.first }
        }

        val episodesParSaison = java.util.concurrent.ConcurrentHashMap<String, List<PlaylistItem>>()
        val echecs = java.util.concurrent.atomic.AtomicInteger(0)
        if (lecture != LectureEnigma.SAISONS_SEULES) {
            coroutineScope {
                saisonsLues.forEach { (n, adresse) ->
                    launch {
                        limiteEnigma.withPermit { enigmaRepository.lireDossier(adresse) }
                            .onSuccess { canaux -> episodesParSaison[FicheEnigma.titreSaison(n)] = episodesEnigma(account, serie, serieId, titreSerie, n, canaux) }
                            .onFailure { e ->
                                echecs.incrementAndGet()
                                if (!MessageErreur.estAnnulation(e)) CrashJournal.note("Épisodes d'une série Enigma", e, "saison $n")
                            }
                    }
                }
            }
        }

        // L'affiche de la série : celle des épisodes (la liste des séries de ce serveur n'en donne pas)
        val affiche = saisonsLues.asSequence()
            .mapNotNull { (n, _) -> episodesParSaison[FicheEnigma.titreSaison(n)]?.firstNotNullOfOrNull { ep -> ep.logo?.takeIf { it.isNotBlank() } } }
            .firstOrNull() ?: serie.logo?.takeIf { it.isNotBlank() }
        val saisons = saisonsLues.map { (n, _) ->
            PlaylistItem(
                id = "folder_series_season_${account.id}_${serieId}_$n",
                title = FicheEnigma.titreSaison(n),
                url = "folder://$n",
                logo = affiche,
                group = titreSerie,
                seriesId = serieId,
                seriesTitle = titreSerie,
                accountId = account.id,
                seasonNumber = n,
                tmdbId = serie.tmdbId
            )
        }.sortedWith(be.sebo.besoplayer.util.OrdreSaisons.plusRecenteDabord)
        val episodes = LinkedHashMap<String, List<PlaylistItem>>()
        saisons.forEach { s -> episodesParSaison[s.title]?.let { episodes[s.title] = it } }

        val resultat = SerieEnigma(saisons, episodes, affiche, System.currentTimeMillis())
        if (lecture == LectureEnigma.TOUT && echecs.get() == 0) seriesEnigmaLues[cle] = resultat
        return resultat
    }

    /** Épisodes d'une saison Enigma, dans l'ordre de leur numéro. */
    private fun episodesEnigma(
        account: M3UAccount, serie: PlaylistItem, serieId: String, titreSerie: String, n: String,
        canaux: List<be.sebo.besoplayer.data.repository.EnigmaRepository.CanalEnigma>
    ): List<PlaylistItem> {
        val titreSaison = FicheEnigma.titreSaison(n)
        val eps = canaux.filter { !it.adresseFlux.isNullOrBlank() }.mapIndexed { i, c ->
            val flux = c.adresseFlux!!
            PlaylistItem(
                id = "enigma_series_ep_${account.id}_${FicheEnigma.numeroFlux(flux) ?: Identifiants.deSecours(flux)}",
                title = c.titre.ifBlank { "Épisode ${i + 1}" },
                url = flux,
                logo = c.image ?: serie.logo,
                group = titreSaison,
                plot = FicheEnigma.lireDescription(c.description)["PLOT"]?.takeIf { it.isNotBlank() },
                seriesId = serieId,
                seriesTitle = titreSerie,
                accountId = account.id,
                seasonNumber = n,
                tmdbId = serie.tmdbId
            )
        }.sortedBy { parseEpisodeNumber(it.title).toFloatOrNull() ?: 0f }
        return Identifiants.sansDoublons(eps, "Épisodes Enigma, série $serieId saison $n")
    }

    fun backToFolders() {
        if (folderFocusStack.isNotEmpty()) {
            // Le curseur reviendra sur le dossier d'où l'on vient, quand la liste du parent sera à l'écran
            poserConsigneCurseur(folderFocusStack.pop(), attendListe = true)
        }

        if (folderItemsStack.isNotEmpty()) {
            val precedent = folderItemsStack.pop()
            val previousItems = precedent.lignes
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
                // Le titre du dossier parent revient avec ses lignes (06/12/2026) ; sur la télé, l'en-tête attend
                // qu'elles soient à l'écran pour changer (CurseurListe.listeEnAttente)
                _currentFolderTitle.value = precedent.titre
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

    fun playStream(url: String, startPositionMs: Long = 0, forceLocal: Boolean = false, account: be.sebo.besoplayer.data.model.M3UAccount? = null, mac: String? = null) {
        lastResolvedUrl = url
        viewModelScope.launch(Dispatchers.Main) {
            // Aucune attente dans ce bloc : le travail se termine à chacune de ses deux sorties
            val travail = travaux.commencer("Démarrage du flux...")

            // Si on est en train de caster, on envoie au Chromecast (sauf si on force le local)
            val session = castContext?.sessionManager?.currentCastSession
            if (!forceLocal && session != null && session.isConnected) {
                loadCurrentMediaToCast(session, startPositionMs)
                _playerState.value = PlayerUIState.Playing
                // Avant le 21/11/2026, cette sortie laissait « Démarrage du flux... » allumé pour toujours
                travaux.terminer(travail)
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

            // Film, épisode, série ou replay : le lecteur rouvre le fichier à chaque saut. On garde l'adresse du
            // serveur du fichier après le renvoi du fournisseur, pour cette lecture seulement (util/RenvoiMemorise,
            // mesure du 21/11/2026). Les directs n'ouvrent le flux qu'une fois : inchangés.
            val memoriserRenvoi = _currentChannel.value?.let { be.sebo.besoplayer.util.PositionDepart.garderPosition(it) } == true
            val usineLecture: androidx.media3.datasource.DataSource.Factory =
                if (memoriserRenvoi) be.sebo.besoplayer.util.RenvoiMemorise.usine(dataSourceFactory) else dataSourceFactory

            val isRadioItem = _currentChannel.value?.id?.startsWith("radio_") == true || _currentChannel.value?.isRadio == true

            // S'il s'agit d'un flux Live (non VOD / film / série), on optimise la configuration Live
            val isLive = _currentChannel.value?.let { !isMovieItem(it) && !isSeriesItem(it) } ?: true

            val mediaItemBuilder = MediaItem.Builder()
                .setUri(Uri.parse(url.trim()))
                .setMediaId(_currentChannel.value?.id ?: url)
                .setMediaMetadata(androidx.media3.common.MediaMetadata.Builder()
                    .setTitle(_currentChannel.value?.title ?: "BesoPlayer")
                    // Téléphone : l'émission en cours si elle est déjà connue pour cette chaîne, sinon la catégorie
                    // (01/12/2026, util/ProgrammeEnCours) ; la suite arrive par majNotificationProgramme
                    .setArtist(ProgrammeEnCours.artisteNotification(
                        _currentChannel.value,
                        _programmeEnCours.value?.takeIf { it.first == _currentChannel.value?.id }?.second,
                        estTele = isTvDevice
                    ))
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

            // Télé, film, épisode ou replay lu par fichier : réserve sur le stockage en plus de celle en mémoire, une
            // seule connexion au serveur (13/12/2026, lot reserve-disque, util/ReserveDisque). La réserve précédente
            // s'arrête à chaque nouvelle vidéo, quelle qu'elle soit. Directs, HLS, fichiers locaux, téléphone : inchangés.
            be.sebo.besoplayer.util.ReserveDisqueTele.liberer()
            val usineFichier: androidx.media3.datasource.DataSource.Factory =
                if (isTvDevice && memoriserRenvoi && !isLocalFile && !isHls) {
                    be.sebo.besoplayer.util.ReserveDisqueTele.usine(context, usineLecture, Uri.parse(trimmedUrl))
                } else usineLecture

            val mediaSource = if (isLocalFile) {
                val extractorsFactory = androidx.media3.extractor.DefaultExtractorsFactory()
                    .setTsExtractorFlags(tsFlags)
                DefaultMediaSourceFactory(context, extractorsFactory)
                    .createMediaSource(mediaItem)
            } else if (isHls) {
                val hlsExtractorFactory = androidx.media3.exoplayer.hls.DefaultHlsExtractorFactory(tsFlags, true)
                androidx.media3.exoplayer.hls.HlsMediaSource.Factory(usineLecture)
                    .setExtractorFactory(hlsExtractorFactory)
                    .createMediaSource(mediaItem)
            } else {
                val extractorsFactory = androidx.media3.extractor.DefaultExtractorsFactory()
                    .setTsExtractorFlags(tsFlags)
                DefaultMediaSourceFactory(context, extractorsFactory)
                    .setDataSourceFactory(usineFichier)
                    .createMediaSource(mediaItem)
            }

            player.setMediaSource(mediaSource)
            if (startPositionMs > 0) player.seekTo(startPositionMs)
            player.prepare()
            player.playWhenReady = true

            travaux.terminer(travail)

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
            val travail = travaux.commencer("Résolution du lien...")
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
                travaux.terminer(travail)
            }
        }
    }

    fun loadPlaylist(url: String, account: M3UAccount? = null, shouldNavigate: Boolean = true) {
        viewModelScope.launch {
            // La liste lue ici ne remplace l'affichage que si c'est celle du compte affiché. Avant le 25/11/2026, le
            // rechargement quotidien d'un compte M3U ou Enigma (boucle des 15 min) remplaçait la liste en cours, même
            // celle d'un autre compte, et les catégories d'un compte Enigma par sa liste M3U (util/MemoireSections).
            fun afficherSiCompteAffiche(liste: List<PlaylistItem>) {
                val type = account?.getAccountType()
                val parDossiers = type == AccountType.XTREAM || type == AccountType.STALKER ||
                    (type == AccountType.ENIGMA && account?.url?.contains("enigma2.php") == true)
                if (be.sebo.besoplayer.util.MemoireSections.remplacerListeAffichee(account?.id, _currentAccount.value?.id, parDossiers)) {
                    _playlist.value = liste
                }
            }
            val effectiveUrl = if (url.startsWith("enigma2://")) {
                buildEnigmaM3uUrl(url, account)
            } else {
                url.trim()
            }
            
            val trimmed = effectiveUrl.trim()

            // 1. FICHIER LOCAL (file:// ou content://)
            if (trimmed.startsWith("file://") || trimmed.startsWith("content://")) {
                val travail = travaux.commencer("Chargement du fichier local...")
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
                        afficherSiCompteAffiche(list)
                        if (shouldNavigate && _currentScreen.value == Screen.ACCOUNTS) {
                            navigateTo(Screen.HOME)
                        }
                    }
                } catch (e: Exception) {
                    Log.e("PlayerViewModel", "Erreur fichier local", e)
                } finally {
                    travaux.terminer(travail)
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
                val debutLecture = System.currentTimeMillis()
                val list = withContext(Dispatchers.IO) { parseCacheFile(cacheFile) }
                account?.let { acc ->
                    cacheLive[acc.id] = list
                    // 29/11/2026 : réenregistrée dans l'index seulement si elle a changé (util/RechercheComptes.reindexerM3u).
                    // Avant, chaque ouverture du compte effaçait puis réécrivait toutes ses lignes dans l'index.
                    viewModelScope.launch(Dispatchers.IO) {
                        val deja = playlistSearchRepository.nombreIndexes(acc.id, "m3u")
                        val reindexer = RechercheComptes.reindexerM3u(deja, list.size)
                        be.sebo.besoplayer.util.BoiteNoire.evenement(
                            "Liste M3U de ${acc.name} relue sur le disque : ${list.size} titres, " +
                                be.sebo.besoplayer.util.BoiteNoireTexte.secondes(System.currentTimeMillis() - debutLecture) +
                                if (reindexer) ", index refait" else ", index déjà à jour"
                        )
                        if (reindexer) playlistSearchRepository.indexItems(acc.id, "m3u", list)
                    }
                }
                withContext(Dispatchers.Main) {
                    afficherSiCompteAffiche(list)
                    if (shouldNavigate && _currentScreen.value == Screen.ACCOUNTS) {
                        navigateTo(Screen.HOME)
                    }
                }
                return@launch
            }

            // Si le cache a plus de 24h (ou pas encore de cache) :
            // Si un cache existait déjà, on l'affiche immédiatement pour l'utilisateur
            // Nombre de titres de l'ancienne liste : une mise à jour qui s'effondre est refusée (07/12/2026, plus bas)
            var ancienneTaille = 0
            if (cacheExists) {
                try {
                    Log.d("PlayerViewModel", "Affichage immédiat de l'ancien cache M3U (>24h) avant re-téléchargement...")
                    val cachedList = withContext(Dispatchers.IO) { parseCacheFile(cacheFile) }
                    ancienneTaille = cachedList.size
                    account?.let { acc -> cacheLive[acc.id] = cachedList }
                    withContext(Dispatchers.Main) {
                        afficherSiCompteAffiche(cachedList)
                        if (shouldNavigate && _currentScreen.value == Screen.ACCOUNTS) {
                            navigateTo(Screen.HOME)
                        }
                    }
                } catch (e: Exception) {
                    Log.e("PlayerViewModel", "Erreur lecture ancien cache M3U", e)
                }
            }

            val isBackgroundDownload = cacheExists

            // Liste refusée (util/EchecsListes, 07/12/2026) : l'ancienne liste reste affichée, sans nouvel essai avant
            // 24 h après un refus, ni du tout après 2 refus de suite (« Actualiser » sur le compte efface les refus).
            if (isBackgroundDownload && account != null &&
                !peutMettreAJour(account.id, be.sebo.besoplayer.util.EchecsListes.TYPE_M3U)) {
                return@launch
            }

            // Télé (29/11/2026) : la liste de la veille est affichée, son téléchargement attend la fin de la vidéo, comme
            // dans la boucle des 15 min. Avant, l'ouverture du compte le lançait tout de suite, même pendant une vidéo.
            if (isTvDevice && isBackgroundDownload && _videoEnCours.value) {
                be.sebo.besoplayer.util.BoiteNoire.evenement("Mise à jour M3U de ${account?.name} : reportée, vidéo en cours")
                be.sebo.besoplayer.util.HorsVideo.attendreCalme(_videoEnCours)
                be.sebo.besoplayer.util.BoiteNoire.evenement("Mise à jour M3U de ${account?.name} : je la fais")
            }

            // Mise à jour en arrière-plan (ancienne liste déjà affichée) : aucun travail montré, comme avant
            val travail = if (!isBackgroundDownload) {
                travaux.commencer("Téléchargement du fichier M3U (cela peut prendre du temps)...")
            } else null

            // Liste reçue à côté de l'ancienne (07/12/2026) : avant, le téléchargement écrivait directement par-dessus la
            // liste gardée, et une coupure en route ou une liste « abonnement expiré » la remplaçait pour de bon.
            val fichierNeuf = File(context.cacheDir, "$cacheFileName.neuf")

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

                        // Sauvegarde sur disque, à côté de l'ancienne liste
                        source.use { input ->
                            fichierNeuf.sink().buffer().use { output ->
                                output.writeAll(input)
                            }
                        }

                        val freshList = parseCacheFile(fichierNeuf)

                        // Mise à jour automatique : une liste vide ou effondrée (moins de 10 % de l'ancienne) est un refus
                        // et ne remplace pas l'ancienne, qui reste affichée (util/EchecsListes, sebo1982 07/12/2026 13:31)
                        if (be.sebo.besoplayer.util.EchecsListes.listeRecue(freshList, isBackgroundDownload, ancienneTaille) == null) {
                            fichierNeuf.delete()
                            val raison = be.sebo.besoplayer.util.EchecsListes.raisonListe(freshList.size, ancienneTaille)
                            Log.w("PlayerViewModel", "Mise à jour M3U de ${account?.name} : $raison, ancienne liste gardée")
                            be.sebo.besoplayer.util.BoiteNoire.evenement("Mise à jour M3U de ${account?.name} : $raison, ancienne liste gardée")
                            // Fichier reçu sans erreur mais vide : le serveur accepte la connexion, le compte reste
                            // actif (14/12/2026, util/EchecsListes.apresVide) ; une liste effondrée compte toujours.
                            account?.let { noterListeRefusee(it, be.sebo.besoplayer.util.EchecsListes.TYPE_M3U, raison, vide = freshList.isEmpty()) }
                            return@withContext
                        }
                        // Liste acceptée : elle prend la place de l'ancienne (remplacement d'un seul coup sur Android)
                        if (!fichierNeuf.renameTo(cacheFile)) {
                            cacheFile.delete()
                            if (!fichierNeuf.renameTo(cacheFile)) throw java.io.IOException("Liste M3U impossible à enregistrer")
                        }

                        account?.let { acc ->
                            cacheLive[acc.id] = freshList
                            viewModelScope.launch(Dispatchers.IO) {
                                playlistSearchRepository.indexItems(acc.id, "m3u", freshList)
                            }
                            updateAccountIndexTime(acc, "live")
                            noterListeRecue(acc.id, be.sebo.besoplayer.util.EchecsListes.TYPE_M3U)
                        }

                        withContext(Dispatchers.Main) {
                            afficherSiCompteAffiche(freshList)
                            if (!isBackgroundDownload && shouldNavigate && _currentScreen.value == Screen.ACCOUNTS) {
                                navigateTo(Screen.HOME)
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                fichierNeuf.delete() // téléchargement coupé en route : l'ancienne liste reste intacte
                Log.e("PlayerViewModel", "Erreur téléchargement M3U", e)
                // Mise à jour automatique refusée : nouvel essai dans 24 h, erreur au 2e refus (util/EchecsListes)
                if (isBackgroundDownload && account != null && e !is kotlinx.coroutines.CancellationException) {
                    noterListeRefusee(account, be.sebo.besoplayer.util.EchecsListes.TYPE_M3U, MessageErreur.pour(e))
                }
                if (!isBackgroundDownload) {
                    withContext(Dispatchers.Main) {
                        _statusMessage.emit("Erreur réseau : " + MessageErreur.pour(e) + " ❌")
                    }
                }
            } finally {
                travail?.let { travaux.terminer(it) }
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

    /**
     * 21/11/2026 : la progression n'était enregistrée qu'au démarrage, après un chargement ou à un saut, jamais
     * pendant que la vidéo tournait. Un épisode coupé vers 20 min reprenait ainsi vers 17 min. Elle est
     * maintenant enregistrée toutes les 15 s pendant la lecture et à chaque pause.
     * Garde-fou : startPlayback note la nouvelle vidéo AVANT que playStream arrête l'ancienne ; à cet arrêt,
     * le lecteur tient encore l'ancienne position. On n'enregistre donc que si la vidéo du lecteur est bien
     * celle affichée (identifiant posé par playStream avec setMediaId).
     */
    private fun suivreProgression(enLecture: Boolean) {
        progressionJob?.cancel()
        progressionJob = null
        if (enLecture) {
            progressionJob = viewModelScope.launch {
                while (true) {
                    kotlinx.coroutines.delay(15_000L)
                    sauvegarderProgressionEnCours()
                }
            }
        } else {
            sauvegarderProgressionEnCours()
        }
    }

    private fun sauvegarderProgressionEnCours() {
        val item = _currentChannel.value ?: return
        if (player.currentMediaItem?.mediaId != item.id) return
        savePlaybackProgress()
    }

    private fun savePlaybackProgress() {
        val item = _currentChannel.value ?: return
        if (!isMovieItem(item) && !isSeriesItem(item)) return

        val pos = player.currentPosition
        val duration = player.duration
        if (duration <= 0) return

        viewModelScope.launch {
            val universalId = getUniversalId(item)
            progressDao.saveProgress(be.sebo.besoplayer.data.model.PlaybackProgress(
                profileId = activeProfile.value.id,
                mediaId = universalId,
                positionMs = pos,
                durationMs = duration,
                seriesTitle = item.seriesTitle,
                tmdbId = item.tmdbId
            ))
        }
    }

    // --- Marquer « vu » ou « non vu » depuis le menu de l'appui long (demande de sebo1982, 01/12/2026, util/MarquageVu) ---

    /** Ce que le menu d'options peut marquer pour ce titre : lui-même, sa saison, sa série, ou rien. */
    fun porteeMarquageVu(item: PlaylistItem): be.sebo.besoplayer.util.MarquageVu.Portee = be.sebo.besoplayer.util.MarquageVu.portee(item)

    /** Ce que le menu propose pour des films ou des épisodes, d'après la progression du profil actif. */
    fun etatVu(titres: List<PlaylistItem>): be.sebo.besoplayer.util.MarquageVu.Etat {
        val carte = playbackProgressMap.value
        return be.sebo.besoplayer.util.MarquageVu.etat(titres) { carte[getUniversalId(it)] ?: carte[it.id] }
    }

    /**
     * Ce que le menu propose pour une série ou une saison vue depuis son dossier : « vu » toujours (on ne connaît pas
     * tous ses épisodes sans la fiche), « non vu » dès qu'un épisode a une progression (repère du dossier, _sN_).
     */
    fun etatVuSerie(serie: PlaylistItem): be.sebo.besoplayer.util.MarquageVu.Etat {
        val saison = saisonDuDossier(serie)
        val cle = (serie.seriesTitle ?: serie.title).uppercase(java.util.Locale.ROOT)
        val progressions = seriesProgressMap.value[cle].orEmpty()
            .filter { saison == null || it.mediaId.contains("_s${saison}_", ignoreCase = true) }
        return be.sebo.besoplayer.util.MarquageVu.Etat(tousVus = false, unCommence = progressions.isNotEmpty())
    }

    private fun saisonDuDossier(item: PlaylistItem): Int? =
        if (be.sebo.besoplayer.util.MarquageVu.portee(item) == be.sebo.besoplayer.util.MarquageVu.Portee.SAISON)
            be.sebo.besoplayer.util.MarquageVu.numeroSaison(item) else null

    /**
     * Marquer des films ou des épisodes comme vus (progression arrivée au bout, sous l'identifiant de la lecture) ou
     * non vus (progression effacée), pour le profil actif. [libelle] nomme l'ensemble dans le message (« Saison 2 »),
     * [titreSerie] complète le nom de série d'un épisode qui n'en a pas (repère vert du dossier de la série).
     */
    fun marquerVu(titres: List<PlaylistItem>, vu: Boolean, libelle: String? = null, titreSerie: String? = null) {
        viewModelScope.launch { marquerVuMaintenant(titres, vu, libelle, titreSerie) }
    }

    /**
     * Toute une série, ou une saison si c'est un dossier de saison, depuis son dossier dans une liste ou l'accueil :
     * ses épisodes viennent de la fiche (gardée, sinon chargée comme à l'ouverture de la fiche, sans l'afficher).
     */
    fun marquerSerieVue(serie: PlaylistItem, vu: Boolean) {
        viewModelScope.launch {
            val saison = saisonDuDossier(serie)
            val nomSerie = serie.seriesTitle ?: serie.title
            val libelle = if (saison != null) "Saison $saison" else titreAffiche(serie)
            val detail = try {
                _mediaDetailCache[serie.id]?.takeIf { it.episodes.isNotEmpty() } ?: fetchMediaDetailInternal(serie)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("MarquageVu", "Fiche illisible pour le marquage : ${e.javaClass.simpleName}")
                null
            }
            val tous = detail?.let { be.sebo.besoplayer.util.ProchainEpisode.dansLOrdre(it.seasons, it.episodes) }.orEmpty()
            val episodes = if (saison == null) tous else be.sebo.besoplayer.util.MarquageVu.episodesDeLaSaison(tous, saison)
                .ifEmpty { if ((detail?.seasons?.size ?: 0) <= 1) tous else emptyList() }
            // « Non vu » efface aussi ce que le repère du dossier lit (même nom de série), même si la fiche n'a rien donné.
            val enPlus = if (vu) emptyList() else progressDao.getAllProgressForProfile(activeProfile.value.id).first()
                .filter { it.seriesTitle != null && it.seriesTitle.equals(nomSerie, ignoreCase = true) }
                .filter { saison == null || it.mediaId.contains("_s${saison}_", ignoreCase = true) }
                .map { it.mediaId }
            if (episodes.isEmpty() && enPlus.isEmpty()) {
                _statusMessage.emit("Aucun épisode trouvé pour « $libelle »")
                return@launch
            }
            marquerVuMaintenant(episodes, vu, libelle, nomSerie, enPlus)
        }
    }

    private suspend fun marquerVuMaintenant(
        titres: List<PlaylistItem>,
        vu: Boolean,
        libelle: String?,
        titreSerie: String?,
        idsEnPlus: List<String> = emptyList()
    ) {
        // Même règle que savePlaybackProgress (films et séries), jamais un dossier
        val liste = titres.filter { !it.id.startsWith("folder_") && (isMovieItem(it) || isSeriesItem(it) || isEpisode(it)) }
        val profil = activeProfile.value.id
        val nom = libelle ?: liste.singleOrNull()?.let { titreAffiche(it) }
        if (vu) {
            if (liste.isEmpty()) return
            val avant = liste.associateWith { progressDao.getProgressForProfile(profil, getUniversalId(it)) ?: progressDao.getProgressForProfile(profil, it.id) }
            val vues = be.sebo.besoplayer.util.MarquageVu.progressionsVues(liste, profil, { getUniversalId(it) }, { avant[it] }, titreSerie)
            progressDao.saveAllProgress(vues)
            _statusMessage.emit(be.sebo.besoplayer.util.MarquageVu.message(vues.size, true, nom))
            // Aussi dans l'historique Trakt si un compte est relié sur l'appareil (02/12/2026). Le « non vu »,
            // lui, reste dans BesoPlayer : Trakt effacerait toutes les lectures du titre, même faites ailleurs.
            traktVuEnvoi.envoyer(be.sebo.besoplayer.util.TraktVu.envois(liste, titreSerie, System.currentTimeMillis()))
        } else {
            val ids = (be.sebo.besoplayer.util.MarquageVu.identifiantsAEffacer(liste) { getUniversalId(it) } + idsEnPlus).distinct()
            if (ids.isEmpty()) return
            ids.forEach { progressDao.deleteProgressForProfile(profil, it) }
            _statusMessage.emit(be.sebo.besoplayer.util.MarquageVu.message(if (liste.isNotEmpty()) liste.size else idsEnPlus.size, false, nom))
        }
    }

    fun getFormattedTitleForItem(item: PlaylistItem): String = TitresMedia.getFormattedTitleForItem(item)

    /**
     * Titre à AFFICHER dans les listes, les cartes et les fenêtres : le titre mis en forme sans ses parenthèses vides
     * (sebo1982, 07/12/2026 : « Le FR reste mais les parenthèses peuvent partir », puis les cartes « Séries à
     * terminer »). Jamais pour un identifiant : getFormattedTitleForItem fabrique ceux de la progression.
     */
    fun titreAffiche(item: PlaylistItem): String = be.sebo.besoplayer.util.BarreLecture.sansParenthesesVides(getFormattedTitleForItem(item))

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

    /**
     * Télé, chaîne en direct sous les menus discrets (écran scindé) : 10 s sans touche, les menus s'effacent et la
     * chaîne passe en plein écran, comme au 2e appui sur OK (sebo1982, 05/12/2026, util/ListeSurVideo). Le retour
     * les rouvre (handleBack, point 2). Ailleurs, seulement les menus.
     */
    fun pleinEcranDirect() {
        if (!_isSplitMode.value) { hideMenu(); return }
        _isSplitMode.value = false
        _isMenuVisible.value = false
        _isMenuContentVisible.value = false
    }
    fun showAccountMenu() { _showAccountMenu.value = true }
    fun hideAccountMenu() { _showAccountMenu.value = false }
    fun stopAndShowMenu() {
        stopPlayback(shouldNavigateToHome = false)
    }

    /**
     * Bouton maison de la télécommande du téléphone ou du widget, reçu par la télé (07/12/2026, util/AccueilTelecommande) :
     * l'Accueil de BesoPlayer s'ouvre, sans perdre ce qui joue (direct derrière les menus discrets, film ou épisode
     * en pause derrière les menus, radio qui continue). Avant, la touche Accueil d'Android, refusée par le système.
     */
    fun accueilDepuisTelecommande() {
        fermerPageActeur(rouvrirFiche = false)
        if (_isGlobalSearchOpen.value) closeGlobalSearch()
        if (_selectedMediaDetail.value != null) dismissMediaDetail(forPlayback = false)
        val enCours = _currentChannel.value
        val geste = be.sebo.besoplayer.util.AccueilTelecommande.decider(
            estTele = DeviceUtils.isTv(context),
            videoChargee = enCours != null,
            radio = enCours != null && (enCours.isRadio || enCours.id.startsWith("radio_")),
            direct = enCours != null && isTvChannel(enCours)
        )
        when (geste) {
            be.sebo.besoplayer.util.AccueilTelecommande.Geste.DIRECT_DERRIERE -> _isSplitMode.value = true
            be.sebo.besoplayer.util.AccueilTelecommande.Geste.VIDEO_EN_PAUSE -> {
                if (player.playWhenReady) player.pause()
                sauvegarderProgressionEnCours()
                _isSplitMode.value = false
                // Menus ouverts sur la vidéo en pause, sans rouvrir sa fiche : Retour à la racine de l'Accueil ou la
                // touche lecture la ramènent (RetourEnPause)
                ficheVideoEnPause = null
                _menusSurVideoEnPause.value = true
            }
            be.sebo.besoplayer.util.AccueilTelecommande.Geste.RADIO -> {}
            be.sebo.besoplayer.util.AccueilTelecommande.Geste.ACCUEIL -> _isSplitMode.value = false
        }
        if (_currentScreen.value != Screen.HOME) navigateTo(Screen.HOME)
        _isMenuVisible.value = true
        _isMenuContentVisible.value = true
        Log.w("PlayerViewModel", "Télécommande : Accueil ($geste)")
    }

    // ── Télé : menus ouverts par-dessus un film ou un épisode en pause (RetourEnPause, 22/11/2026) ──────────────
    // (états déclarés plus haut, près de _isSplitMode : l'écoute du lecteur, posée dans init, les lit)

    /** En pause : ni en cours, ni en attente de lecture, ni finie, ni en erreur (lecteur vide). */
    private fun videoEnPause(): Boolean =
        !player.playWhenReady && player.playbackState != Player.STATE_IDLE && player.playbackState != Player.STATE_ENDED

    /**
     * Retour depuis la barre d'une vidéo en pause : même destination que l'arrêt (la fiche d'où venait la vidéo,
     * sinon l'écran d'où elle a été lancée), mais la vidéo reste chargée, en pause, derrière les menus.
     */
    private fun ouvrirMenusSurVideoEnPause() {
        sauvegarderProgressionEnCours()
        _menusSurVideoEnPause.value = true
        ficheVideoEnPause = _lastMediaDetailItemBeforePlayback
        _isMenuVisible.value = true
        _isMenuContentVisible.value = true
        ficheVideoEnPause?.let { showMediaDetail(it) }
        Log.w("PlayerViewModel", "Pause : menus ouverts, vidéo gardée${if (ficheVideoEnPause != null) " (fiche rouverte)" else ""}")
    }

    /** Retour à la racine des menus : la vidéo en pause revient, avec sa barre de lecture (curseur sur lecture). */
    private fun revenirAVideoEnPause() {
        rendreFicheVideoEnPause()
        _isMenuVisible.value = true
        _isMenuContentVisible.value = false
        Log.w("PlayerViewModel", "Pause : retour à la vidéo")
    }

    /** La vidéo en pause reprend (touche lecture, téléphone, fiche) : fiche, recherche et menus s'effacent devant elle. */
    private fun quitterMenusPourLaVideo() {
        val fiche = ficheVideoEnPause
        fermerPageActeur(rouvrirFiche = false)
        if (_isGlobalSearchOpen.value) closeGlobalSearch()
        if (_selectedMediaDetail.value != null) dismissMediaDetail(forPlayback = false)
        ficheVideoEnPause = fiche
        rendreFicheVideoEnPause()
        hideMenu()
        Log.w("PlayerViewModel", "Pause : la vidéo reprend, menus fermés")
    }

    private fun rendreFicheVideoEnPause() {
        if (_lastMediaDetailItemBeforePlayback == null) _lastMediaDetailItemBeforePlayback = ficheVideoEnPause
        ficheVideoEnPause = null
        _menusSurVideoEnPause.value = false
    }

    /**
     * Bouton principal d'une fiche (télé) : si c'est la vidéo en pause sous les menus, elle reprend là où elle
     * était, sans rouvrir le flux. Rend faux sinon : la lecture se lance comme d'habitude.
     */
    fun reprendreVideoEnPause(item: PlaylistItem): Boolean {
        if (!_menusSurVideoEnPause.value || _currentChannel.value?.id != item.id || !videoEnPause()) return false
        player.play() // onPlayWhenReadyChanged ferme la fiche et les menus (quitterMenusPourLaVideo)
        if (_menusSurVideoEnPause.value) quitterMenusPourLaVideo()
        return true
    }

    fun stopPlayback(shouldNavigateToHome: Boolean = false) {
        // Arrêt pendant la navigation dans les menus ouverts sur la vidéo en pause : on reste où on est,
        // sans rouvrir la fiche de la vidéo par-dessus
        val pendantLesMenus = _menusSurVideoEnPause.value
        _menusSurVideoEnPause.value = false
        ficheVideoEnPause = null
        if (pendantLesMenus) _lastMediaDetailItemBeforePlayback = null
        _isSplitMode.value = false
        Log.d("PlayerViewModel", "stopPlayback(home=$shouldNavigateToHome) item=${_currentChannel.value?.title}", Throwable("origine de l'arrêt"))
        playbackGeneration++
        autoStopJob?.cancel()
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
        // Plus de vidéo : plus de « Mise en mémoire tampon... » sur les menus (il y restait, 21/11/2026)
        if (_playerState.value is PlayerUIState.Loading) _playerState.value = PlayerUIState.Idle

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

    /** Pose un message sur [ecran] pour [dureeMs], puis le retire s'il n'a pas été remplacé entre-temps. */
    private fun afficherPendant(ecran: Screen, message: String, dureeMs: Long) {
        _screenStatuses.update { it + (ecran to message) }
        viewModelScope.launch {
            kotlinx.coroutines.delay(dureeMs)
            _screenStatuses.update { be.sebo.besoplayer.util.MessagesEcrans.retirerSiInchange(it, ecran, message) }
        }
    }

    fun dismissWorkProgress() {
        // Cache les travaux actuels ; un travail commencé ensuite se montrera de nouveau
        travaux.masquer()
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
            // Même règle que le chargement de la fiche (avant : sans les séries M3U, 07/12/2026)
            isSeasonsLoading = be.sebo.besoplayer.util.InfosFiche.estSerie(item)
        )

        previewJob = viewModelScope.launch {
            kotlinx.coroutines.delay(300) // Plus réactif pour l'affichage à droite (vignette)

            // Chargement complet (Synopsis, Acteurs, Saisons, Épisodes) ; serveur Enigma : saisons seulement.
            // Une fiche déjà ouverte en entier garde ses épisodes (avant le 17/12/2026, l'aperçu les effaçait de la
            // mémoire des fiches, util/FicheGardee)
            val fullDetail = garderSaisons(_mediaDetailCache[item.id], fetchMediaDetailInternal(item, apercu = true), noter = false)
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
        // 29/11/2026 : plus aucun chargement de liste ici. Avant, CHAQUE lettre lançait, sans attendre ni annuler la
        // précédente, le chargement en mémoire de la liste de la section pour chaque compte absent de la mémoire
        // (3 places sur la télé) : le 29/11 à 20:25, la Bravia a manqué de mémoire et Android a fermé BesoPlayer.
        // La recherche passe par l'index de tous les comptes actifs (filteredPlaylist, util/RechercheComptes).
    }

    // Champs de BesoPlayer qui ont le curseur en ce moment (0 ou 1, 2 le temps de passer de l'un à l'autre), que le
    // clavier de l'appareil soit ouvert ou non. Fil de l'écran seulement.
    private val champsSelectionnes = mutableSetOf<Any>()

    /** Un champ prend ou perd le curseur (ui/components/TvTextField, TexteDuTelephone) ; [jeton] : le sien. */
    fun champSelectionne(jeton: Any, selectionne: Boolean) {
        if (selectionne) champsSelectionnes.add(jeton) else champsSelectionnes.remove(jeton)
    }

    /**
     * Texte écrit ou collé dans la télécommande du téléphone. Il prend un seul chemin (23/12/2026,
     * util/TexteTelecommande). Faux si rien de BesoPlayer ne l'attend : l'appelant l'envoie alors comme des touches.
     */
    fun recevoirTexteTelephone(texte: String): Boolean {
        val ecran = _currentScreen.value
        val destination = be.sebo.besoplayer.util.TexteTelecommande.destination(
            champSelectionne = champsSelectionnes.isNotEmpty(),
            rechercheGlobale = _isGlobalSearchOpen.value && selectedMediaDetail.value == null && pageActeur.value == null,
            liste = ecran == Screen.CHANNELS || ecran == Screen.MOVIES || ecran == Screen.SERIES
        )
        // Jamais le texte lui-même : ce peut être un mot de passe
        android.util.Log.w("BesoLink", "Texte du téléphone : ${texte.length} caractère(s), clavier ${if (_isImeActive.value) "ouvert" else "fermé"} -> $destination")
        when (destination) {
            be.sebo.besoplayer.util.TexteTelecommande.Destination.CHAMP -> _remoteText.tryEmit(texte)
            be.sebo.besoplayer.util.TexteTelecommande.Destination.RECHERCHE_GLOBALE -> setGlobalSearchQuery(texte)
            be.sebo.besoplayer.util.TexteTelecommande.Destination.LISTE -> setSearchQuery(texte)
            be.sebo.besoplayer.util.TexteTelecommande.Destination.TOUCHES -> return false
        }
        return true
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

    // Écriture hors du fil principal (27/11/2026). Avant, la mise en JSON de milliers d'éléments se faisait sur le
    // fil principal (loadAllItems y tourne : boucle des listes de plus de 24 h, changement d'écran, préchargement) :
    // sur la Bravia, l'écran ne répondait plus pendant plus de 5 s (blocage du 27/11 à 13:41, pile dans
    // Gson.toJson <- CacheManager.saveCacheStream). L'appelant attend toujours la fin de l'écriture avant de noter
    // l'heure d'indexation, comme avant ; le verrou de CacheManager fait patienter une lecture pendant l'écriture.
    // Les listes ne changent plus une fois prêtes (remplacées en bloc) : pas besoin de les copier.
    private suspend fun saveMappedItemsToDisk(accountId: Long, type: String, items: List<PlaylistItem>, fond: Boolean = false) {
        val key = "mapped_${type}_$accountId"
        // Mise à jour de fond : écriture et index de recherche sur le fil à basse priorité (27/11/2026)
        val fil = if (fond) filDeFond else Dispatchers.IO
        withContext(fil) { cacheManager.saveCacheStream(key, items) }
        viewModelScope.launch(fil) {
            playlistSearchRepository.indexItems(accountId, type, items)
        }
    }

    private fun loadMappedItemsFromDisk(accountId: Long, type: String): List<PlaylistItem>? {
        val key = "mapped_${type}_$accountId"
        return cacheManager.loadCacheStream(key, object : com.google.gson.reflect.TypeToken<List<PlaylistItem>>() {})
    }

    // --- Listes refusées par un serveur (util/EchecsListes, 07/12/2026) ---

    private fun etatRefus(compteId: Long, type: String): be.sebo.besoplayer.util.EchecsListes.Etat? =
        be.sebo.besoplayer.util.EchecsListes.lire(
            prefsEchecs.getString(be.sebo.besoplayer.util.EchecsListes.cle(compteId, type), null)
        )

    /** Le compte a-t-il une liste refusée 2 fois de suite (compte désactivé, 07/12/2026 13:30) ? */
    private fun compteEnErreur(compteId: Long): Boolean =
        be.sebo.besoplayer.util.EchecsListes.erreursDetaillees(prefsEchecs.all.mapValues { it.value as? String })
            .containsKey(compteId)

    /**
     * Une mise à jour automatique de cette liste peut-elle partir (aucun refus depuis moins de 24 h, compte pas en
     * erreur) ? Un compte en erreur n'a plus aucune mise à jour, même pour ses autres listes : il vient d'être désactivé,
     * et la boucle des 15 min peut encore l'avoir dans la liste des comptes qu'elle parcourt.
     */
    private fun peutMettreAJour(compteId: Long, type: String): Boolean =
        !compteEnErreur(compteId) &&
            be.sebo.besoplayer.util.EchecsListes.peutRessayer(etatRefus(compteId, type), System.currentTimeMillis())

    /** Liste reçue et rangée : les refus notés pour elle s'effacent. */
    private fun noterListeRecue(compteId: Long, type: String) {
        val cle = be.sebo.besoplayer.util.EchecsListes.cle(compteId, type)
        if (prefsEchecs.contains(cle)) prefsEchecs.edit().remove(cle).apply()
    }

    /**
     * L'appareil a-t-il internet ? Vrai quand Android a vérifié la connexion (NET_CAPABILITY_VALIDATED) ; null si
     * Android ne peut pas le dire. Sert à ne pas compter comme un refus du serveur une coupure chez soi (07/12/2026).
     */
    private fun internetValide(): Boolean? = try {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager
        val reseau = cm?.activeNetwork
        if (cm == null) null
        else if (reseau == null) false
        else cm.getNetworkCapabilities(reseau)?.let {
            it.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                it.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        } ?: false
    } catch (e: Exception) {
        null
    }

    /**
     * Le compte accepte-t-il encore la connexion, quand une liste revient vide (14/12/2026, util/EchecsListes.apresVide) ?
     * Stalker : la session a été donnée (sinon la liste aurait échoué) et le portail ne refuse pas la box. Xtream :
     * identifiants reconnus et abonnement actif, demandé au serveur à l'instant. M3U et autres : la liste est arrivée
     * sans erreur, donc oui.
     */
    private suspend fun compteAccepteConnexion(account: M3UAccount): Boolean = when (account.getAccountType()) {
        AccountType.STALKER -> be.sebo.besoplayer.util.ProfilStalker.accepte(
            stalkerRepository.etatBox(account.url, account.macAddress.orEmpty())
        )
        AccountType.XTREAM -> {
            val (user, pass) = getEffectiveCredentials(account)
            xtreamRepository.accepteConnexion(extractBaseUrl(account.url) ?: "", user ?: "", pass ?: "")
        }
        else -> true
    }

    /**
     * Mise à jour automatique refusée : nouvel essai dans 24 h ; au 2e refus de suite, compte en erreur.
     * [vide] (14/12/2026) : la liste est revenue vide d'un compte qui accepte encore la connexion : nouvel essai dans
     * 24 h aussi, mais le compte n'est jamais désactivé pour ça (règle de sebo1982, util/EchecsListes.apresVide).
     */
    private suspend fun noterListeRefusee(account: M3UAccount, type: String, raison: String, vide: Boolean = false) {
        val regle = be.sebo.besoplayer.util.EchecsListes
        // Pas d'internet sur l'appareil (box redémarrée, Wi-Fi coupé) : ce n'est pas le compte qui refuse. Rien n'est
        // noté, et la boucle des 15 min réessaie comme avant, jusqu'au retour d'internet (07/12/2026).
        if (!regle.refusACompter(internetValide())) {
            Log.w("PlayerViewModel", "Mise à jour $type de ${account.name} : échec sans internet ($raison), pas compté")
            be.sebo.besoplayer.util.BoiteNoire.evenement(
                "Mise à jour $type de ${account.name} : échec sans internet sur l'appareil ($raison), pas compté comme un refus"
            )
            return
        }
        val maintenant = System.currentTimeMillis()
        // Abonnement fini (sebo1982, 07/12/2026 13:31) : date de fin donnée par le portail Stalker de CE compte il y a
        // moins de 24 h, et déjà passée = erreur dès ce 1er refus, avec la date, sans attendre 24 h de plus.
        val fin = finAbonnementPassee(account, maintenant)
        val raisonNotee = if (fin != null) be.sebo.besoplayer.util.FinAbonnement.raison(fin) else raison
        if (fin != null) {
            be.sebo.besoplayer.util.BoiteNoire.evenement("Mise à jour $type de ${account.name} : refus ($raison), $raisonNotee")
        } else if (vide) {
            // Réponse vide d'un compte qui accepte la connexion (14/12/2026) : ancienne liste gardée, compte gardé actif
            val etatVide = regle.apresVide(maintenant, raison)
            prefsEchecs.edit().putString(regle.cle(account.id, type), regle.texte(etatVide)).apply()
            Log.w("PlayerViewModel", "Mise à jour $type de ${account.name} : réponse vide ($raison), compte gardé actif, nouvel essai dans 24 h")
            be.sebo.besoplayer.util.BoiteNoire.evenement(
                "Mise à jour $type de ${account.name} : réponse vide ($raison), ancienne liste gardée, compte gardé actif, nouvel essai dans 24 h"
            )
            return
        }
        val etat = regle.apresRefus(etatRefus(account.id, type), maintenant, raisonNotee)
        // commit (écriture immédiate) : l'erreur doit être notée AVANT la désactivation, que l'écran Comptes suit
        prefsEchecs.edit().putString(regle.cle(account.id, type), regle.texte(etat)).commit()
        val nom = regle.nomListe(type)
        val quoi = if (nom == "liste") "Liste" else "Liste des $nom"
        if (regle.enErreur(etat) && regle.finAbonnement(etat)) {
            try {
                accountRepository.toggleAccountActive(account.id, false)
            } catch (e: Exception) {
                Log.e("PlayerViewModel", "Désactivation du compte ${account.name} impossible", e)
            }
            Log.w("PlayerViewModel", "Compte ${account.name} désactivé : $quoi refusée, ${etat.raison}")
            be.sebo.besoplayer.util.BoiteNoire.evenement("Compte ${account.name} en erreur et désactivé : $quoi refusée, ${etat.raison}")
            _statusMessage.emit("⚠️ [${account.name}] ${etat.raison} : compte désactivé. Comptes pour le réactiver")
        } else if (regle.enErreur(etat)) {
            // Règle de sebo1982 (07/12/2026 13:07) : au 2e refus, le compte est désactivé, avec le message d'erreur sur
            // sa carte dans Comptes. Il sort des sections et de la recherche ; s'il était affiché, l'appli passe au
            // compte actif suivant (collecte des comptes actifs). Le réactiver efface ses refus (AccountViewModel).
            try {
                accountRepository.toggleAccountActive(account.id, false)
            } catch (e: Exception) {
                Log.e("PlayerViewModel", "Désactivation du compte ${account.name} impossible", e)
            }
            Log.w("PlayerViewModel", "Compte ${account.name} désactivé : $quoi refusée ${etat.refus} fois de suite ($raison)")
            be.sebo.besoplayer.util.BoiteNoire.evenement(
                "Compte ${account.name} en erreur et désactivé : $quoi refusée ${etat.refus} fois de suite ($raison)"
            )
            _statusMessage.emit("⚠️ [${account.name}] $quoi refusée 2 fois de suite : compte désactivé. Comptes pour le réactiver")
        } else {
            Log.w("PlayerViewModel", "Mise à jour $type de ${account.name} refusée ($raison), nouvel essai dans 24 h")
            be.sebo.besoplayer.util.BoiteNoire.evenement("Mise à jour $type de ${account.name} : refusée ($raison), nouvel essai dans 24 h")
        }
    }

    /**
     * Instant de fin de l'abonnement de ce compte s'il est sûrement passé, sinon null (07/12/2026). Comptes Stalker
     * seulement : la date vient de la connexion à SON portail (portail + adresse MAC), lue il y a moins de 24 h
     * (util/FinAbonnement). Les autres comptes gardent la règle des 2 refus.
     */
    private fun finAbonnementPassee(account: M3UAccount, maintenant: Long): Long? {
        if (account.getAccountType() != AccountType.STALKER) return null
        val (texte, lu) = stalkerRepository.finAbonnement(account.url, account.macAddress.orEmpty()) ?: return null
        return be.sebo.besoplayer.util.FinAbonnement.finie(texte, lu, maintenant)
    }

    /** « Actualiser » sur le compte : tous ses refus s'effacent, il sort de l'erreur. */
    private fun effacerRefus(compteId: Long) {
        val debut = "${compteId}_"
        val cles = prefsEchecs.all.keys.filter { it.startsWith(debut) }
        if (cles.isNotEmpty()) prefsEchecs.edit().apply { cles.forEach { remove(it) } }.apply()
    }

    /**
     * Réparation de l'index de recherche, à chaque ouverture (07/12/2026) : efface les titres rangés sans compte (ou
     * sous un compte supprimé), puis range de nouveau, sous leur compte, les listes Xtream et Stalker déjà sur
     * l'appareil qui n'ont aucun titre dans l'index (films et séries Stalker reçus d'un bloc, rangés sans compte
     * avant le 07/12). Les listes M3U se rangent de nouveau à leur prochaine lecture ou mise à jour (reindexerM3u :
     * aucun titre sous leur compte). Une requête de comptage, et une relecture du disque seulement pour une liste absente.
     */
    /**
     * Listes Stalker coupées à 100 pages avant le 07/12/2026 (util/PagesStalker) : chaque liste Stalker déjà sur
     * l'appareil est notée « vieille » une seule fois, et la boucle des 15 min la retélécharge en entier, avec ses règles
     * habituelles (hors vidéo sur la télé, ancienne liste affichée en attendant, refus). Une fois par compte et par type ;
     * une liste jamais téléchargée n'est pas concernée (sa première lecture est déjà complète).
     */
    private suspend fun rattraperListesStalker() = withContext(filDeFond) {
        val prefs = context.getSharedPreferences("stalker_pages", Context.MODE_PRIVATE)
        try {
            val comptes = accountRepository.allAccounts.first().filter { it.getAccountType() == AccountType.STALKER }
            for (acc in comptes) {
                for (type in listOf("live", "vod", "series")) {
                    val cle = "${acc.id}_$type"
                    if (prefs.getBoolean(cle, false)) continue
                    val fait = verrouIndexation.withLock {
                        val actuel = accountRepository.getAccountById(acc.id) ?: return@withLock false
                        val date = when (type) {
                            "live" -> actuel.lastIndexedLive
                            "vod" -> actuel.lastIndexedVod
                            else -> actuel.lastIndexedSeries
                        }
                        if (date > 1L) {
                            accountRepository.updateAccount(be.sebo.besoplayer.util.MemoireSections.avecIndexation(actuel, type, 1L))
                            be.sebo.besoplayer.util.BoiteNoire.evenement(
                                "Liste $type de ${acc.name} : à retélécharger en entier (avant : 100 pages au plus)"
                            )
                        }
                        true
                    }
                    if (fait) prefs.edit().putBoolean(cle, true).apply()
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("PlayerViewModel", "Rattrapage des listes Stalker impossible", e)
        }
    }

    private suspend fun reparerIndexRecherche() = withContext(filDeFond) {
        try {
            val comptage = playlistSearchRepository.comptageNumeros()
            val comptes = accountRepository.allAccounts.first()
            val ids = comptes.map { it.id }.toSet()
            val sansCompte = comptage.filter { c -> c.accountId.let { it == null || it !in ids } }.sumOf { it.total }
            if (sansCompte > 0) {
                val effaces = playlistSearchRepository.purgerSansCompte()
                be.sebo.besoplayer.util.BoiteNoire.evenement("Index de recherche : $effaces titres sans compte effacés")
            }
            val dejaRanges = comptage.filter { it.total > 0 && it.accountId != null }.map { it.accountId to it.categoryType }.toSet()
            for (acc in comptes) {
                val t = acc.getAccountType()
                if (t != AccountType.XTREAM && t != AccountType.STALKER) continue
                for (type in listOf("live", "vod", "series")) {
                    if ((acc.id to type) in dejaRanges) continue
                    val liste = loadMappedItemsFromDisk(acc.id, type)
                    if (liste.isNullOrEmpty()) continue
                    playlistSearchRepository.indexItems(acc.id, type, liste)
                    be.sebo.besoplayer.util.BoiteNoire.evenement(
                        "Index de recherche : ${acc.name} $type rangé sous son compte, ${liste.size} titres"
                    )
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("PlayerViewModel", "Réparation de l'index de recherche impossible", e)
        }
    }

    private val indexEnigmaEnCours = java.util.concurrent.atomic.AtomicBoolean(false)

    /**
     * Serveurs Enigma (enigma2.php) dans l'index de recherche (30/12/2026, util/RechercheComptes.indexerEnigma).
     * Ces comptes se parcourent par dossiers, sans liste complète sur l'appareil : avant, aucun de leurs titres n'était
     * rangé dans l'index, et la recherche (d'une section ou générale) ne trouvait rien dans ces comptes. Chaque
     * catégorie est lue au serveur (deux à la fois au plus, [limiteEnigma]), les titres sont rangés sous leur compte
     * avec les mêmes identifiants qu'à l'ouverture d'un dossier (favoris, historique et lecture s'y retrouvent).
     * Rien n'est gardé en mémoire. Une liste vide ou refusée ne remplace pas l'ancienne. Fil à basse priorité ;
     * sur la télé, hors vidéo (util/HorsVideo).
     */
    private suspend fun indexerServeursEnigma() = withContext(filDeFond) {
        if (!indexEnigmaEnCours.compareAndSet(false, true)) return@withContext
        try {
            val prefs = context.getSharedPreferences("index_enigma", Context.MODE_PRIVATE)
            val comptes = _activeAccounts.value.filter { it.getAccountType() == AccountType.ENIGMA && it.url.contains("enigma2.php") }
            if (comptes.isEmpty()) return@withContext
            val dejaRanges = playlistSearchRepository.comptageNumeros()
                .filter { it.accountId != null }
                .associate { (it.accountId to it.categoryType) to it.total }
            for (acc in comptes) {
                for (type in listOf("live", "vod", "series")) {
                    val cle = "${acc.id}_$type"
                    val deja = dejaRanges[acc.id to type] ?: 0
                    if (!RechercheComptes.indexerEnigma(deja, prefs.getLong(cle, 0L), System.currentTimeMillis())) continue
                    if (isTvDevice) be.sebo.besoplayer.util.HorsVideo.attendreCalme(_videoEnCours)
                    val debut = System.currentTimeMillis()
                    try {
                        val titres = titresServeurEnigma(acc, type)
                        if (titres.isNullOrEmpty()) {
                            be.sebo.besoplayer.util.BoiteNoire.evenement("Index de recherche, ${acc.name} $type (Enigma) : rien reçu, ancien index gardé")
                            continue
                        }
                        playlistSearchRepository.indexItems(acc.id, type, Identifiants.sansDoublons(titres, "Index Enigma ${acc.name} $type"))
                        prefs.edit().putLong(cle, System.currentTimeMillis()).apply()
                        be.sebo.besoplayer.util.BoiteNoire.evenement(
                            "Index de recherche, ${acc.name} $type (Enigma) : ${titres.size} titres, " +
                                be.sebo.besoplayer.util.BoiteNoireTexte.secondes(System.currentTimeMillis() - debut)
                        )
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.e("PlayerViewModel", "Index Enigma ${acc.name} $type impossible", e)
                        be.sebo.besoplayer.util.BoiteNoire.evenement("Index de recherche, ${acc.name} $type (Enigma) : échec (${e.javaClass.simpleName})")
                    }
                }
            }
        } finally {
            indexEnigmaEnCours.set(false)
        }
    }

    /**
     * Tous les titres d'un type d'un serveur Enigma, catégorie par catégorie, rangés comme dans [loadEnigmaFolderItems]
     * (mêmes identifiants et adresses), avec « [compte] » devant le titre comme Xtream et Stalker. Null si les
     * catégories sont illisibles ou si une catégorie est refusée (une liste à moitié ne remplace pas l'ancienne).
     */
    private suspend fun titresServeurEnigma(account: M3UAccount, type: String): List<PlaylistItem>? = coroutineScope {
        val (effUser, effPass) = getEffectiveCredentials(account)
        val u = effUser ?: ""
        val p = effPass ?: ""
        val baseUrl = account.url.substringBefore("enigma2.php")
        val prefixe = "[${account.name}] "
        val categories = when (type) {
            "live" -> enigmaRepository.getLiveCategories(account.url, u, p)
            "vod" -> enigmaRepository.getVodCategories(account.url, u, p)
            else -> enigmaRepository.getSeriesCategories(account.url, u, p)
        }.getOrNull() ?: return@coroutineScope null
        val refusees = java.util.concurrent.atomic.AtomicInteger(0)
        val parCategorie = categories.map { cat ->
            async {
                val id = cat.category_id?.toString()?.trim()?.substringBefore(".0").orEmpty()
                if (id.isEmpty()) return@async emptyList<PlaylistItem>()
                val groupe = cat.category_name ?: ""
                limiteEnigma.withPermit {
                    when (type) {
                        "live" -> enigmaRepository.getLiveStreams(account.url, u, p, id).onFailure { refusees.incrementAndGet() }
                            .getOrNull().orEmpty().map { s ->
                                val streamId = s.stream_id?.toString()?.substringBefore(".0") ?: "0"
                                val nom = NomChaine.separer(s.name ?: "Chaîne").nom
                                PlaylistItem(
                                    id = "enigma_live_${account.id}_$streamId",
                                    title = prefixe + nom,
                                    url = s.url ?: "${baseUrl}live/$u/$p/$streamId.ts",
                                    logo = s.stream_icon,
                                    group = groupe,
                                    tvgId = s.epg_channel_id,
                                    isLocked = checkAdultKeywords(nom, groupe),
                                    accountId = account.id,
                                    categoryId = id
                                )
                            }
                        "vod" -> enigmaRepository.getVodStreams(account.url, u, p, id).onFailure { refusees.incrementAndGet() }
                            .getOrNull().orEmpty().map { s ->
                                val streamId = s.stream_id?.toString()?.substringBefore(".0") ?: "0"
                                val ext = s.container_extension?.takeIf { it.isNotBlank() } ?: "mp4"
                                val nom = s.name ?: "Film"
                                PlaylistItem(
                                    id = "enigma_vod_${account.id}_$streamId",
                                    title = prefixe + nom,
                                    url = s.url ?: "${baseUrl}movie/$u/$p/$streamId.$ext",
                                    logo = s.stream_icon,
                                    group = groupe,
                                    isLocked = checkAdultKeywords(nom, groupe),
                                    tmdbId = s.tmdb_id?.toString()?.trim()?.substringBefore(".0")?.takeIf { it.isNotBlank() },
                                    accountId = account.id,
                                    categoryId = id
                                )
                            }
                        else -> enigmaRepository.getSeries(account.url, u, p, id).onFailure { refusees.incrementAndGet() }
                            .getOrNull().orEmpty().mapNotNull { s ->
                                val sId = s.series_id?.toString()?.substringBefore(".0")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                                val nom = s.name ?: "Série"
                                PlaylistItem(
                                    id = "folder_series_info_${account.id}_$sId",
                                    title = prefixe + nom,
                                    url = s.url ?: "folder://$sId",
                                    logo = s.cover,
                                    group = groupe,
                                    seriesId = sId,
                                    seriesTitle = s.name,
                                    isLocked = checkAdultKeywords(nom, groupe),
                                    accountId = account.id,
                                    categoryId = id
                                )
                            }
                    }
                }
            }
        }.awaitAll()
        if (refusees.get() > 0) {
            be.sebo.besoplayer.util.BoiteNoire.evenement(
                "Index de recherche, ${account.name} $type (Enigma) : ${refusees.get()} catégories refusées sur ${categories.size}"
            )
            return@coroutineScope null
        }
        parCategorie.flatten()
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

            val debutLecture = System.currentTimeMillis()
            val cachedItems = withContext(Dispatchers.IO) { loadMappedItemsFromDisk(account.id, type) }
            if (cachedItems != null && cachedItems.isNotEmpty()) {
                Log.d("PlayerViewModel", "LOADED MAPPED CACHE (<24h) from disk for ${account.name} $type")
                // Boîte noire (29/11/2026) : chaque relecture se voit, avec sa taille et sa durée
                be.sebo.besoplayer.util.BoiteNoire.evenement(
                    "Listes $type de ${account.name} relues sur le disque : ${cachedItems.size} titres, " +
                        be.sebo.besoplayer.util.BoiteNoireTexte.secondes(System.currentTimeMillis() - debutLecture)
                )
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

        // Liste refusée (util/EchecsListes, 07/12/2026) : une mise à jour automatique attend 24 h après un refus, et ne
        // repart plus après 2 refus de suite. L'ancienne liste vient d'être remise en mémoire : elle reste affichée.
        val compteParDossiers = account.getAccountType() == AccountType.XTREAM || account.getAccountType() == AccountType.STALKER
        if (isBackgroundUpdate && compteParDossiers && !peutMettreAJour(account.id, type)) {
            activeIndexingTypes.remove(indexingKey)
            return
        }
        // Vrai quand une liste a été reçue et rangée ; sinon, pour une mise à jour automatique, c'est un refus. Une liste
        // vide reçue alors que l'ancienne avait des titres est un refus et ne la remplace pas (compte expiré).
        var listeRecue = false
        // Depuis le 07/12/2026 13:31 (sebo1982) : une liste qui s'effondre (moins de 10 % de l'ancienne, ancienne d'au
        // moins 100 titres) est aussi un refus, et ne remplace pas l'ancienne. [raisonRefus] le dit sur la carte du compte.
        var raisonRefus: String? = null
        // Vrai quand la liste est revenue VIDE sans erreur (14/12/2026) : si le compte accepte encore la connexion, ce
        // n'est pas un refus qui compte pour le désactiver (util/EchecsListes.apresVide).
        var reponseVide = false
        val ancienneTaille = existingCachedItems?.size ?: 0
        fun <T> recue(liste: List<T>?): List<T>? {
            val acceptee = be.sebo.besoplayer.util.EchecsListes.listeRecue(liste, isBackgroundUpdate, ancienneTaille)
            if (acceptee == null && liste != null) {
                val raison = be.sebo.besoplayer.util.EchecsListes.raisonListe(liste.size, ancienneTaille)
                raisonRefus = raison
                reponseVide = liste.isEmpty()
                Log.w("PlayerViewModel", "Mise à jour $type de ${account.name} : $raison, ancienne liste gardée")
                be.sebo.besoplayer.util.BoiteNoire.evenement("Mise à jour $type de ${account.name} : $raison, ancienne liste gardée")
            }
            return acceptee
        }

        // Montrés seulement pour une indexation au premier plan ; retirés à la fin quoi qu'il arrive (finally)
        val statusText = "[${account.name}] Indexation ${type.uppercase()}..."
        var travail: Long? = null

        try {
            // S'assurer que le handshake est terminé ou en cours. Depuis le 21/11/2026, la connexion ne lance plus
            // l'indexation en elle-même (loadPlaylistForAccount) : cette attente ne peut plus être la sienne.
            if (account.id == _currentAccount.value?.id) {
                val job = handshakeJob
                if (job != null && job.isActive) {
                    job.join()
                }
            }

            if (!isBackgroundUpdate) {
                travail = travaux.commencer(statusText)
                _screenStatuses.update { it + (targetScreen to statusText) }
            } else {
                Log.d("PlayerViewModel", "Re-téléchargement silencieux en arrière-plan pour ${account.name} $type")
            }

            // Calculs d'une mise à jour de fond sur un fil à basse priorité : le lecteur passe toujours avant
            val calcul = if (isBackgroundUpdate) filDeFond else Dispatchers.Default

            // Télé : une mise à jour de fond se fait HORS des vidéos (util/HorsVideo, 28/11/2026). Le 27/11 à 17:58, celle
            // des séries de Prime a occupé les deux tiers du processeur de la Bravia pendant 4 minutes, avec un ménage de
            // mémoire toutes les 3 s : TF1 est tombée à 4 images par seconde, puis s'est coupée. Elle attend 30 s sans
            // vidéo, et s'arrête si une vidéo démarre en route (le 27/11, la règle n'était regardée qu'au départ : une
            // mise à jour commencée avant la vidéo continuait pendant). La liste de la veille reste affichée en attendant ;
            // une liste n'est remplacée et notée « à jour » qu'une fois prête (ensureActive dans les calculs).
            val miseAJour: suspend () -> Unit = {
                val (effUser, effPass) = getEffectiveCredentials(account)
                val pin = if (_isParentalUnlocked.value) lastEnteredPin else "0000"

                val accountPrefix = "[${account.name}] "

                if (account.getAccountType() == AccountType.XTREAM) {
                    val baseUrl = extractBaseUrl(account.url) ?: ""
                    val user = effUser ?: ""
                    val pass = effPass ?: ""

                    when (type) {
                        "live" -> {
                            val res = xtreamRepository.getLiveStreams(baseUrl, user, pass, "0", garderAncienne = false)
                            val streams = res.getOrNull() ?: xtreamRepository.getLiveStreams(baseUrl, user, pass, null, garderAncienne = false).getOrNull()
                            recue(streams)?.let { sList: List<be.sebo.besoplayer.data.remote.XtreamLiveStream> ->
                                val mapped = withContext(calcul) {
                                    sList.map { s ->
                                        ensureActive() // une vidéo démarre : on s'arrête ici (util/HorsVideo)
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
                                saveMappedItemsToDisk(account.id, "live", mapped, fond = isBackgroundUpdate)
                                updateAccountIndexTime(account, "live"); listeRecue = true
                            }
                        }
                        "vod" -> {
                            val res = xtreamRepository.getVodStreams(baseUrl, user, pass, "0", garderAncienne = false)
                            val streams = res.getOrNull() ?: xtreamRepository.getVodStreams(baseUrl, user, pass, null, garderAncienne = false).getOrNull()
                            recue(streams)?.let { sList: List<be.sebo.besoplayer.data.remote.XtreamVodStream> ->
                                val mapped = withContext(calcul) {
                                    sList.map { s ->
                                        ensureActive() // une vidéo démarre : on s'arrête ici (util/HorsVideo)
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
                                saveMappedItemsToDisk(account.id, "vod", mapped, fond = isBackgroundUpdate)
                                updateAccountIndexTime(account, "vod"); listeRecue = true
                            }
                        }
                        "series" -> {
                            var res = xtreamRepository.getSeries(baseUrl, user, pass, "0", garderAncienne = false)
                            if (res.isFailure || res.getOrNull()?.isEmpty() == true) {
                                res = xtreamRepository.getSeries(baseUrl, user, pass, null, garderAncienne = false)
                            }

                            recue(res.getOrNull())?.let { series: List<be.sebo.besoplayer.data.remote.XtreamSeries> ->
                                val mapped = withContext(calcul) {
                                    series.map { s ->
                                        ensureActive() // une vidéo démarre : on s'arrête ici (util/HorsVideo)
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
                                saveMappedItemsToDisk(account.id, "series", mapped, fond = isBackgroundUpdate)
                                updateAccountIndexTime(account, "series"); listeRecue = true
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
                                categoryName = "Live",
                                garderAncienne = false
                            )
                            recue(res.getOrNull())?.let { list: List<PlaylistItem> ->
                                // Préparation hors du fil principal, comme pour Xtream (27/11/2026)
                                cacheAllLivePerAccount[account.id] = withContext(calcul) {
                                    list.map { it.copy(
                                        id = "stalker_live_${account.id}_${it.id.substringAfterLast("_")}",
                                        title = accountPrefix + it.title,
                                        group = "Live",
                                        accountId = account.id
                                    ) }
                                }.also { saveMappedItemsToDisk(account.id, "live", it, fond = isBackgroundUpdate) }
                                updateAccountIndexTime(account, "live"); listeRecue = true
                            }
                        }
                        "vod", "series" -> {
                            var resStalker = stalkerRepository.getItemsForFolder(account.url, account.macAddress.orEmpty(), type, "cat_0", pin, garderAncienne = false)
                            var isAlreadyMapped = false
                            if (resStalker.isFailure || resStalker.getOrNull()?.isEmpty() == true) {
                                val cats = stalkerRepository.getFolders(account.url, account.macAddress.orEmpty(), type, garderAncienne = false).getOrNull()
                                val allItems = java.util.Collections.synchronizedList(mutableListOf<PlaylistItem>())
                                // Dossiers refusés (07/12/2026) : avant, ils étaient oubliés sans bruit, et une liste à
                                // moitié pouvait remplacer l'ancienne lors d'une mise à jour automatique.
                                val dossiersRefuses = java.util.concurrent.atomic.AtomicInteger(0)
                                // Hors du fil principal (27/11/2026) : chaque dossier est préparé à côté, et withContext
                                // attend la fin de tous, comme coroutineScope avant. allItems est déjà protégée.
                                withContext(Dispatchers.Default) {
                                    cats?.forEach { cat ->
                                        launch {
                                            val catId = cat.id.substringAfter("_cat_").substringBefore(".0")
                                            val resDossier = stalkerRepository.getItemsForFolder(account.url, account.macAddress.orEmpty(), type, catId, pin, garderAncienne = false)
                                            if (resDossier.isFailure) dossiersRefuses.incrementAndGet()
                                            resDossier.getOrNull()?.let { items ->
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
                                val refuses = dossiersRefuses.get()
                                resStalker = if (cats == null || (refuses > 0 && isBackgroundUpdate)) {
                                    // Mise à jour automatique : une liste où manque un dossier ne remplace pas l'ancienne
                                    Result.failure(java.io.IOException(
                                        if (cats == null) "Dossiers du portail illisibles" else "$refuses dossiers refusés sur ${cats.size}"
                                    ))
                                } else {
                                    Result.success(allItems)
                                }
                                isAlreadyMapped = true
                            }
                            recue(resStalker.getOrNull())?.let { list: List<PlaylistItem> ->
                                // Préparation hors du fil principal, comme pour Xtream (27/11/2026)
                                val mapped = if (isAlreadyMapped) list else withContext(calcul) {
                                    list.map {
                                        ensureActive() // une vidéo démarre : on s'arrête ici (util/HorsVideo)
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
                                }
                                if (type == "vod") {
                                    cacheAllVodPerAccount[account.id] = mapped
                                    saveMappedItemsToDisk(account.id, "vod", mapped, fond = isBackgroundUpdate)
                                    updateAccountIndexTime(account, "vod"); listeRecue = true
                                } else {
                                    cacheAllSeriesPerAccount[account.id] = mapped
                                    saveMappedItemsToDisk(account.id, "series", mapped, fond = isBackgroundUpdate)
                                    updateAccountIndexTime(account, "series"); listeRecue = true
                                }
                            }
                        }
                    }
                }

                updateCombinedItems()
                if (!isBackgroundUpdate) {
                    // 10 s, sans bloquer l'indexation (avant : elle attendait ces 10 s, roue d'attente comprise).
                    // Depuis le 14/12/2026 : plus de « Indexation terminée ✅ » sur une liste vide ou refusée (compte
                    // « pure », profil par défaut et listes vides) ; le message dit ce qui a été reçu ou gardé.
                    val titres = when (type) {
                        "live" -> cacheAllLivePerAccount[account.id]?.size
                        "vod" -> cacheAllVodPerAccount[account.id]?.size
                        else -> cacheAllSeriesPerAccount[account.id]?.size
                    } ?: 0
                    val raisonBox = if (account.getAccountType() == AccountType.STALKER)
                        stalkerRepository.raisonBox(account.url, account.macAddress.orEmpty()) else null
                    val fin = when {
                        listeRecue && titres > 0 -> "[${account.name}] Indexation terminée ✅"
                        titres > 0 -> "⚠️ [${account.name}] ${raisonBox ?: (raisonRefus ?: "Aucune liste reçue")} : ancienne liste gardée"
                        else -> "⚠️ " + be.sebo.besoplayer.util.ListesGardees.message(
                            account.name, be.sebo.besoplayer.util.ListesGardees.quoiPourType(type), null, raisonBox
                        )
                    }
                    afficherPendant(
                        targetScreen, fin,
                        if (fin.startsWith("⚠️")) be.sebo.besoplayer.util.ListesGardees.DUREE_MESSAGE_MS
                        else be.sebo.besoplayer.util.MessagesEcrans.DUREE_INDEXATION_MS
                    )
                }
            }

            if (be.sebo.besoplayer.util.GardeFouDirect.tenirHorsVideo(isTvDevice, isBackgroundUpdate)) {
                val nom = "Mise à jour $type de ${account.name}"
                be.sebo.besoplayer.util.HorsVideo.faire(_videoEnCours, noter = { etape ->
                    Log.w("PlayerViewModel", "$nom : $etape")
                    be.sebo.besoplayer.util.BoiteNoire.evenement("$nom : $etape")
                }) {
                    be.sebo.besoplayer.util.BoiteNoire.majListes(+1)
                    try {
                        miseAJour()
                    } finally {
                        be.sebo.besoplayer.util.BoiteNoire.majListes(-1)
                    }
                }
                be.sebo.besoplayer.util.BoiteNoire.evenement("$nom : terminée")
            } else {
                miseAJour()
            }
            // Liste reçue : les refus notés s'effacent. Mise à jour automatique sans liste : refus (util/EchecsListes)
            if (compteParDossiers) {
                if (listeRecue) noterListeRecue(account.id, type)
                else if (isBackgroundUpdate) noterListeRefusee(
                    account, type, raisonRefus ?: "aucune liste reçue",
                    vide = reponseVide && compteAccepteConnexion(account)
                )
            }
            } catch (e: Exception) {
                // Une annulation (compte changé) n'est pas une erreur : avant, « Erreur indexation ❌ » restait pour toujours
                if (MessageErreur.estAnnulation(e)) throw e
                Log.e("PlayerViewModel", "Erreur recherche globale ${account.name} $type", e)
                if (isBackgroundUpdate && compteParDossiers) noterListeRefusee(account, type, MessageErreur.pour(e))
                if (isBackgroundUpdate) {
                    be.sebo.besoplayer.util.BoiteNoire.evenement("Mise à jour $type de ${account.name} : échec (${e.javaClass.simpleName})")
                }
                if (!isBackgroundUpdate) {
                    afficherPendant(targetScreen, "Erreur indexation ${account.name} ❌", be.sebo.besoplayer.util.MessagesEcrans.DUREE_INDEXATION_MS)
                }
            } finally {
                activeIndexingTypes.remove(indexingKey)
                travail?.let { travaux.terminer(it) }
                // Arrêtée avant la fin : « Indexation ... » ne reste pas sur l'écran
                _screenStatuses.update { be.sebo.besoplayer.util.MessagesEcrans.retirerSiInchange(it, targetScreen, statusText) }
            }
    }

    private suspend fun preloadAccountContent(specificAccount: M3UAccount? = null, force: Boolean = false, enrichir: Boolean = true) {
        val account = specificAccount ?: _currentAccount.value ?: return

        if (account.id == _currentAccount.value?.id) {
            handshakeJob?.join()
        }

        // Télé (29/11/2026) : la relecture des listes depuis le disque attend la fin de la vidéo, comme les mises à
        // jour (util/HorsVideo). Le 29/11, à l'ouverture de BesoPlayer suivie d'un épisode, elle a pris un cœur entier
        // et fait perdre des images à la vidéo pendant plusieurs minutes. Une pause compte comme « pas de vidéo ».
        suspend fun horsVideo(type: String) {
            if (isTvDevice && _videoEnCours.value) {
                be.sebo.besoplayer.util.BoiteNoire.evenement("Listes $type de ${account.name} : chargement reporté, vidéo en cours")
                be.sebo.besoplayer.util.HorsVideo.attendreCalme(_videoEnCours)
            }
        }

        // On lance les indexations de manière séquentielle pour économiser la RAM
        // On désactive l'enrichissement TMDB immédiat pour fluidifier le démarrage
        horsVideo("live")
        loadAllItems("live", force = force, specificAccount = account, enrichTmdb = false)
        kotlinx.coroutines.delay(5000)
        horsVideo("vod")
        loadAllItems("vod", force = force, specificAccount = account, enrichTmdb = false)
        kotlinx.coroutines.delay(5000)
        horsVideo("series")
        loadAllItems("series", force = force, specificAccount = account, enrichTmdb = false)

        // Une fois que tout est indexé, on peut lancer l'enrichissement en arrière-plan basse priorité
        if (enrichir) {
            kotlinx.coroutines.delay(15000)
            enrichAllCachedItems()
        }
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

    private fun loadFavorites(profileId: String = activeProfileId.value): List<PlaylistItem> {
        val prefKey = if (profileId == "default") "favorite_items_json" else "favorite_items_json_$profileId"
        val prefs = context.getSharedPreferences("besoplayer_favorites", Context.MODE_PRIVATE)
        val json = prefs.getString(prefKey, null)
            ?: if (profileId != "default") null else prefs.getString("favorite_items_json", null)
            ?: return emptyList()
        return try {
            gson.fromJson(json, object : TypeToken<List<PlaylistItem>>() {}.type)
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun saveFavorites(favs: List<PlaylistItem>, profileId: String = activeProfileId.value) {
        val json = gson.toJson(favs)
        val prefKey = if (profileId == "default") "favorite_items_json" else "favorite_items_json_$profileId"
        context.getSharedPreferences("besoplayer_favorites", Context.MODE_PRIVATE)
            .edit()
            .putString(prefKey, json)
            .apply()
    }

    private fun loadHistory(profileId: String = activeProfileId.value): List<PlaylistItem> {
        val prefKey = if (profileId == "default") "history_items_json" else "history_items_json_$profileId"
        val prefs = context.getSharedPreferences("besoplayer_history", Context.MODE_PRIVATE)
        val json = prefs.getString(prefKey, null)
            ?: if (profileId != "default") null else prefs.getString("history_items_json", null)
            ?: return emptyList()
        return try {
            gson.fromJson(json, object : TypeToken<List<PlaylistItem>>() {}.type)
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun saveHistory(items: List<PlaylistItem>, profileId: String = activeProfileId.value) {
        val json = gson.toJson(items)
        val prefKey = if (profileId == "default") "history_items_json" else "history_items_json_$profileId"
        context.getSharedPreferences("besoplayer_history", Context.MODE_PRIVATE)
            .edit()
            .putString(prefKey, json)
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
            val localTitle = if (isLocalUrl) be.sebo.besoplayer.util.LocalMediaTitle.parse(item.title) else null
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
            // La date s'écrit sur le compte RELU en base, une écriture à la fois. Avant le 25/11/2026, elle partait de
            // la copie reçue par l'indexation : celle des films remettait l'ancienne date des chaînes, et les chaînes
            // des comptes Xtream étaient retéléchargées toutes les 15 min (journal de l'émulateur : Prime et king à
            // 22:07 puis 22:25), chaque fois avec une mise à jour du compte (util/MemoireSections).
            val updated = verrouIndexation.withLock {
                val actuel = accountRepository.getAccountById(account.id) ?: return@launch
                val maj = be.sebo.besoplayer.util.MemoireSections.avecIndexation(actuel, type, System.currentTimeMillis())
                accountRepository.updateAccount(maj)
                maj
            }

            // Mettre à jour _currentAccount si c'est celui qui est actif
            if (_currentAccount.value?.id == updated.id) {
                _currentAccount.value = updated
            }
        }
    }

    fun importM3UFromUri(uri: Uri) {
        viewModelScope.launch {
            _playerState.value = PlayerUIState.Loading("Importation...")
            val travail = travaux.commencer("Importation du fichier local...")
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
                montrerErreur("Erreur import")
            } finally {
                travaux.terminer(travail)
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

    private suspend fun updateEpgSnapshot(portee: be.sebo.besoplayer.util.PorteeGuide = porteeGuide.value) {
        // Appli cachée : rien à afficher, l'ancien instantané reste (recalculé dès le retour, voir la boucle du guide)
        if (portee == be.sebo.besoplayer.util.PorteeGuide.RIEN) return
        val seuleChaineEnCours = portee == be.sebo.besoplayer.util.PorteeGuide.CHAINE_EN_COURS
        val items = withContext(Dispatchers.Default) {
            // Plein écran : la chaîne en cours seule (programme de la barre de lecture, currentChannelEpgPrograms) ;
            // sinon ce qui est potentiellement visible ou dans la playlist active (util/GuideProgrammes, lot 4b2)
            if (seuleChaineEnCours) listOfNotNull(_currentChannel.value)
            else GuideProgrammes.elementsPourInstantane(_isInsideFolder.value, _currentFolderItems.value, _playlist.value)
        }

        if (items.isEmpty()) {
            // Ne pas vider si on a déjà des données, on garde l'ancien snapshot
            return
        }

        val maintenant = System.currentTimeMillis()
        // Une demande par paquet de 900 chaînes, au lieu d'une à deux par chaîne (26/11/2026)
        val duGuide = epgRepository.getCurrentPrograms(items.map { GuideProgrammes.cleCanal(it) }, maintenant)
        val newEpgMap = mutableMapOf<String, be.sebo.besoplayer.data.model.EpgProgram>()
        for (item in items) {
            // Guide d'abord, sinon l'émission envoyée par le serveur Enigma si elle est encore en cours
            (duGuide[GuideProgrammes.cleCanal(item)] ?: NomChaine.enCours(emissionsServeur[item.id], maintenant))?.let { program ->
                newEpgMap[item.id] = program
            }
        }
        // Plein écran : les autres chaînes gardent leur émission, pour que la liste ne revienne pas vide
        _epgMap.value = if (seuleChaineEnCours) {
            be.sebo.besoplayer.util.RythmeGuide.remplacer(_epgMap.value, items.mapTo(HashSet()) { it.id }, newEpgMap)
        } else {
            newEpgMap
        }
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
        
        // Choix des chaînes du guide : calcul sorti dans util/GuideProgrammes (16/11/2026, lot 4b2).
        val baseItems = GuideProgrammes.elementsDeBase(_isInsideFolder.value, _currentFolderItems.value, _currentFolderTitle.value, _playlist.value)
        val itemsToCheck = GuideProgrammes.elementsAVerifier(baseItems, _allLiveItems.value, currentAccId, _currentChannel.value)

        if (itemsToCheck.isEmpty()) {
            if (_upcomingEpg.value.isEmpty()) {
                _upcomingEpg.value = emptyMap()
            }
            return
        }

        val weekStart = GuideProgrammes.debutFenetre(System.currentTimeMillis())

        // Récupération groupée pour performance maximale
        val channelIds = itemsToCheck.map { GuideProgrammes.cleCanal(it) }
        val epgData = withContext(Dispatchers.IO) {
            epgRepository.getProgramsForMultipleChannels(channelIds, weekStart)
        }

        val newUpcomingMap = mutableMapOf<PlaylistItem, List<be.sebo.besoplayer.data.model.EpgProgram>>()
        for (item in itemsToCheck) {
            // Rien dans le guide : l'émission envoyée par le serveur Enigma, s'il y en a une (23/11/2026)
            newUpcomingMap[item] = GuideProgrammes.programmesPour(item, epgData)
                .ifEmpty { listOfNotNull(emissionsServeur[item.id]) }
        }

        if (newUpcomingMap.isNotEmpty()) {
            _upcomingEpg.value = newUpcomingMap
        }
    }

    private fun normalizeNameForEpg(name: String): String = TitresMedia.normalizeNameForEpg(name)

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
        oublierEnvoiTele()
    }

    fun dismissCastingOverlay() {
        _isCasting.value = false
        oublierEnvoiTele()
    }

    /**
     * Téléphone : met l'écran d'envoi à jour d'après la dernière réponse de la télé, ou le ferme si elle ne lit
     * plus rien. Avant (22/11/2026), il montrait toujours la vidéo du téléphone, même quand la télé était passée
     * sur TF1, et restait ouvert quand elle avait tout arrêté.
     */
    private fun suivreEcranEnvoi() {
        val envoye = envoiTele ?: return
        if (!_isCasting.value) { oublierEnvoiTele(); return }
        val etat = _tvPlaybackState.value
        val reponse = etat?.let {
            be.sebo.besoplayer.util.EcranEnvoi.Reponse(
                element = it.item?.id,
                titre = it.item?.let { element -> getFormattedTitleForItem(element) } ?: it.title?.takeIf { t -> t.isNotBlank() },
                recueA = etatTeleRecuA
            )
        }
        revoirEnvoiJob?.cancel()
        revoirEnvoiJob = null
        val maintenant = android.os.SystemClock.elapsedRealtime()
        when (val d = be.sebo.besoplayer.util.EcranEnvoi.decider(envoye.id, getFormattedTitleForItem(envoye), envoiTeleA, reponse, maintenant)) {
            is be.sebo.besoplayer.util.EcranEnvoi.Decision.Montrer -> {
                _titreEnvoi.value = d.titre
                d.revoirDansMs?.let { attente ->
                    revoirEnvoiJob = viewModelScope.launch {
                        kotlinx.coroutines.delay(attente)
                        suivreEcranEnvoi()
                    }
                }
            }
            be.sebo.besoplayer.util.EcranEnvoi.Decision.Fermer -> {
                Log.w("BesoLink", "La télé ne lit plus rien : écran d'envoi fermé")
                _isCasting.value = false
                oublierEnvoiTele()
                viewModelScope.launch { _statusMessage.emit("📺 La télé ne lit plus rien") }
            }
        }
    }

    private fun oublierEnvoiTele() {
        envoiTele = null
        envoiTeleCible = null
        revoirEnvoiJob?.cancel()
        revoirEnvoiJob = null
        _titreEnvoi.value = null
    }

    /**
     * Téléphone : une question à la télé quand l'écran d'envoi réapparaît (retour dans l'appli, écran rallumé),
     * pour qu'il montre tout de suite ce qu'elle lit. Le service de l'écran verrouillé ne la questionne qu'une fois
     * par minute. Inutile juste après l'envoi : la télé prévient d'elle-même quand elle démarre la vidéo.
     */
    fun demanderEtatTele() {
        if (envoiTele == null) return
        if (android.os.SystemClock.elapsedRealtime() - envoiTeleA < be.sebo.besoplayer.util.EcranEnvoi.DEMARRAGE_TELE_MS) return
        val cible = envoiTeleCible
        viewModelScope.launch {
            if (cible != null && cible.host != null) {
                besoLink.sendGetStateCommand(cible)
            } else {
                val ip = settingsDataStore.lastTvIp.first()
                val port = settingsDataStore.lastTvPort.first() ?: 8080
                if (!ip.isNullOrBlank()) besoLink.sendGetStateCommandToHost(ip, port)
            }
        }
    }

    fun startDiscovery() {
        besoLink.startDiscovery()
    }

    fun stopDiscovery() {
        besoLink.stopDiscovery()
    }

    fun saveLastTvInfo(ip: String, port: Int, name: String = "TV") {
        viewModelScope.launch(Dispatchers.IO) {
            val mac = be.sebo.besoplayer.util.DeviceUtils.getMacAddressFromIp(ip)
            settingsDataStore.saveLastTv(ip, port, name, mac)
            updateWidgetBroadcast()
        }
    }

    fun updateWidgetBroadcast() {
        try {
            val widgetIntent = Intent(android.appwidget.AppWidgetManager.ACTION_APPWIDGET_UPDATE).apply {
                val component = android.content.ComponentName(context, be.sebo.besoplayer.widget.RemoteWidgetProvider::class.java)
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
            // Saison de l'épisode, pour que la télé enchaîne : avant le 24/11/2026, elle ne contenait que l'épisode
            // envoyé (Xtream, Stalker, M3U), et la télé s'arrêtait à la fin sans passer au suivant
            val sameSeasonQueue = if (isEpisode(item) || isSeriesItem(item)) {
                getSameSeasonEpisodes(item)
            } else null
            sameSeasonQueue?.let { Log.w("BesoLink", "Envoi à la télé avec ${it.size} épisode(s) dans la file") }

            // Heure notée AVANT l'envoi : toute réponse de la télé arrivée ensuite parle de la nouvelle lecture
            envoiTele = item
            envoiTeleCible = tv
            envoiTeleA = android.os.SystemClock.elapsedRealtime()
            besoLink.sendPlayCommand(tv, item, position = currentPos, queue = sameSeasonQueue)
            // On peut aussi arrêter le player local ici
            player.stop()
            _isCasting.value = true
            suivreEcranEnvoi()
        }
    }

    fun pullFromTv(targetTv: android.net.nsd.NsdServiceInfo? = null) {
        // Après un envoi, seule une réponse de la télé arrivée depuis compte ; sinon, la vidéo envoyée
        val envoye = envoiTele
        val state = _tvPlaybackState.value?.takeIf { envoye == null || etatTeleRecuA > envoiTeleA }
        val item = state?.item ?: envoye ?: _currentChannel.value ?: return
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
            oublierEnvoiTele()
            castContext?.sessionManager?.endCurrentSession(true)

            // Réinitialiser le StateFlow d'état distant local
            _tvPlaybackState.value = null

            // Si on était dans la télécommande, on revient à l'écran principal pour afficher le lecteur
            if (_currentScreen.value == Screen.REMOTE_CONTROL) {
                _currentScreen.value = Screen.HOME
            }

            // Laisser la TV libérer le flux avant de le rouvrir ici : beaucoup de fournisseurs IPTV
            // n'acceptent qu'une connexion à la fois, et le refus déclenchait l'arrêt automatique
            kotlinx.coroutines.delay(1500)

            // On lance la lecture locale à la position reçue de la TV (film, épisode, replay) ; un direct repart au direct
            val pos = state?.position ?: 0L
            if (PositionDepart.garderPosition(item)) {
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
            } catch (e: be.sebo.besoplayer.service.BesoLinkManager.EchecEnvoi) {
                // Pas appairé, appli fermée sur la TV, ancienne version : la raison exacte (24/11/2026)
                _statusMessage.emit("❌ ${e.message}")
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
                    e is be.sebo.besoplayer.service.BesoLinkManager.EchecEnvoi -> "❌ ${e.message}"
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

    /** Retour sur la fenêtre « passer l'intro » de la télé : masquée pour cette vidéo (24/11/2026). */
    fun masquerPasserIntro() {
        introMasqueePour = _currentChannel.value?.id
        _showSkipIntro.value = false
    }

    /** Retour sur la fenêtre « épisode suivant » de la télé : masquée pour cette vidéo (24/11/2026). */
    fun masquerEpisodeSuivant() {
        suivantMasquePour = _currentChannel.value?.id
        _showNextEpisodeSuggestion.value = null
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

    fun setShowCrashReportOnStartup(enabled: Boolean) {
        viewModelScope.launch {
            settingsDataStore.setShowCrashReportOnStartup(enabled)
        }
    }

    fun setRelanceReveilTele(enabled: Boolean) {
        viewModelScope.launch {
            settingsDataStore.setRelanceReveilTele(enabled)
        }
    }

    fun setPaysageVideo(enabled: Boolean) {
        viewModelScope.launch {
            settingsDataStore.setPaysageVideo(enabled)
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

    /** Ce qui identifie la lecture en cours pour la télécommande : la chaîne ou la vidéo. */
    private fun elementTelecommande(): String? = _currentChannel.value?.id ?: player.currentMediaItem?.mediaId

    /**
     * Télé : envoie l'état de lecture au téléphone (poussé sur changement, ou en réponse à sa question) et le note,
     * pour ne pas le repousser tant qu'il ne change pas.
     */
    private fun envoyerEtatTelecommande() {
        val localMac = macLocaleTele ?: be.sebo.besoplayer.util.DeviceUtils.getLocalMacAddress().also { macLocaleTele = it }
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
        val position = player.currentPosition
        val enLecture = player.isPlaying
        besoLink.sendPlaybackState(
            position = position,
            duration = player.duration,
            isPlaying = enLecture,
            title = currentTitle,
            item = cleanItem,
            mac = localMac
        )
        decisionEnvoiEtat.noter(player.playbackState, enLecture, elementTelecommande(), position, android.os.SystemClock.elapsedRealtime())
    }

    private fun handleBesoLinkCommand(command: be.sebo.besoplayer.service.BesoLinkManager.BesoLinkCommand) {
        viewModelScope.launch {
            when (command) {
                is be.sebo.besoplayer.service.BesoLinkManager.BesoLinkCommand.Play -> {
                    // La file passe AVANT le message : emit attend ses lecteurs, et l'autre chemin du même ordre
                    // (PlaybackService -> MainActivity) ne la transporte pas. Elle contient toujours l'épisode lancé :
                    // sinon startPlayback la remplaçait par un seul épisode (24/11/2026, util/FileSaison).
                    if (!command.queue.isNullOrEmpty()) {
                        val file = FileSaison.fileRecue(command.item, command.queue)
                        _playbackPlaylist.value = file
                        Log.w("BesoLink", "File reçue du téléphone : ${command.queue.size} élément(s), ${file.size} gardé(s)")
                    }
                    _statusMessage.emit("🔗 Lecture reçue via BesoLink : ${command.item.title}")
                    lireDepuisBesoLink(command.item, command.position)
                }
                is be.sebo.besoplayer.service.BesoLinkManager.BesoLinkCommand.Backup -> {
                    // Confirmée à l'écran (MainActivity, SauvegardeRecue) : jamais importée d'office
                    _pendingBackupFrom.value = command.de
                    _pendingBackupData.value = command.data
                }
                is be.sebo.besoplayer.service.BesoLinkManager.BesoLinkCommand.Remote -> {
                    // Handled by MainActivity for key injection
                }
                is be.sebo.besoplayer.service.BesoLinkManager.BesoLinkCommand.Seek -> {
                    player.seekTo(command.position)
                }
                is be.sebo.besoplayer.service.BesoLinkManager.BesoLinkCommand.State -> {
                    _tvPlaybackState.value = command
                    if (!be.sebo.besoplayer.util.DeviceUtils.isTv(context)) {
                        // Écran « Lecture sur votre TV » : il suit ce que la télé vient de dire (22/11/2026)
                        etatTeleRecuA = android.os.SystemClock.elapsedRealtime()
                        suivreEcranEnvoi()
                        val titleToSave = command.title ?: command.item?.title
                        viewModelScope.launch {
                            settingsDataStore.savePlaybackState(
                                title = titleToSave,
                                position = command.position,
                                duration = command.duration
                            )
                        }
                        be.sebo.besoplayer.widget.RemoteWidgetProvider.updateWidgetsNow(
                            context = context,
                            title = titleToSave,
                            positionMs = command.position,
                            durationMs = command.duration,
                            isPlaying = command.isPlaying
                        )
                    }
                }
                is be.sebo.besoplayer.service.BesoLinkManager.BesoLinkCommand.GetState -> {
                    if (be.sebo.besoplayer.util.DeviceUtils.isTv(context)) {
                        try {
                            // Réponse à la question du téléphone (toutes les 15 s à 1 min) : toujours envoyée
                            envoyerEtatTelecommande()
                        } catch (e: Exception) {
                            android.util.Log.e("BesoLink", "Error sending state on GetState", e)
                        }
                    }
                }
                is be.sebo.besoplayer.service.BesoLinkManager.BesoLinkCommand.Text -> {
                    // Handled by MainActivity
                }
                is be.sebo.besoplayer.service.BesoLinkManager.BesoLinkCommand.KeyboardState -> {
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

    // Rattrapage : l'adresse est construite par util/Rattrapage (sortie d'ici le 16/11/2026, lot 4b2).
    // Ici, on réunit seulement le compte, les identifiants et, pour Xtream, le fuseau horaire du serveur.
    private suspend fun getCatchupUrl(item: PlaylistItem, program: be.sebo.besoplayer.data.model.EpgProgram): String? {
        val account = getAccountForItem(item) ?: _currentAccount.value ?: return null
        val (effUser, effPass) = getEffectiveCredentials(account)
        val username = effUser ?: ""
        val password = effPass ?: ""
        val fournisseur = when (account.getAccountType()) {
            AccountType.STALKER -> Rattrapage.Fournisseur.STALKER
            AccountType.XTREAM -> Rattrapage.Fournisseur.XTREAM
            AccountType.ENIGMA -> Rattrapage.Fournisseur.ENIGMA
            else -> Rattrapage.Fournisseur.M3U
        }
        val fuseauServeur = if (fournisseur == Rattrapage.Fournisseur.XTREAM) {
            fuseauServeurXtream(account.url, username, password)
        } else {
            null
        }
        // Xtream : le replay se cale sur l'émission telle que le serveur la connaît (lot 4b3).
        val calage = if (fournisseur == Rattrapage.Fournisseur.XTREAM) {
            emissionServeurXtream(account.url, username, password, item.url, program.startTime, program.endTime)
        } else {
            null
        }
        return Rattrapage.adresse(
            Rattrapage.Demande(
                urlChaine = item.url,
                mode = item.catchup,
                modele = item.catchupSource,
                fournisseur = fournisseur,
                urlCompte = account.url,
                utilisateur = username,
                motDePasse = password,
                debutMs = calage?.let { it.debutSec * 1000 } ?: program.startTime,
                finMs = calage?.let { it.finSec * 1000 } ?: program.endTime,
                maintenantMs = System.currentTimeMillis(),
                fuseauServeur = calage?.let { Rattrapage.fuseauDuServeur(null, it.debutLocal, it.debutSec) } ?: fuseauServeur
            )
        )
    }

    // Fuseau horaire annoncé par chaque serveur Xtream, lu une fois par serveur à la première demande de replay.
    private val fuseauxServeursXtream = java.util.concurrent.ConcurrentHashMap<String, java.util.TimeZone>()

    // Émission du serveur Xtream qui correspond à celle choisie (lot 4b3, 17/11/2026) : le guide affiché vient
    // souvent d'une autre source (xmltvfr.fr), dont les heures peuvent différer de celles du serveur qui enregistre.
    private suspend fun emissionServeurXtream(urlCompte: String?, username: String, password: String, urlChaine: String, debutMs: Long, finMs: Long): Rattrapage.EmissionServeur? {
        val base = Rattrapage.adresseDeBase(urlCompte) ?: return null
        val id = Rattrapage.identifiantFlux(urlChaine).takeIf { it != "0" } ?: return null
        val emissions = try {
            xtreamRepository.getEmissionsChaine(base, username, password, id)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
        return Rattrapage.emissionCorrespondante(emissions, debutMs, finMs)
    }

    private suspend fun fuseauServeurXtream(urlCompte: String?, username: String, password: String): java.util.TimeZone? {
        val base = Rattrapage.adresseDeBase(urlCompte) ?: return null
        fuseauxServeursXtream[base]?.let { return it }
        val info = try {
            withContext(Dispatchers.IO) { xtreamRepository.authenticate(base, username, password).getOrNull()?.server_info }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        if (info == null) return null
        val horodatage = when (val v = info.timestamp_now) {
            is Number -> v.toLong()
            is String -> v.trim().toLongOrNull()
            else -> null
        }
        val fuseau = Rattrapage.fuseauDuServeur(info.timezone, info.time_now, horodatage) ?: return null
        fuseauxServeursXtream[base] = fuseau
        return fuseau
    }

    private fun extractQueryParam(url: String, param: String): String? {
        return try {
            val uri = android.net.Uri.parse(url)
            uri.getQueryParameter(param)
        } catch (e: Exception) { null }
    }

    fun clearMemoryCaches() {
        // Ce qui est À L'ÉCRAN reste : la liste des catégories (_playlist), les éléments de la catégorie ouverte
        // (_currentFolderItems) et la mémoire des sections. Avant le 25/11/2026, ils étaient vidés ici alors que la
        // catégorie restait « ouverte » : en revenant dans l'appli, son titre s'affichait au-dessus d'une liste vide
        // (sebo1982 : « je dois revenir en arrière et recliquer dessus »). Ils pèsent peu ; les index complets des
        // comptes, eux, se relisent sur le disque (util/MemoireSections).
        cacheLive.clear()
        cacheFolders.clear()
        cacheFolderContent.clear()
        tmdbFilmsEnigma.clear()
        seriesEnigmaLues.clear()
        _mediaDetailCache.clear()
        cacheAllLivePerAccount.clear()
        cacheAllVodPerAccount.clear()
        cacheAllSeriesPerAccount.clear()
        _allLiveItems.value = emptyList()
        _allVodItems.value = emptyList()
        _allSeriesItems.value = emptyList()
        System.gc() // Suggérer au système de libérer la mémoire
        // En avertissement : la version finale retire les journaux d'information (diagnostic)
        Log.w("PlayerViewModel", "Mémoire libérée à la demande d'Android (liste affichée gardée)")
    }

    override fun onCleared() {
        super.onCleared()
        be.sebo.besoplayer.util.ReserveDisqueTele.liberer()
        miseAJour.rendreLaMain(this)
        clearMemoryCaches()
        castContext?.sessionManager?.removeSessionManagerListener(sessionManagerListener, CastSession::class.java)
        try {
            context.unregisterReceiver(downloadReceiver)
        } catch (e: Exception) {}
        if (isTvDevice) {
            try {
                context.unregisterReceiver(ecouteEcranTele)
            } catch (e: Exception) {}
        }
    }

    /** La consigne n° [numero] est appliquée (ou abandonnée) : on l'efface, sauf si une plus récente l'a remplacée. */
    fun consigneCurseurFaite(numero: Long) {
        if (_consigneCurseur.value?.numero == numero) _consigneCurseur.value = null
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
    val isSeasonsLoading: Boolean = false,
    // Visages du casting (10/12/2026, util/RechercheActeur) : ceux de TheMovieDB (numéro, photo, rôle), sinon les noms
    // donnés par le serveur. [visagesCherches] : TheMovieDB a déjà été interrogé pour cette fiche.
    val visages: List<be.sebo.besoplayer.util.RechercheActeur.Visage> = emptyList(),
    val visagesCherches: Boolean = false
)

data class PlayerAppInfo(
    val name: String,
    val packageName: String,
    val icon: android.graphics.drawable.Drawable? = null
)

val LocalPlayerViewModel = androidx.compose.runtime.staticCompositionLocalOf<PlayerViewModel?> { null }

/**
 * Fil unique à basse priorité pour les mises à jour de listes faites en fond (27/11/2026) : préparation des listes,
 * rapprochement avec TheMovieDB, enregistrement et index de recherche. Android le fait passer après le lecteur et
 * l'écran ; avant, ces calculs prenaient deux fils de calcul ordinaires et jusqu'aux deux tiers de la Bravia.
 * Un seul pour toute l'appli, même si l'écran est recréé.
 */
private val filDeFond: kotlinx.coroutines.CoroutineDispatcher by lazy {
    java.util.concurrent.Executors.newSingleThreadExecutor { tache ->
        Thread({
            try {
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
            } catch (_: Throwable) {
                // Tests sur ordinateur : pas de priorité Android, le fil reste ordinaire
            }
            tache.run()
        }, "BesoPlayer-fond").apply { isDaemon = true }
    }.asCoroutineDispatcher()
}
