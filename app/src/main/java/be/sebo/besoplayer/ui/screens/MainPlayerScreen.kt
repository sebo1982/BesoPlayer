package be.sebo.besoplayer.ui.screens

import androidx.activity.compose.BackHandler
import android.view.WindowManager
import androidx.compose.animation.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.Player
import androidx.media3.ui.PlayerView
import be.sebo.besoplayer.data.model.PlaylistItem
import be.sebo.besoplayer.viewmodel.MenuPosition
import be.sebo.besoplayer.ui.components.NavigationMenu
import be.sebo.besoplayer.ui.components.MediaDetailOverlay
import be.sebo.besoplayer.ui.AccountMenuScreen
import be.sebo.besoplayer.viewmodel.PlayerViewModel
import be.sebo.besoplayer.viewmodel.PlayerUIState
import be.sebo.besoplayer.viewmodel.Screen
import android.app.Activity
import android.media.AudioManager
import android.util.Log
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.clip
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.focusable
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.media3.common.C
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.DpSize
import be.sebo.besoplayer.ui.components.titreDefilant
import be.sebo.besoplayer.ui.components.RepereZoom
import be.sebo.besoplayer.ui.components.agrandiPar
import be.sebo.besoplayer.ui.components.pincementVideo
import be.sebo.besoplayer.ui.components.sousTitresAuZoom
import be.sebo.besoplayer.util.ZoomVideo
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback


// ========== ANTI-LOOP LOGGING UTILITY ==========
private val logTimestamps = mutableMapOf<String, Long>()
private const val MIN_LOG_INTERVAL_MS = 3000L // 3 seconds minimum between identical logs

/**
 * Logs a message only if enough time has passed since the last identical log.
 * Prevents log spam and infinite loops caused by logging in Composables.
 */
private fun logThrottled(tag: String, message: String) {
    val key = "$tag:$message"
    val now = System.currentTimeMillis()
    val lastLog = logTimestamps[key] ?: 0L
    if (now - lastLog > MIN_LOG_INTERVAL_MS) {
        Log.d(tag, message)
        logTimestamps[key] = now
    }
}

/**
 * Logs state changes only when the value actually changes.
 * Use this for frequently updating states (progress, position, etc.)
 */
@Composable
private fun <T> rememberLoggedState(
    key: String,
    value: T,
    logCondition: (T) -> Boolean = { true }
): T {
    var lastLoggedValue by remember { mutableStateOf<T?>(null) }
    LaunchedEffect(value) {
        if (value != lastLoggedValue && logCondition(value)) {
            logThrottled("PlayerState", "$key = $value")
            lastLoggedValue = value
        }
    }
    return value
}

// ==================================================

