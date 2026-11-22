package com.example.besoplayer.ui.screens

import android.app.Activity
import android.util.Log
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.ui.PlayerView
import com.example.besoplayer.viewmodel.PlayerViewModel
import com.example.besoplayer.viewmodel.PlayerUIState
import com.example.besoplayer.viewmodel.Screen
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.activity.compose.BackHandler
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.onFocusedBoundsChanged
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.input.key.*
import androidx.compose.ui.zIndex
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.example.besoplayer.data.model.PlaylistItem
import com.example.besoplayer.ui.AccountMenuScreen
import com.example.besoplayer.ui.components.TvPlaybackControls
import com.example.besoplayer.ui.components.MediaDetailOverlay
import com.example.besoplayer.util.DeviceUtils
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay

@androidx.media3.common.util.UnstableApi
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MainPlayerScreenTv(viewModel: PlayerViewModel) {
    val context = LocalContext.current
    val currentScreen by viewModel.currentScreen.collectAsStateWithLifecycle()
    val currentChannel by viewModel.currentChannel.collectAsStateWithLifecycle()
    val isMenuVisible by viewModel.isMenuVisible.collectAsStateWithLifecycle()
    val isMenuContentVisible by viewModel.isMenuContentVisible.collectAsStateWithLifecycle()
    val isImeActive by viewModel.isImeActive.collectAsStateWithLifecycle()
    val isSplitMode by viewModel.isSplitMode.collectAsStateWithLifecycle()
    val selectedMediaDetail by viewModel.selectedMediaDetail.collectAsStateWithLifecycle()
    val isGlobalSearchOpen by viewModel.isGlobalSearchOpen.collectAsStateWithLifecycle()
    val isDetailsExpanded by viewModel.isDetailsExpanded.collectAsStateWithLifecycle()
    val detailPlaylist by viewModel.detailPlaylist.collectAsStateWithLifecycle()
    val detailCurrentIndex by viewModel.detailCurrentIndex.collectAsStateWithLifecycle()
    val playbackProgressMap by viewModel.playbackProgressMap.collectAsStateWithLifecycle()
    val upcomingEpg by viewModel.upcomingEpg.collectAsStateWithLifecycle()
    val pendingLockedItem by viewModel.pendingLockedItem.collectAsStateWithLifecycle()
    val resumeRequest by viewModel.resumeRequest.collectAsStateWithLifecycle()
    val playerState by viewModel.playerState.collectAsStateWithLifecycle()
    val isWorkInProgress by viewModel.isWorkInProgress.collectAsStateWithLifecycle()
    com.example.besoplayer.ui.components.KeepScreenOn()
    val workMessage by viewModel.workMessage.collectAsStateWithLifecycle()
    val screenStatuses by viewModel.screenStatuses.collectAsStateWithLifecycle()
    val favorites by viewModel.favorites.collectAsStateWithLifecycle()
    
    val isLoading = playerState is PlayerUIState.Loading

    var showAddRadioDialog by remember { mutableStateOf(false) }
    var radioToEdit by remember { mutableStateOf<PlaylistItem?>(null) }
    var groupToDelete by remember { mutableStateOf<String?>(null) }
    var itemWithOptions by remember { mutableStateOf<Pair<PlaylistItem, Boolean>?>(null) }

    val filePickerLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.GetContent()
    ) { uri: android.net.Uri? ->
        uri?.let { viewModel.importRadiosFromM3uUri(it) }
    }
    
    val exoPlayer = viewModel.player
    var lastPreviousPressTime by remember { mutableLongStateOf(0L) }
    val rootFocusRequester = remember { FocusRequester() }
    val sidebarFocusRequester = remember { FocusRequester() }
    val contentFocusRequester = remember { FocusRequester() }
    // Une cible par entrée du menu de gauche, et l'état du focus dans le contenu (PassageCurseur, 21/11/2026)
    val menuFocusRequesters = remember { com.example.besoplayer.util.PassageCurseur.ENTREES.associateWith { FocusRequester() } }
    val focusContenu = remember { com.example.besoplayer.util.EtatFocus() }
    // Entrée du menu qui a le curseur, et la dernière qui l'a eu : c'est là qu'il revient depuis le contenu
    val entreeMenu = remember { com.example.besoplayer.util.EntreeFocalisee() }
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val playbackFocusRequester = remember { FocusRequester() }
    val skipIntroFocusRequester = remember { FocusRequester() }

    val nextEpisodeFocusRequester = remember { FocusRequester() }

    val showSkipIntro by viewModel.showSkipIntro.collectAsStateWithLifecycle()
    val showNextEpisodeSuggestion by viewModel.showNextEpisodeSuggestion.collectAsStateWithLifecycle()

    // Gérer le focus automatique sur le bouton Skip Intro ou Suivant
    LaunchedEffect(showSkipIntro, showNextEpisodeSuggestion, isMenuVisible) {
        if (!isMenuVisible) {
            if (showNextEpisodeSuggestion != null) {
                delay(500)
                try { nextEpisodeFocusRequester.requestFocus() } catch (_: Exception) {}
            } else if (showSkipIntro) {
                delay(500)
                try { skipIntroFocusRequester.requestFocus() } catch (_: Exception) {}
            }
        }
    }

    // Quand les contrôles de lecture s'affichent sans le menu principal, on donne le focus aux boutons de lecture
    LaunchedEffect(isMenuVisible, isMenuContentVisible, currentChannel) {
        if (isMenuVisible && !isMenuContentVisible && currentChannel != null) {
            delay(100)
            try {
                playbackFocusRequester.requestFocus()
            } catch (e: Exception) {
                Log.e("TV", "Playback focus request failed", e)
            }
        }
    }

    // Plein écran sans fiche ni recherche par-dessus : la racine reprend le curseur (touches de lecture). Quand
    // l'élément qui l'avait disparaît (fiche refermée par une vidéo envoyée du téléphone, barre de lecture masquée),
    // Compose ne le donne à personne et le premier appui de la télécommande se perdait (21/11/2026).
    // Les boutons « Passer le générique » et « Épisode suivant » le reprennent ensuite, 500 ms plus tard.
    val pleinEcranLibre = !isMenuVisible && currentChannel != null && selectedMediaDetail == null && !isGlobalSearchOpen
    LaunchedEffect(pleinEcranLibre) {
        if (pleinEcranLibre) {
            delay(100)
            try { rootFocusRequester.requestFocus() } catch (_: Exception) {}
        }
    }

    // Minuteur d'inactivité pour cacher les contrôles
    LaunchedEffect(isMenuVisible, isMenuContentVisible, currentChannel, currentScreen, isImeActive) {
        if (isMenuVisible && !isMenuContentVisible && currentChannel != null 
            && currentScreen != Screen.ACCOUNTS && currentScreen != Screen.SETTINGS && !isImeActive) {
            delay(15000L) // 15 secondes
            viewModel.hideMenu()
        }
    }

    val showTrackSelectionByVm by viewModel.showTrackSelection.collectAsStateWithLifecycle()
    val aspectRatioMode by viewModel.aspectRatioMode.collectAsStateWithLifecycle()
    var showTrackSettingsGlobal by remember { mutableStateOf(false) }

    LaunchedEffect(showTrackSelectionByVm) {
        if (showTrackSelectionByVm) {
            showTrackSettingsGlobal = true
            viewModel.hideTrackSelection()
        }
    }

    var showExitConfirmation by remember { mutableStateOf(false) }

    val scope = rememberCoroutineScope()

    // Ramène un curseur perdu (sur la racine invisible) : d'abord l'entrée ouverte du menu, toujours affichée
    // avec le menu, puis un vrai déplacement vers la droite pour entrer dans le contenu. S'il n'y entre pas,
    // il reste visible sur le menu.
    fun ramenerCurseur() {
        scope.launch {
            kotlinx.coroutines.delay(50)
            val entree = menuFocusRequesters[entreeMenu.retour(currentScreen)]
            try { entree?.requestFocus() } catch (_: Exception) { return@launch }
            kotlinx.coroutines.delay(80)
            try { contentFocusRequester.requestFocus() } catch (_: Exception) {}
            kotlinx.coroutines.delay(150)
            if (!focusContenu.actif) {
                try { entree?.requestFocus() } catch (_: Exception) {}
            }
        }
    }

    // Filet de sécurité : curseur dans le contenu mais sur aucun élément visible (pas de position à l'écran)
    // pendant une demi-seconde : retour sur l'entrée ouverte du menu, où il se voit toujours.
    val surveillanceCurseur = remember { object { var job: kotlinx.coroutines.Job? = null } }
    fun surveillerCurseurVisible() {
        if (surveillanceCurseur.job?.isActive == true) return
        surveillanceCurseur.job = scope.launch {
            kotlinx.coroutines.delay(500)
            if (focusContenu.actif && !focusContenu.visible) {
                // Un nouvel essai par la règle d'entrée de l'écran, puis le menu s'il le faut
                // (en repassant par le menu : une demande à un écran qui croit déjà avoir le curseur ne fait rien)
                Log.w("TV", "Curseur : dans le contenu sans élément visible, nouvel essai")
                val entree = menuFocusRequesters[entreeMenu.retour(currentScreen)]
                try { entree?.requestFocus() } catch (_: Exception) {}
                kotlinx.coroutines.delay(80)
                try { contentFocusRequester.requestFocus() } catch (_: Exception) {}
                kotlinx.coroutines.delay(500)
                if (focusContenu.actif && !focusContenu.visible) {
                    Log.w("TV", "Curseur : toujours invisible, retour au menu")
                    try { entree?.requestFocus() } catch (_: Exception) {}
                }
            }
        }
    }

    // Taille de la fenêtre, pour savoir si l'élément qui a le curseur est bien à l'écran
    val vueAndroid = androidx.compose.ui.platform.LocalView.current

    BackHandler(enabled = true) {
        val handled = viewModel.handleBack()
        if (!handled) {
            if (currentScreen == Screen.HOME) {
                showExitConfirmation = true
            } else {
                (context as? Activity)?.finish()
            }
        } else {
            // Si le retour a été géré, poser le focus sur le contenu, en insistant tant qu'aucun élément ne l'a
            // (un seul essai après 200 ms laissait parfois le curseur nulle part, voir PassageCurseur)
            scope.launch {
                delay(200)
                com.example.besoplayer.util.PassageCurseur.insister(
                    aLeFocus = { focusContenu.actif },
                    demander = { contentFocusRequester.requestFocus() }
                )
            }
        }
    }

    if (showExitConfirmation) {
        AlertDialog(
            onDismissRequest = { showExitConfirmation = false },
            title = { Text("Quitter l'application") },
            text = { Text("Voulez-vous vraiment quitter BesoPlayer ?") },
            confirmButton = {
                TextButton(onClick = { 
                    showExitConfirmation = false
                    (context as? Activity)?.finish() 
                }) { Text("Quitter") }
            },
            dismissButton = {
                TextButton(onClick = { showExitConfirmation = false }) { Text("Annuler") }
            }
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            // La racine elle-même prend le curseur en plein écran (touches de lecture). Menu affiché, ce curseur
            // est invisible et les flèches ne le font pas repartir : on le ramène sur l'entrée ouverte du menu,
            // puis dans le contenu (21/11/2026, PassageCurseur).
            .onFocusChanged { etat ->
                if (etat.isFocused) {
                    val menuAffiche = isSplitMode || (isMenuVisible && isMenuContentVisible)
                    Log.w("TV", "Curseur : racine${if (menuAffiche) ", menu affiché : je le ramène" else ""}")
                    if (menuAffiche) ramenerCurseur()
                }
            }
            .focusRequester(rootFocusRequester)
            .focusable()
            .onKeyEvent { event ->
                if (event.type == KeyEventType.KeyUp) {
                    when (event.key) {
                        Key.DirectionCenter, 
                        Key.Enter,
                        Key.Menu -> {
                            if (!isMenuVisible) {
                                viewModel.showMenu()
                                true
                            } else {
                                false
                            }
                        }
                        Key.DirectionUp -> {
                            if (!isMenuVisible) {
                                if (showSkipIntro) {
                                    viewModel.skipIntro()
                                } else {
                                    viewModel.playPrevious()
                                }
                                true
                            } else false
                        }
                        Key.DirectionDown -> {
                            if (!isMenuVisible) {
                                viewModel.playNext()
                                true
                            } else false
                        }
                        Key.MediaPrevious, Key.MediaRewind -> {
                            if (currentChannel != null) {
                                val currentTime = System.currentTimeMillis()
                                if (currentTime - lastPreviousPressTime < 500) {
                                    viewModel.playPrevious()
                                } else {
                                    exoPlayer.seekTo(0)
                                }
                                lastPreviousPressTime = currentTime
                                true
                            } else false
                        }
                        Key.MediaNext, Key.MediaFastForward -> {
                            if (currentChannel != null) {
                                viewModel.playNext()
                                true
                            } else false
                        }
                        Key.MediaPlay -> {
                            exoPlayer.play()
                            true
                        }
                        Key.MediaPause -> {
                            exoPlayer.pause()
                            true
                        }
                        Key.MediaPlayPause -> {
                            if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                            true
                        }
                        Key.MediaStop -> {
                            viewModel.stopAndShowMenu()
                            true
                        }
                        else -> false
                    }
                } else false
            }
    ) {
        // 1. UNIQUE AndroidView / PlayerView réutilisé en permanence pour préserver la SurfaceView et le décodeur matériel TV
        Box(
            modifier = if (isSplitMode) {
                Modifier
                    .padding(start = 500.dp)
                    .fillMaxWidth()
                    .height(260.dp)
                    .background(Color.Black)
            } else {
                Modifier.fillMaxSize()
            }
        ) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        player = exoPlayer
                        useController = false
                        // Le lecteur ne prend jamais le curseur : les touches passent par la racine Compose.
                        // Sinon un focus perdu pouvait tomber sur lui, où les flèches ne font rien (21/11/2026).
                        isFocusable = false
                        isFocusableInTouchMode = false
                        descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
                    }
                },
                update = { view ->
                    if (view.player != exoPlayer) {
                        view.player = exoPlayer
                    }
                    viewModel.applyAspectRatioMode(view, aspectRatioMode)
                },
                modifier = Modifier.fillMaxSize()
            )
        }

        // Guide EPG en mode Split sous la vidéo
        if (isSplitMode) {
            val channelEpgPrograms by viewModel.currentChannelEpgPrograms.collectAsStateWithLifecycle()
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 500.dp, top = 260.dp)
                    .background(Color.Black)
            ) {
                SplitEpgPanel(
                    programs = channelEpgPrograms,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(12.dp)
                )
            }
        }

        // Menu de gauche : quand le curseur y entre depuis l'extérieur (flèche gauche depuis le contenu, écran qui
        // vise « Accueil » par left = sidebarFocusRequester, filets de sécurité), il va DIRECTEMENT sur la dernière
        // entrée où il se trouvait, ou sur l'entrée de l'écran ouvert (PassageCurseur.entreeDeRetour).
        // La demande est faite dans la règle d'entrée elle-même, sans attendre : Compose (1.12.1, FocusTargetNode.
        // fetchCustomEnterOrExit) voit le curseur changer de cible et abandonne l'entrée qu'il visait, qui ne
        // s'allume donc jamais (Sébastien, 21/11/2026 : « le curseur passe par un menu intermédiaire »).
        // Les déplacements haut et bas DANS le menu ne passent pas par cette règle. Si la demande échoue,
        // l'entrée choisie par Compose garde le curseur. Ordre voulu : règle, puis groupe (elle s'applique au groupe).
        val retourMenu = Modifier
            .focusProperties {
                onEnter = {
                    val cible = menuFocusRequesters[entreeMenu.retour(currentScreen)]
                    try { cible?.requestFocus() } catch (_: Exception) {}
                }
            }
            .focusGroup()

        // Contenu à droite du menu : on suit son focus (PassageCurseur). La flèche gauche qui en sort est
        // dirigée par la règle d'entrée du menu (retourMenu) ; filet 60 ms plus tard si le curseur s'est perdu.
        @OptIn(ExperimentalFoundationApi::class)
        val suiviFocusContenu = Modifier
            // Position à l'écran de l'élément du contenu qui a le curseur (filet de sécurité ci-dessus)
            .onFocusedBoundsChanged { coordonnees ->
                val r = coordonnees?.takeIf { it.isAttached }?.boundsInRoot()
                val visible = r != null && r.width > 1f && r.height > 1f && r.right > 0f && r.bottom > 0f &&
                    r.left < vueAndroid.width && r.top < vueAndroid.height
                focusContenu.visible = visible
                if (!visible && focusContenu.actif && surveillanceCurseur.job?.isActive != true) surveillerCurseurVisible()
            }
            .onFocusChanged {
                val vientDEntrer = it.hasFocus && !focusContenu.actif
                focusContenu.actif = it.hasFocus
                if (!it.hasFocus) focusContenu.visible = false
                // Une seule surveillance à la fois : son propre nouvel essai ne doit pas la relancer
                // (constaté le 21/11 : boucle d'essais toutes les 0,6 s sur l'accueil, curseur qui clignote)
                if (vientDEntrer && surveillanceCurseur.job?.isActive != true) surveillerCurseurVisible()
            }
            .onKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionLeft) {
                    if (focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Left)) {
                        scope.launch {
                            delay(60)
                            // Seulement si le curseur n'est ni dans le contenu ni sur le menu : sinon la règle
                            // d'entrée l'a déjà posé au bon endroit, et le redemander le ferait sauter.
                            if (!focusContenu.actif && entreeMenu.ecran == null) {
                                Log.w("TV", "Curseur : sorti du contenu sans être sur le menu, je le ramène")
                                try { menuFocusRequesters[entreeMenu.retour(currentScreen)]?.requestFocus() } catch (_: Exception) {}
                            }
                        }
                    }
                    true
                } else false
            }

        // 2. Interface TV : Menu Complet
        if (isSplitMode) {
            // Mode Split : Menu complet à gauche (500.dp sur fond noir opaque)
            Box(
                modifier = Modifier
                    .width(500.dp)
                    .fillMaxHeight()
                    .background(Color.Black)
            ) {
                Row(modifier = Modifier.fillMaxSize()) {
                    // Sidebar de navigation (règle d'entrée : retour direct sur la bonne entrée)
                    Box(modifier = Modifier.fillMaxHeight().then(retourMenu)) {
                        TvNavigationRail(
                            viewModel = viewModel,
                            sidebarFocusRequester = sidebarFocusRequester,
                            contentFocusRequester = contentFocusRequester,
                            menuFocusRequesters = menuFocusRequesters,
                            focusContenu = focusContenu,
                            entreeFocalisee = entreeMenu
                        )
                    }

                    // Contenu principal
                    Box(modifier = Modifier
                        .fillMaxSize()
                        .padding(PaddingValues(start = 0.dp, top = 8.dp, bottom = 8.dp, end = 8.dp))
                        .then(suiviFocusContenu)
                    ) {
                        TvMenuContent(
                            currentScreen = currentScreen,
                            viewModel = viewModel,
                            contentFocusRequester = contentFocusRequester,
                            showAddRadioDialog = { showAddRadioDialog = true },
                            filePickerLauncher = filePickerLauncher,
                            radioToEdit = { radioToEdit = it },
                            groupToDelete = { groupToDelete = it },
                            itemWithOptions = { itemWithOptions = it },
                            isSplitMode = true
                        )
                    }
                }
            }
        } else if (isMenuVisible && isMenuContentVisible) {
            // Mode Normal : Menu complet semi-transparent sur tout l'écran
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = Color.Black.copy(alpha = 0.8f)
            ) {
                Row(modifier = Modifier.fillMaxSize()) {
                    // Sidebar de navigation
                    Box(modifier = Modifier
                        .fillMaxHeight()
                        // Règle d'entrée du menu (retour direct sur la bonne entrée), AVANT le blocage : le blocage
                        // placé après le groupe s'applique ainsi toujours aux entrées elles-mêmes, comme avant
                        .then(retourMenu)
                        // Bloque seulement (recherche ou fiche ouverte) : « canFocus = vrai » ici rendait le cadre
                        // de l'écran enfant lui-même sélectionnable, à la place de ses éléments (curseur invisible,
                        // 21/11/2026 : les propriétés d'un parent s'appliquent après celles du focusGroup de l'enfant)
                        .focusProperties { if (isGlobalSearchOpen || selectedMediaDetail != null) canFocus = false }
                    ) {
                        TvNavigationRail(
                            viewModel = viewModel,
                            sidebarFocusRequester = sidebarFocusRequester,
                            contentFocusRequester = contentFocusRequester,
                            menuFocusRequesters = menuFocusRequesters,
                            focusContenu = focusContenu,
                            entreeFocalisee = entreeMenu
                        )
                    }

                    // Contenu principal
                    Box(modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp)
                        // Bloque seulement (recherche ou fiche ouverte) : « canFocus = vrai » ici rendait le cadre
                        // de l'écran enfant lui-même sélectionnable, à la place de ses éléments (curseur invisible,
                        // 21/11/2026 : les propriétés d'un parent s'appliquent après celles du focusGroup de l'enfant)
                        .focusProperties { if (isGlobalSearchOpen || selectedMediaDetail != null) canFocus = false }
                        .then(suiviFocusContenu)
                    ) {
                        TvMenuContent(
                            currentScreen = currentScreen,
                            viewModel = viewModel,
                            contentFocusRequester = contentFocusRequester,
                            sidebarFocusRequester = sidebarFocusRequester,
                            showAddRadioDialog = { showAddRadioDialog = true },
                            filePickerLauncher = filePickerLauncher,
                            radioToEdit = { radioToEdit = it },
                            groupToDelete = { groupToDelete = it },
                            itemWithOptions = { itemWithOptions = it },
                            isSplitMode = false
                        )
                    }
                }
            }
        }

        // 3. Interface TV : Contrôles de lecture (Barre basse)
        if (isMenuVisible && !isMenuContentVisible && currentChannel != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = 48.dp)
                    .focusProperties {
                        // Bloque seulement, sans rendre sélectionnable le cadre de la barre de lecture (21/11/2026)
                        if (isGlobalSearchOpen || selectedMediaDetail != null) canFocus = false
                        up = if (showSkipIntro) skipIntroFocusRequester else FocusRequester.Default
                    },
                contentAlignment = Alignment.BottomCenter
            ) {
                TvPlaybackControls(
                    player = exoPlayer,
                    title = currentChannel?.let { viewModel.getFormattedTitleForItem(it) },
                    viewModel = viewModel,
                    playFocusRequester = playbackFocusRequester
                )
            }
        }

        // 4. Overlays (Détails, Parental, Resume, Recherche Globale)
        if (isGlobalSearchOpen) {
            com.example.besoplayer.ui.components.GlobalSearchOverlay(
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
                }
            )
        }

        selectedMediaDetail?.let { detail ->
            MediaDetailOverlay(
                items = detailPlaylist,
                initialIndex = detailCurrentIndex,
                currentDetail = detail,
                playbackProgressMap = playbackProgressMap,
                getUniversalId = { viewModel.getUniversalId(it) },
                isDetailsExpanded = isDetailsExpanded,
                onToggleDetailsExpanded = { viewModel.toggleDetailsExpanded() },
                onItemChange = { viewModel.switchDetailItem(it) },
                showSearchButton = currentScreen == Screen.HOME,
                onSearch = { item -> viewModel.searchForItem(item) },
                onPlay = { episodeOrMovie ->
                    viewModel.dismissMediaDetail(forPlayback = true)
                    viewModel.playMediaDirectly(episodeOrMovie)
                },
                onPlayExternal = { item -> viewModel.dismissMediaDetail(forPlayback = true); viewModel.playWithExternalPlayer(item) },
                onDownload = { item -> viewModel.downloadItem(item) },
                onClose = { viewModel.dismissMediaDetail(forPlayback = false) }
            )
        }

        // 5. Skip Intro / Next Episode Buttons (TV Overlay)
        if (!isMenuContentVisible) {
            Box(
                modifier = Modifier.fillMaxSize().padding(end = 64.dp, bottom = 120.dp),
                contentAlignment = Alignment.BottomEnd
            ) {
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    if (showNextEpisodeSuggestion != null) {
                        Surface(
                            modifier = Modifier
                                .scale(1.1f)
                                .focusRequester(nextEpisodeFocusRequester)
                                .focusProperties {
                                    down = if (isMenuVisible) playbackFocusRequester else FocusRequester.Default
                                }
                                .focusable()
                                .clickable { viewModel.playNext() },
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.9f),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(3.dp, Color.White),
                            tonalElevation = 8.dp
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                                horizontalAlignment = Alignment.End
                            ) {
                                Text("ÉPISODE SUIVANT", color = Color.White, fontWeight = FontWeight.Black, fontSize = 12.sp)
                                Spacer(Modifier.height(4.dp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = viewModel.getFormattedTitleForItem(showNextEpisodeSuggestion!!),
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 16.sp
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Icon(Icons.Default.SkipNext, null, tint = Color.White)
                                }
                            }
                        }
                    }

                    if (showSkipIntro) {
                        Surface(
                            modifier = Modifier
                                .scale(1.1f)
                                .focusRequester(skipIntroFocusRequester)
                                .focusProperties {
                                    down = if (isMenuVisible) playbackFocusRequester else FocusRequester.Default
                                    up = if (showNextEpisodeSuggestion != null) nextEpisodeFocusRequester else FocusRequester.Default
                                }
                                .focusable()
                                .combinedClickable(
                                    onClick = { viewModel.skipIntro() },
                                    onLongClick = { viewModel.setIntroDurationForCurrentSeries() }
                                ),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.8f),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(3.dp, Color.White),
                            tonalElevation = 8.dp
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.KeyboardArrowUp, null, tint = Color.Black)
                                Spacer(Modifier.width(8.dp))
                                Icon(Icons.Default.FastForward, null, tint = Color.Black)
                                Spacer(Modifier.width(12.dp))
                                Text("PASSER L'INTRO", color = Color.Black, fontWeight = FontWeight.Black)
                            }
                        }
                    }
                }
            }
        }

        pendingLockedItem?.let { _ ->
            ParentalControlDialog(
                onConfirm = { pin -> viewModel.unlockParental(pin) },
                onDismiss = { viewModel.cancelUnlock() }
            )
        }

        resumeRequest?.let { (item, pos) ->
            val totalSeconds = pos / 1000
            val minutes = totalSeconds / 60
            val seconds = totalSeconds % 60
            val timeStr = "%02d:%02d".format(minutes, seconds)

            AlertDialog(
                onDismissRequest = { viewModel.cancelResume() },
                title = { Text("Reprendre la lecture") },
                text = { Text("Voulez-vous reprendre \"${item.title}\" là où vous vous étiez arrêté ? ($timeStr)") },
                containerColor = Color(0xFF1A1A1A),
                titleContentColor = Color.White,
                textContentColor = Color.White,
                confirmButton = {
                    Button(onClick = { viewModel.confirmResume() }) { Text("Reprendre") }
                },
                dismissButton = {
                    TextButton(onClick = { viewModel.cancelResume() }) { Text("Recommencer") }
                }
            )
        }

        if (showTrackSettingsGlobal) {
            com.example.besoplayer.ui.components.TvTrackSelectionDialog(
                player = exoPlayer,
                viewModel = viewModel,
                onDismiss = { showTrackSettingsGlobal = false }
            )
        }

        val errorMessage = (playerState as? PlayerUIState.Error)?.message
        /*errorMessage?.let { msg ->
            AlertDialog(
                onDismissRequest = { viewModel.clearError() },
                title = { Text("Erreur de lecture") },
                text = { Text(msg) },
                containerColor = Color(0xFF1A1A1A),
                titleContentColor = Color.White,
                textContentColor = Color.White,
                confirmButton = {
                    Button(onClick = { viewModel.clearError() }) { Text("OK") }
                }
            )
        }*/

        if (showAddRadioDialog) {
            AddRadioDialog(
                onDismiss = { showAddRadioDialog = false },
                onConfirm = { name, url ->
                    viewModel.addRadio(name, url)
                    showAddRadioDialog = false
                }
            )
        }

        radioToEdit?.let { radio ->
            EditRadioDialog(
                radio = radio,
                onDismiss = { radioToEdit = null },
                onConfirm = { name, url ->
                    viewModel.updateRadio(radio.id, name, url)
                    radioToEdit = null
                },
                onDelete = {
                    viewModel.deleteRadio(radio.id)
                    radioToEdit = null
                }
            )
        }

        itemWithOptions?.let { (item, inHistory) ->
            AlertDialog(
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
                        Button(modifier = Modifier.fillMaxWidth(), onClick = { viewModel.playWithExternalPlayer(item); itemWithOptions = null }) { Text("Lire avec VLC") }
                        if (inHistory) Button(modifier = Modifier.fillMaxWidth(), onClick = { viewModel.removeFromHistory(item); itemWithOptions = null }) { Text("Supprimer l'historique") }
                        if (viewModel.isMovieItem(item) || viewModel.isSeriesItem(item)) Button(modifier = Modifier.fillMaxWidth(), onClick = { viewModel.downloadItem(item); itemWithOptions = null }) { Text("Télécharger") }
                    }
                },
                confirmButton = { TextButton(onClick = { itemWithOptions = null }) { Text("Fermer") } }
            )
        }

        groupToDelete?.let { groupName ->
            AlertDialog(
                onDismissRequest = { groupToDelete = null },
                title = { Text("Supprimer la liste") },
                text = { Text("Voulez-vous vraiment supprimer l'intégralité de la liste \"$groupName\" ? Cette action est irréversible.") },
                containerColor = Color(0xFF1A1A1A),
                titleContentColor = Color.White,
                textContentColor = Color.White,
                confirmButton = {
                    Button(
                        onClick = { 
                            viewModel.deleteRadioGroup(groupName)
                            groupToDelete = null 
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                    ) { Text("Tout supprimer") }
                },
                dismissButton = {
                    TextButton(onClick = { groupToDelete = null }) { Text("Annuler") }
                }
            )
        }

        if (isLoading && (playerState as? PlayerUIState.Loading)?.message == null) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            }
        }

        val currentStatus = screenStatuses[currentScreen]
        var showTimeout by remember { mutableStateOf(true) }
        // workMessage dans les clés : un nouveau travail se montre de nouveau après la minute d'un précédent
        LaunchedEffect(isWorkInProgress, isLoading, errorMessage, currentStatus, workMessage) {
            if (isWorkInProgress || isLoading || errorMessage != null || currentStatus != null) {
                showTimeout = true
                delay(60000)
                showTimeout = false
            }
        }

        if (isMenuVisible && showTimeout && (isWorkInProgress || (isLoading && (playerState as? PlayerUIState.Loading)?.message != null) || errorMessage != null || currentStatus != null)) {
            Box(
                modifier = Modifier.fillMaxSize().padding(24.dp).zIndex(1000f),
                contentAlignment = Alignment.BottomEnd
            ) {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = if (errorMessage != null || currentStatus?.contains("❌") == true) 
                            Color(0xFF330000).copy(alpha = 0.9f) 
                            else Color(0xFF1A1A1A).copy(alpha = 0.9f)
                    ),
                    shape = RoundedCornerShape(12.dp),
                    elevation = CardDefaults.cardElevation(defaultElevation = 6.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        if (errorMessage != null || currentStatus?.contains("❌") == true) {
                            androidx.compose.material3.Icon(Icons.Default.Error, null, tint = Color.Red, modifier = Modifier.size(28.dp))
                        } else if (currentStatus?.contains("✅") == true) {
                            androidx.compose.material3.Icon(Icons.Default.CheckCircle, null, tint = Color.Green, modifier = Modifier.size(28.dp))
                        } else {
                            CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
                        }
                        
                        Text(
                            text = errorMessage ?: currentStatus ?: workMessage ?: (playerState as? PlayerUIState.Loading)?.message ?: "Chargement...",
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            modifier = Modifier.weight(1f, fill = false)
                        )

                        IconButton(onClick = { 
                            if (errorMessage != null) viewModel.clearError()
                            viewModel.clearStatus(currentScreen)
                            viewModel.dismissWorkProgress()
                        }) {
                            androidx.compose.material3.Icon(Icons.Default.Close, null, tint = Color.White.copy(alpha = 0.7f))
                        }
                    }
                }
            }
        }
    }
}


