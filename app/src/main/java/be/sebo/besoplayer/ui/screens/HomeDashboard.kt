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
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import kotlin.math.roundToInt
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
                val supprimer = {
                    itemToRemove?.let { viewModel.removeFromHistory(it) }
                    itemToRemove = null
                }
                // Télé : boutons de choix lisibles sous le curseur (BoutonChoixTv, 07/12/2026)
                if (isTv) BoutonChoixTv("Supprimer", onClick = supprimer)
                else TextButton(onClick = supprimer) { Text("Supprimer", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                if (isTv) BoutonChoixTv("Annuler", onClick = { itemToRemove = null }, focusInitial = true)
                else TextButton(onClick = { itemToRemove = null }) { Text("Annuler") }
            },
            containerColor = if (isTv) Color(0xFF1A1A1A) else AlertDialogDefaults.containerColor,
            titleContentColor = if (isTv) Color.White else AlertDialogDefaults.titleContentColor,
            textContentColor = if (isTv) Color.White else AlertDialogDefaults.textContentColor
        )
    }

    if (folderToRemove != null) {
        AlertDialog(
            onDismissRequest = { folderToRemove = null },
            title = { Text("Retirer de l'accueil") },
            text = {
                val nom = be.sebo.besoplayer.util.BarreLecture.sansParenthesesVides(folderToRemove?.title.orEmpty())
                val element = folderToRemove?.element
                Text(when {
                    be.sebo.besoplayer.util.FichesDossiers.estRadio(element) -> "Voulez-vous retirer la radio « $nom » de la page d'accueil ?"
                    element != null -> "Voulez-vous retirer le film « $nom » de la page d'accueil ?"
                    else -> "Voulez-vous retirer « $nom » de la page d'accueil ?"
                })
            },
            confirmButton = {
                val retirer = {
                    folderToRemove?.let { viewModel.unpinFolderFromHome(it) }
                    folderToRemove = null
                }
                if (isTv) BoutonChoixTv("Retirer", onClick = retirer)
                else TextButton(onClick = retirer) { Text("Retirer", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                if (isTv) BoutonChoixTv("Annuler", onClick = { folderToRemove = null }, focusInitial = true)
                else TextButton(onClick = { folderToRemove = null }) { Text("Annuler") }
            },
            containerColor = if (isTv) Color(0xFF1A1A1A) else AlertDialogDefaults.containerColor,
            titleContentColor = if (isTv) Color.White else AlertDialogDefaults.titleContentColor,
            textContentColor = if (isTv) Color.White else AlertDialogDefaults.textContentColor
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

    // Bulle des tendances (télé, Sébastien 07/12/2026 13:31, en bulle de BD sans image depuis 14:15) : quand le curseur
    // s'arrête 0,6 s sur un film ou une série des tendances, une bulle collée à l'affiche montre le titre, l'année, la
    // note, « Sur Prime » si le titre y est et le résumé ; elle se ferme dès que le curseur bouge (util/FenetreTendance).
    // Même bulle pour les séries épinglées comme dossiers depuis le 07/12/2026 22:29 (affiche + résumé, util/FichesDossiers).
    // Les positions (carte, accueil) sont des états lus par la bulle seule : ouverte, elle suit l'affiche jusqu'à la fin
    // du défilement de la rangée ; fermée, personne ne les lit et rien ne se redessine.
    val positionsSurvol = remember { PositionsSurvol() }
    var carteSurvolee by remember { mutableStateOf<TendanceSurvolee?>(null) }
    var fenetreTendance by remember { mutableStateOf<TendanceSurvolee?>(null) }
    LaunchedEffect(carteSurvolee) {
        fenetreTendance = null
        val carte = carteSurvolee ?: return@LaunchedEffect
        kotlinx.coroutines.delay(be.sebo.besoplayer.util.FenetreTendance.DELAI_MS)
        fenetreTendance = carte
    }
    fun suiviBulle(bulle: TendanceSurvolee): Modifier = if (!isTv) Modifier else Modifier
        .onFocusChanged { etat ->
            if (etat.isFocused) {
                positionsSurvol.cle = bulle.cle
                carteSurvolee = bulle
            } else if (carteSurvolee?.cle == bulle.cle) {
                carteSurvolee = null
            }
        }
        .onGloballyPositioned { if (positionsSurvol.cle == bulle.cle) positionsSurvol.carte = it.boundsInRoot() }
    fun suiviTendance(item: TmdbItem, serie: Boolean, cle: String): Modifier = suiviBulle(
        TendanceSurvolee(
            cle = cle,
            titre = item.getDisplayName(),
            infos = be.sebo.besoplayer.util.FenetreTendance.infos(item.releaseDate ?: item.firstAirDate, item.voteAverage),
            resume = item.overview?.trim().orEmpty(),
            tmdbId = item.id,
            serie = serie
        )
    )

    // Fiches (affiche, résumé) des séries et films épinglés, préparées en arrière-plan ; sur le téléphone aussi depuis le
    // 08/12/2026 (Sébastien : « je vois les affiches des séries épinglées sur la tv mais pas sur le s25 »)
    val fichesDossiers by viewModel.fichesDossiers.collectAsStateWithLifecycle()
    LaunchedEffect(pinnedFolders) {
        if (pinnedFolders.isNotEmpty()) viewModel.preparerFichesDossiers(pinnedFolders)
    }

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
    // Position de la liste de l'accueil, nommée pour pouvoir la remonter quand la loupe n'est pas prête (13/12/2026,
    // flèche haut de la 1re rangée) ; même état que celui que LazyColumn se donnait seule.
    val etatListeAccueil = rememberLazyListState()
    // Box autour de l'accueil (07/12/2026) : la fenêtre flottante des tendances se dessine par-dessus. Le cadre qui reçoit
    // le curseur (règle d'entrée, focusRequester de l'écran télé) reste la Column, comme avant.
    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(if (isTv) Modifier.onGloballyPositioned { positionsSurvol.zone = it.boundsInRoot() } else Modifier)
    ) {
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
                                                        // Loupe de l'en-tête (13/12/2026, SÉBASTIEN : « pas possible de monter sur le bouton recherche
                                                        // à partir du premier élément… je dois aller sur le 2e élément », vu aussi sur un Formuler
                                                        // Z10 SE) : l'en-tête est le 1er élément de la LazyColumn. S'il a glissé hors de l'écran, il
                                                        // n'est plus composé : la demande rend false (« FocusRequester is not initialized ») et la
                                                        // flèche était avalée sans effet. Dans ce cas, l'accueil remonte tout en haut, puis la loupe
                                                        // est redemandée aux images suivantes. Cas normal (loupe prête) : inchangé.
                                                        val pris = try { searchButtonFocusRequester.requestFocus() } catch (_: Exception) { false }
                                                        if (!pris) {
                                                            android.util.Log.w("TV", "Accueil : loupe pas prête, je remonte l'accueil")
                                                            scopeFocus.launch {
                                                                try { etatListeAccueil.scrollToItem(0) } catch (_: Exception) {}
                                                                var repris = false
                                                                var essais = 0
                                                                while (!repris && essais < 5) {
                                                                    withFrameNanos { }
                                                                    repris = try { searchButtonFocusRequester.requestFocus() } catch (_: Exception) { false }
                                                                    essais++
                                                                }
                                                                android.util.Log.w("TV", "Accueil : loupe après remontée -> $repris ($essais image(s))")
                                                            }
                                                        }
                                                        true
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
                                        val displayTitle = viewModel.titreAffiche(movie)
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
                                        val displayTitle = viewModel.titreAffiche(series)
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
                    Column(modifier = Modifier
                        .padding(horizontal = 16.dp)) {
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
                                            .then(suiviTendance(movie, serie = false, cle = "films_tendance_${index}_${movie.id}"))
                                        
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
                    Column(modifier = Modifier
                        .padding(horizontal = 16.dp)) {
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
                                            .then(suiviTendance(series, serie = true, cle = "series_tendance_${index}_${series.id}"))
                                        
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
                                        val cleCarte = "epingles_${index}_${folder.id}"
                                        val baseModifier = (if (index == 0) Modifier.focusRequester(pinnedFoldersFocusRequester) else Modifier)
                                            .memoireCurseur(memoireAccueil, cleCarte)
                                        // Une série ou un film épinglé dont l'affiche est connue devient une affiche : à la
                                        // télé avec la bulle des tendances (07/12/2026), sur le téléphone comme les films de
                                        // l'accueil (08/12/2026) ; appui long = le retirer de l'accueil.
                                        // Chaînes, catégories, série encore sans affiche : la carte dossier d'avant.
                                        val fiche = fichesDossiers[viewModel.cleFicheDossier(folder)]
                                        val titreDossier = be.sebo.besoplayer.util.BarreLecture.sansParenthesesVides(folder.title)
                                        val afficheDossier = fiche?.affiche
                                        // Une radio épinglée (07/12/2026 23:46) : la carte des chaînes récentes, avec
                                        // son logo et sa liste ; OK la lance, appui long = la retirer de l'accueil
                                        val radioEpinglee = folder.element?.takeIf { be.sebo.besoplayer.util.FichesDossiers.estRadio(it) }
                                        if (radioEpinglee != null) {
                                            RecentChannelItem(
                                                modifier = baseModifier,
                                                channel = radioEpinglee.copy(title = titreDossier, logo = folder.affiche ?: radioEpinglee.logo),
                                                isTv = isTv,
                                                onClick = { viewModel.openPinnedFolder(folder) },
                                                onLongClick = { folderToRemove = folder },
                                                fondSombre = surVideo
                                            )
                                        } else if (fiche != null && afficheDossier != null && !isTv) {
                                            // Téléphone : la carte des films de l'accueil, debout ou couché
                                            val noteDossier = fiche.note?.takeIf { it > 0.0 }?.let { "%.1f".format(it) }
                                            if (isLandscape) {
                                                MediaVignetteItem(
                                                    modifier = baseModifier,
                                                    title = titreDossier,
                                                    posterUrl = afficheDossier,
                                                    rating = noteDossier,
                                                    onClick = { viewModel.openPinnedFolder(folder) },
                                                    onLongClick = { folderToRemove = folder }
                                                )
                                            } else {
                                                MediaPosterItem(
                                                    modifier = baseModifier,
                                                    title = titreDossier,
                                                    posterUrl = afficheDossier,
                                                    rating = noteDossier,
                                                    onClick = { viewModel.openPinnedFolder(folder) },
                                                    onLongClick = { folderToRemove = folder }
                                                )
                                            }
                                        } else if (fiche != null && afficheDossier != null) {
                                            TvMediaPosterItem(
                                                modifier = baseModifier.then(
                                                    suiviBulle(
                                                        TendanceSurvolee(
                                                            cle = cleCarte,
                                                            titre = titreDossier,
                                                            infos = fiche.infos,
                                                            resume = fiche.resume,
                                                            comptesFixes = listOfNotNull(fiche.compte)
                                                        )
                                                    )
                                                ),
                                                title = titreDossier,
                                                posterUrl = afficheDossier,
                                                onClick = { viewModel.openPinnedFolder(folder) },
                                                onLongClick = { folderToRemove = folder }
                                            )
                                        } else {
                                            PinnedFolderCard(
                                                modifier = baseModifier,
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
        if (isTv) {
            FenetreTendanceTv(
                tendance = fenetreTendance,
                positions = positionsSurvol,
                comptesDe = { id, serie -> viewModel.comptesDeLaTendance(id, serie) }
            )
        }
    }
}

/**
 * Carte sous le curseur qui a une bulle (télé) : une tendance de la semaine, ou une série épinglée comme dossier.
 * [cle] = celle de sa carte ; [tmdbId] et [serie] servent à trouver les comptes où est une tendance ; une série
 * épinglée donne directement son compte ([comptesFixes]).
 */
private data class TendanceSurvolee(
    val cle: String,
    val titre: String,
    val infos: String,
    val resume: String,
    val tmdbId: Int = 0,
    val serie: Boolean = false,
    val comptesFixes: List<String>? = null
)

/**
 * Où sont la carte sous le curseur et l'accueil lui-même (pixels, depuis la racine). Des états lus seulement par la
 * bulle, dans sa mise en page : une carte qui bouge encore après l'ouverture (fin du défilement) déplace la bulle avec
 * elle. Une valeur identique ne déclenche rien ; la bulle fermée, personne ne les lit.
 */
private class PositionsSurvol {
    var cle: String? = null
    var carte by mutableStateOf<Rect?>(null)
    var zone by mutableStateOf<Rect?>(null)
}

/** Ce que la mise en page a décidé pour la bulle, lu au dessin (pixels, dans la zone de l'accueil). */
private data class DessinBulle(
    val x: Int,
    val y: Int,
    val largeur: Int,
    val hauteur: Int,
    val pointeX: Int,
    val pointeEnBas: Boolean
)

// Bulle de BD des tendances : forme et couleurs
private val BULLE_LARGEUR = 400.dp
private val BULLE_RAYON = 18.dp
private val BULLE_POINTE = 16.dp
private val BULLE_DEMI_BASE = 11.dp
private val BULLE_PENTE = 9.dp
private val BULLE_TRAIT = 2.5.dp
private val BULLE_FOND = Color(0xFFFFFDF5)
private val BULLE_ENCRE = Color(0xFF141414)

/**
 * Contour d'une bulle de BD de [l] x [h] pixels (pointe comprise) : un rectangle aux coins arrondis et une pointe
 * d'un seul trait, en bas (bulle au-dessus de la carte) ou en haut. Sa base penche de [pente] vers le milieu de la bulle,
 * comme dans une BD. Le contour est rentré d'un demi-trait ([s]) pour que le trait entier reste dans la bulle.
 */
private fun cheminBulle(
    l: Float, h: Float, pointe: Float, rayon: Float, demiBase: Float, pente: Float,
    pointeX: Float, enBas: Boolean, s: Float
): Path {
    val gauche = s
    val droite = l - s
    val haut = if (enBas) s else pointe
    val bas = if (enBas) h - pointe else h - s
    val r = rayon.coerceAtMost((bas - haut) / 2f)
    val bout = pointeX.coerceIn(gauche + r, droite - r)
    val centreBase = (bout + if (bout < l / 2f) pente else -pente).coerceIn(gauche + r + demiBase, droite - r - demiBase)
    val b1 = centreBase - demiBase
    val b2 = centreBase + demiBase
    return Path().apply {
        moveTo(gauche + r, haut)
        if (!enBas) { lineTo(b1, haut); lineTo(bout, s); lineTo(b2, haut) }
        lineTo(droite - r, haut)
        arcTo(Rect(droite - 2 * r, haut, droite, haut + 2 * r), -90f, 90f, false)
        lineTo(droite, bas - r)
        arcTo(Rect(droite - 2 * r, bas - 2 * r, droite, bas), 0f, 90f, false)
        if (enBas) { lineTo(b2, bas); lineTo(bout, h - s); lineTo(b1, bas) }
        lineTo(gauche + r, bas)
        arcTo(Rect(gauche, bas - 2 * r, gauche + 2 * r, bas), 90f, 90f, false)
        lineTo(gauche, haut + r)
        arcTo(Rect(gauche, haut, gauche + 2 * r, haut + 2 * r), 180f, 90f, false)
        close()
    }
}

/**
 * Bulle d'une tendance (télé) : titre, année, note, « Sur Prime » quand le titre est dans un compte actif, et le résumé
 * (Sébastien 07/12/2026 13:31). Depuis 14:15, sans image, en bulle de BD collée à l'affiche, sa pointe tournée vers
 * elle, au-dessus de la rangée (util/FenetreTendance.placer). Elle ne prend jamais le curseur.
 */
@Composable
private fun FenetreTendanceTv(
    tendance: TendanceSurvolee?,
    positions: PositionsSurvol,
    comptesDe: suspend (Int, Boolean) -> List<String>
) {
    val t = tendance ?: return
    key(t.cle) {
        val apparition = remember { Animatable(0f) }
        LaunchedEffect(Unit) { apparition.animateTo(1f, tween(160)) }
        // Série épinglée : son compte est connu ; tendance : les comptes actifs qui ont son numéro TheMovieDB
        val comptes by produceState(initialValue = t.comptesFixes ?: emptyList(), t.tmdbId, t.serie, t.comptesFixes) {
            if (t.comptesFixes != null || t.tmdbId <= 0) return@produceState
            value = try { comptesDe(t.tmdbId, t.serie) } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                emptyList()
            }
        }
        val infos = t.infos
        val surComptes = be.sebo.besoplayer.util.FenetreTendance.comptes(comptes)
        // Décidé à la mise en page (place, pointe), lu seulement au dessin : écrit pendant la mise en page, il ne
        // redessine que la bulle, sans rien recomposer
        var dessin by remember { mutableStateOf<DessinBulle?>(null) }
        Box(
            modifier = Modifier
                .fillMaxSize()
                // Fondu peint sur la bulle seule (pas de calque plein écran pendant l'apparition, sur une télé à 2 Go)
                .drawBehind {
                    val b = dessin ?: return@drawBehind
                    val a = apparition.value
                    val trait = BULLE_TRAIT.toPx()
                    val chemin = cheminBulle(
                        l = b.largeur.toFloat(),
                        h = b.hauteur.toFloat(),
                        pointe = BULLE_POINTE.toPx(),
                        rayon = BULLE_RAYON.toPx(),
                        demiBase = BULLE_DEMI_BASE.toPx(),
                        pente = BULLE_PENTE.toPx(),
                        pointeX = b.pointeX.toFloat(),
                        enBas = b.pointeEnBas,
                        s = trait / 2f
                    )
                    translate(b.x.toFloat(), b.y.toFloat()) {
                        drawPath(chemin, BULLE_FOND, alpha = a)
                        drawPath(chemin, BULLE_ENCRE, alpha = a, style = Stroke(width = trait, join = StrokeJoin.Round))
                    }
                }
                .layout { measurable, constraints ->
                    val largeur = minOf(BULLE_LARGEUR.roundToPx(), constraints.maxWidth)
                    val pointe = BULLE_POINTE.roundToPx()
                    val texte = measurable.measure(
                        Constraints(minWidth = largeur, maxWidth = largeur, minHeight = 0, maxHeight = constraints.maxHeight)
                    )
                    val hauteur = texte.height + pointe
                    val marge = 12.dp.roundToPx()
                    val zone = positions.zone
                    val carte = positions.carte
                    val place = if (zone != null && carte != null) {
                        // Bord VISIBLE de l'AFFICHE (07/12/2026 22:29) : sans la marge de la carte autour d'elle, le
                        // tout agrandi autour du centre de la carte sous le curseur. Pointe posée sur son bord.
                        val affiche = be.sebo.besoplayer.util.FenetreTendance.afficheVisible(
                            gauche = carte.left - zone.left,
                            haut = carte.top - zone.top,
                            droite = carte.right - zone.left,
                            bas = carte.bottom - zone.top,
                            marge = be.sebo.besoplayer.util.FenetreTendance.MARGE_CARTE_DP.dp.toPx()
                        )
                        be.sebo.besoplayer.util.FenetreTendance.placer(
                            largeurZone = constraints.maxWidth,
                            hauteurZone = constraints.maxHeight,
                            carteGauche = affiche.gauche,
                            carteDroite = affiche.droite,
                            carteHaut = affiche.haut,
                            carteBas = affiche.bas,
                            largeur = largeur,
                            hauteur = hauteur,
                            marge = marge,
                            ecart = 0,
                            bordPointe = (BULLE_RAYON + BULLE_DEMI_BASE + BULLE_PENTE).roundToPx()
                        )
                    } else {
                        be.sebo.besoplayer.util.FenetreTendance.Place(
                            maxOf(0, constraints.maxWidth - largeur - marge), marge, largeur / 2, pointeEnBas = true
                        )
                    }
                    // Écrit sans être lu ici : une valeur identique ne redessine rien (égalité de la donnée)
                    dessin = DessinBulle(place.x, place.y, largeur, hauteur, place.pointeX, place.pointeEnBas)
                    layout(constraints.maxWidth, constraints.maxHeight) {
                        texte.place(place.x, place.y + if (place.pointeEnBas) 0 else pointe)
                    }
                }
        ) {
            Column(
                modifier = Modifier
                    .graphicsLayer { alpha = apparition.value }
                    .padding(horizontal = 16.dp, vertical = 11.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = t.titre,
                    color = BULLE_ENCRE,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (infos.isNotEmpty() || surComptes.isNotEmpty()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (infos.isNotEmpty()) {
                            Text(infos, color = Color(0xFF555555), fontSize = 12.sp, maxLines = 1)
                        }
                        if (surComptes.isNotEmpty()) {
                            if (infos.isNotEmpty()) Spacer(Modifier.width(8.dp))
                            Text(
                                text = surComptes,
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(Color(0xFF2E7D32))
                                    .padding(horizontal = 6.dp, vertical = 1.dp)
                            )
                        }
                    }
                }
                val resume = t.resume
                if (resume.isNotEmpty()) {
                    Text(
                        text = resume,
                        color = Color(0xFF222222),
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis
                    )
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
