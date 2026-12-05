package be.sebo.besoplayer.ui.screens

import android.content.res.Configuration
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SettingsRemote
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.input.key.*
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import be.sebo.besoplayer.data.model.PlaylistItem
import be.sebo.besoplayer.data.model.TmdbItem
import be.sebo.besoplayer.ui.components.*
import be.sebo.besoplayer.util.DeviceUtils
import be.sebo.besoplayer.ui.components.memoireCurseur
import be.sebo.besoplayer.ui.WatchStatus
import be.sebo.besoplayer.ui.getWatchStatus
import be.sebo.besoplayer.ui.getSeriesWatchStatus
import be.sebo.besoplayer.ui.screens.RemoteControlScreen
import be.sebo.besoplayer.viewmodel.PlayerViewModel

@androidx.media3.common.util.UnstableApi
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeDashboard(
    viewModel: PlayerViewModel,
    onClose: () -> Unit,
    onItemLongClick: ((PlaylistItem, Boolean) -> Unit)? = null,
    sidebarFocusRequester: FocusRequester? = null,
    // Une fenêtre de l'Accueil est ouverte (confirmation, télécommande, médias du téléphone) : sur une vidéo, l'Accueil
    // ne s'efface pas dessous (util/ListeSurVideo, 05/12/2026)
    onFenetre: (Boolean) -> Unit = {},
    // Par-dessus une vidéo (téléphone, puis télé le 05/12/2026 18:21) : les cartes des chaînes et des dossiers prennent
    // un fond sombre, pour que leurs petites lignes grises restent lisibles sur une image claire (photo du S25 à 16:19)
    surVideo: Boolean = false,
    modifier: Modifier = Modifier
) {
    val recentChannels by viewModel.recentChannels.collectAsStateWithLifecycle(emptyList())
    val recentMovies by viewModel.recentMovies.collectAsStateWithLifecycle(emptyList())
    val recentSeries by viewModel.recentSeries.collectAsStateWithLifecycle(emptyList())
    val trendingMovies by viewModel.trendingMovies.collectAsStateWithLifecycle(emptyList())
    val trendingSeries by viewModel.trendingSeries.collectAsStateWithLifecycle(emptyList())
    val pinnedFolders by viewModel.pinnedHomeFolders.collectAsStateWithLifecycle(emptyList())
    val playbackProgressMap by viewModel.playbackProgressMap.collectAsStateWithLifecycle(emptyMap())
    val seriesProgressMap by viewModel.seriesProgressMap.collectAsStateWithLifecycle(emptyMap())
    val tmdbKey by viewModel.tmdbApiKey.collectAsStateWithLifecycle(null)

    val context = LocalContext.current
    val isTv = remember { DeviceUtils.isTv(context) }
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    var itemToRemove by remember { mutableStateOf<PlaylistItem?>(null) }
    var folderToRemove by remember { mutableStateOf<be.sebo.besoplayer.viewmodel.PinnedFolder?>(null) }
    var isRemoteVisible by remember { mutableStateOf(false) }
    var isLocalMediaPickerVisible by remember { mutableStateOf(false) }

    // Avant les sorties anticipées plus bas (télécommande) : l'écoute doit rester en place pendant qu'elle est ouverte
    val fenetreAccueilOuverte = itemToRemove != null || folderToRemove != null || isRemoteVisible || isLocalMediaPickerVisible
    val onFenetreActuel by androidx.compose.runtime.rememberUpdatedState(onFenetre)
    LaunchedEffect(fenetreAccueilOuverte) { onFenetreActuel(fenetreAccueilOuverte) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { onFenetreActuel(false) } }

    if (isLocalMediaPickerVisible) {
        be.sebo.besoplayer.ui.components.LocalMediaPickerOverlay(
            onDismiss = { isLocalMediaPickerVisible = false },
            onMediaSelected = { localItem ->
                isLocalMediaPickerVisible = false
                viewModel.playMediaDirectly(localItem)
            }
        )
    }

    if (isRemoteVisible) {
        RemoteControlScreen(
            besoLink = viewModel.besoLink,
            onClose = { isRemoteVisible = false }
        )
        return
    }

    if (itemToRemove != null) {
        AlertDialog(
            onDismissRequest = { itemToRemove = null },
            title = { Text("Supprimer de l'historique") },
            text = { Text("Voulez-vous retirer \"${itemToRemove?.title}\" de votre historique d'accueil ?") },
            confirmButton = {
                TextButton(onClick = { 
                    itemToRemove?.let { viewModel.removeFromHistory(it) }
                    itemToRemove = null 
                }) { Text("Supprimer", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { itemToRemove = null }) { Text("Annuler") }
            }
        )
    }

    if (folderToRemove != null) {
        AlertDialog(
            onDismissRequest = { folderToRemove = null },
            title = { Text("Retirer de l'accueil") },
            text = { Text("Voulez-vous retirer le dossier \"${folderToRemove?.title}\" de la page d'accueil ?") },
            confirmButton = {
                TextButton(onClick = { 
                    folderToRemove?.let { viewModel.unpinFolderFromHome(it) }
                    folderToRemove = null 
                }) { Text("Retirer", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { folderToRemove = null }) { Text("Annuler") }
            }
        )
    }

    val firstSectionFocusRequester = remember { FocusRequester() }
    val recentMoviesFocusRequester = remember { FocusRequester() }
    val recentSeriesFocusRequester = remember { FocusRequester() }
    val trendingMoviesFocusRequester = remember { FocusRequester() }
    val trendingSeriesFocusRequester = remember { FocusRequester() }
    val pinnedFoldersFocusRequester = remember { FocusRequester() }
    val searchButtonFocusRequester = remember { FocusRequester() }
    // Dernière carte (ou bouton) de l'accueil qui a eu le curseur : c'est là qu'il revient depuis le menu
    val memoireAccueil = remember { be.sebo.besoplayer.ui.components.MemoireCurseurTele() }
    val entreeAccueil = remember { be.sebo.besoplayer.util.EntreeDifferee() }
    val boutonsEnTete = remember { setOf("recherche", "media_local", "fermer") }

    val activeSections = remember(recentChannels, recentMovies, recentSeries, trendingMovies, trendingSeries, pinnedFolders, tmdbKey) {
        val list = mutableListOf<FocusRequester>()
        list.add(firstSectionFocusRequester)
        if (recentMovies.isNotEmpty()) list.add(recentMoviesFocusRequester)
        if (recentSeries.isNotEmpty()) list.add(recentSeriesFocusRequester)
        if (trendingMovies.isNotEmpty() || !tmdbKey.isNullOrBlank()) list.add(trendingMoviesFocusRequester)
        if (trendingSeries.isNotEmpty() || !tmdbKey.isNullOrBlank()) list.add(trendingSeriesFocusRequester)
        if (pinnedFolders.isNotEmpty()) list.add(pinnedFoldersFocusRequester)
        list
    }

    fun getNextSectionRequester(currentRequester: FocusRequester): FocusRequester {
        val index = activeSections.indexOf(currentRequester)
        return if (index >= 0 && index < activeSections.size - 1) {
            activeSections[index + 1]
        } else {
            FocusRequester.Default
        }
    }

    fun getPrevSectionRequester(currentRequester: FocusRequester): FocusRequester {
        val index = activeSections.indexOf(currentRequester)
        return if (index > 0) {
            activeSections[index - 1]
        } else {
            searchButtonFocusRequester
        }
    }

    // Force le focus sur la première section au démarrage sur TV pour éviter le bouton Fermer
    LaunchedEffect(Unit) {
        if (isTv) {
            kotlinx.coroutines.delay(300)
            try { firstSectionFocusRequester.requestFocus() } catch (_: Exception) {}
        }
    }

    // Entrée dans l'accueil (depuis le menu, après un retour) : le curseur va DIRECTEMENT sur la dernière carte où il
    // était, sinon sur la première carte de « Dernières chaînes ». Demande faite dans la règle d'entrée, sans attendre,
    // et posée sur le groupe de l'écran lui-même (règle AVANT focusGroup) : Compose abandonne l'élément qu'il visait,
    // qui ne s'allume plus (21/11/2026, voir util/MemoireCurseur). En dernier recours (cartes pas encore là),
    // l'ancienne demande lancée juste après l'entrée. Accueil encore en chargement (aucune carte, seulement l'en-tête) :
    // le curseur reste sur le menu le temps que les cartes arrivent (constaté le 21/11 à l'ouverture par OK : un
    // bouton de l'en-tête s'allumait une demi-seconde), au plus 0,8 s (EntreeDifferee), puis Compose choisit.
    val scopeFocus = rememberCoroutineScope()
    Column(
        modifier = modifier
            .fillMaxSize()
            .then(if (isTv) Modifier.focusProperties {
                onEnter = {
                    val pose = memoireAccueil.restaurer { it.demander() } ||
                        (try { firstSectionFocusRequester.requestFocus() } catch (_: Exception) { false })
                    if (pose) {
                        entreeAccueil.terminer()
                    } else if (!memoireAccueil.aDesElementsHors(boutonsEnTete)) {
                        when (entreeAccueil.decider("accueil", android.os.SystemClock.uptimeMillis())) {
                            be.sebo.besoplayer.util.EntreeDifferee.Decision.LANCER -> {
                                scopeFocus.launch { try { firstSectionFocusRequester.requestFocus() } catch (_: Exception) {} }
                                cancelFocusChange()
                            }
                            be.sebo.besoplayer.util.EntreeDifferee.Decision.ATTENDRE -> cancelFocusChange()
                            be.sebo.besoplayer.util.EntreeDifferee.Decision.LAISSER -> {}
                        }
                    }
                    // Sinon (cartes là, mais pas d'historique) : Compose choisit, comme avant
                }
            }.focusGroup() else Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { })
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            verticalArrangement = Arrangement.spacedBy(24.dp),
            contentPadding = PaddingValues(bottom = 100.dp)
        ) {
            // En-tête
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Accueil",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ScaledIconButton(
                            modifier = Modifier.focusRequester(searchButtonFocusRequester).memoireCurseur(memoireAccueil, "recherche"),
                            onClick = { viewModel.openGlobalSearch() }
                        ) {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = "Recherche globale",
                                tint = Color.White
                            )
                        }
                        if (!isTv) {
                            ScaledIconButton(onClick = { isRemoteVisible = true }) {
                                Icon(
                                    imageVector = Icons.Default.SettingsRemote,
                                    contentDescription = "Télécommande",
                                    tint = Color.White
                                )
                            }
                        }
                        ScaledIconButton(onClick = { isLocalMediaPickerVisible = true }, modifier = Modifier.memoireCurseur(memoireAccueil, "media_local")) {
                            Icon(
                                imageVector = Icons.Default.Folder,
                                contentDescription = "Média local",
                                tint = Color.White
                            )
                        }
                        ScaledIconButton(onClick = onClose, modifier = Modifier.memoireCurseur(memoireAccueil, "fermer")) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Fermer",
                                tint = Color.White
                            )
                        }
                    }
                }
            }

            // 1. HISTORIQUE DES CHAINES
            item {
                Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                    HomeSection(title = "Dernières chaînes") {
                        if (recentChannels.isEmpty()) {
                            // Ne reçoit plus le curseur (21/11/2026) : affiché le temps que l'historique charge, il
                            // prenait le curseur au démarrage, sans surbrillance, puis disparaissait avec lui
                            // (journal de la Bravia). Le curseur va aux vraies cartes dès qu'elles sont là.
                            Text(
                                text = "Aucun historique",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.Gray,
                                modifier = Modifier.padding(start = 4.dp)
                            )
                        } else {
                            LazyRow(
                                modifier = Modifier
                                    .focusGroup()
                                    .focusProperties {
                                        left = sidebarFocusRequester ?: FocusRequester.Default
                                    }
                                    .onPreviewKeyEvent { keyEvent ->
                                        if (keyEvent.type == KeyEventType.KeyDown) {
                                            when (keyEvent.key) {
                                                Key.DirectionDown -> {
                                                    val next = getNextSectionRequester(firstSectionFocusRequester)
                                                    if (next != FocusRequester.Default) {
                                                        try { next.requestFocus(); true } catch (_: Exception) { false }
                                                    } else false
                                                }
                                                Key.DirectionUp -> {
                                                    try { searchButtonFocusRequester.requestFocus(); true } catch (_: Exception) { false }
                                                }
                                                else -> false
                                            }
                                        } else false
                                    },
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                contentPadding = PaddingValues(horizontal = 4.dp)
                            ) {
                                itemsIndexed(recentChannels) { index, channel ->
                                    RecentChannelItem(
                                        modifier = (if (index == 0) Modifier.focusRequester(firstSectionFocusRequester) else Modifier)
                                            .memoireCurseur(memoireAccueil, "chaines_${index}_${channel.id}"),
                                        channel = channel,
                                        isTv = isTv,
                                        onClick = { viewModel.playChannel(channel, forceFullscreen = true) },
                                        onLongClick = { itemToRemove = channel },
                                        fondSombre = surVideo
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 1.bis FILMS À TERMINER
            if (recentMovies.isNotEmpty()) {
                item {
                    Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                        HomeSection(title = "Films à terminer") {
                            LazyRow(
                                modifier = Modifier
                                    .focusGroup()
                                    .focusProperties {
                                        left = sidebarFocusRequester ?: FocusRequester.Default
                                    }
                                    .onPreviewKeyEvent { keyEvent ->
                                        if (keyEvent.type == KeyEventType.KeyDown) {
                                            when (keyEvent.key) {
                                                Key.DirectionDown -> {
                                                    val next = getNextSectionRequester(recentMoviesFocusRequester)
                                                    if (next != FocusRequester.Default) {
                                                        try { next.requestFocus(); true } catch (_: Exception) { false }
                                                    } else false
                                                }
                                                Key.DirectionUp -> {
                                                    val prev = getPrevSectionRequester(recentMoviesFocusRequester)
                                                    if (prev != FocusRequester.Default) {
                                                        try { prev.requestFocus(); true } catch (_: Exception) { false }
                                                    } else false
                                                }
                                                else -> false
                                            }
                                        } else false
                                    },
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                contentPadding = PaddingValues(horizontal = 4.dp)
                            ) {
                                itemsIndexed(recentMovies) { index, movie ->
                                    val uId = viewModel.getUniversalId(movie)
                                    val watchStatus = getWatchStatus(playbackProgressMap[uId] ?: playbackProgressMap[movie.id])
                                    val displayTitle = viewModel.getFormattedTitleForItem(movie)
                                    val itemModifier = (if (index == 0) Modifier.focusRequester(recentMoviesFocusRequester) else Modifier)
                                        .memoireCurseur(memoireAccueil, "films_a_terminer_${index}_${movie.id}")
                                    
                                    if (isTv) {
                                        TvMediaVignetteItem(
                                            modifier = itemModifier,
                                            title = displayTitle,
                                            posterUrl = movie.logo,
                                            plot = movie.plot,
                                            watchStatus = watchStatus,
                                            onClick = { viewModel.playMediaDirectly(movie) },
                                            // Le menu d'options (vu, favoris, historique…), comme sur le téléphone (01/12/2026)
                                            onLongClick = { if (onItemLongClick != null) onItemLongClick(movie, true) else itemToRemove = movie }
                                        )
                                    } else if (isLandscape) {
                                        MediaVignetteItem(
                                            modifier = itemModifier,
                                            title = displayTitle,
                                            posterUrl = movie.logo,
                                            watchStatus = watchStatus,
                                            onClick = { viewModel.playMediaDirectly(movie) },
                                            onLongClick = { onItemLongClick?.invoke(movie, true) }
                                        )
                                    } else {
                                        MediaPosterItem(
                                            modifier = itemModifier,
                                            title = displayTitle,
                                            posterUrl = movie.logo,
                                            watchStatus = watchStatus,
                                            onClick = { viewModel.playMediaDirectly(movie) },
                                            onLongClick = { onItemLongClick?.invoke(movie, true) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 1.ter SÉRIES À TERMINER
            if (recentSeries.isNotEmpty()) {
                item {
                    Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                        HomeSection(title = "Séries à terminer") {
                            LazyRow(
                                modifier = Modifier
                                    .focusGroup()
                                    .focusProperties {
                                        left = sidebarFocusRequester ?: FocusRequester.Default
                                    }
                                    .onPreviewKeyEvent { keyEvent ->
                                        if (keyEvent.type == KeyEventType.KeyDown) {
                                            when (keyEvent.key) {
                                                Key.DirectionDown -> {
                                                    val next = getNextSectionRequester(recentSeriesFocusRequester)
                                                    if (next != FocusRequester.Default) {
                                                        try { next.requestFocus(); true } catch (_: Exception) { false }
                                                    } else false
                                                }
                                                Key.DirectionUp -> {
                                                    val prev = getPrevSectionRequester(recentSeriesFocusRequester)
                                                    if (prev != FocusRequester.Default) {
                                                        try { prev.requestFocus(); true } catch (_: Exception) { false }
                                                    } else false
                                                }
                                                else -> false
                                            }
                                        } else false
                                    },
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                contentPadding = PaddingValues(horizontal = 4.dp)
                            ) {
                                itemsIndexed(recentSeries) { index, series ->
                                    val uId = viewModel.getUniversalId(series)
                                    val isFolder = series.id.startsWith("folder_")
                                    val sStatus = if (isFolder) {
                                        // Clé en majuscules, comme seriesProgressMap et les listes (01/12/2026)
                                        getSeriesWatchStatus(seriesProgressMap[(series.seriesTitle ?: series.title).uppercase(java.util.Locale.ROOT)])
                                    } else {
                                        getWatchStatus(playbackProgressMap[uId] ?: playbackProgressMap[series.id])
                                    }
                                    val displayTitle = viewModel.getFormattedTitleForItem(series)
                                    val itemModifier = (if (index == 0) Modifier.focusRequester(recentSeriesFocusRequester) else Modifier)
                                        .memoireCurseur(memoireAccueil, "series_a_terminer_${index}_${series.id}")
                                    
                                    if (isTv) {
                                        TvMediaVignetteItem(
                                            modifier = itemModifier,
                                            title = displayTitle,
                                            posterUrl = series.logo,
                                            plot = series.plot,
                                            watchStatus = sStatus,
                                            onClick = { 
                                                if (viewModel.isEpisode(series)) viewModel.playMediaDirectly(series) 
                                                else viewModel.showMediaDetail(series, recentSeries) 
                                            },
                                            onLongClick = { if (onItemLongClick != null) onItemLongClick(series, true) else itemToRemove = series }
                                        )
                                    } else if (isLandscape) {
                                        MediaVignetteItem(
                                            modifier = itemModifier,
                                            title = displayTitle,
                                            posterUrl = series.logo,
                                            watchStatus = sStatus,
                                            onClick = { 
                                                if (viewModel.isEpisode(series)) viewModel.playMediaDirectly(series) 
                                                else viewModel.showMediaDetail(series, recentSeries) 
                                            },
                                            onLongClick = { onItemLongClick?.invoke(series, true) }
                                        )
                                    } else {
                                        MediaPosterItem(
                                            modifier = itemModifier,
                                            title = displayTitle,
                                            posterUrl = series.logo,
                                            watchStatus = sStatus,
                                            onClick = { 
                                                if (viewModel.isEpisode(series)) viewModel.playMediaDirectly(series) 
                                                else viewModel.showMediaDetail(series, recentSeries) 
                                            },
                                            onLongClick = { onItemLongClick?.invoke(series, true) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 2. FILMS TENDANCES
            item {
                Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                    HomeSection(title = "Films tendances de la semaine") {
                        if (trendingMovies.isEmpty()) {
                            if (!tmdbKey.isNullOrBlank()) {
                                Box(modifier = Modifier.fillMaxWidth().height(150.dp), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                                }
                            } else {
                                Text("Configurez votre clé TMDB dans les paramètres", style = MaterialTheme.typography.bodySmall, color = Color.Gray, modifier = Modifier.padding(start = 4.dp))
                            }
                        } else {
                            LazyRow(
                                modifier = Modifier
                                    .focusGroup()
                                    .focusProperties {
                                        left = sidebarFocusRequester ?: FocusRequester.Default
                                    }
                                    .onPreviewKeyEvent { keyEvent ->
                                        if (keyEvent.type == KeyEventType.KeyDown) {
                                            when (keyEvent.key) {
                                                Key.DirectionDown -> {
                                                    val next = getNextSectionRequester(trendingMoviesFocusRequester)
                                                    if (next != FocusRequester.Default) {
                                                        try { next.requestFocus(); true } catch (_: Exception) { false }
                                                    } else false
                                                }
                                                Key.DirectionUp -> {
                                                    val prev = getPrevSectionRequester(trendingMoviesFocusRequester)
                                                    if (prev != FocusRequester.Default) {
                                                        try { prev.requestFocus(); true } catch (_: Exception) { false }
                                                    } else false
                                                }
                                                else -> false
                                            }
                                        } else false
                                    },
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                contentPadding = PaddingValues(horizontal = 4.dp)
                            ) {
                                itemsIndexed(trendingMovies) { index, movie ->
                                    val movieItem = movie.toPlaylistItem(isSeries = false)
                                    val rating = movie.voteAverage?.let { "%.1f".format(it) }
                                    val itemModifier = (if (index == 0) Modifier.focusRequester(trendingMoviesFocusRequester) else Modifier)
                                        .memoireCurseur(memoireAccueil, "films_tendance_${index}_${movie.id}")
                                    
                                    if (isTv) {
                                        TvMediaPosterItem(
                                            modifier = itemModifier,
                                            title = movie.getDisplayName(),
                                            posterUrl = movie.getFullPosterUrl(),
                                            rating = rating,
                                            onClick = { 
                                                viewModel.showMediaDetail(movieItem, trendingMovies.map { it.toPlaylistItem(isSeries = false) })
                                            }
                                        )
                                    } else if (isLandscape) {
                                        MediaVignetteItem(
                                            modifier = itemModifier,
                                            title = movie.getDisplayName(),
                                            posterUrl = movie.getFullBackdropUrl() ?: movie.getFullPosterUrl(),
                                            rating = rating,
                                            onClick = { 
                                                viewModel.showMediaDetail(movieItem, trendingMovies.map { it.toPlaylistItem(isSeries = false) })
                                            },
                                            onLongClick = { onItemLongClick?.invoke(movieItem, false) }
                                        )
                                    } else {
                                        MediaPosterItem(
                                            modifier = itemModifier,
                                            title = movie.getDisplayName(),
                                            posterUrl = movie.getFullPosterUrl(),
                                            rating = rating,
                                            onClick = { 
                                                viewModel.showMediaDetail(movieItem, trendingMovies.map { it.toPlaylistItem(isSeries = false) })
                                            },
                                            onLongClick = { onItemLongClick?.invoke(movieItem, false) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 3. SERIES TENDANCES
            item {
                Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                    HomeSection(title = "Séries tendances de la semaine") {
                        if (trendingSeries.isEmpty()) {
                            if (!tmdbKey.isNullOrBlank()) {
                                Box(modifier = Modifier.fillMaxWidth().height(150.dp), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                                }
                            } else {
                                Text("Configurez votre clé TMDB dans les paramètres", style = MaterialTheme.typography.bodySmall, color = Color.Gray, modifier = Modifier.padding(start = 4.dp))
                            }
                        } else {
                            LazyRow(
                                modifier = Modifier
                                    .focusGroup()
                                    .focusProperties {
                                        left = sidebarFocusRequester ?: FocusRequester.Default
                                    }
                                    .onPreviewKeyEvent { keyEvent ->
                                        if (keyEvent.type == KeyEventType.KeyDown) {
                                            when (keyEvent.key) {
                                                Key.DirectionDown -> {
                                                    val next = getNextSectionRequester(trendingSeriesFocusRequester)
                                                    if (next != FocusRequester.Default) {
                                                        try { next.requestFocus(); true } catch (_: Exception) { false }
                                                    } else false
                                                }
                                                Key.DirectionUp -> {
                                                    val prev = getPrevSectionRequester(trendingSeriesFocusRequester)
                                                    if (prev != FocusRequester.Default) {
                                                        try { prev.requestFocus(); true } catch (_: Exception) { false }
                                                    } else false
                                                }
                                                else -> false
                                            }
                                        } else false
                                    },
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                contentPadding = PaddingValues(horizontal = 4.dp)
                            ) {
                                itemsIndexed(trendingSeries) { index, series ->
                                    val seriesItem = series.toPlaylistItem(isSeries = true)
                                    val rating = series.voteAverage?.let { "%.1f".format(it) }
                                    val itemModifier = (if (index == 0) Modifier.focusRequester(trendingSeriesFocusRequester) else Modifier)
                                        .memoireCurseur(memoireAccueil, "series_tendance_${index}_${series.id}")
                                    
                                    if (isTv) {
                                        TvMediaPosterItem(
                                            modifier = itemModifier,
                                            title = series.getDisplayName(),
                                            posterUrl = series.getFullPosterUrl(),
                                            rating = rating,
                                            onClick = { 
                                                viewModel.showMediaDetail(seriesItem, trendingSeries.map { it.toPlaylistItem(isSeries = true) })
                                            }
                                        )
                                    } else if (isLandscape) {
                                        MediaVignetteItem(
                                            modifier = itemModifier,
                                            title = series.getDisplayName(),
                                            posterUrl = series.getFullBackdropUrl() ?: series.getFullPosterUrl(),
                                            rating = rating,
                                            onClick = { 
                                                viewModel.showMediaDetail(seriesItem, trendingSeries.map { it.toPlaylistItem(isSeries = true) })
                                            },
                                            onLongClick = { onItemLongClick?.invoke(seriesItem, false) }
                                        )
                                    } else {
                                        MediaPosterItem(
                                            modifier = itemModifier,
                                            title = series.getDisplayName(),
                                            posterUrl = series.getFullPosterUrl(),
                                            rating = rating,
                                            onClick = { 
                                                viewModel.showMediaDetail(seriesItem, trendingSeries.map { it.toPlaylistItem(isSeries = true) })
                                            },
                                            onLongClick = { onItemLongClick?.invoke(seriesItem, false) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (pinnedFolders.isNotEmpty()) {
                item(key = "pinned_folders_section") {
                    Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                        HomeSection(title = "Mes dossiers épinglés") {
                            LazyRow(
                                modifier = Modifier
                                    .focusGroup()
                                    .focusProperties {
                                        left = sidebarFocusRequester ?: FocusRequester.Default
                                    }
                                    .onPreviewKeyEvent { keyEvent ->
                                        if (keyEvent.type == KeyEventType.KeyDown) {
                                            when (keyEvent.key) {
                                                Key.DirectionDown -> {
                                                    val next = getNextSectionRequester(pinnedFoldersFocusRequester)
                                                    if (next != FocusRequester.Default) {
                                                        try { next.requestFocus(); true } catch (_: Exception) { false }
                                                    } else false
                                                }
                                                Key.DirectionUp -> {
                                                    val prev = getPrevSectionRequester(pinnedFoldersFocusRequester)
                                                    if (prev != FocusRequester.Default) {
                                                        try { prev.requestFocus(); true } catch (_: Exception) { false }
                                                    } else false
                                                }
                                                else -> false
                                            }
                                        } else false
                                    },
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                contentPadding = PaddingValues(horizontal = 4.dp)
                            ) {
                                itemsIndexed(pinnedFolders) { index, folder ->
                                    PinnedFolderCard(
                                        modifier = (if (index == 0) Modifier.focusRequester(pinnedFoldersFocusRequester) else Modifier)
                                            .memoireCurseur(memoireAccueil, "epingles_${index}_${folder.id}"),
                                        folder = folder,
                                        isTv = isTv,
                                        onClick = { viewModel.openPinnedFolder(folder) },
                                        onRemove = { folderToRemove = folder },
                                        fondSombre = surVideo
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeSection(
    title: String,
    content: @Composable () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.Bold
        )
        content()
    }
}


@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RecentChannelItem(
    channel: PlaylistItem,
    isTv: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    fondSombre: Boolean = false,
    modifier: Modifier = Modifier
) {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (isFocused) 1.15f else 1f)
    val borderColor = if (isFocused) Color.White else Color.Transparent

    Card(
        modifier = modifier
            .width(if (isTv) 120.dp else 85.dp)
            .scale(scale)
            .onFocusChanged { isFocused = it.isFocused }
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .border(if (isFocused) 3.dp else 1.dp, borderColor, RoundedCornerShape(8.dp)),
        colors = CardDefaults.cardColors(
            containerColor = if (isFocused) MaterialTheme.colorScheme.primary.copy(alpha = 0.8f)
                            else if (fondSombre) Color.Black.copy(alpha = be.sebo.besoplayer.util.ListeSurVideo.CARTE_ACCUEIL)
                            else Color.White.copy(alpha = 0.1f)
        ),
        shape = RoundedCornerShape(8.dp)
    ) {
        Column(
            modifier = Modifier.padding(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            AsyncImage(
                model = ImageRequest.Builder(LocalContext.current)
                    .data(channel.logo)
                    .crossfade(true)
                    .build(),
                contentDescription = null,
                modifier = Modifier
                    .size(if (isTv) 70.dp else 40.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color.White.copy(alpha = 0.1f))
                    .padding(4.dp),
                contentScale = ContentScale.Fit
            )
            Spacer(modifier = Modifier.height(6.dp))
            // Nom coupé qui défile : sous le curseur à la télé, toujours sur un écran tactile (23/11/2026)
            val titreDefile = titreDefilantActif(isFocused)
            Text(
                text = channel.title,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontSize = if (isTv) 12.sp else 9.sp,
                    fontWeight = if (isFocused) FontWeight.Bold else FontWeight.Normal
                ),
                color = Color.White,
                maxLines = 1,
                overflow = finDuTitre(titreDefile),
                textAlign = TextAlign.Center,
                modifier = Modifier.titreDefilant(titreDefile)
            )
            Text(
                text = channel.group ?: "",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = if (isTv) 10.sp else 7.sp),
                color = if (isFocused) Color.White.copy(alpha = 0.8f) else Color.Gray,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun PinnedFolderCard(
    folder: be.sebo.besoplayer.viewmodel.PinnedFolder,
    isTv: Boolean,
    onClick: () -> Unit,
    onRemove: () -> Unit,
    fondSombre: Boolean = false,
    modifier: Modifier = Modifier
) {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (isFocused) 1.15f else 1f)
    val borderColor = if (isFocused) Color.White else Color.Transparent

    Card(
        modifier = modifier
            .width(if (isTv) 160.dp else 140.dp)
            .height(if (isTv) 100.dp else 80.dp)
            .scale(scale)
            .onFocusChanged { isFocused = it.isFocused }
            .clickable(onClick = onClick)
            .border(if (isFocused) 3.dp else 1.dp, borderColor, RoundedCornerShape(12.dp)),
        colors = CardDefaults.cardColors(
            containerColor = if (isFocused) MaterialTheme.colorScheme.primary.copy(alpha = 0.8f)
                            else if (fondSombre) Color.Black.copy(alpha = be.sebo.besoplayer.util.ListeSurVideo.CARTE_ACCUEIL)
                            else Color.White.copy(alpha = 0.1f)
        ),
        shape = RoundedCornerShape(12.dp)
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(12.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = Icons.Default.Folder,
                    contentDescription = null,
                    tint = if (isFocused) Color.White else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(if (isTv) 36.dp else 28.dp)
                )
                Spacer(modifier = Modifier.height(6.dp))
                // Nom coupé qui défile : sous le curseur à la télé, toujours sur un écran tactile (23/11/2026)
                val titreDefile = titreDefilantActif(isFocused)
                Text(
                    text = folder.title,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontSize = if (isTv) 13.sp else 11.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = Color.White,
                    maxLines = 1,
                    overflow = finDuTitre(titreDefile),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.titreDefilant(titreDefile)
                )
            }
            IconButton(
                onClick = onRemove,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(28.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Retirer",
                    tint = Color.Gray,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
    }
}