@androidx.media3.common.util.UnstableApi
@Composable
fun TvNavigationRail(
    viewModel: PlayerViewModel,
    sidebarFocusRequester: FocusRequester,
    contentFocusRequester: FocusRequester,
    menuFocusRequesters: Map<Screen, FocusRequester>,
    focusContenu: com.example.besoplayer.util.EtatFocus,
    // Entrée du menu qui a le curseur (null si aucune) : on cesse d'insister si la personne bouge dans le menu.
    // Tenue par MainPlayerScreenTv, dont la règle d'entrée du menu ramène le curseur sur la dernière entrée.
    entreeFocalisee: com.example.besoplayer.util.EntreeFocalisee
) {
    val currentScreen by viewModel.currentScreen.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current

    // Passe le curseur au contenu en vérifiant qu'il s'y pose vraiment (PassageCurseur, 21/11/2026), au lieu de
    // l'ancien right = contentFocusRequester sans vérification. En dernier recours, il reste visible sur le menu.
    fun passerAuContenu(depuis: Screen, attente: Long) {
        scope.launch {
            if (attente > 0) kotlinx.coroutines.delay(attente)
            val entree = menuFocusRequesters[depuis]
            val fini = com.example.besoplayer.util.PassageCurseur.insister(
                aLeFocus = {
                    val ailleurs = entreeFocalisee.ecran
                    focusContenu.actif || (ailleurs != null && ailleurs != depuis)
                },
                // Le cadre de l'écran applique sa règle d'entrée (HomeDashboard, ChannelListScreen, SettingsScreen,
                // AccountMenuScreen) : c'est elle qui choisit le bon élément.
                demander = { contentFocusRequester.requestFocus() },
                // 3 s : pendant un chargement, l'écran retient le curseur sur le menu (jusqu'à 2,5 s, util/MemoireCurseur)
                // puis le prend dès que ses lignes arrivent. L'insistance cesse dès qu'on bouge dans le menu.
                essais = 30
            )
            if (!fini) {
                Log.w("TV", "Curseur : le contenu n'a pas pris le focus, il reste sur le menu")
                try { entree?.requestFocus() } catch (_: Exception) {}
            }
        }
    }

    val onNavItemClick = { s: Screen ->
        viewModel.navigateTo(s)
        passerAuContenu(s, 150)
    }

    val entrees = listOf(
        Triple(Screen.HOME, Icons.Default.Home, "Accueil"),
        Triple(Screen.CHANNELS, Icons.Default.LiveTv, "Chaînes"),
        Triple(Screen.MOVIES, Icons.Default.Movie, "Films"),
        Triple(Screen.SERIES, Icons.Default.Tv, "Séries"),
        Triple(Screen.RADIO, Icons.Default.Radio, "Radio"),
        Triple(Screen.ACCOUNTS, Icons.Default.AccountCircle, "Comptes"),
        Triple(Screen.SETTINGS, Icons.Default.Settings, "Réglages")
    )

    NavigationRail(
        containerColor = Color.Transparent,
        contentColor = Color.White,
        modifier = Modifier
            .width(100.dp) // Un peu plus large pour TV
            .fillMaxHeight()
    ) {
        Spacer(Modifier.height(16.dp))

        entrees.forEach { (ecran, icone, libelle) ->
            if (ecran == Screen.ACCOUNTS) Spacer(Modifier.weight(1f))
            val cible = menuFocusRequesters.getValue(ecran)
            TvNavigationItem(
                selected = currentScreen == ecran,
                icon = icone,
                label = libelle,
                onClick = { onNavItemClick(ecran) },
                onDroite = { passerAuContenu(ecran, 0) },
                onFocusChange = { focalise ->
                    if (focalise) entreeFocalisee.prise(ecran, currentScreen)
                    else entreeFocalisee.quittee(ecran)
                },
                // « Accueil » garde aussi la cible historique du menu (sidebarFocusRequester, utilisée ailleurs)
                modifier = if (ecran == Screen.HOME) Modifier.focusRequester(sidebarFocusRequester).focusRequester(cible)
                           else Modifier.focusRequester(cible)
            )
        }
    }
}

