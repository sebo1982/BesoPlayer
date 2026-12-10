@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package be.sebo.besoplayer.ui.components

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import be.sebo.besoplayer.data.model.PlaylistItem
import be.sebo.besoplayer.data.model.PlaybackProgress
import be.sebo.besoplayer.ui.WatchStatus
import be.sebo.besoplayer.ui.getWatchStatus
import be.sebo.besoplayer.viewmodel.MediaDetail
import be.sebo.besoplayer.util.TitresMedia
import be.sebo.besoplayer.util.ProchainEpisode
import be.sebo.besoplayer.util.MarquageVu

import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalContext
import be.sebo.besoplayer.util.DeviceUtils
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.input.key.*
import kotlinx.coroutines.launch

@Composable
fun MediaDetailOverlay(
    items: List<PlaylistItem>,
    initialIndex: Int,
    currentDetail: MediaDetail?,
    playbackProgressMap: Map<String, PlaybackProgress> = emptyMap(),
    getUniversalId: (PlaylistItem) -> String = { it.id },
    isDetailsExpanded: Boolean = false,
    onToggleDetailsExpanded: () -> Unit = {},
    onItemChange: (Int) -> Unit,
    showSearchButton: Boolean = false,
    isFavorite: Boolean = false,
    onToggleFavorite: () -> Unit = {},
    onSearch: (PlaylistItem) -> Unit = {},
    onPlay: (PlaylistItem) -> Unit,
    onPlayExternal: (PlaylistItem) -> Unit = {},
    onDownload: (PlaylistItem) -> Unit = {},
    // Appui long sur un épisode ou une saison : vu / non vu (titres, vu, libellé de l'ensemble, nom de la série), 01/12/2026
    onMarquerVu: (List<PlaylistItem>, Boolean, String?, String?) -> Unit = { _, _, _, _ -> },
    // Recherche par acteur (10/12/2026, util/RechercheActeur) : un visage ouvre la page de la personne ; [recouverte] :
    // cette page est par-dessus la fiche, qui ne prend plus le curseur
    recouverte: Boolean = false,
    onVisage: (be.sebo.besoplayer.util.RechercheActeur.Visage) -> Unit = {},
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val isTv = remember { DeviceUtils.isTv(context) }
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    
    val pagerState = rememberPagerState(initialPage = initialIndex) { items.size }
    val scope = rememberCoroutineScope()

    // Synchronisation du changement de page avec le ViewModel pour charger les détails
    LaunchedEffect(pagerState.currentPage) {
        onItemChange(pagerState.currentPage)
    }

    // Ce que la rangée des visages reçoit (10/12/2026) ; le glissement de la télé est lu ici, avant que la fiche
    // impose le sien à sa liste
    val surVisage by rememberUpdatedState(onVisage)
    val specRangees = androidx.compose.foundation.gestures.LocalBringIntoViewSpec.current
    val visagesFiche = remember(recouverte, specRangees) { VisagesFiche({ surVisage(it) }, recouverte, specRangees) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.85f))
            // Page d'un acteur par-dessus (10/12/2026) : aucune demande de curseur n'entre dans la fiche
            .focusProperties {
                if (recouverte) {
                    canFocus = false
                    onEnter = { cancelFocusChange() }
                }
            }
            .focusGroup()
            .onKeyEvent { event ->
                if (isTv && event.type == KeyEventType.KeyUp) {
                    when (event.key) {
                        Key.MediaPrevious, Key.PageUp -> {
                            if (pagerState.currentPage > 0) {
                                scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) }
                                true
                            } else false
                        }
                        Key.MediaNext, Key.PageDown -> {
                            if (pagerState.currentPage < items.size - 1) {
                                scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                                true
                            } else false
                        }
                        else -> false
                    }
                } else false
            }
            .clickable(enabled = !isTv, onClick = onClose), // Désactivé sur TV pour éviter les clics accidentels
        contentAlignment = Alignment.Center
    ) {
        val topPadding = if (isTv) 0.dp else if (isLandscape) 56.dp else 80.dp

        CompositionLocalProvider(LocalVisagesFiche provides visagesFiche) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize().padding(top = topPadding),
            beyondViewportPageCount = 1,
            pageSpacing = 16.dp,
            userScrollEnabled = !isTv // Sur TV on navigue par focus, pas par swipe
        ) { page ->
            val item = items[page]
            
            Card(
                modifier = Modifier
                    .fillMaxWidth(if (isTv) 1f else if (isLandscape) 0.9f else 0.95f)
                    .fillMaxHeight(if (isTv) 1f else if (isLandscape) 0.9f else 0.95f)
                    .clickable(enabled = false, onClick = {}),
                colors = CardDefaults.cardColors(containerColor = if (isTv) Color.Black else Color(0xFF121212)),
                shape = if (isTv) RoundedCornerShape(0.dp) else RoundedCornerShape(20.dp),
                border = if (isTv) null else BorderStroke(1.dp, Color.White.copy(alpha = 0.1f))
            ) {
                if (currentDetail != null && currentDetail.item.id == item.id) {
                    DetailContent(
                        detail = currentDetail,
                        playbackProgressMap = playbackProgressMap,
                        getUniversalId = getUniversalId,
                        isLandscape = isLandscape,
                        isTv = isTv,
                        isExpanded = isDetailsExpanded,
                        onToggleExpand = onToggleDetailsExpanded,
                        showSearchButton = showSearchButton,
                        isFavorite = isFavorite,
                        onToggleFavorite = onToggleFavorite,
                        onSearch = onSearch,
                        onPlay = onPlay,
                        onPlayExternal = onPlayExternal,
                        onDownload = onDownload,
                        onMarquerVu = onMarquerVu,
                        onClose = onClose
                    )
                } else {
                    // État de chargement avec les infos de base de la vignette
                    LoadingDetailContent(item, isLandscape, isTv, onClose)
                }
            }
        }
        } // CompositionLocalProvider des visages
    }
}

private fun findNextEpisodeToWatch(
    detail: MediaDetail,
    playbackProgressMap: Map<String, PlaybackProgress>,
    getUniversalId: (PlaylistItem) -> String
): PlaylistItem? {
    // Règle testée dans util/ProchainEpisode (lot 4b4) : l'épisode regardé le plus récemment décide.
    val dansLOrdre = ProchainEpisode.dansLOrdre(detail.seasons, detail.episodes)
    return ProchainEpisode.choisir(dansLOrdre) { ep -> playbackProgressMap[getUniversalId(ep)] ?: playbackProgressMap[ep.id] }
}