@androidx.media3.common.util.UnstableApi
@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun MainPlayerScreen(viewModel: PlayerViewModel = androidx.lifecycle.viewmodel.compose.viewModel()) {
    val context = LocalContext.current
    // Position de chaque liste (et ses groupes ouverts), gardée pendant que la vidéo occupe l'écran : la liste quitte
    // l'écran pendant la lecture et revenait en haut, groupes repliés (sebo1982, 25/11/2026). Une mémoire par section
    // et par catégorie : entrer dans une catégorie part du haut, en ressortir retrouve l'endroit d'où l'on venait.
    val etatsDesListes = androidx.compose.runtime.saveable.rememberSaveableStateHolder()

    val allAccounts by viewModel.allAccounts.collectAsStateWithLifecycle(emptyList())
    val currentAccount by viewModel.currentAccount.collectAsStateWithLifecycle()
    val currentScreen by viewModel.currentScreen.collectAsStateWithLifecycle()
    val currentChannel by viewModel.currentChannel.collectAsStateWithLifecycle()
    val channels by viewModel.filteredPlaylist.collectAsStateWithLifecycle()
    val playerState by viewModel.playerState.collectAsStateWithLifecycle()
    val isMenuVisible by viewModel.isMenuVisible.collectAsStateWithLifecycle()
    val isMenuContentVisible by viewModel.isMenuContentVisible.collectAsStateWithLifecycle()
    val isImeActive by viewModel.isImeActive.collectAsStateWithLifecycle()
    val favorites by viewModel.favorites.collectAsStateWithLifecycle()
    val epgMap by viewModel.epgMap.collectAsStateWithLifecycle()
    // Émission en cours de la chaîne qui joue, pour la barre de lecture (01/12/2026, util/ProgrammeEnCours)
    val programmeEnCours by viewModel.programmeEnCours.collectAsStateWithLifecycle()
    val upcomingEpg by viewModel.upcomingEpg.collectAsStateWithLifecycle()
    val screenStatuses by viewModel.screenStatuses.collectAsStateWithLifecycle()
    val pendingLockedItem by viewModel.pendingLockedItem.collectAsStateWithLifecycle()
    val resumeRequest by viewModel.resumeRequest.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val isInsideFolder by viewModel.isInsideFolder.collectAsStateWithLifecycle()
    val currentFolderTitle by viewModel.currentFolderTitle.collectAsStateWithLifecycle()
    val sleepTimerRemaining by viewModel.sleepTimerRemaining.collectAsStateWithLifecycle()
    val isForceDimmed by viewModel.isForceDimmed.collectAsStateWithLifecycle()
    val indexingStatuses by viewModel.indexingStatuses.collectAsStateWithLifecycle()
    val isWorkInProgress by viewModel.isWorkInProgress.collectAsStateWithLifecycle()
    val workMessage by viewModel.workMessage.collectAsStateWithLifecycle()
    val isCasting by viewModel.isCasting.collectAsStateWithLifecycle()
    val isAndroidTvConnected by viewModel.isAndroidTvConnected.collectAsStateWithLifecycle()
    val isInPip by viewModel.isInPipMode.collectAsStateWithLifecycle()
    val aspectRatioMode by viewModel.aspectRatioMode.collectAsStateWithLifecycle()
    val isDetailsExpanded by viewModel.isDetailsExpanded.collectAsStateWithLifecycle()
    val isGlobalSearchOpen by viewModel.isGlobalSearchOpen.collectAsStateWithLifecycle()
    val selectedMediaDetail by viewModel.selectedMediaDetail.collectAsStateWithLifecycle()
    // Page d'un acteur (10/12/2026, util/RechercheActeur) : par-dessus tout ; cachée sous une fiche ouverte depuis elle
    val pageActeur by viewModel.pageActeur.collectAsStateWithLifecycle()
    val pageActeurMasquee by viewModel.pageActeurMasquee.collectAsStateWithLifecycle()
    val retourActeur by viewModel.retourActeur.collectAsStateWithLifecycle()
    val acteurVisible = pageActeur != null && (!pageActeurMasquee || selectedMediaDetail == null)
    val detailPlaylist by viewModel.detailPlaylist.collectAsStateWithLifecycle()
    val detailCurrentIndex by viewModel.detailCurrentIndex.collectAsStateWithLifecycle()
    val playbackProgressMap by viewModel.playbackProgressMap.collectAsStateWithLifecycle()
    val seriesProgressMap by viewModel.seriesProgressMap.collectAsStateWithLifecycle()
    // Rappels d'émissions (08/12/2026, util/RappelsEmissions) : la carte en bas à droite et la fenêtre du choix de la chaîne
    val rappelAffiche by viewModel.rappelAffiche.collectAsStateWithLifecycle()
    val choixRappel by viewModel.choixRappel.collectAsStateWithLifecycle()

    val discoveredTvs by viewModel.discoveredTvs.collectAsStateWithLifecycle()
    var showBesoLinkDialog by remember { mutableStateOf(false) }

    val activeProfile by viewModel.activeProfile.collectAsStateWithLifecycle()
    val userProfiles by viewModel.userProfiles.collectAsStateWithLifecycle()
    val activeProfileId by viewModel.activeProfileId.collectAsStateWithLifecycle()
    val askProfileOnStartup by viewModel.askProfileOnStartup.collectAsStateWithLifecycle()
    var showProfileSelectionOverlay by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (askProfileOnStartup) {
            showProfileSelectionOverlay = true
        }
    }


    // ========== LOGGING KEY STATE CHANGES (throttled) ==========
    LaunchedEffect(playerState) {
        val stateName = when (playerState) {
            is PlayerUIState.Loading -> "Loading"
            is PlayerUIState.Playing -> "Playing"
            is PlayerUIState.Error -> "Error: ${(playerState as PlayerUIState.Error).message}"
            else -> "Other"
        }
        logThrottled("MainPlayer", "PlayerState: $stateName")
    }

    LaunchedEffect(currentChannel) {
        currentChannel?.let {
            logThrottled("MainPlayer", "Current channel: ${it.title}")
        }
    }

    LaunchedEffect(currentScreen) {
        logThrottled("MainPlayer", "Screen changed to: $currentScreen")
    }
    // =============================================================

    val playbackFocusRequester = remember { androidx.compose.ui.focus.FocusRequester() }

    val filePickerLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.GetContent()
    ) { uri: android.net.Uri? ->
        uri?.let { viewModel.importRadiosFromM3uUri(it) }
    }

    var showInfoOverlay by remember { mutableStateOf(true) }
    var showExitDialog by remember { mutableStateOf(false) }
    var showAddRadioDialog by remember { mutableStateOf(false) }
    var radioToEdit by remember { mutableStateOf<PlaylistItem?>(null) }
    var groupToDelete by remember { mutableStateOf<String?>(null) }
    var itemToDownload by remember { mutableStateOf<PlaylistItem?>(null) }
    var itemWithOptions by remember { mutableStateOf<Pair<PlaylistItem, Boolean>?>(null) }

    var lastInteraction by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val resetTimer = { lastInteraction = System.currentTimeMillis() }

    LaunchedEffect(lastInteraction, isMenuVisible, isMenuContentVisible, currentScreen, playerState, currentChannel, isImeActive) {
        if (isMenuVisible && !isMenuContentVisible && currentChannel != null && playerState is PlayerUIState.Playing 
            && currentScreen != Screen.ACCOUNTS && currentScreen != Screen.SETTINGS && !isImeActive) {
            try { playbackFocusRequester.requestFocus() } catch (e: Exception) {
                logThrottled("MainPlayer", "Focus request failed: ${e.message}")
            }

            // 10 s sans geste (sebo1982, 05/12/2026 : « réduire la visibilité à 10 sec au lieu de 15 sec »)
            val delayTime = be.sebo.besoplayer.util.BarreLecture.DELAI_MASQUAGE_MS

            kotlinx.coroutines.delay(delayTime)

            // Double-check conditions before hiding (they may have changed during delay)
            if (isMenuVisible && !isMenuContentVisible && currentScreen != Screen.ACCOUNTS && currentScreen != Screen.SETTINGS && !isImeActive && System.currentTimeMillis() - lastInteraction >= delayTime) {
                logThrottled("MainPlayer", "Auto-hiding menu after ${delayTime}ms inactivity")
                viewModel.hideMenu()
            }
        }
    }

    val audioManager = remember { context.getSystemService(android.content.Context.AUDIO_SERVICE) as AudioManager }
    var currentVolume by remember { mutableIntStateOf(audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)) }
    val maxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
    var brightness by remember { mutableFloatStateOf(-1f) }

    var showVolumeGesture by remember { mutableStateOf(false) }
    var showBrightnessGesture by remember { mutableStateOf(false) }
    var gestureVolumeValue by remember { mutableFloatStateOf(0f) }
    var gestureBrightnessValue by remember { mutableFloatStateOf(0f) }
    // Volume et luminosité au début d'un glissement : remis si le glissement est annulé (un 2e doigt posé en fait un
    // pincement, util/ZoomVideo)
    var volumeAvantGeste by remember { mutableIntStateOf(0) }
    var luminositeAvantGeste by remember { mutableFloatStateOf(-1f) }

    val updateBrightness = { newValue: Float ->
        brightness = newValue
        val activity = context as? Activity
        val lp = activity?.window?.attributes
        lp?.screenBrightness = newValue.coerceIn(0.01f, 1f)
        activity?.window?.attributes = lp
    }

    val exoPlayer = viewModel.player
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    val isLandscape = configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE

    // ── Listes discrètes par-dessus une vidéo (sebo1982, 05/12/2026 : « le menu des chaînes est opaque (noir) et
    // ne disparaît pas au bout de 10 sec », « peux tu le rendre aussi discret ») : util/ListeSurVideo ──────────────
    val estTele = remember { be.sebo.besoplayer.util.DeviceUtils.isTv(context) }
    val videoSurLeTelephone = be.sebo.besoplayer.util.ListeSurVideo.videoSurLeTelephone(
        chaineLancee = currentChannel != null,
        radio = currentChannel?.id?.startsWith("radio_") == true || currentChannel?.isRadio == true,
        chromecast = isCasting
    )
    val listeDiscrete = be.sebo.besoplayer.util.ListeSurVideo.discrete(estTele, currentScreen, videoSurLeTelephone)

    // ── Paysage pendant les vidéos (sebo1982, 11/12/2026 14:34 : dès le début de la vidéo, listes discrètes en paysage
    // par-dessus, réglage allumé par défaut) : util/PaysageVideo. Même rotation automatique coupée ; l'écran n'est
    // pas recréé au basculement (configChanges du manifeste), la vidéo continue. ──────────────────────────────────────
    val paysageVideo by viewModel.paysageVideo.collectAsStateWithLifecycle()
    val orientationVoulue = be.sebo.besoplayer.util.PaysageVideo.decider(
        reglage = paysageVideo,
        estTele = estTele,
        video = videoSurLeTelephone,
        ecran = currentScreen,
        imageDansImage = isInPip
    )
    LaunchedEffect(orientationVoulue) {
        val activite = context as? Activity ?: return@LaunchedEffect
        val voulue = when (orientationVoulue) {
            be.sebo.besoplayer.util.PaysageVideo.Orientation.PAYSAGE ->
                android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            be.sebo.besoplayer.util.PaysageVideo.Orientation.LIBRE ->
                android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            be.sebo.besoplayer.util.PaysageVideo.Orientation.INCHANGEE -> return@LaunchedEffect
        }
        if (activite.requestedOrientation != voulue) {
            activite.requestedOrientation = voulue
            Log.w("PaysageVideo", "Orientation : $orientationVoulue (écran $currentScreen)")
        }
    }
    // L'écran du téléphone s'en va (passage en mode télé) : l'orientation redevient celle du téléphone
    DisposableEffect(Unit) {
        onDispose {
            (context as? Activity)?.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    // ── Zoom au pincement (sebo1982, 15/12/2026 14:06 : « quand on est en mode mobile, lorsqu'on regarde une vidéo,
    // pourrait-on pincer l'écran pour zoomer ou dézoomer l'image ? » ; 14:21 « oui vas-y » : 100 à 400 %, cran à
    // l'écran rempli, repère « Zoom 150 % », retour à 100 % à chaque nouvelle chaîne ou vidéo, rien de changé à
    // 1 doigt) : util/ZoomVideo, ui/components/PincementVideo. Vidéo sur le téléphone seulement, hors image dans
    // l'image. Les états sont lus par le geste et à la mise en page, jamais ici : pincer ne recompose pas cet écran. ──
    val zoomVideo = remember { mutableStateOf(ZoomVideo.NEUTRE) }
    val pincementEnCours = remember { mutableStateOf(false) }
    val repereZoom = remember { mutableStateOf("") }
    val vueLecteur = remember { arrayOfNulls<PlayerView>(1) }
    val retourTactile = LocalHapticFeedback.current
    val zoomPermis = !estTele && videoSurLeTelephone && !isInPip
    val zoomPermisActuel = rememberUpdatedState(zoomPermis)
    val zoomEffectif: () -> ZoomVideo.Etat = remember {
        { if (zoomPermisActuel.value) zoomVideo.value else ZoomVideo.NEUTRE }
    }
    // Nouvelle chaîne ou vidéo, autre format d'image, image dans l'image, envoi à la télé : retour à 100 %
    LaunchedEffect(currentChannel?.id, aspectRatioMode, zoomPermis) {
        if (zoomVideo.value != ZoomVideo.NEUTRE) {
            zoomVideo.value = ZoomVideo.NEUTRE
            Log.w("ZoomVideo", "Zoom : retour à 100 %")
        }
    }
    // Sous-titres ramenés à leur place de 100 % à chaque déplacement (la mise en page du cadre de la vidéo s'en
    // charge aussi quand la taille change : PlayerView.sousTitresAuZoom)
    LaunchedEffect(Unit) {
        snapshotFlow { zoomEffectif() }.collect { e -> vueLecteur[0]?.sousTitresAuZoom(e) }
    }

    // Une fenêtre ouverte (options de l'appui long, confirmation, contrôle parental, reprise…), une fiche ou la
    // recherche générale : la liste ne s'efface pas dessous (le toucher d'une fenêtre ne remet pas la minuterie à zéro)
    var fenetreDeLaListe by remember { mutableStateOf(false) }
    val fenetreOuverte = fenetreDeLaListe || itemWithOptions != null || showAddRadioDialog || radioToEdit != null ||
        groupToDelete != null || itemToDownload != null || pendingLockedItem != null || resumeRequest != null ||
        showBesoLinkDialog || showExitDialog || showProfileSelectionOverlay || selectedMediaDetail != null || isGlobalSearchOpen ||
        pageActeur != null

    LaunchedEffect(lastInteraction, isMenuVisible, isMenuContentVisible, listeDiscrete, fenetreOuverte, isImeActive, playerState) {
        if (!isMenuVisible || !isMenuContentVisible || !listeDiscrete || fenetreOuverte || isImeActive ||
            playerState !is PlayerUIState.Playing) return@LaunchedEffect
        val delai = be.sebo.besoplayer.util.BarreLecture.DELAI_MASQUAGE_MS
        kotlinx.coroutines.delay(delai)
        // Revérifié après l'attente : la vidéo avance-t-elle encore (pas en pause) ? Un geste a-t-il eu lieu ?
        if (isMenuVisible && isMenuContentVisible && be.sebo.besoplayer.util.ListeSurVideo.aCacher(
                discrete = listeDiscrete,
                videoQuiAvance = exoPlayer.isPlaying,
                saisie = isImeActive,
                fenetreOuverte = fenetreOuverte,
                depuisDernierGesteMs = System.currentTimeMillis() - lastInteraction
            )
        ) {
            logThrottled("MainPlayer", "Liste discrète effacée après ${delai}ms sans geste")
            viewModel.hideMenu()
        }
    }

    DisposableEffect(context) {
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(context: android.content.Context?, intent: android.content.Intent?) {
                if (intent?.action == "android.media.VOLUME_CHANGED_ACTION") {
                    val newVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                    if (newVolume != currentVolume) {
                        currentVolume = newVolume
                        logThrottled("MainPlayer", "Volume changed to: $newVolume/$maxVolume")
                    }
                }
            }
        }
        context.registerReceiver(receiver, android.content.IntentFilter("android.media.VOLUME_CHANGED_ACTION"))
        logThrottled("MainPlayer", "Volume receiver registered")
        onDispose {
            context.unregisterReceiver(receiver)
            logThrottled("MainPlayer", "Volume receiver unregistered")
        }
    }

    LaunchedEffect(isForceDimmed) {
        val activity = context as? Activity
        val lp = activity?.window?.attributes
        when {
            isForceDimmed -> {
                lp?.screenBrightness = 0.05f
                logThrottled("MainPlayer", "Screen dimmed (sleep timer)")
            }
            brightness != -1f -> {
                lp?.screenBrightness = brightness
                logThrottled("MainPlayer", "Screen brightness set to: $brightness")
            }
            else -> {
                lp?.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            }
        }
        activity?.window?.attributes = lp
    }

    DisposableEffect(Unit) {
        val activity = context as? Activity
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        logThrottled("MainPlayer", "Screen keep-on flag added")
        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            logThrottled("MainPlayer", "Screen keep-on flag removed")
        }
    }

    LaunchedEffect(showInfoOverlay) {
        if (showInfoOverlay) {
            kotlinx.coroutines.delay(8000)
            // Only hide if still showing (user might have toggled it)
            if (showInfoOverlay) {
                showInfoOverlay = false
                logThrottled("MainPlayer", "Info overlay auto-hidden after 8s")
            }
        }
    }

    val isLoading = playerState is PlayerUIState.Loading
    val errorMessage = (playerState as? PlayerUIState.Error)?.message

    if (showExitDialog) {
        AlertDialog(
            onDismissRequest = { showExitDialog = false },
            title = { Text("Quitter") },
            text = { Text("Voulez-vous vraiment quitter l'application ?") },
            containerColor = Color(0xFF1A1A1A),
            titleContentColor = Color.White,
            textContentColor = Color.White,
            confirmButton = { TextButton(onClick = { (context as? Activity)?.finish() }) { Text("Oui") } },
            dismissButton = { TextButton(onClick = { showExitDialog = false }) { Text("Non") } }
        )
    }

    BackHandler(enabled = true) {
        if (!viewModel.handleBack()) {
            showExitDialog = true
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                        resetTimer()
                        if (isForceDimmed) viewModel.resetSleepTimer()
                    }
                }
            }
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyUp) resetTimer()
                false
            }
    ) {
        if (allAccounts.isNotEmpty()) {
            Box(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier.fillMaxSize()
                        // Zoom au pincement (util/ZoomVideo) : la taille change (rotation), même zoom, image recentrée
                        .onSizeChanged { taille ->
                            val z = zoomVideo.value
                            if (z.zoome) zoomVideo.value = ZoomVideo.recentrer(z, taille.width.toFloat(), taille.height.toFloat())
                        }
                        // Avant les gestes à 1 doigt : il voit chaque toucher en premier et les annule dès 2 doigts
                        .pincementVideo(
                            actif = zoomPermis,
                            etat = zoomEffectif,
                            cadre = { largeur, hauteur ->
                                val cadreVideo = vueLecteur[0]?.findViewById<android.view.View>(androidx.media3.ui.R.id.exo_content_frame)
                                ZoomVideo.cadre(
                                    largeur, hauteur,
                                    (cadreVideo?.width ?: 0).toFloat(), (cadreVideo?.height ?: 0).toFloat(),
                                    zoomEffectif().echelle
                                )
                            },
                            surPas = { nouvel, ecranRempli ->
                                zoomVideo.value = nouvel
                                repereZoom.value = ZoomVideo.repere(nouvel.echelle, ecranRempli)
                                pincementEnCours.value = true
                            },
                            surCran = { retourTactile.performHapticFeedback(HapticFeedbackType.SegmentTick) },
                            surFin = { fin ->
                                pincementEnCours.value = false
                                Log.w("ZoomVideo", "Zoom : ${ZoomVideo.pourcent(fin.echelle)} % (${currentChannel?.title ?: "?"})")
                            }
                        )
                        .pointerInput(Unit) {
                            var totalDragX = 0f
                            detectHorizontalDragGestures(
                                onDragStart = { totalDragX = 0f },
                                onHorizontalDrag = { change, dragAmount ->
                                    change.consume()
                                    totalDragX += dragAmount
                                },
                                onDragEnd = {
                                    if (kotlin.math.abs(totalDragX) > 150f) {
                                        resetTimer()
                                        if (totalDragX > 0) viewModel.playPrevious() else viewModel.playNext()
                                    }
                                    totalDragX = 0f
                                },
                                onDragCancel = { totalDragX = 0f }
                            )
                        }
                        .pointerInput(Unit) {
                            val width = size.width
                            val height = size.height
                            detectVerticalDragGestures(
                                onDragStart = { offset ->
                                    volumeAvantGeste = currentVolume
                                    luminositeAvantGeste = brightness
                                    if (offset.x < width / 2) {
                                        showVolumeGesture = true
                                        gestureVolumeValue = currentVolume.toFloat() / maxVolume
                                    } else {
                                        showBrightnessGesture = true
                                        gestureBrightnessValue = brightness.takeIf { it != -1f } ?: 0.5f
                                    }
                                },
                                onVerticalDrag = { change, dragAmount ->
                                    change.consume()
                                    val dragFactor = dragAmount / height.toFloat()
                                    if (showBrightnessGesture) {
                                        gestureBrightnessValue = (gestureBrightnessValue - dragFactor).coerceIn(0f, 1f)
                                        updateBrightness(gestureBrightnessValue)
                                    } else if (showVolumeGesture) {
                                        gestureVolumeValue = (gestureVolumeValue - dragFactor).coerceIn(0f, 1f)
                                        val newVol = (gestureVolumeValue * maxVolume).toInt().coerceIn(0, maxVolume)
                                        if (newVol != currentVolume) {
                                            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, newVol, 0)
                                            currentVolume = newVol
                                        }
                                    }
                                },
                                onDragEnd = {
                                    showBrightnessGesture = false
                                    showVolumeGesture = false
                                },
                                onDragCancel = {
                                    // Annulé (un 2e doigt posé : c'est un pincement) : rien ne doit avoir changé
                                    if (showVolumeGesture && currentVolume != volumeAvantGeste) {
                                        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, volumeAvantGeste, 0)
                                        currentVolume = volumeAvantGeste
                                    }
                                    if (showBrightnessGesture && brightness != luminositeAvantGeste) {
                                        if (luminositeAvantGeste == -1f) {
                                            brightness = -1f
                                            val activity = context as? Activity
                                            val lp = activity?.window?.attributes
                                            lp?.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                                            activity?.window?.attributes = lp
                                        } else {
                                            updateBrightness(luminositeAvantGeste)
                                        }
                                    }
                                    showBrightnessGesture = false
                                    showVolumeGesture = false
                                }
                            )
                        }
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onDoubleTap = { resetTimer(); showInfoOverlay = !showInfoOverlay },
                                onTap = {
                                    resetTimer()
                                    if (currentChannel != null) {
                                        if (!isMenuVisible) viewModel.showMenu() else viewModel.hideMenu()
                                    } else {
                                        if (!isMenuVisible) viewModel.showFullMenu() else viewModel.hideMenu()
                                    }
                                }
                            )
                        }
                ) {
                    AndroidView(
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                player = exoPlayer
                                useController = false
                                // Zoom au pincement : la vue est retenue pour le geste (taille du cadre de la vidéo), et
                                // chaque mise en page de ce cadre remet les sous-titres à leur place de 100 %
                                vueLecteur[0] = this
                                findViewById<android.view.View>(androidx.media3.ui.R.id.exo_content_frame)
                                    ?.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> sousTitresAuZoom(zoomEffectif()) }
                            }
                        },
                        update = { view ->
                            if (view.player != exoPlayer) {
                                view.player = exoPlayer
                            }
                            viewModel.applyAspectRatioMode(view, aspectRatioMode)
                        },
                        // Agrandie par le zoom au pincement (lu à la mesure : util/ZoomVideo, ui/components/PincementVideo)
                        modifier = Modifier.fillMaxSize().agrandiPar(zoomEffectif)
                    )

                    RepereZoom(texte = repereZoom, enCours = pincementEnCours, modifier = Modifier.align(Alignment.TopCenter))

                    if (showVolumeGesture) {
                        GestureIndicator(
                            icon = if (gestureVolumeValue == 0f) Icons.AutoMirrored.Filled.VolumeOff else if (gestureVolumeValue < 0.5f) Icons.AutoMirrored.Filled.VolumeDown else Icons.AutoMirrored.Filled.VolumeUp,
                            value = gestureVolumeValue,
                            isLeftSide = false
                        )
                    }
                    if (showBrightnessGesture) {
                        GestureIndicator(
                            icon = Icons.Default.BrightnessMedium,
                            value = gestureBrightnessValue,
                            isLeftSide = true
                        )
                    }

                    if (currentChannel?.id?.startsWith("radio_") == true || currentChannel?.isRadio == true) {
                        Box(modifier = Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(Icons.Default.Radio, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(100.dp))
                                Spacer(modifier = Modifier.height(16.dp))
                                Text(currentChannel?.title ?: "Radio", color = Color.White, style = MaterialTheme.typography.headlineMedium)
                            }
                        }
                    }

                    if (currentChannel == null && channels.isNotEmpty() && !isMenuVisible) {
                        Box(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.8f)), contentAlignment = Alignment.Center) {
                            Text("Cliquez sur le menu pour choisir une chaîne", color = Color.White, style = MaterialTheme.typography.headlineSmall)
                        }
                    }

                    AnimatedVisibility(
                        visible = showInfoOverlay && !isMenuVisible && currentChannel != null,
                        enter = fadeIn(), exit = fadeOut(),
                        modifier = Modifier.align(Alignment.TopStart)
                    ) {
                        currentChannel?.let { channel ->
                            ChannelInfoOverlay(
                                title = viewModel.titreAffiche(channel),
                                isFavorite = favorites.contains(channel.id),
                                onToggleFavorite = { viewModel.toggleFavorite(channel) }
                            )
                        }
                    }

                    if (isCasting) {
                        Box(
                            modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.85f)),
                            contentAlignment = Alignment.Center
                        ) {
                            // Croix en haut à droite pour fermer l'overlay sans couper la TV
                            IconButton(
                                onClick = { viewModel.dismissCastingOverlay() },
                                modifier = Modifier.align(Alignment.TopEnd).padding(16.dp)
                            ) {
                                Icon(Icons.Default.Close, contentDescription = "Fermer l'overlay", tint = Color.White)
                            }

                            // Au retour dans l'appli (ou écran rallumé), une question à la télé : l'écran montre tout
                            // de suite ce qu'elle lit, sans attendre la question du service (une par minute)
                            val cycleDeVieEnvoi = androidx.lifecycle.compose.LocalLifecycleOwner.current
                            LaunchedEffect(cycleDeVieEnvoi) {
                                cycleDeVieEnvoi.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
                                    viewModel.demanderEtatTele()
                                }
                            }

                            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                                Icon(Icons.Default.CastConnected, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(80.dp))
                                Spacer(Modifier.height(16.dp))
                                val tvState = viewModel.tvPlaybackState.collectAsStateWithLifecycle().value
                                val titreEnvoi by viewModel.titreEnvoi.collectAsStateWithLifecycle()
                                // Envoi BesoLink : ce que la télé dit lire (avant, toujours la vidéo du téléphone, même
                                // quand la télé était passée sur TF1, 22/11/2026). Chromecast : la vidéo du téléphone.
                                val displayTitle = titreEnvoi?.let { be.sebo.besoplayer.util.BarreLecture.sansParenthesesVides(it) }
                                    ?: currentChannel?.let { viewModel.titreAffiche(it) }
                                    ?: tvState?.title
                                    ?: "Lecture sur votre TV"
                                Text("Lecture sur votre TV", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium)
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    displayTitle,
                                    color = Color.White,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(24.dp))
                                // Boutons l'un sous l'autre sur un téléphone tenu droit : côte à côte, « Récupérer la
                                // vidéo » s'y coupait sur quatre lignes et « Arrêter » sortait de l'écran (22/11/2026).
                                // Côte à côte seulement quand la place suffit (téléphone couché, tablette).
                                BoxWithConstraints(contentAlignment = Alignment.Center) {
                                    val coteACote = maxWidth >= 600.dp
                                    val largeur = if (coteACote) Modifier else Modifier.fillMaxWidth()
                                    val boutons: @Composable () -> Unit = {
                                        BoutonEcranEnvoi(
                                            texte = "Télécommande",
                                            icone = Icons.Default.SettingsRemote,
                                            couleur = MaterialTheme.colorScheme.secondary,
                                            modifier = largeur,
                                            onClick = { viewModel.navigateTo(Screen.REMOTE_CONTROL) }
                                        )
                                        BoutonEcranEnvoi(
                                            texte = "Récupérer la vidéo",
                                            icone = Icons.Default.Smartphone,
                                            couleur = MaterialTheme.colorScheme.primary,
                                            modifier = largeur,
                                            onClick = { resetTimer(); viewModel.pullFromTv() }
                                        )
                                        BoutonEcranEnvoi(
                                            texte = "Arrêter",
                                            icone = Icons.Default.Stop,
                                            couleur = MaterialTheme.colorScheme.error,
                                            modifier = largeur,
                                            onClick = { resetTimer(); viewModel.stopCasting() }
                                        )
                                    }
                                    if (coteACote) {
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) { boutons() }
                                    } else {
                                        Column(
                                            modifier = Modifier.widthIn(max = 360.dp),
                                            verticalArrangement = Arrangement.spacedBy(12.dp)
                                        ) { boutons() }
                                    }
                                }
                            }
                        }
                    }

                    val showSkipIntro by viewModel.showSkipIntro.collectAsStateWithLifecycle()
                    val showNextEpisodeSuggestion by viewModel.showNextEpisodeSuggestion.collectAsStateWithLifecycle()
                    
                    AnimatedVisibility(
                        visible = showSkipIntro && !isMenuContentVisible && !isInPip && !isCasting,
                        enter = fadeIn() + slideInHorizontally(initialOffsetX = { it }),
                        exit = fadeOut() + slideOutHorizontally(targetOffsetX = { it }),
                        modifier = Modifier.align(Alignment.BottomEnd).padding(bottom = 80.dp, end = 24.dp)
                    ) {
                        Surface(
                            modifier = Modifier
                                .combinedClickable(
                                    onClick = { viewModel.skipIntro() },
                                    onLongClick = { viewModel.setIntroDurationForCurrentSeries() }
                                ),
                            color = Color.Black.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.3f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.FastForward, null, tint = Color.White, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("PASSER L'INTRO", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            }
                        }
                    }

                    AnimatedVisibility(
                        visible = showNextEpisodeSuggestion != null && !isMenuContentVisible && !isInPip && !isCasting,
                        enter = fadeIn() + slideInHorizontally(initialOffsetX = { it }),
                        exit = fadeOut() + slideOutHorizontally(targetOffsetX = { it }),
                        modifier = Modifier.align(Alignment.BottomEnd).padding(bottom = 80.dp, end = 24.dp)
                    ) {
                        showNextEpisodeSuggestion?.let { nextEpisode ->
                            Surface(
                                modifier = Modifier
                                    .clickable { viewModel.playNext() },
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f),
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.5f))
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                    horizontalAlignment = Alignment.End
                                ) {
                                    Text("ÉPISODE SUIVANT", color = Color.White, fontWeight = FontWeight.Black, fontSize = 11.sp)
                                    Spacer(Modifier.height(4.dp))
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = viewModel.titreAffiche(nextEpisode),
                                            color = Color.White,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 14.sp
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Icon(Icons.Default.SkipNext, null, tint = Color.White)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else if (!isInPip) {
            HomeScreen(viewModel = viewModel, onAddPlaylist = { viewModel.navigateTo(Screen.SETTINGS) })
        }

        if (isMenuVisible && !isInPip) {
            // Voile derrière les menus : plus aucun sous une liste discrète, la vidéo reste nette à côté (05/12/2026)
            Box(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = be.sebo.besoplayer.util.ListeSurVideo.voile(isMenuContentVisible, listeDiscrete, currentScreen))).clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { resetTimer(); viewModel.hideMenu() })

            val topPadding = if (isLandscape) 56.dp else 80.dp
            Box(modifier = Modifier
                .fillMaxSize()
                .padding(top = topPadding, start = 16.dp, end = 16.dp, bottom = 16.dp)
                .focusProperties { canFocus = !isGlobalSearchOpen && selectedMediaDetail == null && pageActeur == null }
            ) {
                if (isMenuContentVisible) {
                    when (currentScreen) {
                        Screen.HOME -> if (currentAccount != null) HomeDashboard(
                            viewModel = viewModel,
                            onClose = { viewModel.hideMenu() },
                            onFenetre = { fenetreDeLaListe = it },
                            surVideo = listeDiscrete,
                            onItemLongClick = { item, inHistory ->
                                resetTimer()
                                itemWithOptions = item to inHistory
                            }
                        )
                        Screen.CHANNELS, Screen.MOVIES, Screen.SERIES, Screen.RADIO, Screen.FAVORITES -> {
                            val screenTitle = if (isInsideFolder && currentFolderTitle.isNotBlank()) currentFolderTitle else ""
                            val groupedChannels by viewModel.groupedPlaylist.collectAsStateWithLifecycle()
                            val folderItems by viewModel.folderItemsList.collectAsStateWithLifecycle()
                            val cleDeLaListe = currentScreen.name + "|" + (if (isInsideFolder) currentFolderTitle else "")
                            etatsDesListes.SaveableStateProvider(cleDeLaListe) {
                            ChannelListScreen(
                                viewModel = viewModel,
                                channels = channels,
                                groupedChannelsInput = groupedChannels,
                                foldersInput = folderItems,
                                currentChannel = currentChannel,
                                favorites = favorites,
                                epgMap = epgMap,
                                playbackProgressMap = playbackProgressMap,
                                seriesProgressMap = seriesProgressMap,
                                searchQuery = searchQuery,
                                screenTitle = screenTitle,
                                statusMessage = screenStatuses[currentScreen],
                                onSearchQueryChange = { resetTimer(); viewModel.setSearchQuery(it) },
                                onCancelStatus = { viewModel.cancelReconnection() },
                                onChannelClick = { item ->
                                    resetTimer()
                                    if ((viewModel.isMovieItem(item) || viewModel.isSeriesItem(item)) && !item.id.contains("_cat_") && !be.sebo.besoplayer.util.DeviceUtils.isTv(context)) {
                                        viewModel.showMediaDetail(item, channels)
                                    } else {
                                        viewModel.playChannel(item)
                                    }
                                },
                                onToggleFavorite = { resetTimer(); viewModel.toggleFavorite(it) },

                                onAddRadio = if (currentScreen == Screen.RADIO) { { showAddRadioDialog = true } } else null,
                                onImportRadioFile = if (currentScreen == Screen.RADIO) { { filePickerLauncher.launch("*/*") } } else null,
                                onEditRadio = { radioToEdit = it },
                                onDeleteGroup = { groupToDelete = it },
                                onBackToFolders = if (isInsideFolder) { { viewModel.backToFolders() } } else null,
                                onOpenEpgGuide = if (currentScreen == Screen.CHANNELS) { { viewModel.navigateTo(Screen.EPG_GUIDE) } } else null,
                                onItemLongClick = { item, inHistory ->
                                    resetTimer()
                                    itemWithOptions = item to inHistory
                                },
                                onRemoveHistory = { viewModel.removeFromHistory(it) },
                                onClearHistory = { viewModel.clearHistoryForCategory(currentScreen) },
                                onPinFolder = { title, id, group, element -> viewModel.pinFolderToHome(title, id, currentScreen.name, group, currentAccount?.id, element) },
                                getUniversalId = { viewModel.getUniversalId(it) },
                                surVideo = listeDiscrete,
                                onFenetre = { fenetreDeLaListe = it },
                                onClose = { resetTimer(); viewModel.hideMenu() }
                            )
                            }
                        }
                        Screen.EPG_GUIDE -> EpgGuideScreen(
                            upcomingEpg = upcomingEpg,
                            onChannelClick = { channel, program -> resetTimer(); viewModel.playChannel(channel, program) },
                            onClose = { viewModel.navigateTo(Screen.CHANNELS, addToStack = false) },
                            onRefreshEpg = { viewModel.forceRefreshEpgGuide() },
                            // Discret par-dessus une vidéo, comme les listes (sebo1982, 05/12/2026 16:06)
                            surVideo = listeDiscrete,
                            onFenetre = { fenetreDeLaListe = it }
                        )
                        Screen.SETTINGS -> SettingsScreen(viewModel = viewModel)
                        Screen.REMOTE_CONTROL -> RemoteControlScreen(besoLink = viewModel.besoLink, onClose = { viewModel.handleBack() })
                        Screen.ACCOUNTS -> AccountMenuScreen(onDismiss = { viewModel.handleBack() })
                        else -> {}
                    }
                }
            }
        }

        // Barre du lecteur du téléphone : seulement par-dessus la vidéo, plus par-dessus les listes, comme sur la télé
        // (sebo1982, 23/11/2026 : « la barre de lecture reste au premier plan lorsque je me balade dans les menus
        // durant la radio »). Retour depuis une liste la ramène, la lecture continuant. Jamais sur la télécommande,
        // qui a sa propre carte de lecture de la télé au même endroit (capture de sebo1982, 20/11/2026).
        AnimatedVisibility(
            visible = isMenuVisible && !isMenuContentVisible && currentChannel != null && !isInPip && currentScreen != Screen.REMOTE_CONTROL,
            enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically(),
            // Collée au bas de l'écran, sur toute la largeur : son dégradé part du bord (barre discrète, 05/12/2026)
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
        ) {
            PlaybackControls(
                player = exoPlayer, isCasting = isCasting, title = currentChannel?.let { viewModel.titreAffiche(it) },
                programme = programmeEnCours?.takeIf { it.first == currentChannel?.id }?.second,
                onNext = { resetTimer(); viewModel.playNext() }, onPrevious = { resetTimer(); viewModel.playPrevious() },
                onStop = { resetTimer(); viewModel.stopAndShowMenu() }, onStopCast = { resetTimer(); viewModel.stopCasting() },
                onInteraction = resetTimer, viewModel = viewModel, modifier = Modifier.focusRequester(playbackFocusRequester)
            )
        }

        val homeNavFocusRequester = remember { FocusRequester() }
        val justClosedDetail by viewModel.justClosedDetail.collectAsStateWithLifecycle()

        AnimatedVisibility(visible = isMenuVisible && !isInPip, enter = slideInVertically(initialOffsetY = { -it }), exit = slideOutVertically(targetOffsetY = { -it }), modifier = Modifier.align(Alignment.TopCenter).zIndex(2000f).focusProperties { canFocus = true }) {
            NavigationMenu(
                currentScreen = currentScreen,
                menuPosition = MenuPosition.TOP,
                indexingStatuses = indexingStatuses,
                homeFocusRequester = homeNavFocusRequester,
                activeProfile = activeProfile,
                onNavigate = { resetTimer(); viewModel.navigateTo(it); viewModel.showFullMenu() },
                onDismiss = { viewModel.hideMenu() },
                // Couché : compact, et discret par-dessus la vidéo (sebo1982, 05/12/2026) ; tenu droit : inchangé
                style = be.sebo.besoplayer.util.MenuHaut.style(
                    couche = isLandscape,
                    listesVisibles = isMenuContentVisible,
                    enLecture = currentChannel != null
                )
            )
        }

        if (showProfileSelectionOverlay) {
            be.sebo.besoplayer.ui.components.ProfileSelectionOverlay(
                profiles = userProfiles,
                activeProfileId = activeProfileId,
                askProfileOnStartup = askProfileOnStartup,
                onSelectProfile = { viewModel.switchProfile(it) },
                onAddProfile = { name, color -> viewModel.addProfile(name = name, colorHex = color) },
                onRenameProfile = { id, name, color -> viewModel.renameProfile(id, name, colorHex = color) },
                onDeleteProfile = { viewModel.deleteProfile(it) },
                onToggleAskOnStartup = { viewModel.setAskProfileOnStartup(it) },
                onDismiss = { showProfileSelectionOverlay = false }
            )
        }

        // Callback lorsque la grille revient au menu ou qu'un détail se ferme
        LaunchedEffect(currentScreen, isMenuVisible, justClosedDetail) {
            if (isMenuVisible && (currentScreen == Screen.HOME || justClosedDetail)) {
                try { homeNavFocusRequester.requestFocus() } catch (_: Exception) {}
            }
        }

        if (isLoading && (playerState as? PlayerUIState.Loading)?.message == null) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            }
        }

        val currentStatus = screenStatuses[currentScreen]
        if (isMenuVisible && (isWorkInProgress || (isLoading && (playerState as? PlayerUIState.Loading)?.message != null) || errorMessage != null || currentStatus != null)) {
            // Au-dessus de la fiche et de la recherche (couche 3000 plus bas, 05/12/2026) : avant, un message parti
            // pendant qu'une fiche était ouverte (« marqué comme vu », « Trakt : … ») restait caché dessous.
            Box(
                modifier = Modifier.fillMaxSize().padding(16.dp).zIndex(3500f),
                contentAlignment = Alignment.BottomEnd
            ) {
                Card(
                    modifier = Modifier.widthIn(max = 300.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (errorMessage != null || currentStatus?.contains("❌") == true)
                            Color(0xFF330000).copy(alpha = 0.9f)
                        else Color(0xFF1A1A1A).copy(alpha = 0.9f)
                    ),
                    shape = RoundedCornerShape(12.dp),
                    elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (errorMessage != null || currentStatus?.contains("❌") == true) {
                            Icon(Icons.Default.Error, null, tint = Color.Red)
                        } else if (currentStatus?.contains("✅") == true) {
                            Icon(Icons.Default.CheckCircle, null, tint = Color.Green)
                        } else if (currentStatus != null && !be.sebo.besoplayer.util.MessagesEcrans.estEnCours(currentStatus)) {
                            // Message final sans ✅ ni ❌ (« Intro passée », « Mise à jour reportée à demain »…) : un « i »,
                            // plus le cercle qui laissait croire qu'un travail tournait encore (16/12/2026)
                            Icon(Icons.Default.Info, null, tint = MaterialTheme.colorScheme.primary)
                        } else {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.5.dp)
                        }

                        Text(
                            text = errorMessage ?: currentStatus ?: workMessage ?: (playerState as? PlayerUIState.Loading)?.message ?: "Chargement...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )

                        IconButton(onClick = {
                            if (errorMessage != null) viewModel.clearError()
                            viewModel.clearStatus(currentScreen)
                            viewModel.dismissWorkProgress()
                        }, modifier = Modifier.size(24.dp)) {
                            Icon(Icons.Default.Close, null, tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        }

        // errorMessage?.let { AlertDialog(onDismissRequest = { viewModel.clearError() }, title = { Text("Erreur") }, text = { Text(it) }, confirmButton = { TextButton(onClick = { viewModel.clearError() }) { Text("OK") } }) }

        if (showAddRadioDialog) AddRadioDialog(onDismiss = { showAddRadioDialog = false }, onConfirm = { n: String, u: String -> viewModel.addRadio(n, u); showAddRadioDialog = false })
        groupToDelete?.let { g ->
            AlertDialog(
                onDismissRequest = { groupToDelete = null },
                title = { Text("Supprimer") },
                text = { Text("Supprimer tout $g ?") },
                containerColor = Color(0xFF1A1A1A),
                titleContentColor = Color.White,
                textContentColor = Color.White,
                confirmButton = { Button(onClick = { viewModel.deleteRadioGroup(g); groupToDelete = null }) { Text("Oui") } },
                dismissButton = { TextButton(onClick = { groupToDelete = null }) { Text("Non") } }
            )
        }
        itemWithOptions?.let { (item, inHistory) ->
            // Vu / non vu dans le menu de l'appui long (01/12/2026, util/MarquageVu)
            val porteeVu = remember(item) { viewModel.porteeMarquageVu(item) }
            val etatVu = remember(item, playbackProgressMap) {
                when (porteeVu) {
                    be.sebo.besoplayer.util.MarquageVu.Portee.TITRE -> viewModel.etatVu(listOf(item))
                    be.sebo.besoplayer.util.MarquageVu.Portee.SERIE, be.sebo.besoplayer.util.MarquageVu.Portee.SAISON -> viewModel.etatVuSerie(item)
                    else -> null
                }
            }
            val nomVu = when (porteeVu) {
                be.sebo.besoplayer.util.MarquageVu.Portee.SERIE -> "la série "
                be.sebo.besoplayer.util.MarquageVu.Portee.SAISON -> "la saison "
                else -> ""
            }
            val accordVu = if (nomVu.isNotEmpty()) "e" else ""
            AlertDialog(
                modifier = be.sebo.besoplayer.ui.components.rememberGardeAppuiLong(),
                onDismissRequest = { itemWithOptions = null },
                title = { Text("Options") },
                containerColor = Color(0xFF1A1A1A),
                titleContentColor = Color.White,
                textContentColor = Color.White,
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(modifier = Modifier.fillMaxWidth(), onClick = { viewModel.toggleFavorite(item); itemWithOptions = null }) {
                            Text(if (favorites.contains(item.id)) "Retirer des favoris" else "Ajouter aux favoris")
                        }
                        // Un film sur l'accueil (sebo1982, 07/12/2026) ; sa fiche est gardée avec lui. Une radio aussi,
                        // avec son logo (07/12/2026 23:46)
                        if (viewModel.isMovieItem(item) || be.sebo.besoplayer.util.FichesDossiers.estRadio(item)) {
                            val epingles by viewModel.pinnedHomeFolders.collectAsStateWithLifecycle()
                            val dejaEpingle = epingles.any { it.element != null && it.id == item.id }
                            Button(modifier = Modifier.fillMaxWidth(), onClick = { viewModel.basculerFilmAccueil(item); itemWithOptions = null }) {
                                Text(if (dejaEpingle) "Retirer de l'écran d'accueil" else "Ajouter à l'écran d'accueil")
                            }
                        }
                        if (etatVu?.proposerVu == true) Button(modifier = Modifier.fillMaxWidth(), onClick = {
                            if (porteeVu == be.sebo.besoplayer.util.MarquageVu.Portee.TITRE) viewModel.marquerVu(listOf(item), true) else viewModel.marquerSerieVue(item, true)
                            itemWithOptions = null
                        }) { Text("Marquer ${nomVu}comme vu$accordVu") }
                        if (etatVu?.proposerNonVu == true) Button(modifier = Modifier.fillMaxWidth(), onClick = {
                            if (porteeVu == be.sebo.besoplayer.util.MarquageVu.Portee.TITRE) viewModel.marquerVu(listOf(item), false) else viewModel.marquerSerieVue(item, false)
                            itemWithOptions = null
                        }) { Text("Marquer ${nomVu}comme non vu$accordVu") }
                        Button(modifier = Modifier.fillMaxWidth(), onClick = { viewModel.playWithExternalPlayer(item); itemWithOptions = null }) { Text("Lire avec VLC") }
                        if (inHistory) Button(modifier = Modifier.fillMaxWidth(), onClick = { viewModel.removeFromHistory(item); itemWithOptions = null }) { Text("Supprimer l'historique") }
                        if (viewModel.isMovieItem(item) || viewModel.isSeriesItem(item)) Button(modifier = Modifier.fillMaxWidth(), onClick = { viewModel.downloadItem(item); itemWithOptions = null }) { Text("Télécharger") }
                    }
                },
                confirmButton = { TextButton(onClick = { itemWithOptions = null }) { Text("Fermer") } }
            )
        }
        pendingLockedItem?.let { ParentalControlDialog(onConfirm = { viewModel.unlockParental(it) }, onDismiss = { viewModel.cancelUnlock() }) }
        resumeRequest?.let { (item, pos) ->
            AlertDialog(
                onDismissRequest = { viewModel.cancelResume() },
                title = { Text("Reprendre") },
                text = { Text("Reprendre ${item.title} ?") },
                containerColor = Color(0xFF1A1A1A),
                titleContentColor = Color.White,
                textContentColor = Color.White,
                confirmButton = { Button(onClick = { viewModel.confirmResume() }) { Text("Oui") } },
                dismissButton = { TextButton(onClick = { viewModel.cancelResume() }) { Text("Non") } }
            )
        }
        radioToEdit?.let { r: PlaylistItem -> EditRadioDialog(radio = r, onDismiss = { radioToEdit = null }, onConfirm = { n, u -> viewModel.updateRadio(r.id, n, u); radioToEdit = null }, onDelete = { viewModel.deleteRadio(r.id); radioToEdit = null }) }

        if (showBesoLinkDialog) {
            AlertDialog(
                onDismissRequest = { viewModel.stopDiscovery(); showBesoLinkDialog = false },
                title = { Text("Beso-Link") },
                containerColor = Color(0xFF1A1A1A),
                titleContentColor = Color.White,
                textContentColor = Color.White,
                text = {
                    Column {
                        if (discoveredTvs.isEmpty()) CircularProgressIndicator()
                        else LazyColumn {
                            items(discoveredTvs.size) { i ->
                                val tv = discoveredTvs[i]
                                Row(modifier = Modifier.fillMaxWidth().clickable { currentChannel?.let { viewModel.castToBesoLink(tv, it) }; showBesoLinkDialog = false }.padding(12.dp)) {
                                    Icon(Icons.Default.Tv, null, tint = Color.White)
                                    Text(tv.serviceName ?: "TV", modifier = Modifier.padding(start = 12.dp), color = Color.White)
                                }
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { viewModel.stopDiscovery(); showBesoLinkDialog = false }) { Text("Annuler") } }
            )
        }

        Box(modifier = Modifier.fillMaxSize().zIndex(3000f)) {
            if (isGlobalSearchOpen) {
                be.sebo.besoplayer.ui.components.GlobalSearchOverlay(
                    viewModel = viewModel,
                    onClose = { viewModel.closeGlobalSearch() },
                    onPlayItem = { item ->
                        viewModel.closeGlobalSearch()
                        if (item.isMovie || item.isSeries) {
                            viewModel.showMediaDetail(item)
                        } else {
                            viewModel.playChannel(item)
                        }
                    },
                    onSelectItemDetail = { item, list ->
                        viewModel.closeGlobalSearch()
                        viewModel.showMediaDetail(item, list)
                    },
                    recouverte = acteurVisible || selectedMediaDetail != null
                )
            }

            selectedMediaDetail?.let { detail ->
                MediaDetailOverlay(
                    recouverte = acteurVisible,
                    onVisage = { viewModel.ouvrirVisage(it) },
                    items = detailPlaylist, initialIndex = detailCurrentIndex, currentDetail = detail, playbackProgressMap = playbackProgressMap,
                    getUniversalId = { viewModel.getUniversalId(it) }, isDetailsExpanded = isDetailsExpanded, onToggleDetailsExpanded = { viewModel.toggleDetailsExpanded() },
                    onItemChange = { viewModel.switchDetailItem(it) }, showSearchButton = currentScreen == Screen.HOME,
                    isFavorite = favorites.contains(detail.item.id), onToggleFavorite = { viewModel.toggleFavorite(detail.item) },
                    onSearch = { viewModel.searchForItem(it) },
                    onPlay = { viewModel.dismissMediaDetail(forPlayback = true); viewModel.playMediaDirectly(it) }, onPlayExternal = { viewModel.dismissMediaDetail(forPlayback = true); viewModel.playWithExternalPlayer(it) },
                    onDownload = { viewModel.downloadItem(it) },
                    onMarquerVu = { titres, vu, libelle, nomSerie -> viewModel.marquerVu(titres, vu, libelle, nomSerie) },
                    onClose = { viewModel.dismissMediaDetail(forPlayback = false) }
                )
            }

            // Page d'un acteur ou d'un réalisateur (10/12/2026, util/RechercheActeur), par-dessus la recherche et la fiche
            pageActeur?.takeIf { acteurVisible }?.let { page ->
                be.sebo.besoplayer.ui.components.PageActeurOverlay(
                    page = page,
                    estTele = false,
                    retourVers = retourActeur,
                    onFermer = { viewModel.fermerPageActeur() },
                    onTitre = { choisi, rangee -> viewModel.ouvrirTitreActeur(choisi.item, rangee.map { it.item }) },
                    onAbsente = { oeuvre, rangee -> viewModel.ouvrirAbsenteActeur(oeuvre, rangee) }
                )
            }

            // Carte d'un rappel d'émission (08/12/2026, util/RappelsEmissions) : au-dessus de la fiche et de la
            // recherche, plus haut que les messages ; pas en image dans l'image (fenêtre trop petite)
            if (!isInPip) {
                rappelAffiche?.let { rappel ->
                    be.sebo.besoplayer.ui.components.CarteRappel(
                        rappel = rappel,
                        tele = false,
                        onAller = { viewModel.allerAuRappel() },
                        onFermer = { viewModel.fermerRappel() },
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 16.dp, bottom = 150.dp)
                            .zIndex(10f)
                    )
                }
            }
        }

        // Choix de la chaîne qui diffuse l'émission, sur tous les comptes actifs (« Y aller » ou « Voir les chaînes »)
        choixRappel?.let { choix ->
            be.sebo.besoplayer.ui.components.FenetreChoixChaine(
                choix = choix,
                onChoisir = { viewModel.choisirChaineRappel(it) },
                onFermer = { viewModel.fermerChoixRappel() }
            )
        }
    }
}

@Composable
fun ParentalControlDialog(onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var pin by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("PIN") },
        containerColor = Color(0xFF1A1A1A),
        titleContentColor = Color.White,
        textContentColor = Color.White,
        text = { OutlinedTextField(value = pin, onValueChange = { pin = it }, label = { Text("Code") }, colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White)) },
        confirmButton = { Button(onClick = { onConfirm(pin) }) { Text("OK") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } }
    )
}