@Composable
fun TvNavigationItem(
    selected: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onDroite: () -> Unit,
    onFocusChange: (Boolean) -> Unit = {}
) {
    var isFocused by remember { mutableStateOf(false) }
    val scale by androidx.compose.animation.core.animateFloatAsState(if (isFocused) 1.2f else 1f)
    val containerColor by androidx.compose.animation.animateColorAsState(
        if (isFocused) MaterialTheme.colorScheme.primary
        else if (selected) Color.White.copy(alpha = 0.15f)
        else Color.Transparent
    )
    
    NavigationRailItem(
        selected = selected,
        onClick = onClick,
        modifier = modifier
            .scale(scale)
            // Flèche droite : passage vérifié vers le contenu (PassageCurseur), au lieu de right = contentFocusRequester
            // qui confiait le focus au cadre de l'écran et le perdait quand l'élément visé n'était pas prêt
            .onPreviewKeyEvent { event ->
                if (event.key == Key.DirectionRight) {
                    if (event.type == KeyEventType.KeyDown) onDroite()
                    true
                } else false
            }
            .onFocusChanged { isFocused = it.isFocused; onFocusChange(it.isFocused) }
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .background(containerColor, RoundedCornerShape(12.dp))
            .then(
                if (isFocused) Modifier.border(2.dp, Color.White, RoundedCornerShape(12.dp))
                else Modifier
            ),
        icon = {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (isFocused) Color.White else if (selected) MaterialTheme.colorScheme.primary else Color.Gray,
                modifier = Modifier.size(28.dp)
            )
        },
        label = {
            Text(
                text = label,
                color = if (isFocused) Color.White else if (selected) Color.White else Color.Gray,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                fontWeight = if (isFocused || selected) FontWeight.ExtraBold else FontWeight.Normal
            )
        },
        alwaysShowLabel = true,
        colors = NavigationRailItemDefaults.colors(
            selectedIconColor = Color.White,
            unselectedIconColor = Color.Gray,
            indicatorColor = Color.Transparent
        )
    )
}