@Composable
private fun DetailContent(
    detail: MediaDetail,
    playbackProgressMap: Map<String, PlaybackProgress>,
    getUniversalId: (PlaylistItem) -> String,
    isLandscape: Boolean,
    isTv: Boolean,
    isExpanded: Boolean,
    onToggleExpand: () -> Unit,
    showSearchButton: Boolean,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onSearch: (PlaylistItem) -> Unit,
    onPlay: (PlaylistItem) -> Unit,
    onPlayExternal: (PlaylistItem) -> Unit,
    onDownload: (PlaylistItem) -> Unit,
    onMarquerVu: (List<PlaylistItem>, Boolean, String?, String?) -> Unit,
    onClose: () -> Unit
) {
    var selectedSeason by remember(detail.item.id) { mutableStateOf("") }
    // Menu d'options de l'appui long : un épisode, ou une saison (par son titre), 01/12/2026
    var menuEpisode by remember(detail.item.id) { mutableStateOf<PlaylistItem?>(null) }
    var menuSaison by remember(detail.item.id) { mutableStateOf<String?>(null) }
    val nomSerie = detail.item.seriesTitle ?: detail.item.title
    val progressionDe: (PlaylistItem) -> PlaybackProgress? = { ep -> playbackProgressMap[getUniversalId(ep)] ?: playbackProgressMap[ep.id] }

    menuEpisode?.let { ep ->
        MenuVuDialog(
            titre = ep.title,
            etat = MarquageVu.etat(listOf(ep), progressionDe),
            onVu = { onMarquerVu(listOf(ep), true, null, nomSerie); menuEpisode = null },
            onNonVu = { onMarquerVu(listOf(ep), false, null, nomSerie); menuEpisode = null },
            onDismiss = { menuEpisode = null }
        )
    }
    menuSaison?.let { saison ->
        val episodesSaison = detail.episodes[saison].orEmpty()
        // Nom en français pour l'affichage (« Season 1 » = « Saison 1 ») ; le nom reçu reste la clé des épisodes
        val nomAffiche = be.sebo.besoplayer.util.InfosFiche.nomSaison(saison)
        MenuVuDialog(
            titre = nomAffiche,
            etat = MarquageVu.etat(episodesSaison, progressionDe),
            quoi = "la saison",
            feminin = true,
            enChargement = episodesSaison.isEmpty(),
            onVu = { onMarquerVu(episodesSaison, true, nomAffiche, nomSerie); menuSaison = null },
            onNonVu = { onMarquerVu(episodesSaison, false, nomAffiche, nomSerie); menuSaison = null },
            onDismiss = { menuSaison = null }
        )
    }
    // Tant que la personne n'a pas choisi de saison, la fiche suit l'épisode à reprendre
    // (sur Stalker, les épisodes arrivent après les saisons).
    var saisonTouchee by remember(detail.item.id) { mutableStateOf(false) }
    
    // La plus récente d'abord, sans mélange quand les numéros sont à égalité (util/OrdreSaisons, 07/12/2026)
    val sortedSeasons = remember(detail.seasons) {
        detail.seasons.sortedWith(be.sebo.besoplayer.util.OrdreSaisons.plusRecenteDabord)
    }

    val nextEpisode = remember(detail, playbackProgressMap) {
        findNextEpisodeToWatch(detail, playbackProgressMap, getUniversalId)
    }

    val hasProgressInSeries = remember(detail, playbackProgressMap) {
        detail.episodes.values.flatten().any { ep ->
            val uId = getUniversalId(ep)
            val progress = playbackProgressMap[uId] ?: playbackProgressMap[ep.id]
            progress != null && progress.positionMs > 10000
        }
    }
    
    LaunchedEffect(detail.item.id, sortedSeasons, nextEpisode, hasProgressInSeries) {
        if (sortedSeasons.isNotEmpty() && (!saisonTouchee || selectedSeason.isBlank() || sortedSeasons.none { it.title == selectedSeason })) {
            if (hasProgressInSeries && nextEpisode != null) {
                val matchingSeason = sortedSeasons.find { s ->
                    val epList = detail.episodes[s.title] ?: emptyList()
                    epList.any { it.id == nextEpisode.id || it.url == nextEpisode.url }
                }
                selectedSeason = matchingSeason?.title ?: sortedSeasons.first().title
            } else {
                val itemSeasonNum = detail.item.seasonNumber ?: TitresMedia.parseSeasonNumber(detail.item.title, detail.item.group, detail.item.id)
                val matchingSeason = if (!itemSeasonNum.isNullOrBlank()) {
                    sortedSeasons.find { s ->
                        val sNum = s.seasonNumber ?: TitresMedia.parseSeasonNumber(s.title, s.group, s.id)
                        sNum == itemSeasonNum
                    }
                } else null
                selectedSeason = matchingSeason?.title ?: sortedSeasons.first().title
            }
        }
    }
    
    val episodes = detail.episodes[selectedSeason] ?: emptyList()
    val updatedDetail = remember(detail, sortedSeasons) { detail.copy(seasons = sortedSeasons) }

    val surEpisodeLong: (PlaylistItem) -> Unit = { menuEpisode = it }
    val surSaisonLong: (String) -> Unit = { menuSaison = it }
    if (isTv) {
        TvLayout(updatedDetail, playbackProgressMap, getUniversalId, selectedSeason, episodes, nextEpisode, isExpanded, onToggleExpand, onSeasonSelect = { selectedSeason = it; saisonTouchee = true }, showSearchButton, isFavorite, onToggleFavorite, onSearch, onPlay, onPlayExternal, onDownload, onClose, onEpisodeLongClick = surEpisodeLong, onSeasonLongClick = surSaisonLong)
    } else if (isLandscape) {
        LandscapeLayout(updatedDetail, playbackProgressMap, getUniversalId, selectedSeason, episodes, nextEpisode, isExpanded, onToggleExpand, onSeasonSelect = { selectedSeason = it; saisonTouchee = true }, showSearchButton, isFavorite, onToggleFavorite, onSearch, onPlay, onPlayExternal, onDownload, onClose, onEpisodeLongClick = surEpisodeLong, onSeasonLongClick = surSaisonLong)
    } else {
        PortraitLayout(updatedDetail, playbackProgressMap, getUniversalId, selectedSeason, episodes, nextEpisode, isExpanded, onToggleExpand, onSeasonSelect = { selectedSeason = it; saisonTouchee = true }, showSearchButton, isFavorite, onToggleFavorite, onSearch, onPlay, onPlayExternal, onDownload, onClose, onEpisodeLongClick = surEpisodeLong, onSeasonLongClick = surSaisonLong)
    }
}

@Composable
private fun LoadingDetailContent(
    item: PlaylistItem,
    isLandscape: Boolean,
    isTv: Boolean,
    onClose: () -> Unit
) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (isTv || isLandscape) {
            Row(modifier = Modifier.fillMaxSize()) {
                Box(modifier = Modifier.fillMaxHeight().weight(if (isTv) 0.35f else 0.25f)) {
                    AsyncImage(model = item.logo, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                }
                Column(modifier = Modifier.weight(if (isTv) 0.65f else 0.75f).padding(if (isTv) 48.dp else 24.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(item.title, style = if (isTv) MaterialTheme.typography.headlineLarge else MaterialTheme.typography.headlineSmall, color = Color.White, fontWeight = FontWeight.Bold)
                        if (!isTv) IconButton(onClick = onClose) { Icon(Icons.Default.Close, null, tint = Color.White) }
                    }
                    Spacer(Modifier.height(20.dp))
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                }
            }
        } else {
//...
            Column(modifier = Modifier.fillMaxSize()) {
                Box(modifier = Modifier.fillMaxWidth().height(240.dp)) {
                    AsyncImage(model = item.logo, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    Box(modifier = Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xFF121212)))))
                }
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(item.title, style = MaterialTheme.typography.headlineSmall, color = Color.White, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(20.dp))
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