@Composable
private fun ChannelInfoOverlay(title: String, isFavorite: Boolean, onToggleFavorite: () -> Unit) {
    Row(modifier = Modifier.padding(16.dp).background(Color.Black.copy(alpha = 0.6f)).padding(8.dp)) {
        Text(text = title, color = Color.White, modifier = Modifier.weight(1f))
        IconButton(onClick = onToggleFavorite) { Icon(if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder, null, tint = if (isFavorite) Color.Red else Color.White) }
    }
}

@androidx.media3.common.util.UnstableApi
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlaybackControls(
    player: Player, isCasting: Boolean, title: String?, programme: be.sebo.besoplayer.data.model.EpgProgram?,
    onNext: () -> Unit, onPrevious: () -> Unit,
    onStop: () -> Unit, onStopCast: () -> Unit, onInteraction: () -> Unit, viewModel: PlayerViewModel, modifier: Modifier
) {
    var isPlaying by remember { mutableStateOf(player.isPlaying) }
    var currentPosition by remember { mutableLongStateOf(player.currentPosition) }
    var duration by remember { mutableLongStateOf(player.duration) }
    var showBesoLinkDialog by remember { mutableStateOf(false) }
    var showTrackSettings by remember { mutableStateOf(false) }
    val discoveredTvs by viewModel.discoveredTvs.collectAsStateWithLifecycle()
    val currentChannel by viewModel.currentChannel.collectAsStateWithLifecycle()
    val aspectRatioMode by viewModel.aspectRatioMode.collectAsStateWithLifecycle()

    // FIXED: Use snapshotFlow for isPlaying to avoid unnecessary recompositions
    LaunchedEffect(player) {
        snapshotFlow { player.isPlaying }
            .distinctUntilChanged()
            .collect { newIsPlaying ->
                isPlaying = newIsPlaying
                logThrottled("Playback", "isPlaying changed to: $newIsPlaying")
            }
    }

    // FIXED: Poll position less frequently and only update if changed significantly
    LaunchedEffect(player) {
        while (isActive) {
            val newPosition = player.currentPosition
            val newDuration = player.duration
            // Only update if position changed by more than 500ms or duration changed
            if (kotlin.math.abs(newPosition - currentPosition) > 500 || newDuration != duration) {
                currentPosition = newPosition
                duration = newDuration
            }
            kotlinx.coroutines.delay(500)
        }
    }

    // Barre discrète (sebo1982, 05/12/2026 : « peux tu rendre la barre de lecture plus discrète », style choisi :
    // dégradé sans cadre, téléphone seulement). Plus de cadre noir presque opaque : un dégradé qui monte du bas de
    // l'image et s'efface vers le haut. Nom et émission sur une ligne, heures et position en trait fin, boutons plus
    // petits (zones de toucher gardées). Téléphone couché : infos à gauche, boutons à droite, sur une seule bande.
    val couche = LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    val ligne = be.sebo.besoplayer.util.BarreLecture.ligne(title, programme?.title)
    val defilant = be.sebo.besoplayer.ui.components.titreDefilantActif(sousLeCurseur = false)
    // Ombre légère sous les textes : lisibles même sur une image claire
    val styleOmbre = LocalTextStyle.current.merge(TextStyle(shadow = Shadow(color = Color.Black.copy(alpha = 0.7f), blurRadius = 6f)))
    val tailleIcone = 22.dp

    val infos: @Composable (Modifier) -> Unit = { mod ->
        Column(modifier = mod) {
            if (!ligne.vide) {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = if (couche) Alignment.CenterStart else Alignment.Center
                ) {
                    Text(
                        text = buildAnnotatedString {
                            withStyle(SpanStyle(color = Color.White, fontWeight = FontWeight.SemiBold)) { append(ligne.titre) }
                            ligne.emission?.let { emission ->
                                withStyle(SpanStyle(color = Color.White.copy(alpha = 0.75f))) {
                                    append(be.sebo.besoplayer.util.BarreLecture.SEPARATEUR + emission)
                                }
                            }
                        },
                        style = styleOmbre,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = be.sebo.besoplayer.ui.components.finDuTitre(defilant),
                        modifier = Modifier.titreDefilant(defilant)
                    )
                }
            }

            // Émission en cours d'une chaîne en direct (01/12/2026) : ses heures autour d'une barre fine, son titre
            // étant déjà sur la ligne du nom (un direct n'a pas de position)
            if (programme != null) {
                Spacer(modifier = Modifier.height(4.dp))
                be.sebo.besoplayer.ui.components.HeuresEmission(
                    emission = programme,
                    taillePolice = 11.sp,
                    hauteurBarre = 2.dp,
                    style = styleOmbre,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // Film ou épisode : sa position, avec un curseur en trait fin (la piste épaisse par défaut faisait 16 dp)
            if (duration > 0) {
                val sourceCurseur = remember { MutableInteractionSource() }
                val couleursCurseur = SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = MaterialTheme.colorScheme.primary,
                    inactiveTrackColor = Color.White.copy(alpha = 0.25f)
                )
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(text = formatTime(currentPosition), color = Color.White.copy(alpha = 0.85f), fontSize = 11.sp, style = styleOmbre)
                    Slider(
                        value = currentPosition.toFloat().coerceIn(0f, duration.toFloat()),
                        onValueChange = { onInteraction(); player.seekTo(it.toLong()) },
                        valueRange = 0f..duration.toFloat(),
                        colors = couleursCurseur,
                        interactionSource = sourceCurseur,
                        thumb = {
                            SliderDefaults.Thumb(
                                interactionSource = sourceCurseur,
                                colors = couleursCurseur,
                                thumbSize = DpSize(4.dp, 16.dp)
                            )
                        },
                        track = { etat ->
                            SliderDefaults.Track(
                                sliderState = etat,
                                modifier = Modifier.height(3.dp),
                                colors = couleursCurseur,
                                drawStopIndicator = null,
                                thumbTrackGapSize = 0.dp
                            )
                        },
                        modifier = Modifier.weight(1f).padding(horizontal = 10.dp)
                    )
                    Text(text = formatTime(duration), color = Color.White.copy(alpha = 0.85f), fontSize = 11.sp, style = styleOmbre)
                }
            }
        }
    }

    val boutons: @Composable (Modifier) -> Unit = { mod ->
        Row(
            modifier = mod,
            horizontalArrangement = if (couche) Arrangement.End else Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { onInteraction(); if (isCasting) onStopCast() else { viewModel.startDiscovery(); showBesoLinkDialog = true } }) {
                Icon(if (isCasting) Icons.Default.CastConnected else Icons.Default.Cast, null, tint = Color.White, modifier = Modifier.size(tailleIcone))
            }
            IconButton(onClick = onPrevious) { Icon(Icons.Default.SkipPrevious, null, tint = Color.White, modifier = Modifier.size(tailleIcone)) }

            IconButton(
                onClick = { onInteraction(); if (isPlaying) player.pause() else player.play() },
                modifier = Modifier.size(52.dp)
            ) {
                Icon(
                    if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    null,
                    tint = Color.White,
                    modifier = Modifier.size(32.dp)
                )
            }

            IconButton(onClick = onNext) { Icon(Icons.Default.SkipNext, null, tint = Color.White, modifier = Modifier.size(tailleIcone)) }
            IconButton(onClick = onStop) { Icon(Icons.Default.Stop, null, tint = Color.White, modifier = Modifier.size(tailleIcone)) }
            IconButton(onClick = { showTrackSettings = true; onInteraction() }) {
                Icon(Icons.Default.Settings, null, tint = Color.White, modifier = Modifier.size(tailleIcone))
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    0f to Color.Transparent,
                    0.45f to Color.Black.copy(alpha = 0.5f),
                    1f to Color.Black.copy(alpha = 0.8f)
                )
            )
            .navigationBarsPadding()
            .padding(start = 16.dp, end = 8.dp, top = if (couche) 32.dp else 16.dp, bottom = 4.dp)
    ) {
        if (couche) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                infos(Modifier.weight(1f).padding(end = 12.dp))
                boutons(Modifier)
            }
        } else {
            Column(modifier = Modifier.fillMaxWidth().padding(end = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                infos(Modifier.fillMaxWidth())
                boutons(Modifier.fillMaxWidth())
            }
        }
    }

    if (showTrackSettings) {
        TrackSelectionDialog(
            player = player,
            selectedAspectRatio = aspectRatioMode,
            onSelectAspectRatio = { mode -> viewModel.setAspectRatioMode(mode) },
            onDismiss = { showTrackSettings = false },
            onOpenAppSettings = {
                showTrackSettings = false
                viewModel.navigateTo(Screen.SETTINGS)
                viewModel.showFullMenu()
            }
        )
    }

    if (showBesoLinkDialog) {
        AlertDialog(
            onDismissRequest = { viewModel.stopDiscovery(); showBesoLinkDialog = false },
            title = { Text("Beso-Link") },
            containerColor = Color(0xFF1A1A1A),
            titleContentColor = Color.White,
            textContentColor = Color.White,
            text = {
                Column {
                    if (discoveredTvs.isEmpty()) CircularProgressIndicator()
                    else discoveredTvs.forEach { tv ->
                        Row(modifier = Modifier.fillMaxWidth().clickable { currentChannel?.let { viewModel.castToBesoLink(tv, it) }; showBesoLinkDialog = false }.padding(8.dp)) {
                            Text(tv.serviceName ?: "TV", color = Color.White)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showBesoLinkDialog = false }) { Text("Fermer") } }
        )
    }
}

