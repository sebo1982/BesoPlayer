package be.sebo.besoplayer.ui.components

import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.filled.Mic
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.platform.LocalContext
import be.sebo.besoplayer.util.DeviceUtils
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import be.sebo.besoplayer.data.model.EpgProgram
import be.sebo.besoplayer.data.model.PlaylistItem
import be.sebo.besoplayer.util.RappelsEmissions
import be.sebo.besoplayer.viewmodel.GlobalSearchResults
import be.sebo.besoplayer.viewmodel.PlayerViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class GlobalSearchCategoryFilter(val label: String) {
    ALL("Tous"),
    CHANNELS("Chaînes"),
    MOVIES("Films"),
    SERIES("Séries"),
    // Acteurs et réalisateurs (10/12/2026, util/RechercheActeur)
    ACTORS("Acteurs"),
    EPG("Guide TV")
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@androidx.media3.common.util.UnstableApi
@Composable
fun GlobalSearchOverlay(
    viewModel: PlayerViewModel,
    onClose: () -> Unit,
    onPlayItem: (PlaylistItem) -> Unit,
    onSelectItemDetail: (PlaylistItem, List<PlaylistItem>) -> Unit = { _, _ -> },
    // Page d'un acteur ou fiche par-dessus (10/12/2026) : la recherche reste ouverte dessous, sans curseur ni Retour
    recouverte: Boolean = false,
    modifier: Modifier = Modifier
) {
    BackHandler(enabled = !recouverte) {
        onClose()
    }

    // Dictée (10/12/2026) : le micro de la télécommande sur la télé (recherche Google de la Bravia, vue le 10/12),
    // les services vocaux de Google sur le téléphone. Bouton seulement si l'appareil sait dicter pour une appli.
    val context = LocalContext.current
    val estTele = remember { DeviceUtils.isTv(context) }
    val dicteePossible = remember {
        runCatching {
            context.packageManager.queryIntentActivities(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH), 0).isNotEmpty()
        }.getOrDefault(false)
    }
    val lanceurDictee = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { resultat ->
        val dit = resultat.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.trim()
        if (!dit.isNullOrEmpty()) {
            android.util.Log.w("Recherche", "Dictée : « $dit »")
            viewModel.setGlobalSearchQuery(dit)
            viewModel.addToSearchHistory(dit)
        }
    }
    fun lancerDictee() {
        val demande = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Un titre, une chaîne, un acteur…")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        try {
            lanceurDictee.launch(demande)
        } catch (e: Exception) {
            android.util.Log.w("Recherche", "Dictée impossible : ${e.javaClass.simpleName}")
            viewModel.signalerRecherche("La dictée n'est pas disponible sur cet appareil")
        }
    }

    val query by viewModel.globalSearchQuery.collectAsStateWithLifecycle()
    val searchResults by viewModel.globalSearchResults.collectAsStateWithLifecycle()
    val searchHistory by viewModel.searchHistory.collectAsStateWithLifecycle()
    // Rappels d'émissions (08/12/2026, util/RappelsEmissions) : cloche sur les émissions qui en ont un, et fenêtre
    // « Me rappeler / Voir les chaînes » quand on choisit une émission à venir
    val rappels by viewModel.rappels.collectAsStateWithLifecycle()
    val clesRappels = remember(rappels) { rappels.map { it.cle }.toSet() }
    var emissionChoisie by remember { mutableStateOf<EpgProgram?>(null) }

    val focusManager = LocalFocusManager.current

    var selectedFilter by remember { mutableStateOf(GlobalSearchCategoryFilter.ALL) }

    val searchFocusRequester = remember { FocusRequester() }
    val closeButtonFocusRequester = remember { FocusRequester() }
    val tabsFocusRequester = remember { FocusRequester() }
    
    val channelsSectionFocusRequester = remember { FocusRequester() }
    val moviesSectionFocusRequester = remember { FocusRequester() }
    val seriesSectionFocusRequester = remember { FocusRequester() }
    val epgSectionFocusRequester = remember { FocusRequester() }
    // Acteurs (10/12/2026) : la carte « Avec … » dans « Tous », la rangée des personnes dans « Acteurs »
    val acteursSectionFocusRequester = remember { FocusRequester() }
    val micFocusRequester = remember { FocusRequester() }
    // Personne dont la page a été ouverte : le curseur y revient quand la page se ferme
    var personneOuverte by remember { mutableStateOf<Int?>(null) }
    val retourPersonneFocusRequester = remember { FocusRequester() }
    LaunchedEffect(recouverte) {
        if (!recouverte && personneOuverte != null) {
            kotlinx.coroutines.delay(150)
            try { retourPersonneFocusRequester.requestFocus() } catch (_: Exception) {}
        }
    }
    fun ouvrirPersonne(p: be.sebo.besoplayer.util.RechercheActeur.Personne) {
        personneOuverte = p.id
        viewModel.ouvrirActeur(p)
    }

    val activeSearchSections = remember(searchResults, selectedFilter) {
        val list = mutableListOf<FocusRequester>()

        val showActeurs = (selectedFilter == GlobalSearchCategoryFilter.ALL && searchResults.personneEnTete != null) ||
            (selectedFilter == GlobalSearchCategoryFilter.ACTORS && searchResults.personnes.isNotEmpty())
        if (showActeurs) list.add(acteursSectionFocusRequester)

        val showChannels = (selectedFilter == GlobalSearchCategoryFilter.ALL || selectedFilter == GlobalSearchCategoryFilter.CHANNELS) && searchResults.channels.isNotEmpty()
        if (showChannels) list.add(channelsSectionFocusRequester)

        val showMovies = (selectedFilter == GlobalSearchCategoryFilter.ALL || selectedFilter == GlobalSearchCategoryFilter.MOVIES) && searchResults.movies.isNotEmpty()
        if (showMovies) list.add(moviesSectionFocusRequester)

        val showSeries = (selectedFilter == GlobalSearchCategoryFilter.ALL || selectedFilter == GlobalSearchCategoryFilter.SERIES) && searchResults.series.isNotEmpty()
        if (showSeries) list.add(seriesSectionFocusRequester)

        val showEpg = (selectedFilter == GlobalSearchCategoryFilter.ALL || selectedFilter == GlobalSearchCategoryFilter.EPG) && searchResults.epgPrograms.isNotEmpty()
        if (showEpg) list.add(epgSectionFocusRequester)

        list
    }

    val firstResultFocusRequester = remember(activeSearchSections) {
        activeSearchSections.firstOrNull() ?: FocusRequester.Default
    }

    fun getNextSearchSectionRequester(currentRequester: FocusRequester): FocusRequester {
        val index = activeSearchSections.indexOf(currentRequester)
        return if (index >= 0 && index < activeSearchSections.size - 1) {
            activeSearchSections[index + 1]
        } else {
            FocusRequester.Default
        }
    }

    fun getPrevSearchSectionRequester(currentRequester: FocusRequester): FocusRequester {
        val index = activeSearchSections.indexOf(currentRequester)
        return if (index > 0) {
            activeSearchSections[index - 1]
        } else {
            tabsFocusRequester
        }
    }

    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(100)
        try { searchFocusRequester.requestFocus() } catch (_: Exception) {}
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            // Recouverte (10/12/2026) : dessinée sous la fiche ou la page de l'acteur, et fermée au curseur
            .zIndex(if (recouverte) 0f else 9999f)
            .background(Color(0xFF0F0F14))
            .focusProperties {
                if (recouverte) {
                    canFocus = false
                    onEnter = { cancelFocusChange() }
                }
            }
            .focusGroup()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { /* Absorb clicks */ }
            .padding(16.dp)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // EN-TÊTE : Champ de recherche + Bouton Fermer
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TvTextField(
                    value = query,
                    onValueChange = { viewModel.setGlobalSearchQuery(it) },
                    label = "Recherche globale (Chaînes, Films, Séries, EPG...)",
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        if (query.isNotBlank()) {
                            viewModel.addToSearchHistory(query)
                        }
                        try {
                            tabsFocusRequester.requestFocus()
                        } catch (_: Exception) {
                            try {
                                firstResultFocusRequester.requestFocus()
                            } catch (_: Exception) {
                                focusManager.moveFocus(FocusDirection.Down)
                            }
                        }
                    }),
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            ScaledIconButton(onClick = { viewModel.setGlobalSearchQuery("") }) {
                                Icon(Icons.Default.Clear, contentDescription = "Effacer", tint = Color.White)
                            }
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(searchFocusRequester)
                        .onPreviewKeyEvent { keyEvent ->
                            if (keyEvent.type == KeyEventType.KeyDown) {
                                when (keyEvent.key) {
                                    Key.DirectionDown -> {
                                        if (query.isNotBlank()) {
                                            try {
                                                tabsFocusRequester.requestFocus()
                                            } catch (_: Exception) {
                                                try {
                                                    firstResultFocusRequester.requestFocus()
                                                } catch (_: Exception) {
                                                    focusManager.moveFocus(FocusDirection.Down)
                                                }
                                            }
                                            true
                                        } else {
                                            focusManager.moveFocus(FocusDirection.Down)
                                            true
                                        }
                                    }
                                    Key.DirectionRight -> {
                                        try {
                                            if (dicteePossible) micFocusRequester.requestFocus()
                                            else closeButtonFocusRequester.requestFocus()
                                            true
                                        } catch (_: Exception) { false }
                                    }
                                    else -> false
                                }
                            } else false
                        }
                )

                // Micro (10/12/2026) : un titre, une chaîne ou un acteur dicté, plutôt que tapé aux flèches
                if (dicteePossible) {
                    Spacer(Modifier.width(12.dp))
                    ScaledIconButton(
                        onClick = { lancerDictee() },
                        modifier = Modifier
                            .focusRequester(micFocusRequester)
                            .onPreviewKeyEvent { keyEvent ->
                                if (keyEvent.type == KeyEventType.KeyDown) {
                                    when (keyEvent.key) {
                                        Key.DirectionLeft -> {
                                            try { searchFocusRequester.requestFocus(); true } catch (_: Exception) { false }
                                        }
                                        Key.DirectionRight -> {
                                            try { closeButtonFocusRequester.requestFocus(); true } catch (_: Exception) { false }
                                        }
                                        Key.DirectionDown -> {
                                            if (query.isNotBlank()) {
                                                try { tabsFocusRequester.requestFocus(); true } catch (_: Exception) { false }
                                            } else false
                                        }
                                        else -> false
                                    }
                                } else false
                            }
                            .background(Color.White.copy(alpha = 0.1f), RoundedCornerShape(8.dp))
                    ) {
                        Icon(Icons.Default.Mic, contentDescription = "Dicter", tint = Color.White)
                    }
                }

                Spacer(Modifier.width(12.dp))

                // Sous le curseur : rond blanc, croix noire (ScaledIconButton, 08/12/2026) ; avant : voile blanc à 10 %
                ScaledIconButton(
                    onClick = onClose,
                    modifier = Modifier
                        .focusRequester(closeButtonFocusRequester)
                        .onPreviewKeyEvent { keyEvent ->
                            if (keyEvent.type == KeyEventType.KeyDown) {
                                when (keyEvent.key) {
                                    Key.DirectionLeft -> {
                                        try {
                                            if (dicteePossible) micFocusRequester.requestFocus()
                                            else searchFocusRequester.requestFocus()
                                            true
                                        } catch (_: Exception) { false }
                                    }
                                    Key.DirectionDown -> {
                                        if (query.isNotBlank()) {
                                            try {
                                                tabsFocusRequester.requestFocus()
                                                true
                                            } catch (_: Exception) { false }
                                        } else false
                                    }
                                    else -> false
                                }
                            } else false
                        }
                        .background(Color.White.copy(alpha = 0.1f), RoundedCornerShape(8.dp))
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Fermer", tint = Color.White)
                }
            }

            // Barre de chargement discrète
            if (searchResults.isLoading) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .padding(bottom = 4.dp),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = Color.Transparent
                )
            }

            // HISTORIQUE DE RECHERCHE (quand le champ est vide)
            if (query.isBlank() && searchHistory.isNotEmpty()) {
                Column(modifier = Modifier.padding(vertical = 8.dp)) {
                    Text(
                        text = "Recherches récentes",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.Gray,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        items(searchHistory.take(8)) { histQuery ->
                            var isChipFocused by remember { mutableStateOf(false) }
                            // Sous le curseur : pastille BLANCHE, texte NOIR (avant : lavande clair et texte blanc,
                            // presque illisible de loin)
                            SuggestionChip(
                                onClick = { viewModel.setGlobalSearchQuery(histQuery) },
                                label = {
                                    Text(
                                        histQuery,
                                        color = if (isChipFocused) CurseurTv.texte else Color.White,
                                        fontWeight = if (isChipFocused) FontWeight.Bold else null
                                    )
                                },
                                modifier = Modifier
                                    .scale(if (isChipFocused) 1.08f else 1f)
                                    .onFocusChanged { isChipFocused = it.isFocused }
                                    .border(
                                        width = if (isChipFocused) 2.dp else 0.dp,
                                        color = if (isChipFocused) CurseurTv.fond else Color.Transparent,
                                        shape = RoundedCornerShape(16.dp)
                                    ),
                                colors = SuggestionChipDefaults.suggestionChipColors(
                                    containerColor = if (isChipFocused) CurseurTv.fond else Color.White.copy(alpha = 0.1f)
                                )
                            )
                        }
                    }
                }
            }

            // ONGLETS DE FILTRES PAR CATÉGORIE
            if (query.isNotBlank()) {
                ScrollableTabRow(
                    selectedTabIndex = selectedFilter.ordinal,
                    edgePadding = 0.dp,
                    containerColor = Color.Transparent,
                    contentColor = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp)
                ) {
                    GlobalSearchCategoryFilter.entries.forEach { filter ->
                        val count = when (filter) {
                            GlobalSearchCategoryFilter.ALL -> searchResults.totalCount
                            GlobalSearchCategoryFilter.CHANNELS -> searchResults.channels.size
                            GlobalSearchCategoryFilter.MOVIES -> searchResults.movies.size
                            GlobalSearchCategoryFilter.SERIES -> searchResults.series.size
                            GlobalSearchCategoryFilter.ACTORS -> searchResults.personnes.size
                            GlobalSearchCategoryFilter.EPG -> searchResults.epgPrograms.size
                        }
                        var isTabFocused by remember { mutableStateOf(false) }
                        Tab(
                            selected = selectedFilter == filter,
                            onClick = { selectedFilter = filter },
                            modifier = Modifier
                                .then(if (filter == selectedFilter || (filter == GlobalSearchCategoryFilter.ALL && selectedFilter == GlobalSearchCategoryFilter.ALL)) Modifier.focusRequester(tabsFocusRequester) else Modifier)
                                .onFocusChanged {
                                    isTabFocused = it.isFocused
                                    if (it.isFocused) selectedFilter = filter
                                }
                                .onPreviewKeyEvent { keyEvent ->
                                    if (keyEvent.type == KeyEventType.KeyDown) {
                                        when (keyEvent.key) {
                                            Key.DirectionDown -> {
                                                try {
                                                    firstResultFocusRequester.requestFocus()
                                                    true
                                                } catch (_: Exception) {
                                                    focusManager.moveFocus(FocusDirection.Down)
                                                }
                                            }
                                            Key.DirectionUp -> {
                                                try {
                                                    searchFocusRequester.requestFocus()
                                                    true
                                                } catch (_: Exception) { false }
                                            }
                                            else -> false
                                        }
                                    } else false
                                }
                                // Sous le curseur : onglet BLANC, texte NOIR (avant : contour blanc et texte lavande)
                                .fondCurseur(isTabFocused, RoundedCornerShape(16.dp))
                                .border(
                                    width = if (isTabFocused) 2.dp else 0.dp,
                                    color = if (isTabFocused) CurseurTv.fond else Color.Transparent,
                                    shape = RoundedCornerShape(16.dp)
                                ),
                            text = {
                                Text(
                                    text = "${filter.label} ($count)",
                                    fontSize = 14.sp,
                                    fontWeight = if (selectedFilter == filter || isTabFocused) FontWeight.Bold else FontWeight.Normal,
                                    color = if (isTabFocused) CurseurTv.texte
                                    else if (selectedFilter == filter) MaterialTheme.colorScheme.primary
                                    else Color.Gray
                                )
                            }
                        )
                    }
                }
            }

            if (!searchResults.isLoading && query.isNotBlank() && searchResults.isEmpty) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = null,
                            tint = Color.Gray,
                            modifier = Modifier.size(64.dp)
                        )
                        Spacer(Modifier.height(16.dp))
                        Text(
                            text = "Aucun résultat trouvé pour \"$query\"",
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.Gray
                        )
                    }
                }
            } else if (query.isNotBlank()) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                    contentPadding = PaddingValues(vertical = 12.dp)
                ) {
                    // 0. ACTEURS ET RÉALISATEURS (10/12/2026, util/RechercheActeur) : dans « Tous », la carte « Avec … » de
                    // la personne que la recherche désigne clairement ; dans « Acteurs », toutes les personnes du nom
                    val toucheActeurs = Modifier.onPreviewKeyEvent { keyEvent ->
                        if (keyEvent.type == KeyEventType.KeyDown) {
                            when (keyEvent.key) {
                                Key.DirectionDown -> {
                                    val next = getNextSearchSectionRequester(acteursSectionFocusRequester)
                                    if (next != FocusRequester.Default) {
                                        try { next.requestFocus(); true } catch (_: Exception) { false }
                                    } else false
                                }
                                Key.DirectionUp -> {
                                    try { tabsFocusRequester.requestFocus(); true } catch (_: Exception) { false }
                                }
                                else -> false
                            }
                        } else false
                    }
                    val enTete = searchResults.personneEnTete
                    if (selectedFilter == GlobalSearchCategoryFilter.ALL && enTete != null) {
                        item {
                            GlobalSearchSection(title = "🎭 Acteur ou réalisateur") {
                                CarteAvecPersonne(
                                    personne = enTete,
                                    estTele = estTele,
                                    onClick = { ouvrirPersonne(enTete) },
                                    modifier = toucheActeurs
                                        .focusRequester(acteursSectionFocusRequester)
                                        .then(if (enTete.id == personneOuverte) Modifier.focusRequester(retourPersonneFocusRequester) else Modifier)
                                )
                            }
                        }
                    }
                    if (selectedFilter == GlobalSearchCategoryFilter.ACTORS && searchResults.personnes.isNotEmpty()) {
                        item {
                            GlobalSearchSection(
                                title = "🎭 Acteurs et réalisateurs (${searchResults.personnes.size})"
                            ) {
                                LazyRow(
                                    modifier = Modifier.focusGroup().then(toucheActeurs),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    itemsIndexed(searchResults.personnes, key = { _, p -> p.id }) { index, personne ->
                                        CartePersonne(
                                            personne = personne,
                                            estTele = estTele,
                                            onClick = { ouvrirPersonne(personne) },
                                            modifier = Modifier
                                                .then(if (index == 0) Modifier.focusRequester(acteursSectionFocusRequester) else Modifier)
                                                .then(if (personne.id == personneOuverte) Modifier.focusRequester(retourPersonneFocusRequester) else Modifier)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 1. SECTION CHAÎNES
                    if ((selectedFilter == GlobalSearchCategoryFilter.ALL || selectedFilter == GlobalSearchCategoryFilter.CHANNELS)
                        && searchResults.channels.isNotEmpty()
                    ) {
                        item {
                            GlobalSearchSection(
                                title = "📺 Chaînes en Direct (${searchResults.channels.size})"
                            ) {
                                LazyRow(
                                    modifier = Modifier
                                        .focusGroup()
                                        .onPreviewKeyEvent { keyEvent ->
                                            if (keyEvent.type == KeyEventType.KeyDown) {
                                                when (keyEvent.key) {
                                                    Key.DirectionDown -> {
                                                        val next = getNextSearchSectionRequester(channelsSectionFocusRequester)
                                                        if (next != FocusRequester.Default) {
                                                            try { next.requestFocus(); true } catch (_: Exception) { false }
                                                        } else false
                                                    }
                                                    Key.DirectionUp -> {
                                                        // La carte de l'acteur au-dessus, sinon les onglets (10/12/2026)
                                                        val prev = getPrevSearchSectionRequester(channelsSectionFocusRequester)
                                                        try { prev.requestFocus(); true } catch (_: Exception) { false }
                                                    }
                                                    else -> false
                                                }
                                            } else false
                                        },
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    itemsIndexed(searchResults.channels) { index, item ->
                                        TvMediaVignetteItem(
                                            title = item.title,
                                            posterUrl = item.logo,
                                            onClick = { onPlayItem(item) },
                                            modifier = if (index == 0) Modifier.focusRequester(channelsSectionFocusRequester) else Modifier
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 2. SECTION FILMS
                    if ((selectedFilter == GlobalSearchCategoryFilter.ALL || selectedFilter == GlobalSearchCategoryFilter.MOVIES)
                        && searchResults.movies.isNotEmpty()
                    ) {
                        item {
                            GlobalSearchSection(
                                title = "🎬 Films VOD (${searchResults.movies.size})"
                            ) {
                                LazyRow(
                                    modifier = Modifier
                                        .focusGroup()
                                        .onPreviewKeyEvent { keyEvent ->
                                            if (keyEvent.type == KeyEventType.KeyDown) {
                                                when (keyEvent.key) {
                                                    Key.DirectionDown -> {
                                                        val next = getNextSearchSectionRequester(moviesSectionFocusRequester)
                                                        if (next != FocusRequester.Default) {
                                                            try { next.requestFocus(); true } catch (_: Exception) { false }
                                                        } else false
                                                    }
                                                    Key.DirectionUp -> {
                                                        val prev = getPrevSearchSectionRequester(moviesSectionFocusRequester)
                                                        if (prev != FocusRequester.Default) {
                                                            try { prev.requestFocus(); true } catch (_: Exception) { false }
                                                        } else false
                                                    }
                                                    else -> false
                                                }
                                            } else false
                                        },
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    itemsIndexed(searchResults.movies) { index, item ->
                                        TvMediaVignetteItem(
                                            title = item.title,
                                            posterUrl = item.logo,
                                            rating = item.rating,
                                            plot = item.plot,
                                            onClick = { onSelectItemDetail(item, searchResults.movies) },
                                            modifier = if (index == 0) Modifier.focusRequester(moviesSectionFocusRequester) else Modifier
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 3. SECTION SÉRIES
                    if ((selectedFilter == GlobalSearchCategoryFilter.ALL || selectedFilter == GlobalSearchCategoryFilter.SERIES)
                        && searchResults.series.isNotEmpty()
                    ) {
                        item {
                            GlobalSearchSection(
                                title = "🍿 Séries (${searchResults.series.size})"
                            ) {
                                LazyRow(
                                    modifier = Modifier
                                        .focusGroup()
                                        .onPreviewKeyEvent { keyEvent ->
                                            if (keyEvent.type == KeyEventType.KeyDown) {
                                                when (keyEvent.key) {
                                                    Key.DirectionDown -> {
                                                        val next = getNextSearchSectionRequester(seriesSectionFocusRequester)
                                                        if (next != FocusRequester.Default) {
                                                            try { next.requestFocus(); true } catch (_: Exception) { false }
                                                        } else false
                                                    }
                                                    Key.DirectionUp -> {
                                                        val prev = getPrevSearchSectionRequester(seriesSectionFocusRequester)
                                                        if (prev != FocusRequester.Default) {
                                                            try { prev.requestFocus(); true } catch (_: Exception) { false }
                                                        } else false
                                                    }
                                                    else -> false
                                                }
                                            } else false
                                        },
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    itemsIndexed(searchResults.series) { index, item ->
                                        TvMediaVignetteItem(
                                            title = item.title,
                                            posterUrl = item.logo,
                                            rating = item.rating,
                                            plot = item.plot,
                                            onClick = { onSelectItemDetail(item, searchResults.series) },
                                            modifier = if (index == 0) Modifier.focusRequester(seriesSectionFocusRequester) else Modifier
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 4. SECTION GUIDE TV / EPG
                    if ((selectedFilter == GlobalSearchCategoryFilter.ALL || selectedFilter == GlobalSearchCategoryFilter.EPG)
                        && searchResults.epgPrograms.isNotEmpty()
                    ) {
                        item {
                            GlobalSearchSection(
                                title = "📅 Guide TV & Programmes (${searchResults.epgPrograms.size})"
                            ) {
                                LazyRow(
                                    modifier = Modifier
                                        .focusGroup()
                                        .onPreviewKeyEvent { keyEvent ->
                                            if (keyEvent.type == KeyEventType.KeyDown) {
                                                when (keyEvent.key) {
                                                    Key.DirectionDown -> {
                                                        val next = getNextSearchSectionRequester(epgSectionFocusRequester)
                                                        if (next != FocusRequester.Default) {
                                                            try { next.requestFocus(); true } catch (_: Exception) { false }
                                                        } else false
                                                    }
                                                    Key.DirectionUp -> {
                                                        val prev = getPrevSearchSectionRequester(epgSectionFocusRequester)
                                                        if (prev != FocusRequester.Default) {
                                                            try { prev.requestFocus(); true } catch (_: Exception) { false }
                                                        } else false
                                                    }
                                                    else -> false
                                                }
                                            } else false
                                        },
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    itemsIndexed(searchResults.epgPrograms) { index, program ->
                                        val rappelPose = RappelsEmissions.cle(program) in clesRappels
                                        EpgProgramCard(
                                            program = program,
                                            rappelPose = rappelPose,
                                            onClick = {
                                                // À venir (ou rappel déjà posé) : la fenêtre du rappel ; en cours :
                                                // la recherche du nom de la chaîne, comme avant
                                                if (rappelPose || RappelsEmissions.peutRappeler(program, System.currentTimeMillis())) {
                                                    emissionChoisie = program
                                                } else if (program.channelId.isNotBlank()) {
                                                    viewModel.setGlobalSearchQuery(program.channelId)
                                                }
                                            },
                                            modifier = if (index == 0) Modifier.focusRequester(epgSectionFocusRequester) else Modifier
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

    // Fenêtre d'une émission à venir (08/12/2026) : rappel, ou les chaînes qui la diffusent sur tous les comptes
    emissionChoisie?.let { programme ->
        FenetreEmission(
            programme = programme,
            rappelPose = RappelsEmissions.cle(programme) in clesRappels,
            onRappel = {
                emissionChoisie = null
                viewModel.basculerRappel(programme)
            },
            onChaines = {
                emissionChoisie = null
                viewModel.proposerChaines(programme.channelId, programme.title)
            },
            onFermer = { emissionChoisie = null }
        )
    }
}

@Composable
private fun GlobalSearchSection(
    title: String,
    content: @Composable () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(bottom = 8.dp)
        )
        content()
    }
}

@Composable
private fun EpgProgramCard(
    program: EpgProgram,
    onClick: () -> Unit = {},
    modifier: Modifier = Modifier,
    rappelPose: Boolean = false
) {
    val timeFormat = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    // Le jour devant l'heure quand ce n'est pas aujourd'hui (08/12/2026) : une émission de demain ne se confond plus
    // avec celle du soir
    val startTime = remember(program.startTime) {
        val jour = RappelsEmissions.jour(program.startTime, System.currentTimeMillis())
        (if (jour == "Aujourd'hui") "" else "$jour ") + timeFormat.format(Date(program.startTime))
    }
    val endTime = remember(program.endTime) { timeFormat.format(Date(program.endTime)) }
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (isFocused) 1.08f else 1f)

    Card(
        modifier = modifier
            .width(220.dp)
            .height(100.dp)
            .scale(scale)
            .onFocusChanged { isFocused = it.isFocused }
            .border(
                width = if (isFocused) 3.dp else 1.dp,
                color = if (isFocused) Color.White else Color.White.copy(alpha = 0.15f),
                shape = RoundedCornerShape(8.dp)
            )
            .clickable { onClick() },
        // Sous le curseur : carte BLANCHE, texte NOIR (08/12/2026 ; avant : voile blanc à 20 %)
        colors = CardDefaults.cardColors(containerColor = if (isFocused) CurseurTv.fond else Color.White.copy(alpha = 0.1f)),
        shape = RoundedCornerShape(8.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(10.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = program.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                color = if (isFocused) CurseurTv.texte else Color.White,
                maxLines = if (isFocused) 1 else 2,
                overflow = if (isFocused) TextOverflow.Clip else TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (isFocused) Modifier.basicMarquee(
                            iterations = Int.MAX_VALUE,
                            initialDelayMillis = 500,
                            repeatDelayMillis = 1000
                        ) else Modifier
                    )
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (rappelPose) {
                        Icon(
                            Icons.Default.NotificationsActive,
                            contentDescription = "Rappel posé",
                            tint = if (isFocused) CurseurTv.texte else Color.White,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                    }
                    Text(
                        text = "$startTime - $endTime",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isFocused) CurseurTv.texte else MaterialTheme.colorScheme.primary,
                        fontWeight = if (isFocused) FontWeight.Bold else null,
                        maxLines = 1
                    )
                }
                Spacer(Modifier.width(6.dp))
                if (program.channelId.isNotBlank()) {
                    Text(
                        text = program.channelId,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isFocused) CurseurTv.texteDiscret else Color.Gray,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