@Composable
private fun TvLayout(
    detail: MediaDetail,
    playbackProgressMap: Map<String, PlaybackProgress>,
    getUniversalId: (PlaylistItem) -> String,
    selectedSeason: String,
    episodes: List<PlaylistItem>,
    nextEpisode: PlaylistItem?,
    isExpanded: Boolean,
    onToggleExpand: () -> Unit,
    onSeasonSelect: (String) -> Unit,
    showSearchButton: Boolean,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onSearch: (PlaylistItem) -> Unit,
    onPlay: (PlaylistItem) -> Unit,
    onPlayExternal: (PlaylistItem) -> Unit,
    onDownload: (PlaylistItem) -> Unit,
    onClose: () -> Unit,
    onEpisodeLongClick: (PlaylistItem) -> Unit = {},
    onSeasonLongClick: (String) -> Unit = {}
) {
    val firstItemFocusRequester = remember { FocusRequester() }
    val seasonsFocusRequester = remember { FocusRequester() }
    // Toute la colonne de droite : repli quand le bouton principal n'existe pas (22/11/2026)
    val colonneFocusRequester = remember { FocusRequester() }

    // On attend que les données soient chargées pour demander le focus.
    // Le bouton principal (« Reprendre », « Regarder S01E02 ») n'existe que si un épisode est à regarder : sans lui,
    // la demande échouait sans bruit (requestFocus rend faux) et le curseur n'allait nulle part. La colonne prend
    // alors le curseur sur son premier élément (saisons, épisodes, recherche).
    LaunchedEffect(detail.item.id, episodes.isNotEmpty(), detail.isSeasonsLoading) {
        if (!detail.isSeasonsLoading || episodes.isNotEmpty()) {
            try {
                // Petit délai pour laisser la mise en page se stabiliser
                kotlinx.coroutines.delay(200)
                if (!firstItemFocusRequester.requestFocus()) {
                    val repli = colonneFocusRequester.requestFocus()
                    android.util.Log.w("TV", "Curseur : fiche sans bouton principal, ${if (repli) "premier élément" else "aucun élément"}")
                }
            } catch (e: Exception) {
                // Log.e("TV", "Focus request failed", e)
            }
        }
    }

    Row(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        // Poster gauche (Plus large sur TV)
        Box(modifier = Modifier.fillMaxHeight().weight(0.35f)) {
            AsyncImage(
                model = detail.item.logo,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
            Box(modifier = Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), startX = 200f)))
            Box(modifier = Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black), startY = 600f)))
            
            Column(modifier = Modifier.align(Alignment.BottomStart).padding(32.dp)) {
                RatingAndDate(detail)
            }
        }

        // Contenu droit
        Column(
            modifier = Modifier
                .weight(0.65f)
                .padding(horizontal = 48.dp, vertical = 32.dp)
        ) {
            // Le titre reste fixe ; genre, saisons et épisodes sur UNE ligne, qui s'efface quand le curseur descend
            // vers les saisons et les épisodes, et revient quand il remonte (demande de Sébastien, 07/12/2026).
            // Suivi par le curseur, pas par le défilement : à l'ouverture, la liste glisse déjà au tiers (pivot de
            // la télé) et une ligne posée dans la liste serait partie avant d'être lue.
            var infosVisibles by remember(detail.item.id) { mutableStateOf(true) }
            val montrerInfos = Modifier.onFocusChanged { if (it.hasFocus) infosVisibles = true }
            val cacherInfos = Modifier.onFocusChanged { if (it.hasFocus) infosVisibles = false }

            // Une série se dessine en série dès l'ouverture, même avant ses saisons, sur tous les comptes
            // (07/12/2026, Sébastien : « j'ai d'abord l'ancienne affiche visible 1 seconde avec regarder, ajouter en
            // favoris, rechercher d'autres sources »). Filmé : fiche d'un film 0,4 s, puis celle de la série.
            val ficheSerie = be.sebo.besoplayer.util.InfosFiche.ficheDeSerie(
                saisonsPresentes = detail.seasons.isNotEmpty(),
                saisonsEnChargement = detail.isSeasonsLoading,
                estSerie = be.sebo.besoplayer.util.InfosFiche.estSerie(detail.item)
            )
            // Saisons pas encore là : la ligne d'infos garde sa place, vide (pendant le chargement, le « genre » de
            // l'aperçu est le nom du rayon, « Séries », et le nombre de saisons n'est pas connu)
            val saisonsEnAttente = ficheSerie && detail.seasons.isEmpty()

            Text(
                text = detail.item.title,
                style = MaterialTheme.typography.headlineLarge,
                color = Color.White,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            androidx.compose.animation.AnimatedVisibility(
                visible = infosVisibles,
                enter = androidx.compose.animation.expandVertically() + androidx.compose.animation.fadeIn(),
                exit = androidx.compose.animation.shrinkVertically() + androidx.compose.animation.fadeOut()
            ) {
                LigneInfosTv(detail, enChargement = saisonsEnAttente)
            }

            Spacer(modifier = Modifier.height(16.dp))

            val listState = androidx.compose.foundation.lazy.rememberLazyListState()

            // Glissement de la liste (demande de Sébastien, 07/12/2026 : « que le synopsis reste visible lorsque
            // j'arrive sur la fiche et disparaisse lorsque je descends »). Sur une télé, Compose place TOUJOURS
            // l'élément choisi au tiers de la liste (PivotBringIntoViewSpec) : à l'arrivée, le bouton « Visionner »
            // montait au tiers et cachait le synopsis. Ici : tant que le curseur est en haut de la fiche (synopsis,
            // « Plus d'infos », Visionner, cœur), la liste reste au plus près du haut, l'élément entier visible ;
            // à partir des saisons et des épisodes, le glissement au tiers de la télé reprend.
            // Appelée à chaque image du glissement : calcul sans mémoire, sur la position actuelle.
            val specTele = androidx.compose.foundation.gestures.LocalBringIntoViewSpec.current
            val ecartPx = with(androidx.compose.ui.platform.LocalDensity.current) { 8.dp.toPx() }
            var hauteurHaut by remember { mutableIntStateOf(0) }
            val specFiche = remember(detail.item.id, listState, specTele, ecartPx) {
                object : androidx.compose.foundation.gestures.BringIntoViewSpec {
                    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                        if (!infosVisibles) return specTele.calculateScrollDistance(offset, size, containerSize)
                        // Combien la liste a déjà glissé depuis son haut
                        val glisse = when (listState.firstVisibleItemIndex) {
                            0 -> listState.firstVisibleItemScrollOffset.toFloat()
                            1 -> if (hauteurHaut > 0) hauteurHaut + ecartPx + listState.firstVisibleItemScrollOffset
                                 else return specTele.calculateScrollDistance(offset, size, containerSize)
                            else -> return specTele.calculateScrollDistance(offset, size, containerSize)
                        }
                        return be.sebo.besoplayer.util.GlissementFiche.auPlusPresDuHaut(offset, size, containerSize, glisse)
                    }
                }
            }

            CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides specFiche) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .focusRequester(colonneFocusRequester)
                    .focusProperties {
                        down = if (listState.firstVisibleItemIndex < listState.layoutInfo.totalItemsCount - 1) FocusRequester.Default else FocusRequester.Cancel
                        up = if (listState.firstVisibleItemIndex > 0) FocusRequester.Default else FocusRequester.Cancel
                    },
                state = listState,
                // 8 dp entre les éléments (16 avant) : les épisodes compacts se suivent de près ; les blocs du haut
                // gardent leurs propres espaces (demande de Sébastien, 07/12/2026 : voir plus d'épisodes)
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    // Description et « Plus d'infos » : le curseur ici = en haut de la fiche, la ligne d'infos revient
                    Column(modifier = Modifier.fillMaxWidth().onSizeChanged { hauteurHaut = it.height }.then(montrerInfos)) {
                        Description(
                            detail.plot,
                            maxLines = if (isExpanded) 100 else 8,
                            isExpanded = isExpanded,
                            onToggleExpand = onToggleExpand
                        )
                        Spacer(modifier = Modifier.height(16.dp))

                        TvExpandableInfoSection(
                            detail = detail,
                            isExpanded = isExpanded,
                            onToggle = onToggleExpand
                        )

                        Spacer(modifier = Modifier.height(24.dp))
                    }
                }

                if (ficheSerie) {
                    item {
                        // Bouton Visionner Rapide pour les séries, et le favori à côté, en cœur seul
                        // (demande de Sébastien, 07/12/2026 : « redimensionné et à côté de visionner S1 E1 »)
                        val isTmdb = detail.item.url.startsWith("tmdb://")
                        Row(
                            modifier = Modifier.fillMaxWidth().then(montrerInfos),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(20.dp)
                        ) {
                            if (isTmdb) {
                                TvActionButton(
                                    text = "VISIONNER (RECHERCHER DANS MON CATALOGUE)",
                                    icon = Icons.Default.Search,
                                    isPrimary = true,
                                    modifier = Modifier.weight(1f).focusRequester(firstItemFocusRequester),
                                    onClick = { onSearch(detail.item) }
                                )
                            } else if (nextEpisode != null) {
                                TvActionButton(
                                    // Numéro de saison pris dans la saison : « S1:É1 » sur tous les comptes (Stalker
                                    // affichait le numéro de sa catégorie, « S110:É1 », 07/12/2026)
                                    text = ProchainEpisode.libelle(
                                        nextEpisode,
                                        playbackProgressMap[getUniversalId(nextEpisode)] ?: playbackProgressMap[nextEpisode.id],
                                        ProchainEpisode.saisonDe(nextEpisode, detail.seasons, detail.episodes)
                                    ),
                                    icon = Icons.Default.PlayArrow,
                                    isPrimary = true,
                                    modifier = Modifier.weight(1f).focusRequester(firstItemFocusRequester),
                                    onClick = { onPlay(nextEpisode) }
                                )
                            } else if (detail.isSeasonsLoading) {
                                // À la place de « Visionner » le temps que les épisodes arrivent, même taille :
                                // rien ne bouge quand le vrai bouton le remplace
                                TvBoutonChargement(Modifier.weight(1f))
                            }

                            // La série en favori, comme sur la fiche d'un film (demande de Sébastien, 22/11/2026)
                            TvBoutonFavoriCompact(isFavorite, onToggleFavorite)
                        }

                        if (detail.seasons.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(24.dp))
                            Text("Saisons", color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                            // Curseur sur les saisons = on descend : la ligne d'infos s'efface
                            Box(modifier = cacherInfos) {
                                // La rangée des saisons défile de côté : elle garde le glissement normal de la télé
                                CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides specTele) {
                                    TvSeasonSelector(detail.seasons, selectedSeason, onSeasonSelect, seasonsFocusRequester, onSeasonLongClick)
                                }
                            }
                            Spacer(modifier = Modifier.height(16.dp))
                        }
                    }

                    if (detail.isSeasonsLoading && episodes.isEmpty()) {
                        // Épisodes qui arrivent après les saisons (Stalker, Enigma) : la roue sous les saisons.
                        // Sans saisons encore, le bouton « Chargement » suffit.
                        if (detail.seasons.isNotEmpty()) {
                            item {
                                Box(modifier = Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    } else {
                        if (detail.seasons.isNotEmpty() && showSearchButton && !detail.item.url.startsWith("tmdb://")) {
                            item {
                                TvActionButton(
                                    text = "RECHERCHER TOUTES LES SOURCES",
                                    icon = Icons.Default.Search,
                                    modifier = cacherInfos,
                                    onClick = { onSearch(detail.item) }
                                )
                                Spacer(modifier = Modifier.height(16.dp))
                            }
                        }

                        items(episodes) { episode ->
                            val uId = getUniversalId(episode)
                            val watchStatus = getWatchStatus(playbackProgressMap[uId] ?: playbackProgressMap[episode.id])
                            TvEpisodeItemDetail(
                                episode = episode,
                                watchStatus = watchStatus,
                                modifier = cacherInfos,
                                onClick = { onPlay(episode) },
                                onLongClick = { onEpisodeLongClick(episode) }
                            )
                        }
                    }
                } else {
                    item {
                        TvMovieAction(detail, showSearchButton, isFavorite, onToggleFavorite, onSearch, onPlay, onPlayExternal, firstItemFocusRequester)
                        Spacer(modifier = Modifier.height(32.dp))
                    }
                }
            }
            } // CompositionLocalProvider du glissement de la fiche
        }
    }
}