@Composable
fun AddRadioDialog(onDismiss: () -> Unit, onConfirm: (String, String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Ajouter") },
        containerColor = Color(0xFF1A1A1A),
        titleContentColor = Color.White,
        textContentColor = Color.White,
        text = {
            Column {
                OutlinedTextField(
                    value = name, onValueChange = { name = it }, label = { Text("Nom") },
                    colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White)
                )
                OutlinedTextField(
                    value = url, onValueChange = { url = it }, label = { Text("URL") },
                    colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White)
                )
            }
        },
        confirmButton = { Button(onClick = { onConfirm(name, url) }) { Text("OK") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } }
    )
}

@Composable
fun EditRadioDialog(radio: PlaylistItem, onDismiss: () -> Unit, onConfirm: (String, String) -> Unit, onDelete: () -> Unit) {
    var name by remember { mutableStateOf(radio.title) }
    var url by remember { mutableStateOf(radio.url) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Editer") },
        containerColor = Color(0xFF1A1A1A),
        titleContentColor = Color.White,
        textContentColor = Color.White,
        text = {
            Column {
                OutlinedTextField(
                    value = name, onValueChange = { name = it }, label = { Text("Nom") },
                    colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White)
                )
                OutlinedTextField(
                    value = url, onValueChange = { url = it }, label = { Text("URL") },
                    colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White)
                )
            }
        },
        confirmButton = {
            Row {
                TextButton(onClick = onDelete) { Text("Supprimer") }
                Button(onClick = { onConfirm(name, url) }) { Text("OK") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } }
    )
}