@androidx.media3.common.util.UnstableApi
@Composable
fun TvMenuContent(
    currentScreen: Screen,
    viewModel: PlayerViewModel,
    contentFocusRequester: FocusRequester,
    showAddRadioDialog: () -> Unit,
    filePickerLauncher: androidx.activity.result.ActivityResultLauncher<String>,
    radioToEdit: (PlaylistItem) -> Unit,
    groupToDelete: (String) -> Unit,
    itemWithOptions: (Pair<PlaylistItem, Boolean>) -> Unit,
    isSplitMode: Boolean,
    sidebarFocusRequester: FocusRequester? = null
) {
    val upcomingEpg by viewModel.upcomingEpg.collectAsStateWithLifecycle()
    val isInsideFolder by viewModel.isInsideFolder.collectAsStateWithLifecycle()
    
    when (currentScreen) {
        Screen.HOME -> HomeDashboard(
            viewModel = viewModel, 
            onClose = { viewModel.hideMenu() },
            sidebarFocusRequester = sidebarFocusRequester,
            modifier = Modifier.focusRequester(contentFocusRequester)
        )
        Screen.CHANNELS, Screen.MOVIES, Screen.SERIES, Screen.RADIO, Screen.FAVORITES -> {
            val channels by viewModel.filteredPlaylist.collectAsStateWithLifecycle()
            val groupedChannels by viewModel.groupedPlaylist.collectAsStateWithLifecycle()
            val folderItems by viewModel.folderItemsList.collectAsStateWithLifecycle()
            val selectedChannel by viewModel.currentChannel.collectAsStateWithLifecycle()
            val previewDetail by viewModel.previewDetail.collectAsStateWithLifecycle()
            val favorites by viewModel.favorites.collectAsStateWithLifecycle()
            val epgMap by viewModel.epgMap.collectAsStateWithLifecycle()
            val playbackProgressMap by viewModel.playbackProgressMap.collectAsStateWithLifecycle()
            val seriesProgressMap by viewModel.seriesProgressMap.collectAsStateWithLifecycle()
            val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
            val currentFolderTitle by viewModel.currentFolderTitle.collectAsStateWithLifecycle()
            val screenStatuses by viewModel.screenStatuses.collectAsStateWithLifecycle()
            val currentAccount by viewModel.currentAccount.collectAsStateWithLifecycle()

            val screenTitle = if (isInsideFolder && currentFolderTitle.isNotBlank()) {
                currentFolderTitle
            } else {
                when(currentScreen) {
                    Screen.CHANNELS -> "Chaînes"
                    Screen.MOVIES -> "Films"
                    Screen.SERIES -> "Séries"
                    Screen.RADIO -> "Radios"
                    Screen.FAVORITES -> "Favoris"
                    else -> ""
                }
            }

            ChannelListScreen(
                viewModel = viewModel,
                channels = channels,
                groupedChannelsInput = groupedChannels,
                foldersInput = folderItems,
                currentChannel = selectedChannel,
                previewDetail = previewDetail,
                favorites = favorites,
                epgMap = epgMap,
                playbackProgressMap = playbackProgressMap,
                seriesProgressMap = seriesProgressMap,
                searchQuery = searchQuery,
                screenTitle = screenTitle,
                statusMessage = screenStatuses[currentScreen],
                onSearchQueryChange = { viewModel.setSearchQuery(it) },
                onChannelClick = { viewModel.playChannel(it) },
                onFocusItem = { 
                    val isSeriesOrMovie = viewModel.isSeriesItem(it) || viewModel.isMovieItem(it)
                    val isCategory = it.id.contains("_cat_") || it.id.contains("_category_") || it.id.contains("_root_")
                    if (it.id.startsWith("folder_") && (!isSeriesOrMovie || isCategory)) {
                        viewModel.clearPreviewItem()
                    } else {
                        viewModel.updatePreviewItem(it)
                    }
                },
                onToggleFavorite = { viewModel.toggleFavorite(it) },

                onAddRadio = if (currentScreen == Screen.RADIO) { showAddRadioDialog } else null,
                onImportRadioFile = if (currentScreen == Screen.RADIO) { { 
                    try {
                        filePickerLauncher.launch("*/*") 
                    } catch (e: Exception) {
                        viewModel.importRadiosFromLocal()
                    }
                } } else null,
                onEditRadio = if (currentScreen == Screen.RADIO) { radioToEdit } else null,
                onDeleteGroup = if (currentScreen == Screen.RADIO) { groupToDelete } else null,
                onBackToFolders = if (isInsideFolder) { { viewModel.backToFolders() } } else null,
                onOpenEpgGuide = if (currentScreen == Screen.CHANNELS) { { viewModel.navigateTo(Screen.EPG_GUIDE) } } else null,
                onItemLongClick = { item, inHistory ->
                    itemWithOptions(item to inHistory)
                },
                onClearHistory = { viewModel.clearHistoryForCategory(currentScreen) },
                onPinFolder = { title, id, group -> viewModel.pinFolderToHome(title, id, currentScreen.name, group, currentAccount?.id) },
                isSplitMode = isSplitMode,
                sidebarFocusRequester = sidebarFocusRequester,
                onClose = { viewModel.hideMenu() },
                modifier = Modifier.focusRequester(contentFocusRequester)
            )
        }
        Screen.ACCOUNTS -> {
            AccountMenuScreen(
                onDismiss = { viewModel.handleBack() },
                sidebarFocusRequester = sidebarFocusRequester,
                modifier = Modifier.focusRequester(contentFocusRequester)
            )
        }
        Screen.SETTINGS -> {
            SettingsScreen(
                viewModel = viewModel,
                sidebarFocusRequester = sidebarFocusRequester,
                modifier = Modifier.focusRequester(contentFocusRequester)
            )
        }
        Screen.REMOTE_CONTROL -> {
            RemoteControlScreen(
                besoLink = viewModel.besoLink,
                onClose = { viewModel.handleBack() }
            )
        }
        Screen.EPG_GUIDE -> {
            EpgGuideScreen(
                upcomingEpg = upcomingEpg,
                onChannelClick = { channel, program -> viewModel.playChannel(channel, program) },
                onClose = { viewModel.navigateTo(Screen.CHANNELS, addToStack = false) },
                onRefreshEpg = { viewModel.forceRefreshEpgGuide() },
                modifier = Modifier.focusRequester(contentFocusRequester)
            )
        }
    }
}