/** Débord de la rangée des saisons de la télé de chaque côté, pour la case qui grossit sous le curseur. */
private val DEBORD_SAISONS = 16.dp

/** Temps du curseur sur une saison avant qu'elle s'affiche (08/12/2026) : un balayage rapide ne s'y arrête pas. */
private const val SAISON_AU_CURSEUR_MS = 200L

@Composable
private fun TvSeasonSelector(
    seasons: List<PlaylistItem>,
    selectedSeason: String,
    onSeasonSelect: (String) -> Unit,
    firstItemFocusRequester: FocusRequester,
    onSeasonLongClick: (String) -> Unit = {}
) {
    // La case qui a le curseur grossit de 10 % : avec 4 dp de marge, son bord gauche était coupé par la rangée
    // (Sébastien, 07/12/2026). La rangée déborde maintenant de 16 dp de chaque côté (la liste de la fiche laisse
    // dépasser jusqu'à 30 dp, ClipScrollableContainer de Compose) et ses marges intérieures passent à 20 dp :
    // les cases restent exactement à la même place qu'avant, avec de la place pour grossir.
    //
    // Saison suivie par le curseur (Sébastien, 08/12/2026 : « le curseur se trouve sur la saison 3, les épisodes de
    // cette saison seront affichés, sans devoir faire un clic ») : la case qui garde le curseur 0,2 s devient la saison
    // affichée (un balayage rapide ne recharge pas chaque saison au passage). En arrivant sur la rangée (depuis
    // Visionner ou les épisodes), le curseur se pose sur la saison affichée, pas sur la première : sinon l'arrivée
    // changerait de saison toute seule.
    val caseAffichee = remember { FocusRequester() }
    androidx.compose.foundation.lazy.LazyRow(
        modifier = Modifier
            .fillMaxWidth()
            .focusProperties {
                onEnter = {
                    // Case pas encore dessinée (hors de l'écran) : Compose choisit, comme avant
                    runCatching { caseAffichee.requestFocus() }
                }
            }
            .focusGroup()
            .layout { measurable, constraints ->
                if (!constraints.hasBoundedWidth) {
                    val p = measurable.measure(constraints)
                    return@layout layout(p.width, p.height) { p.place(0, 0) }
                }
                val debord = DEBORD_SAISONS.roundToPx()
                val largeur = constraints.maxWidth + 2 * debord
                val p = measurable.measure(constraints.copy(minWidth = largeur, maxWidth = largeur))
                layout(constraints.maxWidth, p.height) { p.place(-debord, 0) }
            }
            .padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = PaddingValues(horizontal = 4.dp + DEBORD_SAISONS)
    ) {
        items(seasons.size) { index ->
            val season = seasons[index]
            val isSelected = selectedSeason == season.title
            var isFocused by remember { mutableStateOf(false) }
            val scale by animateFloatAsState(if (isFocused) 1.1f else 1f)
            // Curseur posé 0,2 s sur une autre saison : elle s'affiche (08/12/2026)
            LaunchedEffect(isFocused) {
                if (isFocused && !isSelected) {
                    kotlinx.coroutines.delay(SAISON_AU_CURSEUR_MS)
                    onSeasonSelect(season.title)
                }
            }

            Surface(
                modifier = Modifier
                    .then(if (index == 0) Modifier.focusRequester(firstItemFocusRequester) else Modifier)
                    .then(if (isSelected) Modifier.focusRequester(caseAffichee) else Modifier)
                    .onFocusChanged { isFocused = it.isFocused }
                    .scale(scale)
                    // Appui long sur OK : menu vu / non vu de la saison (01/12/2026)
                    .combinedClickable(
                        onClick = { onSeasonSelect(season.title) },
                        onLongClick = { onSeasonLongClick(season.title) }
                    ),
                // Sous le curseur : fond blanc, texte noir (08/12/2026, CurseurTv) ; saison affichée : lavande à 40 %
                color = if (isFocused) CurseurTv.fond
                        else if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
                        else Color.White.copy(alpha = 0.08f),
                shape = RoundedCornerShape(12.dp),
                tonalElevation = if (isFocused) 8.dp else 0.dp
            ) {
                Text(
                    // « Season 1 » des serveurs Xtream et Stalker écrit en français (07/12/2026)
                    text = be.sebo.besoplayer.util.InfosFiche.nomSaison(season.title),
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                    color = if (isFocused) CurseurTv.texte else Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (isFocused) FontWeight.ExtraBold else if (isSelected) FontWeight.Bold else FontWeight.Normal
                )
            }
        }
    }
}