@androidx.media3.common.util.UnstableApi
@Composable
fun TrackSelectionDialog(
    player: Player,
    selectedAspectRatio: be.sebo.besoplayer.viewmodel.AspectRatioMode = be.sebo.besoplayer.viewmodel.AspectRatioMode.AUTO,
    onSelectAspectRatio: (be.sebo.besoplayer.viewmodel.AspectRatioMode) -> Unit = {},
    onDismiss: () -> Unit,
    onOpenAppSettings: () -> Unit
) {
    var tracks by remember { mutableStateOf(player.currentTracks) }
    var trackParams by remember { mutableStateOf(player.trackSelectionParameters) }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onTracksChanged(t: Tracks) { tracks = t }
            override fun onTrackSelectionParametersChanged(p: TrackSelectionParameters) { trackParams = p }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Options de lecture") },
        containerColor = Color(0xFF1A1A1A),
        titleContentColor = Color.White,
        textContentColor = Color.White,
        text = {
            LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 400.dp)) {
                item {
                    Text("Audio", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(vertical = 8.dp))
                }
                val audioGroups = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
                if (audioGroups.isEmpty()) {
                    item { Text("Aucune piste audio", color = Color.Gray) }
                } else {
                    audioGroups.forEach { group ->
                        for (i in 0 until group.length) {
                            val format = group.getTrackFormat(i)
                            val isSelected = group.isTrackSelected(i)
                            val langName = getLanguageName(format.language)
                            item {
                                Row(
                                    modifier = Modifier.fillMaxWidth().clickable {
                                        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                                            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, i)).build()
                                    }.padding(vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    RadioButton(selected = isSelected, onClick = null)
                                    Spacer(Modifier.width(8.dp))
                                    Text("$langName (${format.label ?: "Audio"})", color = if (isSelected) MaterialTheme.colorScheme.primary else Color.White)
                                }
                            }
                        }
                    }
                }

                item { Spacer(Modifier.height(16.dp)) }

                item {
                    Text("Sous-titres", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(vertical = 8.dp))
                }
                val isTextDisabled = trackParams.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable {
                            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
                        }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = isTextDisabled, onClick = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Désactivés", color = if (isTextDisabled) MaterialTheme.colorScheme.primary else Color.White)
                    }
                }
                val textGroups = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
                textGroups.forEach { group ->
                    for (i in 0 until group.length) {
                        val format = group.getTrackFormat(i)
                        val isSelected = group.isTrackSelected(i) && !isTextDisabled
                        val langName = getLanguageName(format.language)
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth().clickable {
                                    player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                                        .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, i)).build()
                                }.padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(selected = isSelected, onClick = null)
                                Spacer(Modifier.width(8.dp))
                                Text("$langName (${format.label ?: "Texte"})", color = if (isSelected) MaterialTheme.colorScheme.primary else Color.White)
                            }
                        }
                    }
                }

                item { Spacer(Modifier.height(16.dp)) }

                item {
                    Text("Format d'image", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(vertical = 8.dp))
                }
                be.sebo.besoplayer.viewmodel.AspectRatioMode.entries.forEach { mode ->
                    val isSelected = selectedAspectRatio == mode
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable {
                                onSelectAspectRatio(mode)
                            }.padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = isSelected, onClick = null)
                            Spacer(Modifier.width(8.dp))
                            Text(mode.label, color = if (isSelected) MaterialTheme.colorScheme.primary else Color.White)
                        }
                    }
                }

                item {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 16.dp), color = Color.Gray.copy(alpha = 0.3f))
                    TextButton(
                        onClick = onOpenAppSettings,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Settings, null)
                        Spacer(Modifier.width(8.dp))
                        Text("Paramètres de l'application")
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Fermer") } }
    )
}