@Composable
fun SplitEpgPanel(
    programs: List<com.example.besoplayer.data.model.EpgProgram>,
    modifier: Modifier = Modifier
) {
    val now = remember { System.currentTimeMillis() }
    val timeFormat = remember { java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()) }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()

    val currentProgramIndex = remember(programs, now) {
        programs.indexOfFirst { it.startTime <= now && it.endTime > now }.takeIf { it >= 0 }
            ?: programs.indexOfFirst { it.startTime > now }.takeIf { it >= 0 }
            ?: 0
    }

    LaunchedEffect(currentProgramIndex, programs) {
        if (programs.isNotEmpty() && currentProgramIndex >= 0) {
            listState.scrollToItem(currentProgramIndex)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF141414), RoundedCornerShape(12.dp))
            .padding(12.dp)
    ) {
        Text(
            text = "Programme TV",
            style = MaterialTheme.typography.titleMedium,
            color = Color.White,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(bottom = 8.dp)
        )

        if (programs.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Aucune information de programme disponible",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.Gray,
                    textAlign = TextAlign.Center
                )
            }
        } else {
            androidx.compose.foundation.lazy.LazyColumn(
                state = listState,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                itemsIndexed(programs) { index, program ->
                    val isCurrent = program.startTime <= now && program.endTime > now
                    val isPast = program.endTime <= now

                    val containerColor = when {
                        isCurrent -> MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)
                        isPast -> Color.White.copy(alpha = 0.05f)
                        else -> Color.White.copy(alpha = 0.1f)
                    }

                    var isCardFocused by remember { mutableStateOf(false) }
                    val cardBorderColor = when {
                        isCardFocused -> Color.White
                        isCurrent -> MaterialTheme.colorScheme.primary
                        else -> Color.Transparent
                    }

                    Card(
                        colors = CardDefaults.cardColors(containerColor = containerColor),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { isCardFocused = it.isFocused }
                            .focusable()
                            .border(
                                width = if (isCardFocused) 2.dp else if (isCurrent) 1.5.dp else 0.dp,
                                color = cardBorderColor,
                                shape = RoundedCornerShape(8.dp)
                            )
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${timeFormat.format(java.util.Date(program.startTime))} - ${timeFormat.format(java.util.Date(program.endTime))}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isCurrent) MaterialTheme.colorScheme.primary else Color.LightGray,
                                    fontWeight = FontWeight.Bold
                                )

                                if (isCurrent) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.primary,
                                        shape = RoundedCornerShape(4.dp)
                                    ) {
                                        Text(
                                            text = "EN DIRECT",
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                            color = Color.Black,
                                            fontWeight = FontWeight.ExtraBold,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }

                            Spacer(Modifier.height(4.dp))

                            Text(
                                text = program.title,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (isPast) Color.Gray else Color.White,
                                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )

                            if (!program.description.isNullOrBlank()) {
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = program.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.Gray,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