@Composable
private fun TvActionButton(
    text: String,
    icon: ImageVector,
    onClick: () -> Unit,
    isPrimary: Boolean = false,
    modifier: Modifier = Modifier,
    // Couleur propre au bouton (rouge du favori déjà ajouté) : le curseur se voit au contour blanc et au grossissement
    couleur: Color? = null
) {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (isFocused) 1.08f else 1f)

    Button(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .height(64.dp)
            .scale(scale)
            .onFocusChanged { isFocused = it.isFocused },
        shape = RoundedCornerShape(16.dp),
        // Sous le curseur : fond blanc, texte et icône noirs (08/12/2026, CurseurTv ; avant lavande clair et texte
        // blanc). Un bouton à couleur propre (rouge du favori ajouté) la garde, avec le contour blanc.
        colors = ButtonDefaults.buttonColors(
            containerColor = if (couleur != null) (if (isFocused) couleur else couleur.copy(alpha = 0.8f))
                            else if (isFocused) CurseurTv.fond
                            else if (isPrimary) MaterialTheme.colorScheme.primary.copy(alpha = 0.8f)
                            else Color.White.copy(alpha = 0.15f)
        ),
        border = if (isFocused && couleur != null) BorderStroke(3.dp, Color.White) else null
    ) {
        val teinte = if (isFocused && couleur == null) CurseurTv.texte else Color.White
        Icon(icon, null, modifier = Modifier.size(28.dp), tint = teinte)
        Spacer(Modifier.width(16.dp))
        // Une seule ligne : un texte trop long (bouton plus étroit à côté du cœur, 07/12/2026) finit par « … »
        // et défile sous le curseur, comme les titres des listes
        val defile = titreDefilantActif(isFocused)
        Text(
            text,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 18.sp,
            color = teinte,
            maxLines = 1,
            overflow = finDuTitre(defile),
            modifier = Modifier.titreDefilant(defile)
        )
    }
}

/**
 * Favori de la fiche d'une série sur la télé, en cœur seul à côté du bouton de lecture (demande de Sébastien,
 * 07/12/2026). Cœur vide = pas en favori ; fond rouge et cœur plein = en favori ; OK bascule.
 */
@Composable
private fun TvBoutonFavoriCompact(isFavorite: Boolean, onToggleFavorite: () -> Unit) {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (isFocused) 1.08f else 1f)

    Button(
        onClick = onToggleFavorite,
        modifier = Modifier
            .size(64.dp)
            .scale(scale)
            .onFocusChanged { isFocused = it.isFocused },
        shape = RoundedCornerShape(16.dp),
        contentPadding = PaddingValues(0.dp),
        // Sous le curseur : fond blanc et cœur noir (08/12/2026, CurseurTv) ; en favori, il reste rouge avec le
        // contour blanc
        colors = ButtonDefaults.buttonColors(
            containerColor = if (isFavorite) (if (isFocused) Color.Red else Color.Red.copy(alpha = 0.8f))
                            else if (isFocused) CurseurTv.fond
                            else Color.White.copy(alpha = 0.15f)
        ),
        border = if (isFocused && isFavorite) BorderStroke(3.dp, Color.White) else null
    ) {
        Icon(
            imageVector = if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
            contentDescription = if (isFavorite) "Retirer des favoris" else "Ajouter aux favoris",
            modifier = Modifier.size(30.dp),
            tint = if (isFocused && !isFavorite) CurseurTv.texte else Color.White
        )
    }
}

/**
 * À la place du bouton « Visionner » d'une série tant que ses épisodes ne sont pas là (télé, 07/12/2026) :
 * même hauteur et même forme, grisé, sans curseur possible (rien à lancer encore).
 */
