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
    BackHandler(enabled = true) {
        val handled = viewModel.handleBack()
        if (!handled) {
            if (currentScreen == Screen.HOME) {
                showExitConfirmation = true
            } else {
                (context as? Activity)?.finish()
            }
        } else {
            // Si le retour a été géré, forcer le focus sur le contenu
            scope.launch {
                delay(200)
                try {
                    contentFocusRequester.requestFocus()
                } catch (e: Exception) {
                    Log.e("TV", "Focus request failed after back", e)
                }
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
                    // Sidebar de navigation
                    Box(modifier = Modifier.fillMaxHeight()) {
                        TvNavigationRail(
                            viewModel = viewModel,
                            sidebarFocusRequester = sidebarFocusRequester,
                            contentFocusRequester = contentFocusRequester
                        )
                    }

                    // Contenu principal
                    Box(modifier = Modifier
                        .fillMaxSize()
                        .padding(PaddingValues(start = 0.dp, top = 8.dp, bottom = 8.dp, end = 8.dp))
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
                        .focusProperties { canFocus = !isGlobalSearchOpen && selectedMediaDetail == null }
                    ) {
                        TvNavigationRail(
                            viewModel = viewModel,
                            sidebarFocusRequester = sidebarFocusRequester,
                            contentFocusRequester = contentFocusRequester
                        )
                    }

                    // Contenu principal
                    Box(modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp)
                        .focusProperties { canFocus = !isGlobalSearchOpen && selectedMediaDetail == null }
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
                        canFocus = !isGlobalSearchOpen && selectedMediaDetail == null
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
        LaunchedEffect(isWorkInProgress, isLoading, errorMessage, currentStatus) {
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
    contentFocusRequester: FocusRequester
) {
    val currentScreen by viewModel.currentScreen.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    
    val onNavItemClick = { s: Screen ->
        viewModel.navigateTo(s)
        scope.launch {
            kotlinx.coroutines.delay(150)
            try { contentFocusRequester.requestFocus() } catch (e: Exception) {}
        }
    }
    
    NavigationRail(
        containerColor = Color.Transparent,
        contentColor = Color.White,
        modifier = Modifier
            .width(100.dp) // Un peu plus large pour TV
            .fillMaxHeight()
    ) {
        Spacer(Modifier.height(16.dp))
        
        TvNavigationItem(
            selected = currentScreen == Screen.HOME,
            icon = Icons.Default.Home,
            label = "Accueil",
            onClick = { onNavItemClick(Screen.HOME) },
            modifier = Modifier.focusRequester(sidebarFocusRequester),
            contentFocusRequester = contentFocusRequester
        )
        
        TvNavigationItem(
            selected = currentScreen == Screen.CHANNELS,
            icon = Icons.Default.LiveTv,
            label = "Chaînes",
            onClick = { onNavItemClick(Screen.CHANNELS) },
            contentFocusRequester = contentFocusRequester
        )
        
        TvNavigationItem(
            selected = currentScreen == Screen.MOVIES,
            icon = Icons.Default.Movie,
            label = "Films",
            onClick = { onNavItemClick(Screen.MOVIES) },
            contentFocusRequester = contentFocusRequester
        )

        TvNavigationItem(
            selected = currentScreen == Screen.SERIES,
            icon = Icons.Default.Tv,
            label = "Séries",
            onClick = { onNavItemClick(Screen.SERIES) },
            contentFocusRequester = contentFocusRequester
        )

        TvNavigationItem(
            selected = currentScreen == Screen.RADIO,
            icon = Icons.Default.Radio,
            label = "Radio",
            onClick = { onNavItemClick(Screen.RADIO) },
            contentFocusRequester = contentFocusRequester
        )
        
        Spacer(Modifier.weight(1f))

        TvNavigationItem(
            selected = currentScreen == Screen.ACCOUNTS,
            icon = Icons.Default.AccountCircle,
            label = "Comptes",
            onClick = { onNavItemClick(Screen.ACCOUNTS) },
            contentFocusRequester = contentFocusRequester
        )
        
        TvNavigationItem(
            selected = currentScreen == Screen.SETTINGS,
            icon = Icons.Default.Settings,
            label = "Réglages",
            onClick = { onNavItemClick(Screen.SETTINGS) },
            contentFocusRequester = contentFocusRequester
        )
    }
}

@Composable
fun TvNavigationItem(
    selected: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    contentFocusRequester: FocusRequester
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
            .focusProperties {
                right = contentFocusRequester
            }
            .onFocusChanged { isFocused = it.isFocused }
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