private fun getLanguageName(code: String?): String {
    if (code == null || code == "und") return "Inconnu"
    val displayName = try {
        val locale = java.util.Locale.forLanguageTag(code)
        val name = locale.getDisplayLanguage(java.util.Locale.FRANCE)
        if (name.isEmpty() || name == code) {
            java.util.Locale.Builder().setLanguage(code).build().getDisplayLanguage(java.util.Locale.FRANCE)
        } else name
    } catch (e: Exception) {
        code
    }
    return displayName.replaceFirstChar { it.uppercase() }
}

private fun formatTime(ms: Long): String {
    if (ms < 0) return "00:00"
    val totalSeconds = ms / 1000
    val seconds = totalSeconds % 60
    val minutes = (totalSeconds / 60) % 60
    val hours = totalSeconds / 3600
    return if (hours > 0) "%02d:%02d:%02d".format(hours, minutes, seconds) else "%02d:%02d".format(minutes, seconds)
}

@Composable
private fun GestureIndicator(
    icon: ImageVector,
    value: Float,
    isLeftSide: Boolean
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp, vertical = 64.dp),
        contentAlignment = if (isLeftSide) Alignment.CenterStart else Alignment.CenterEnd
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .width(48.dp)
                .background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(24.dp))
                .padding(vertical = 16.dp, horizontal = 8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.height(16.dp))
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .height(150.dp)
                    .background(Color.White.copy(alpha = 0.3f), RoundedCornerShape(2.dp))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(value)
                        .align(Alignment.BottomCenter)
                        .background(Color.White, RoundedCornerShape(2.dp))
                )
            }
        }
    }
}

/** Bouton de l'écran « Lecture sur votre TV » : texte toujours sur une ligne. */
@Composable
private fun BoutonEcranEnvoi(
    texte: String,
    icone: ImageVector,
    couleur: Color,
    modifier: Modifier,
    onClick: () -> Unit
) {
    Button(
        onClick = onClick,
        modifier = modifier,
        colors = ButtonDefaults.buttonColors(containerColor = couleur)
    ) {
        Icon(icone, null)
        Spacer(Modifier.width(8.dp))
        Text(texte, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
    }
}