@Composable
private fun TvBoutonChargement(modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth().height(64.dp),
        shape = RoundedCornerShape(16.dp),
        color = Color.White.copy(alpha = 0.08f)
    ) {
        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            CircularProgressIndicator(modifier = Modifier.size(24.dp), color = Color.White.copy(alpha = 0.7f), strokeWidth = 3.dp)
            Spacer(Modifier.width(16.dp))
            Text(
                "CHARGEMENT DES ÉPISODES…",
                fontWeight = FontWeight.ExtraBold,
                fontSize = 18.sp,
                color = Color.White.copy(alpha = 0.7f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Genre, saisons et épisodes sur une seule ligne, sous le titre de la fiche (télé, 07/12/2026).
 * [enChargement] : série dont les saisons arrivent ; la ligne garde sa hauteur, vide, pour que le synopsis ne
 * bouge pas quand elle se remplit.
 */
@Composable
private fun LigneInfosTv(detail: MediaDetail, enChargement: Boolean = false) {
    if (enChargement) {
        RangeeInfosTv {}
        return
    }
    val genre = detail.genre?.takeIf { it.isNotBlank() }
    val compte = if (detail.seasons.isNotEmpty()) {
        be.sebo.besoplayer.util.InfosFiche.saisonsEtEpisodes(detail.seasons.size, detail.episodes.values.sumOf { it.size })
    } else null
    if (genre == null && compte == null) return

    RangeeInfosTv {
        if (genre != null) {
            // Un genre trop long se coupe ; le nombre de saisons et d'épisodes reste toujours entier
            Text(
                genre,
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
        }
        if (genre != null && compte != null) {
            Text("•", color = Color.Gray, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(horizontal = 12.dp))
        }
        if (compte != null) {
            Text(compte, color = Color.Gray, style = MaterialTheme.typography.bodyLarge, maxLines = 1, softWrap = false)
        }
    }
}

/**
 * Rangée de la ligne d'infos, TOUJOURS de la même hauteur : avec ou sans genre (les séries Stalker n'en ont pas),
 * pleine ou vide pendant le chargement (07/12/2026). Mesuré sur la télé : la ligne vide du chargement (style du genre)
 * dépassait de 6 dp la ligne « 2 saisons • 17 épisodes » d'une série Stalker, et le synopsis remontait à l'arrivée
 * des épisodes. Deux textes invisibles de largeur nulle, un par style de la ligne, fixent la hauteur.
 */
@Composable
private fun RangeeInfosTv(content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(" ", style = MaterialTheme.typography.titleMedium, maxLines = 1, color = Color.Transparent, modifier = Modifier.width(0.dp))
        Text(" ", style = MaterialTheme.typography.bodyLarge, maxLines = 1, color = Color.Transparent, modifier = Modifier.width(0.dp))
        content()
    }
}

/**
 * Ajouter aux favoris ou en retirer, sur la fiche de la télé (film ou série), comme le bouton du téléphone :
 * rouge et « RETIRER DES FAVORIS » quand l'élément y est déjà (demande de Sébastien, 22/11/2026).
 */
@Composable
private fun TvBoutonFavori(isFavorite: Boolean, onToggleFavorite: () -> Unit) {
    TvActionButton(
        text = if (isFavorite) "RETIRER DES FAVORIS" else "AJOUTER AUX FAVORIS",
        icon = if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
        couleur = if (isFavorite) Color.Red else null,
        onClick = onToggleFavorite
    )
}

@Composable
private fun TvMovieAction(
    detail: MediaDetail,
    showSearchButton: Boolean,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onSearch: (PlaylistItem) -> Unit,
    onPlay: (PlaylistItem) -> Unit,
    onPlayExternal: (PlaylistItem) -> Unit,
    firstItemFocusRequester: FocusRequester
) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        val isTmdb = detail.item.url.startsWith("tmdb://")

        if (isTmdb) {
            // Pour les contenus TMDB (Tendances) : la recherche dans le catalogue, et le favori
            TvActionButton(
                text = "RECHERCHER DANS MON CATALOGUE",
                icon = Icons.Default.Search,
                isPrimary = true,
                modifier = Modifier.focusRequester(firstItemFocusRequester),
                onClick = { onSearch(detail.item) }
            )

            TvBoutonFavori(isFavorite, onToggleFavorite)
        } else {
            TvActionButton(
                text = "REGARDER",
                icon = Icons.Default.PlayArrow,
                isPrimary = true,
                modifier = Modifier.focusRequester(firstItemFocusRequester),
                onClick = { onPlay(detail.item) }
            )

            TvBoutonFavori(isFavorite, onToggleFavorite)

            TvActionButton(
                text = "RECHERCHER D'AUTRES VERSIONS",
                icon = Icons.Default.Search,
                onClick = { onSearch(detail.item) }
            )
        }
    }
}

/**
 * Carte d'un épisode sur la télé, compacte (demande de Sébastien, 07/12/2026 : voir plus d'épisodes sur la fiche).
 * Avant : vignette 160 x 90, marge 12, 16 dp entre les cartes = 130 dp par épisode, 2,8 visibles.
 * Maintenant : vignette 96 x 54 (16:9), marge 6, 8 dp entre les cartes = 74 dp par épisode, près de 5 visibles.
 * Le titre garde sa taille (lisible à distance) et ses deux lignes, qui tiennent dans les 54 dp de la vignette.
 */
@Composable
private fun TvEpisodeItemDetail(
    episode: PlaylistItem,
    watchStatus: WatchStatus = WatchStatus.NONE,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null
) {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (isFocused) 1.03f else 1f)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .scale(scale)
            .onFocusChanged { isFocused = it.isFocused }
            // Appui long sur OK : menu vu / non vu de l'épisode (01/12/2026)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        // Sous le curseur : fond blanc, titre noir (08/12/2026, CurseurTv ; avant lavande clair et titre blanc)
        color = if (isFocused) CurseurTv.fond
                else Color.White.copy(alpha = 0.05f),
        shape = RoundedCornerShape(12.dp),
        tonalElevation = if (isFocused) 4.dp else 0.dp
    ) {
        Row(modifier = Modifier.padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(modifier = Modifier.size(96.dp, 54.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFF222222))) {
                AsyncImage(model = episode.logo, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                if (watchStatus != WatchStatus.NONE) {
                    Box(
                        modifier = Modifier
                            .padding(4.dp)
                            .size(12.dp)
                            .background(
                                color = if (watchStatus == WatchStatus.FINISHED) Color.Green else Color.Red,
                                shape = androidx.compose.foundation.shape.CircleShape
                            )
                            .align(Alignment.TopEnd)
                    )
                }
                Box(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.3f)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.PlayArrow, null, tint = Color.White, modifier = Modifier.size(24.dp))
                }
            }
            Spacer(modifier = Modifier.width(16.dp))
            Text(
                text = episode.title,
                color = if (isFocused) CurseurTv.texte else Color.White,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                fontWeight = if (isFocused) FontWeight.ExtraBold else FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun TvExpandableInfoSection(
    detail: MediaDetail,
    isExpanded: Boolean,
    onToggle: () -> Unit
) {
    val hasExtraInfo = !detail.director.isNullOrBlank() || !detail.cast.isNullOrBlank() || detail.visages.isNotEmpty()
    var isFocused by remember { mutableStateOf(false) }

    if (hasExtraInfo) {
        // L'en-tête seul prend le curseur (10/12/2026) : avant, tout le cadre devenait blanc sous le curseur, y compris
        // le texte déplié, resté blanc (illisible). Le contenu déplié est maintenant à côté, et ses visages prennent
        // le curseur chacun leur tour.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.White.copy(alpha = 0.05f), RoundedCornerShape(12.dp))
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { isFocused = it.isFocused }
                    .clickable { onToggle() }
                    .background(
                        if (isFocused) CurseurTv.fond // Sous le curseur : fond blanc, texte noir (08/12/2026, CurseurTv)
                        else Color.Transparent,
                        RoundedCornerShape(12.dp)
                    )
                    .padding(12.dp)
            ) {
                Text(
                    text = if (isExpanded) "MOINS D'INFOS" else "PLUS D'INFOS (CASTING...)",
                    style = MaterialTheme.typography.titleMedium,
                    color = if (isFocused) CurseurTv.texte else MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold
                )
                Icon(
                    imageVector = if (isExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    contentDescription = null,
                    tint = if (isFocused) CurseurTv.texte else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp)
                )
            }

            androidx.compose.animation.AnimatedVisibility(
                visible = isExpanded,
                enter = androidx.compose.animation.expandVertically() + androidx.compose.animation.fadeIn(),
                exit = androidx.compose.animation.shrinkVertically() + androidx.compose.animation.fadeOut()
            ) {
                Column(modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 12.dp)) {
                    if (detail.visages.isNotEmpty() && LocalVisagesFiche.current != null) {
                        // Visages : OK ouvre les films et séries de la personne dans les comptes (util/RechercheActeur)
                        Text("Réalisation et casting", color = Color.Gray, style = MaterialTheme.typography.labelMedium)
                        RangeeVisages(detail.visages, estTele = true)
                    } else {
                        if (!detail.director.isNullOrBlank()) {
                            Text("Réalisateur", color = Color.Gray, style = MaterialTheme.typography.labelMedium)
                            Text(detail.director, color = Color.White, style = MaterialTheme.typography.bodyLarge)
                            Spacer(Modifier.height(12.dp))
                        }

                        if (!detail.cast.isNullOrBlank()) {
                            Text("Casting", color = Color.Gray, style = MaterialTheme.typography.labelMedium)
                            Text(detail.cast, color = Color.White, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LandscapeLayout(
    detail: MediaDetail,
    playbackProgressMap: Map<String, PlaybackProgress>,
    getUniversalId: (PlaylistItem) -> String,
    selectedSeason: String,
    episodes: List<PlaylistItem>,
    nextEpisode: PlaylistItem?,
    isExpanded: Boolean,
    onToggleExpand: () -> Unit,
    onSeasonSelect: (String) -> Unit,
    showSearchButton: Boolean,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onSearch: (PlaylistItem) -> Unit,
    onPlay: (PlaylistItem) -> Unit,
    onPlayExternal: (PlaylistItem) -> Unit,
    onDownload: (PlaylistItem) -> Unit,
    onClose: () -> Unit,
    onEpisodeLongClick: (PlaylistItem) -> Unit = {},
    onSeasonLongClick: (String) -> Unit = {}
) {
    Row(modifier = Modifier.fillMaxSize()) {
        // Poster gauche
        Box(modifier = Modifier.fillMaxHeight().weight(0.25f)) {
            AsyncImage(
                model = detail.item.logo,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
            Box(modifier = Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xFF121212)), startY = 300f)))
            
            Column(modifier = Modifier.align(Alignment.BottomStart).padding(16.dp)) {
                RatingAndDate(detail)
            }
        }

        // Contenu droit
        Column(
            modifier = Modifier
                .weight(0.75f)
                .padding(horizontal = 24.dp, vertical = 16.dp)
        ) {
            // Header (Titre + Fermer)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = detail.item.title, 
                    style = MaterialTheme.typography.headlineSmall, 
                    color = Color.White, 
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onClose, modifier = Modifier.size(36.dp)) { 
                    Icon(Icons.Default.Close, null, tint = Color.White, modifier = Modifier.size(24.dp)) 
                }
            }
            
            if (detail.genre != null && detail.genre.isNotBlank()) {
                Text(detail.genre, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
            }

            if (detail.seasons.isNotEmpty()) {
                val totalEpisodes = detail.episodes.values.sumOf { it.size }
                Text(
                    text = be.sebo.besoplayer.util.InfosFiche.saisonsEtEpisodes(detail.seasons.size, totalEpisodes),
                    color = Color.Gray,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }

            Spacer(modifier = Modifier.height(12.dp))
            
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    Description(detail.plot, maxLines = if (isExpanded) 100 else 6, isExpanded = isExpanded, onToggleExpand = onToggleExpand)
                    Spacer(modifier = Modifier.height(8.dp))
                    
                    ExpandableInfoSection(
                        detail = detail,
                        isExpanded = isExpanded,
                        onToggle = onToggleExpand
                    )
                    
                    Spacer(modifier = Modifier.height(16.dp))
                }

                if (detail.seasons.isNotEmpty()) {
                    item {
                        if (nextEpisode != null && !detail.item.url.startsWith("tmdb://")) {
                            BoutonProchainEpisode(nextEpisode, playbackProgressMap[getUniversalId(nextEpisode)] ?: playbackProgressMap[nextEpisode.id], onPlay, ProchainEpisode.saisonDe(nextEpisode, detail.seasons, detail.episodes))
                        }
                        // La série en favori, comme sur la fiche d'un film (demande de Sébastien, 22/11/2026)
                        BoutonFavori(isFavorite, onToggleFavorite)
                        Spacer(modifier = Modifier.height(16.dp))
                        Text("Saisons", color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                        SeasonSelector(detail.seasons, selectedSeason, onSeasonSelect, onSeasonLongClick)
                        Spacer(modifier = Modifier.height(8.dp))
                    }
                    
                    if (detail.isSeasonsLoading && episodes.isEmpty()) {
                        item {
                            Box(modifier = Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    } else {
                        if (detail.seasons.isNotEmpty() && showSearchButton) {
                            // Bouton Rechercher pour les séries (en haut de la liste des épisodes)
                            item {
                                OutlinedButton(
                                    onClick = { onSearch(detail.item) },
                                    modifier = Modifier.fillMaxWidth().height(48.dp),
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.primary)
                                ) {
                                    Icon(Icons.Default.Search, null, modifier = Modifier.size(20.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("RECHERCHER", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                }
                                Spacer(modifier = Modifier.height(12.dp))
                            }
                        }
                        
                        items(episodes) { episode ->
                            val uId = getUniversalId(episode)
                            val watchStatus = getWatchStatus(playbackProgressMap[uId] ?: playbackProgressMap[episode.id])
                            EpisodeItemDetail(
                                episode = episode, 
                                watchStatus = watchStatus, 
                                showDownloadButton = !showSearchButton,
                                onClick = { onPlay(episode) },
                                onLongClick = { onEpisodeLongClick(episode) },
                                onExternalClick = { onPlayExternal(episode) },
                                onDownload = { onDownload(episode) }
                            )
                        }
                    }
                } else {
                    item {
                        MovieAction(detail, showSearchButton, isFavorite, onToggleFavorite, onSearch, onPlay, onPlayExternal, onDownload)
                        Spacer(modifier = Modifier.height(24.dp))
                    }
                }
                
                item {
                    Spacer(modifier = Modifier.height(24.dp))
                }
            }
        }
    }
}

@Composable
private fun PortraitLayout(
    detail: MediaDetail,
    playbackProgressMap: Map<String, PlaybackProgress>,
    getUniversalId: (PlaylistItem) -> String,
    selectedSeason: String,
    episodes: List<PlaylistItem>,
    nextEpisode: PlaylistItem?,
    isExpanded: Boolean,
    onToggleExpand: () -> Unit,
    onSeasonSelect: (String) -> Unit,
    showSearchButton: Boolean,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onSearch: (PlaylistItem) -> Unit,
    onPlay: (PlaylistItem) -> Unit,
    onPlayExternal: (PlaylistItem) -> Unit,
    onDownload: (PlaylistItem) -> Unit,
    onClose: () -> Unit,
    onEpisodeLongClick: (PlaylistItem) -> Unit = {},
    onSeasonLongClick: (String) -> Unit = {}
) {
    Box(modifier = Modifier.fillMaxSize()) {
        // Background Image (Top)
        Box(modifier = Modifier.fillMaxWidth().height(240.dp)) {
            AsyncImage(
                model = detail.item.logo,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
            Box(modifier = Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xFF121212)))))
        }

        Column(modifier = Modifier.fillMaxSize()) {
            // Header flottant pour fermer
            Row(modifier = Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.End) {
                IconButton(
                    onClick = onClose, 
                    modifier = Modifier.size(36.dp),
                    colors = IconButtonDefaults.iconButtonColors(containerColor = Color.Black.copy(alpha = 0.5f))
                ) {
                    Icon(Icons.Default.Close, null, tint = Color.White, modifier = Modifier.size(20.dp))
                }
            }
            
            Spacer(modifier = Modifier.height(100.dp))

            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    Text(
                        text = detail.item.title,
                        style = MaterialTheme.typography.headlineSmall,
                        color = Color.White,
                        fontWeight = FontWeight.Bold
                    )
                    
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
                        RatingAndDate(detail)
                        if (detail.genre != null && detail.genre.isNotBlank()) {
                            Spacer(Modifier.width(12.dp))
                            Text(detail.genre, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
                        }
                    }

                    if (detail.seasons.isNotEmpty()) {
                        val totalEpisodes = detail.episodes.values.sumOf { it.size }
                        Text(
                            text = be.sebo.besoplayer.util.InfosFiche.saisonsEtEpisodes(detail.seasons.size, totalEpisodes),
                            color = Color.Gray,
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(bottom = 8.dp)
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Description(detail.plot, maxLines = if (isExpanded) 100 else 5, isExpanded = isExpanded, onToggleExpand = onToggleExpand)
                    
                    Spacer(modifier = Modifier.height(8.dp))
                    
                    ExpandableInfoSection(
                        detail = detail,
                        isExpanded = isExpanded,
                        onToggle = onToggleExpand
                    )
                    
                    Spacer(modifier = Modifier.height(16.dp))
                }

                if (detail.seasons.isNotEmpty()) {
                    item {
                        if (nextEpisode != null && !detail.item.url.startsWith("tmdb://")) {
                            BoutonProchainEpisode(nextEpisode, playbackProgressMap[getUniversalId(nextEpisode)] ?: playbackProgressMap[nextEpisode.id], onPlay, ProchainEpisode.saisonDe(nextEpisode, detail.seasons, detail.episodes))
                        }
                        // La série en favori, comme sur la fiche d'un film (demande de Sébastien, 22/11/2026)
                        BoutonFavori(isFavorite, onToggleFavorite)
                        Spacer(modifier = Modifier.height(16.dp))
                        Text("Saisons", color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                        SeasonSelector(detail.seasons, selectedSeason, onSeasonSelect, onSeasonLongClick)
                        Spacer(modifier = Modifier.height(8.dp))
                    }
                    
                    if (detail.isSeasonsLoading && episodes.isEmpty()) {
                        item {
                            Box(modifier = Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    } else {
                        if (detail.seasons.isNotEmpty() && showSearchButton) {
                            // Bouton Rechercher pour les séries (en haut de la liste des épisodes)
                            item {
                                OutlinedButton(
                                    onClick = { onSearch(detail.item) },
                                    modifier = Modifier.fillMaxWidth().height(48.dp),
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.primary)
                                ) {
                                    Icon(Icons.Default.Search, null, modifier = Modifier.size(20.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("RECHERCHER", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                }
                                Spacer(modifier = Modifier.height(12.dp))
                            }
                        }
                        
                        items(episodes) { episode ->
                            val uId = getUniversalId(episode)
                            val watchStatus = getWatchStatus(playbackProgressMap[uId] ?: playbackProgressMap[episode.id])
                            EpisodeItemDetail(
                                episode = episode, 
                                watchStatus = watchStatus, 
                                showDownloadButton = !showSearchButton,
                                onClick = { onPlay(episode) },
                                onLongClick = { onEpisodeLongClick(episode) },
                                onExternalClick = { onPlayExternal(episode) },
                                onDownload = { onDownload(episode) }
                            )
                        }
                    }
                } else {
                    item {
                        MovieAction(detail, showSearchButton, isFavorite, onToggleFavorite, onSearch, onPlay, onPlayExternal, onDownload)
                        Spacer(modifier = Modifier.height(24.dp))
                    }
                }
            }
        }
    }
}

/** Bouton du téléphone : reprendre ou continuer la série (règle dans util/ProchainEpisode, lot 4b4). */
@Composable
private fun BoutonProchainEpisode(
    episode: PlaylistItem,
    progression: PlaybackProgress?,
    onPlay: (PlaylistItem) -> Unit,
    // Saison de la fiche qui contient l'épisode : son numéro dans le texte, comme sur la télé (07/12/2026)
    saison: PlaylistItem? = null
) {
    Button(
        onClick = { onPlay(episode) },
        modifier = Modifier.fillMaxWidth().height(48.dp),
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
    ) {
        Icon(Icons.Default.PlayArrow, null, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(ProchainEpisode.libelle(episode, progression, saison), fontWeight = FontWeight.Bold, fontSize = 14.sp)
    }
    Spacer(modifier = Modifier.height(16.dp))
}

/** Bouton du téléphone : ajouter aux favoris ou en retirer, commun aux fiches des films et des séries (22/11/2026). */
@Composable
private fun BoutonFavori(isFavorite: Boolean, onToggleFavorite: () -> Unit) {
    Button(
        onClick = onToggleFavorite,
        modifier = Modifier.fillMaxWidth().height(48.dp),
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (isFavorite) Color.Red.copy(alpha = 0.8f) else MaterialTheme.colorScheme.secondary
        )
    ) {
        Icon(
            imageVector = if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
            contentDescription = null,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = if (isFavorite) "RETIRER DES FAVORIS" else "AJOUTER AUX FAVORIS",
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp
        )
    }
}

@Composable
private fun SeasonSelector(
    seasons: List<PlaylistItem>,
    selectedSeason: String,
    onSeasonSelect: (String) -> Unit,
    onSeasonLongClick: (String) -> Unit = {}
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        seasons.forEach { season ->
            val isSelected = selectedSeason == season.title
            Surface(
                // Appui long : menu vu / non vu de la saison (01/12/2026)
                modifier = Modifier.combinedClickable(
                    onClick = { onSeasonSelect(season.title) },
                    onLongClick = { onSeasonLongClick(season.title) }
                ),
                color = if (isSelected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.05f),
                shape = RoundedCornerShape(8.dp)
            ) {
                Text(
                    // « Season 1 » des serveurs Xtream et Stalker écrit en français (07/12/2026)
                    text = be.sebo.besoplayer.util.InfosFiche.nomSaison(season.title),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    color = if (isSelected) Color.White else Color.Gray,
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }
    }
}

@Composable
private fun RatingAndDate(detail: MediaDetail) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (detail.rating != null && detail.rating != "0" && detail.rating.isNotBlank()) {
            Icon(Icons.Default.Star, null, tint = Color(0xFFFFD700), modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(4.dp))
            Text(detail.rating, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            Spacer(Modifier.width(8.dp))
        }
        if (detail.releaseDate != null && detail.releaseDate.isNotBlank()) {
            Text(detail.releaseDate, color = Color.Gray, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun Description(plot: String?, maxLines: Int = 100, isExpanded: Boolean, onToggleExpand: () -> Unit = {}) {
    plot?.let {
        if (it.isNotBlank() && it != "null") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onToggleExpand() }
            ) {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.9f),
                    maxLines = maxLines,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = 22.sp
                )
                
                if (!isExpanded) {
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowDown,
                        contentDescription = "Lire plus",
                        tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .padding(top = 4.dp)
                            .size(20.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun MovieAction(
    detail: MediaDetail, 
    showSearchButton: Boolean, 
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onSearch: (PlaylistItem) -> Unit, 
    onPlay: (PlaylistItem) -> Unit,
    onPlayExternal: (PlaylistItem) -> Unit,
    onDownload: (PlaylistItem) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (detail.isSeasonsLoading) {
            Button(
                onClick = {},
                enabled = false,
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color.Gray)
            ) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text("Chargement en cours...", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = Color.White)
            }
        } else {
            val isTmdb = detail.item.url.startsWith("tmdb://")
            
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { if (isTmdb) onSearch(detail.item) else onPlay(detail.item) },
                    modifier = Modifier.weight(1f).height(48.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) {
                    Icon(
                        imageVector = if (isTmdb) Icons.Default.Search else Icons.Default.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (isTmdb) "RECHERCHER" else "REGARDER",
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                }
            }

            // Bouton "AJOUTER AUX FAVORIS" (or RETIRER DES FAVORIS)
            BoutonFavori(isFavorite, onToggleFavorite)
            
            // Bouton "LIRE AVEC VLC" (si non TMDB)
            if (!isTmdb) {
                OutlinedButton(
                    onClick = { onPlayExternal(detail.item) },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.primary)
                ) {
                    Icon(Icons.AutoMirrored.Filled.OpenInNew, null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("LIRE AVEC VLC", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
            }

            if (!isTmdb && !showSearchButton) {
                OutlinedButton(
                    onClick = { onDownload(detail.item) },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.primary)
                ) {
                    Icon(Icons.Default.Download, null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("TÉLÉCHARGER", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
            }
            
            if (!isTmdb && showSearchButton) {
                OutlinedButton(
                    onClick = { onSearch(detail.item) },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.primary)
                ) {
                    Icon(Icons.Default.Search, null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("RECHERCHER", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
            }
        }
    }
}

@Composable
private fun ExpandableInfoSection(
    detail: MediaDetail,
    isExpanded: Boolean,
    onToggle: () -> Unit
) {
    val hasExtraInfo = !detail.director.isNullOrBlank() || !detail.cast.isNullOrBlank() || detail.visages.isNotEmpty()

    if (hasExtraInfo) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onToggle() }
                .background(Color.White.copy(alpha = 0.05f), RoundedCornerShape(8.dp))
                .padding(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = if (isExpanded) "Moins d'infos" else "Plus d'infos",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold
                )
                Icon(
                    imageVector = if (isExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }

            androidx.compose.animation.AnimatedVisibility(
                visible = isExpanded,
                enter = androidx.compose.animation.expandVertically() + androidx.compose.animation.fadeIn(),
                exit = androidx.compose.animation.shrinkVertically() + androidx.compose.animation.fadeOut()
            ) {
                Column(modifier = Modifier.padding(top = 12.dp)) {
                    if (detail.visages.isNotEmpty() && LocalVisagesFiche.current != null) {
                        // Visages (10/12/2026, util/RechercheActeur) : un toucher ouvre les films et séries de la personne
                        Text("Réalisation et casting", color = Color.Gray, style = MaterialTheme.typography.labelSmall)
                        RangeeVisages(detail.visages, estTele = false)
                    } else {
                        if (!detail.director.isNullOrBlank()) {
                            Text("Réalisateur", color = Color.Gray, style = MaterialTheme.typography.labelSmall)
                            Text(detail.director, color = Color.White, style = MaterialTheme.typography.bodySmall)
                            Spacer(Modifier.height(8.dp))
                        }

                        if (!detail.cast.isNullOrBlank()) {
                            Text("Casting", color = Color.Gray, style = MaterialTheme.typography.labelSmall)
                            Text(detail.cast, color = Color.White, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun EpisodeItemDetail(
    episode: PlaylistItem, 
    watchStatus: WatchStatus = WatchStatus.NONE, 
    showDownloadButton: Boolean = false,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    onExternalClick: () -> Unit = {},
    onDownload: () -> Unit = {}
) {
    Surface(
        // Appui long : menu vu / non vu de l'épisode (01/12/2026)
        modifier = Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLongClick),
        color = Color.White.copy(alpha = 0.05f),
        shape = RoundedCornerShape(12.dp)
    ) {
        Row(modifier = Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(modifier = Modifier.size(80.dp, 45.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xFF222222))) {
                AsyncImage(model = episode.logo, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                if (watchStatus != WatchStatus.NONE) {
                    Box(
                        modifier = Modifier
                            .padding(2.dp)
                            .size(8.dp)
                            .background(
                                color = if (watchStatus == WatchStatus.FINISHED) Color.Green else Color.Red,
                                shape = androidx.compose.foundation.shape.CircleShape
                            )
                            .align(Alignment.TopEnd)
                    )
                }
                Box(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.2f)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.PlayArrow, null, tint = Color.White, modifier = Modifier.size(16.dp))
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = episode.title,
                color = Color.White,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f)
            )
            
            if (showDownloadButton) {
                IconButton(
                    onClick = onDownload,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Download,
                        contentDescription = "Télécharger",
                        tint = Color.White.copy(alpha = 0.7f),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}
