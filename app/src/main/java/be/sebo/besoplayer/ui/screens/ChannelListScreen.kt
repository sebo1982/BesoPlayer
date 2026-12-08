package be.sebo.besoplayer.ui.screens

import android.util.Log
import androidx.activity.compose.BackHandler

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import be.sebo.besoplayer.data.model.PlaylistItem
import be.sebo.besoplayer.data.model.EpgProgram
import be.sebo.besoplayer.data.model.PlaybackProgress
import be.sebo.besoplayer.ui.components.ChannelItem
import be.sebo.besoplayer.ui.components.ScaledIconButton
import be.sebo.besoplayer.ui.components.OptionMenu
import be.sebo.besoplayer.ui.components.BoutonFenetre
import be.sebo.besoplayer.ui.components.CurseurTv
import be.sebo.besoplayer.ui.components.memoireCurseur
import be.sebo.besoplayer.ui.components.finDuTitre
import be.sebo.besoplayer.ui.components.titreDefilant
import be.sebo.besoplayer.ui.components.titreDefilantActif
import be.sebo.besoplayer.ui.WatchStatus
import be.sebo.besoplayer.ui.getWatchStatus
import be.sebo.besoplayer.ui.getSeriesWatchStatus
import be.sebo.besoplayer.viewmodel.MediaDetail
import be.sebo.besoplayer.util.CurseurListe
import be.sebo.besoplayer.util.DeviceUtils
import be.sebo.besoplayer.util.Identifiants
import be.sebo.besoplayer.util.MarquageVu
import be.sebo.besoplayer.util.SautListe
import be.sebo.besoplayer.ui.components.BarreDefilementTele
import be.sebo.besoplayer.ui.components.EtatBarreTele
import be.sebo.besoplayer.ui.components.RepereBarreTele
import kotlinx.coroutines.launch

/** Groupes ouverts d'une liste, en texte (« 1 » ouvert, « 0 » fermé, puis le nom) pour la mémoire d'Android. */
private val SaverGroupesOuverts: androidx.compose.runtime.saveable.Saver<androidx.compose.runtime.snapshots.SnapshotStateMap<String, Boolean>, ArrayList<String>> =
    androidx.compose.runtime.saveable.Saver(
        save = { carte -> ArrayList(carte.map { (groupe, ouvert) -> (if (ouvert) "1" else "0") + groupe }) },
        restore = { liste ->
            mutableStateMapOf<String, Boolean>().apply { liste.forEach { put(it.drop(1), it.startsWith("1")) } }
        }
    )

@androidx.media3.common.util.UnstableApi
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun ChannelListScreen(
    viewModel: be.sebo.besoplayer.viewmodel.PlayerViewModel,
    channels: List<PlaylistItem>,
    groupedChannelsInput: Map<String, List<PlaylistItem>>? = null,
    foldersInput: List<PlaylistItem>? = null,
    currentChannel: PlaylistItem?,
    favorites: Set<String> = emptySet(),
    epgMap: Map<String, EpgProgram> = emptyMap(),
    playbackProgressMap: Map<String, PlaybackProgress> = emptyMap(),
    seriesProgressMap: Map<String, List<PlaybackProgress>> = emptyMap(),
    previewDetail: MediaDetail? = null,
    searchQuery: String = "",
    screenTitle: String = "",
    statusMessage: String? = null,
    onSearchQueryChange: (String) -> Unit = {},
    onCancelStatus: (() -> Unit)? = null,
    onChannelClick: (PlaylistItem) -> Unit,
    onFocusItem: (PlaylistItem) -> Unit = {},
    onToggleFavorite: (PlaylistItem) -> Unit = {},
    onAddRadio: (() -> Unit)? = null,
    onImportRadioFile: (() -> Unit)? = null,
    onEditRadio: ((PlaylistItem) -> Unit)? = null,
    onDeleteRadio: ((String) -> Unit)? = null,
    onDeleteGroup: ((String) -> Unit)? = null,

    onBackToFolders: (() -> Unit)? = null,
    onOpenEpgGuide: (() -> Unit)? = null,
    onDownload: ((PlaylistItem) -> Unit)? = null,
    onRemoveHistory: ((PlaylistItem) -> Unit)? = null,
    onClearHistory: (() -> Unit)? = null,
    onItemLongClick: ((PlaylistItem, Boolean) -> Unit)? = null,
    // element = le dossier lui-même (une série : sa fiche est gardée avec lui, 07/12/2026) ; null pour une catégorie
    onPinFolder: ((title: String, id: String, group: String?, element: PlaylistItem?) -> Unit)? = null,
    getUniversalId: (PlaylistItem) -> String = { it.id },
    isSplitMode: Boolean = false,
    sidebarFocusRequester: FocusRequester? = null,
    // Par-dessus une vidéo : fond qui laisse voir la vidéo (util/ListeSurVideo, 05/12/2026 ; télé : posé par l'écran)
    surVideo: Boolean = false,
    // Une fenêtre de la liste (options d'un dossier ou d'un groupe) est ouverte : la liste ne s'efface pas dessous
    onFenetre: (Boolean) -> Unit = {},
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val isTv = remember { DeviceUtils.isTv(context) }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    // Consigne du curseur (ouverture d'un dossier, retour au parent, fiche refermée), util/CurseurListe, 06/12/2026
    val consigne by viewModel.consigneCurseur.collectAsStateWithLifecycle()
    val isWorkInProgress by viewModel.isWorkInProgress.collectAsStateWithLifecycle()
    
    // Chaque ligne de la liste a son identifiant pour clé : un doublon ferait planter l'écran (19/11/2026)
    val elementsHorsDossiers = remember(channels) {
        Identifiants.sansDoublons(channels.filter { !it.id.startsWith("folder_") })
    }
    val groupedChannels = remember(channels, groupedChannelsInput) {
        groupedChannelsInput?.mapValues { Identifiants.sansDoublons(it.value) }
            ?: elementsHorsDossiers.groupBy { it.group ?: "Liste" }
    }
    val folders = remember(channels, foldersInput) {
        Identifiants.sansDoublons(foldersInput ?: channels.filter { it.id.startsWith("folder_") })
    }
    // Groupes ouverts : gardés quand la liste quitte l'écran pendant une vidéo (téléphone, MainPlayerScreen, 25/11/2026).
    // Remis à zéro, comme avant, quand la liste elle-même change pendant qu'elle est affichée.
    val expandedGroups = androidx.compose.runtime.saveable.rememberSaveable(channels, saver = SaverGroupesOuverts) {
        val map = mutableStateMapOf<String, Boolean>()
        // Auto-expand if few groups (Radios usually only has 1 or 2)
        if (channels.isNotEmpty() && (groupedChannels.size <= 3 || screenTitle.contains("Radio", ignoreCase = true))) {
            groupedChannels.keys.forEach { groupName -> map[groupName] = true }
        }
        map
    }

    val searchFocusRequester = remember { FocusRequester() }
    val addFocusRequester = remember { FocusRequester() }
    val importFocusRequester = remember { FocusRequester() }
    val refreshUiFocusRequester = remember { FocusRequester() }
    val epgFocusRequester = remember { FocusRequester() }
    val clearHistoryFocusRequester = remember { FocusRequester() }
    val listFocusRequester = remember { FocusRequester() }
    // Lignes affichées, par identifiant, pour y poser le curseur sans attendre (util/MemoireCurseur, 21/11/2026)
    val memoireListe = remember { be.sebo.besoplayer.ui.components.MemoireCurseurTele() }
    val entreeDifferee = remember { be.sebo.besoplayer.util.EntreeDifferee() }
    // Liste encore vide : un premier chargement chez le fournisseur prend environ 1,5 s sur la Bravia (Films, 21/11)
    val entreeChargement = remember { be.sebo.besoplayer.util.EntreeDifferee(delaiMs = 2_500L) }

    var isSearchExpanded by remember { mutableStateOf(searchQuery.isNotBlank()) }
    var showSearchHistory by remember { mutableStateOf(false) }
    val searchHistory by viewModel.searchHistory.collectAsStateWithLifecycle()

    // Télé : une fiche ou la recherche globale ouverte par-dessus la liste garde le Retour, la recherche reste
    // (Sébastien, 08/12/2026 : la fiche d'un résultat refermée, il retrouvait la liste sans sa recherche).
    // Règle : util/RetourRecherche.
    val ficheParDessus by viewModel.selectedMediaDetail.collectAsStateWithLifecycle()
    val rechercheGlobaleParDessus by viewModel.isGlobalSearchOpen.collectAsStateWithLifecycle()
    BackHandler(
        enabled = be.sebo.besoplayer.util.RetourRecherche.fermeLaRecherche(
            estTele = isTv,
            rechercheOuverte = isSearchExpanded,
            ficheOuverte = ficheParDessus != null,
            rechercheGlobaleOuverte = rechercheGlobaleParDessus
        )
    ) {
        isSearchExpanded = false
        onSearchQueryChange("")
    }

    // Recherche fermée : le curseur revient dans la liste. SEULEMENT quand elle vient d'être fermée (06/12/2026) :
    // à la création de la liste (retour d'un plein écran), cette demande arrivait après la règle d'entrée et faisait
    // glisser le curseur de la chaîne en cours sur la ligne du dessous (filmé : TF1 HD -> TÉLÉFILMS).
    val rechercheEtaitOuverte = remember { object { var oui = isSearchExpanded } }
    LaunchedEffect(isSearchExpanded) {
        val vientDeFermer = rechercheEtaitOuverte.oui && !isSearchExpanded
        rechercheEtaitOuverte.oui = isSearchExpanded
        if (isSearchExpanded) {
            searchFocusRequester.requestFocus()
            showSearchHistory = true
        } else {
            showSearchHistory = false
            if (isTv && vientDeFermer) {
                // Petite temporisation pour laisser le temps à la liste de se recomposer
                kotlinx.coroutines.delay(150)
                try {
                    listFocusRequester.requestFocus()
                } catch (_: Exception) {
                    // Ignorer si le focus ne peut pas être pris
                }
            }
        }
    }

    var localFocusTargetId by remember { mutableStateOf<String?>(null) }
    var selectedFolderForMenu by remember { mutableStateOf<PlaylistItem?>(null) }
    var selectedGroupForMenu by remember { mutableStateOf<String?>(null) }
    // Prévenir l'écran principal : sa minuterie d'effacement attend que ces fenêtres soient refermées
    val fenetreListeOuverte = selectedFolderForMenu != null || selectedGroupForMenu != null
    val onFenetreActuel by androidx.compose.runtime.rememberUpdatedState(onFenetre)
    LaunchedEffect(fenetreListeOuverte) { onFenetreActuel(fenetreListeOuverte) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { onFenetreActuel(false) } }

    // Barre de défilement de la télé et touches CH+ / CH- (03/12/2026, Sébastien : « une barre pour scroller via la
    // télécommande… sans devoir faire un élément à la fois », sur la télé). Logique : util/SautListe ; dessin :
    // ui/components/BarreDefilementTele. Flèche droite depuis une ligne = la barre ; sur la barre, haut et bas sautent
    // d'un écran (plus loin si la touche reste enfoncée), OK ou gauche posent le curseur sur la ligne encadrée,
    // Retour le ramène sur la ligne de départ. CH+ et CH- sautent d'un écran depuis une ligne, sans la barre.
    // Les lignes sautées ne prennent jamais le curseur : l'aperçu de droite ne se charge que sur la ligne d'arrivée.
    val barre = remember { EtatBarreTele() }
    val barreFocusRequester = remember { FocusRequester() }
    val barreUtile by remember { derivedStateOf { listState.canScrollForward || listState.canScrollBackward } }
    val nomsGroupes = remember(groupedChannels) { groupedChannels.keys.toList() }

    /** La ligne n° [index], comme la liste la dessine plus bas (dossiers, puis éléments à plat ou groupes). */
    fun ligneA(index: Int): SautListe.Ligne? {
        val isSearching = searchQuery.isNotBlank() && isSearchExpanded
        val aPlat = if (onBackToFolders != null || isSearching) {
            if (groupedChannels.isNotEmpty()) elementsHorsDossiers.size else 0
        } else null
        val affiches = if (aPlat != null) emptyList() else nomsGroupes.map { groupe ->
            if (expandedGroups[groupe] == true) groupedChannels[groupe]?.size ?: 0 else 0
        }
        return SautListe.ligne(index, folders.size, aPlat, affiches)
    }

    fun elementDe(ligne: SautListe.Ligne.Element): PlaylistItem? =
        if (ligne.groupe < 0) elementsHorsDossiers.getOrNull(ligne.rang)
        else nomsGroupes.getOrNull(ligne.groupe)?.let { groupedChannels[it] }?.getOrNull(ligne.rang)

    /** Clé de la ligne dans la mémoire du curseur (memoireCurseur plus bas) : son identifiant, « group_… » pour un en-tête. */
    fun idDeLigne(index: Int): String? = when (val l = ligneA(index)) {
        is SautListe.Ligne.Dossier -> folders.getOrNull(l.rang)?.id
        is SautListe.Ligne.EnTete -> nomsGroupes.getOrNull(l.groupe)?.let { "group_$it" }
        is SautListe.Ligne.Element -> elementDe(l)?.id
        null -> null
    }

    fun titreDeLigne(index: Int): String? = when (val l = ligneA(index)) {
        is SautListe.Ligne.Dossier -> folders.getOrNull(l.rang)?.title
        is SautListe.Ligne.EnTete -> nomsGroupes.getOrNull(l.groupe)
        is SautListe.Ligne.Element -> elementDe(l)?.let { viewModel.titreAffiche(it) }
        null -> null
    }

    /** Ligne qui a (ou avait) le curseur, si elle est à l'écran ; sinon la première affichée. */
    fun indexAuCurseur(): Int {
        val id = memoireListe.derniere
        if (id != null) {
            listState.layoutInfo.visibleItemsInfo.firstOrNull { idDeLigne(it.index) == id }?.let { return it.index }
        }
        return listState.firstVisibleItemIndex
    }

    /** Pose le curseur sur la ligne [id] une fois la liste redessinée après un saut. */
    fun poserCurseurSur(id: String?) {
        if (id == null) return
        scope.launch {
            repeat(2) { androidx.compose.runtime.withFrameNanos { } }
            if (memoireListe.restaurer(id) { it.demander() }) return@launch
            kotlinx.coroutines.delay(80)
            if (memoireListe.restaurer(id) { it.demander() }) return@launch
            // Filet : la ligne (dossier ou élément) demandera le curseur elle-même dès qu'elle sera affichée
            if (!id.startsWith("group_")) {
                localFocusTargetId = null
                androidx.compose.runtime.withFrameNanos { }
                localFocusTargetId = id
            }
        }
    }

    /** Saut d'un écran (plus si la touche reste enfoncée) depuis la ligne [depart] ; renvoie la ligne visée. */
    fun sauterDepuis(depart: Int, sens: Int, dureeAppuiMs: Long): Int {
        val info = listState.layoutInfo
        val saut = SautListe.sauter(
            depart = depart,
            premier = listState.firstVisibleItemIndex,
            // Lignes entières seulement : une ligne qui dépasse d'un trait en bas fausserait le dernier saut (04/12)
            visibles = SautListe.entieres(
                info.visibleItemsInfo.map { it.offset to it.size },
                info.viewportStartOffset,
                info.viewportEndOffset
            ),
            total = info.totalItemsCount,
            sens = sens,
            ecrans = SautListe.ecransParSaut(dureeAppuiMs)
        )
        listState.requestScrollToItem(saut.premier)
        return saut.cible
    }

    // Flèche droite depuis une ligne : la barre, quand la liste dépasse l'écran (sinon, comme avant)
    val versLaBarre = if (isTv) Modifier.focusProperties { if (barreUtile) right = barreFocusRequester } else Modifier

    if (selectedFolderForMenu != null) {
        val f = selectedFolderForMenu!!
        val isFav = favorites.contains(f.id)
        var canInteract by remember(f.id) { mutableStateOf(false) }
        LaunchedEffect(f.id) {
            kotlinx.coroutines.delay(400)
            canInteract = true
        }

        AlertDialog(
            onDismissRequest = { if (canInteract) selectedFolderForMenu = null },
            title = { Text(f.title) },
            text = {
                Column(
                    modifier = Modifier.onPreviewKeyEvent {
                        if (!canInteract) true else false
                    },
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Télé : lignes lisibles sous le curseur (fond blanc, texte noir), curseur d'emblée sur la première
                    // (08/12/2026, OptionMenu) ; téléphone : les boutons d'avant
                    OptionMenu(
                        texte = if (isFav) "Retirer des favoris" else "Ajouter aux favoris",
                        icone = if (isFav) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        onClick = {
                            if (canInteract) {
                                onToggleFavorite(f)
                                selectedFolderForMenu = null
                            }
                        },
                        focusInitial = true
                    )
                    OptionMenu(
                        texte = "Ajouter à l'écran d'accueil",
                        icone = Icons.Default.Home,
                        onClick = {
                            if (canInteract) {
                                onPinFolder?.invoke(f.title, f.id, f.group, f)
                                selectedFolderForMenu = null
                            }
                        }
                    )
                    // Dossier d'une série ou d'une saison : vu / non vu de tous ses épisodes (01/12/2026, util/MarquageVu)
                    val porteeVu = remember(f.id) { viewModel.porteeMarquageVu(f) }
                    if (porteeVu == MarquageVu.Portee.SERIE || porteeVu == MarquageVu.Portee.SAISON) {
                        val nomVu = if (porteeVu == MarquageVu.Portee.SAISON) "la saison" else "la série"
                        val etatVu = remember(f.id, seriesProgressMap) { viewModel.etatVuSerie(f) }
                        OptionMenu(
                            texte = "Marquer $nomVu comme vue",
                            icone = Icons.Default.CheckCircle,
                            onClick = {
                                if (canInteract) {
                                    viewModel.marquerSerieVue(f, true)
                                    selectedFolderForMenu = null
                                }
                            }
                        )
                        if (etatVu.proposerNonVu) {
                            OptionMenu(
                                texte = "Marquer $nomVu comme non vue",
                                icone = Icons.Default.Replay,
                                onClick = {
                                    if (canInteract) {
                                        viewModel.marquerSerieVue(f, false)
                                        selectedFolderForMenu = null
                                    }
                                }
                            )
                        }
                    }
                }
            },
            containerColor = if (isTv) Color(0xFF1A1A1A) else AlertDialogDefaults.containerColor,
            titleContentColor = if (isTv) Color.White else AlertDialogDefaults.titleContentColor,
            confirmButton = {},
            dismissButton = {
                BoutonFenetre("Annuler", onClick = { if (canInteract) selectedFolderForMenu = null })
            }
        )
    }

    if (selectedGroupForMenu != null) {
        val g = selectedGroupForMenu!!
        var canInteract by remember(g) { mutableStateOf(false) }
        LaunchedEffect(g) {
            kotlinx.coroutines.delay(400)
            canInteract = true
        }

        AlertDialog(
            onDismissRequest = { if (canInteract) selectedGroupForMenu = null },
            title = { Text(g) },
            text = {
                Column(
                    modifier = Modifier.onPreviewKeyEvent {
                        if (!canInteract) true else false
                    },
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OptionMenu(
                        texte = "Ajouter à l'écran d'accueil",
                        icone = Icons.Default.Home,
                        onClick = {
                            if (canInteract) {
                                onPinFolder?.invoke(g, "group_$g", g, null)
                                selectedGroupForMenu = null
                            }
                        },
                        focusInitial = true
                    )
                }
            },
            containerColor = if (isTv) Color(0xFF1A1A1A) else AlertDialogDefaults.containerColor,
            titleContentColor = if (isTv) Color.White else AlertDialogDefaults.titleContentColor,
            confirmButton = {},
            dismissButton = {
                BoutonFenetre("Annuler", onClick = { if (canInteract) selectedGroupForMenu = null })
            }
        )
    }

    fun findAndPrepareLazyColumnIndex(
        targetId: String,
        folders: List<PlaylistItem>,
        groupedChannels: Map<String, List<PlaylistItem>>,
        expandedGroups: MutableMap<String, Boolean>,
        isInsideFolderOrSearching: Boolean,
        flatChannels: List<PlaylistItem>
    ): Int {
        if (isInsideFolderOrSearching) {
            val folderIdx = folders.indexOfFirst { it.id == targetId }
            if (folderIdx >= 0) return folderIdx
            val channelIdx = flatChannels.indexOfFirst { it.id == targetId }
            if (channelIdx >= 0) return folders.size + channelIdx
            return -1
        }

        val folderIdx = folders.indexOfFirst { it.id == targetId }
        if (folderIdx >= 0) return folderIdx

        var currentIndex = folders.size
        for ((group, groupChannels) in groupedChannels) {
            if (targetId == "group_$group") {
                return currentIndex
            }
            currentIndex += 1 // 1 pour FolderHeader

            val channelInGroupIdx = groupChannels.indexOfFirst { it.id == targetId }
            if (channelInGroupIdx >= 0) {
                expandedGroups[group] = true
                return currentIndex + channelInGroupIdx
            }

            val isExpanded = expandedGroups[group] ?: false
            if (isExpanded) {
                currentIndex += groupChannels.size
            }
        }
        return -1
    }

    // ── Curseur de la télé dans la liste (Sébastien, 06/12/2026 : « Lors d'un chargement de liste, il passe par un
    // autre item avant de revenir sur le 1er… il passe par le menu de gauche et revient sur l'item de la chaîne »).
    // Avant : un seul LaunchedEffect sur le titre, la consigne et la chaîne, 300 ms plus tard, qui posait la consigne
    // « 1re ligne » sur l'ANCIENNE liste (le titre arrivait avant les lignes) et faisait remonter la ligne visée en
    // haut de l'écran à chaque chaîne lancée. Règles pures et cas filmés : util/CurseurListe.

    /** Identifiants des lignes affichées, dans l'ordre de l'écran (comme la liste les dessine plus bas). */
    fun lignesAffichees(): List<String> {
        val isSearching = searchQuery.isNotBlank() && isSearchExpanded
        val lignes = ArrayList<String>(folders.size + elementsHorsDossiers.size)
        folders.forEach { lignes.add(it.id) }
        if (groupedChannels.isNotEmpty()) {
            if (onBackToFolders != null || isSearching) {
                elementsHorsDossiers.forEach { lignes.add(it.id) }
            } else {
                groupedChannels.forEach { (groupe, elements) ->
                    lignes.add("group_$groupe")
                    if (expandedGroups[groupe] == true) elements.forEach { lignes.add(it.id) }
                }
            }
        }
        return lignes
    }

    /** La ligne [id] existe dans cette liste (dossier, élément, même dans un groupe fermé, ou en-tête de groupe). */
    fun existeLigne(id: String): Boolean =
        folders.any { it.id == id } || channels.any { it.id == id } ||
            (id.startsWith("group_") && groupedChannels.containsKey(id.removePrefix("group_")))

    /** Ligne d'entrée du curseur : la consigne, sinon la ligne retenue, la chaîne en cours, la 1re ligne. */
    fun ligneDEntree(consigneLigne: String?, lignes: List<String> = lignesAffichees()): String? =
        CurseurListe.cible(
            consigne = consigneLigne,
            retenue = viewModel.getFocusForContext(screenTitle),
            enCours = currentChannel?.id,
            premiere = lignes.firstOrNull() ?: folders.firstOrNull()?.id ?: channels.firstOrNull()?.id,
            existe = { existeLigne(it) }
        )

    /**
     * Pose le curseur DIRECTEMENT sur la ligne [id]. Si elle n'est pas entièrement à l'écran, la liste y saute d'abord,
     * sans glisser (filmé le 06/12 : la nouvelle liste d'un dossier gardait l'ancienne position, la 1re ligne coupée en
     * haut, et glissait ensuite sous le curseur) ; puis la ligne est demandée. Aucune autre ligne ne le prend entre-temps.
     */
    suspend fun poserSurLigne(id: String) {
        val isSearching = searchQuery.isNotBlank() && isSearchExpanded
        val index = findAndPrepareLazyColumnIndex(
            targetId = id,
            folders = folders,
            groupedChannels = groupedChannels,
            expandedGroups = expandedGroups,
            isInsideFolderOrSearching = onBackToFolders != null || isSearching,
            flatChannels = elementsHorsDossiers
        )
        if (index >= 0) {
            // Liste qui vient d'être recréée (retour d'un plein écran, 06/12/2026 22:47) : elle n'est mesurée qu'à la
            // fin de l'image en cours. Avant, elle paraissait vide ici et sautait, alors qu'elle montrait déjà la ligne.
            if (listState.layoutInfo.visibleItemsInfo.isEmpty()) androidx.compose.runtime.withFrameNanos { }
            val info = listState.layoutInfo
            val dessinees = info.visibleItemsInfo.map { Triple(it.index, it.offset, it.size) }
            if (!CurseurListe.entierementVisible(index, dessinees, info.viewportStartOffset, info.viewportEndOffset)) {
                // Directement au tiers de la liste, là où la télé l'amène quand la ligne prend le curseur : avant, la
                // ligne arrivait en haut puis glissait encore (filmé sur M6 HD, 2 mouvements)
                listState.scrollToItem(index, if (isTv) CurseurListe.decalagePivot(info.viewportSize.height) else 0)
            }
        }
        if (memoireListe.restaurer(id) { it.demander() }) return
        repeat(2) { androidx.compose.runtime.withFrameNanos { } }
        if (memoireListe.restaurer(id) { it.demander() }) return
        // Filet : la ligne demandera le curseur elle-même dès qu'elle sera affichée
        localFocusTargetId = null
        androidx.compose.runtime.withFrameNanos { }
        localFocusTargetId = id
    }

    // Versions à jour pour les effets qui attendent (sinon ils liraient la liste du moment où ils ont démarré)
    val ligneDEntreeActuelle by androidx.compose.runtime.rememberUpdatedState<(String?) -> String?> { ligneDEntree(it) }
    val poserSurLigneActuelle by androidx.compose.runtime.rememberUpdatedState<suspend (String) -> Unit> { poserSurLigne(it) }

    // L'écran (une de ses lignes ou de ses boutons) a-t-il le curseur ? Et la dernière flèche appuyée dedans.
    val curseurEcran = remember { object { var actif = false; var derniereFleche = 0L } }

    // Ce que l'en-tête montre (titre, nombre de lignes) : gardé tant que la liste qu'il annonce n'est pas à l'écran
    // (télé, CurseurListe.listeEnAttente, 06/12/2026 22:47)
    val enTete = remember { object { var titre = screenTitle; var nombre = channels.size } }

    // Consigne du ViewModel (ouverture d'un dossier, retour au dossier parent, fiche refermée), appliquée UNE fois,
    // quand la liste qu'elle vise est vraiment à l'écran : relancé à chaque morceau de liste qui arrive (lignes,
    // dossiers, groupes). Abandonnée au bout de 2 s si sa liste n'arrive pas (dossier vide).
    val suiviConsigne = remember { object { var numero = -1L; var depuis = 0L } }
    LaunchedEffect(consigne, folders, channels, groupedChannels) {
        val c = consigne ?: return@LaunchedEffect
        if (!isTv) return@LaunchedEffect
        val maintenant = android.os.SystemClock.uptimeMillis()
        if (suiviConsigne.numero != c.numero) {
            suiviConsigne.numero = c.numero
            suiviConsigne.depuis = maintenant
        }
        val lignes = lignesAffichees()
        if (!CurseurListe.pretePourConsigne(c, lignes)) {
            kotlinx.coroutines.delay((CurseurListe.ATTENTE_MAX_MS - (maintenant - suiviConsigne.depuis)).coerceAtLeast(0L))
            Log.w("TV", "Curseur : consigne ${c.ligne} abandonnée, sa liste n'est pas arrivée")
            viewModel.consigneCurseurFaite(c.numero)
            return@LaunchedEffect
        }
        val cible = ligneDEntree(c.ligne, lignes)
        if (cible != null) poserSurLigne(cible)
        viewModel.consigneCurseurFaite(c.numero)
    }

    // Chaîne changée sans passer par la liste (télécommande du téléphone, chaîne suivante) : le curseur suit la
    // chaîne en cours s'il était sur la précédente. Une chaîne lancée par OK depuis sa ligne ne bouge plus rien.
    val chaineSuivie = remember { object { var id: String? = currentChannel?.id } }
    LaunchedEffect(currentChannel?.id) {
        val avant = chaineSuivie.id
        val nouvelle = currentChannel?.id
        chaineSuivie.id = nouvelle
        if (!isTv || nouvelle == null || avant == null || avant == nouvelle || consigne != null) return@LaunchedEffect
        if (curseurEcran.actif && memoireListe.derniere == avant && existeLigne(nouvelle)) poserSurLigne(nouvelle)
    }

    // Écran ouvert ou recréé (arrêt d'une vidéo, retour d'un plein écran), ou liste d'un autre écran : si personne
    // n'a posé le curseur dans l'écran au bout de 300 ms (comme avant), il va sur la ligne d'entrée, sans faire
    // défiler une ligne déjà à l'écran. Jamais pendant une consigne : elle s'en charge.
    LaunchedEffect(screenTitle) {
        if (!isTv) return@LaunchedEffect
        kotlinx.coroutines.delay(300)
        if (viewModel.consigneCurseur.value != null || curseurEcran.actif || searchQuery.isNotEmpty()) return@LaunchedEffect
        val cible = ligneDEntreeActuelle(null) ?: return@LaunchedEffect
        poserSurLigneActuelle(cible)
    }

    // Règle d'entrée de la liste : la ligne retenue pour ce dossier (getFocusForContext), sinon la chaîne en cours,
    // sinon la première. 21/11/2026 (Sébastien : « il repasse toujours par le premier item avant de se rendre sur le
    // dernier ») : si la ligne est déjà à l'écran, le curseur y va TOUT DE SUITE (demande faite dans la règle même,
    // Compose abandonne l'élément qu'il visait) ; sinon la liste défile puis la ligne est demandée, en retenant le
    // curseur où il est (cancelFocusChange) pour qu'aucun autre élément ne s'allume entre-temps (EntreeDifferee
    // borne cette attente). Posée sur le groupe de l'écran (entrée depuis le menu) ET, comme avant, sur ses enfants
    // directs (entrée dans la liste depuis l'en-tête).
    // 06/12/2026 : la ligne vient de CurseurListe.cible (la consigne d'abord, jamais la flèche de retour) ; une
    // consigne qui attend sa liste retient le curseur où il est (au plus 2 s), pour qu'il n'aille pas sur une ligne
    // de l'ancienne liste.
    val entreeListe: androidx.compose.ui.focus.FocusEnterExitScope.() -> Unit = entree@{
        val maintenant = android.os.SystemClock.uptimeMillis()
        val c = viewModel.consigneCurseur.value
        val lignes = lignesAffichees()
        if (c != null && c.attendListe && !CurseurListe.pretePourConsigne(c, lignes)) {
            val depuis = if (suiviConsigne.numero == c.numero) suiviConsigne.depuis else maintenant
            if (maintenant - depuis < CurseurListe.ATTENTE_MAX_MS) {
                cancelFocusChange()
                return@entree
            }
        }
        val targetId = ligneDEntree(c?.ligne, lignes)
        val pose = targetId != null && memoireListe.restaurer(targetId) { it.demander() }
        // Attente de chargement : liste vide, ou ligne introuvable pendant qu'un chargement tourne (constaté le 21/11 à
        // l'ouverture de Films par OK : le bouton « actualiser » s'allumait 0,5 s, la liste se remplissant 1,5 s plus
        // tard). Le curseur reste sur le menu, au plus 2,5 s (entreeChargement) ; MainPlayerScreenTv redemande
        // l'entrée, qui trouvera alors la bonne ligne. isWorkInProgress reste vrai longtemps (travail de fond, trace
        // du 21/11) : il ne sert qu'en dernier recours, jamais quand la ligne est trouvée et peut défiler.
        fun attendreChargement(): Boolean =
            entreeChargement.decider(CHARGEMENT_LISTE, maintenant) != be.sebo.besoplayer.util.EntreeDifferee.Decision.LAISSER
        if (pose) {
            entreeDifferee.terminer()
            entreeChargement.terminer()
        } else if (targetId == null) {
            if (attendreChargement()) cancelFocusChange()
        } else {
            run {
                val isSearching = searchQuery.isNotBlank() && isSearchExpanded
                val isInsideFolderOrSearching = onBackToFolders != null || isSearching
                val flatList = elementsHorsDossiers
                val lazyIdx = findAndPrepareLazyColumnIndex(
                    targetId = targetId,
                    folders = folders,
                    groupedChannels = groupedChannels,
                    expandedGroups = expandedGroups,
                    isInsideFolderOrSearching = isInsideFolderOrSearching,
                    flatChannels = flatList
                )
                val retenir = when (entreeDifferee.decider(targetId, maintenant)) {
                    be.sebo.besoplayer.util.EntreeDifferee.Decision.LANCER -> {
                        // On remet la cible à zéro puis on la repose une fois la liste en place, pour que l'élément
                        // demande le focus même si la même cible était restée posée sans avoir été appliquée.
                        localFocusTargetId = null
                        scope.launch {
                            // Au tiers de la liste, comme poserSurLigne (06/12/2026 22:47) : pas de 2e glissement
                            if (lazyIdx >= 0) listState.scrollToItem(lazyIdx, CurseurListe.decalagePivot(listState.layoutInfo.viewportSize.height))
                            kotlinx.coroutines.delay(50)
                            localFocusTargetId = targetId
                        }
                        lazyIdx >= 0
                    }
                    be.sebo.besoplayer.util.EntreeDifferee.Decision.ATTENDRE -> lazyIdx >= 0
                    be.sebo.besoplayer.util.EntreeDifferee.Decision.LAISSER -> false
                }
                if (retenir || (isWorkInProgress && attendreChargement())) cancelFocusChange()
            }
        }
        // Sinon (rien à retenir) : Compose choisit, comme avant
    }

    Row(
        modifier = modifier
            .fillMaxSize()
            // Flèches appuyées dans l'écran : la flèche de retour n'est retenue que si la personne y est allée (06/12/2026)
            .onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown && (e.key == Key.DirectionUp || e.key == Key.DirectionDown ||
                        e.key == Key.DirectionLeft || e.key == Key.DirectionRight)) {
                    curseurEcran.derniereFleche = android.os.SystemClock.uptimeMillis()
                }
                false
            }
            // L'écran a-t-il le curseur (une ligne ou un bouton) ? Lu par les effets du curseur plus haut
            .onFocusChanged { curseurEcran.actif = it.hasFocus }
            // Règle d'entrée AVANT focusGroup : elle s'applique au groupe de l'écran (entrée depuis le menu)
            .focusProperties { if (isTv) onEnter = entreeListe }
            .focusGroup()
            // Et après : à ses enfants directs, dont la liste (entrée depuis l'en-tête), comme avant
            .focusProperties { if (isTv) onEnter = entreeListe }
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .width(if (isTv) 380.dp else 380.dp)
                // Par-dessus une vidéo (téléphone) : noir 75 % -> 55 %, la vidéo se voit à travers ; sinon comme avant.
                // Télé, vidéo derrière (05/12/2026 18:21) : pas de fond à elle, MainPlayerScreenTv pose un seul dégradé
                // sous le menu de gauche et la liste (deux fonds superposés redevenaient presque opaques).
                .then(
                    when {
                        surVideo && isTv -> Modifier
                        surVideo -> Modifier.background(
                            androidx.compose.ui.graphics.Brush.horizontalGradient(
                                0f to Color.Black.copy(alpha = be.sebo.besoplayer.util.ListeSurVideo.ALPHA_GAUCHE),
                                1f to Color.Black.copy(alpha = be.sebo.besoplayer.util.ListeSurVideo.ALPHA_DROITE)
                            )
                        )
                        else -> Modifier.background(Color.Black.copy(alpha = be.sebo.besoplayer.util.ListeSurVideo.ALPHA_NORMAL))
                    }
                )
                .padding(8.dp)
        ) {
            // En-tête
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    if (onBackToFolders != null) {
                        IconButton(
                            onClick = onBackToFolders,
                            modifier = Modifier.onFocusChanged {
                                if (it.isFocused) {
                                    // Retenue seulement si la personne y est allée par une flèche (06/12/2026). Filmé :
                                    // choisie par défaut après le lancement d'une chaîne, elle devenait la position
                                    // du dossier, et un OK remontait aux dossiers au lieu d'agir sur la chaîne.
                                    val parGeste = CurseurListe.flecheParGeste(android.os.SystemClock.uptimeMillis(), curseurEcran.derniereFleche)
                                    if (parGeste || !isTv) {
                                        viewModel.saveFocusForContext(screenTitle, CurseurListe.FLECHE_RETOUR)
                                    } else {
                                        Log.w("TV", "Curseur : flèche de retour prise sans geste, je le remets sur la liste")
                                        scope.launch { ligneDEntreeActuelle(null)?.let { poserSurLigneActuelle(it) } }
                                    }
                                }
                            }
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour", tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                    Column {
                        // Télé : le titre change en même temps que la liste qu'il nomme, pas ~1 s avant elle
                        // (Sébastien, 06/12/2026 22:47, CurseurListe.listeEnAttente) ; le nombre de lignes aussi. Sur la
                        // télé seulement : la consigne n'y est consommée qu'à l'écran, elle resterait posée sur le téléphone.
                        val enAttente = isTv && CurseurListe.listeEnAttente(consigne, lignesAffichees())
                        val titreVoulu = if (enAttente) enTete.titre else screenTitle
                        val nombre = if (enAttente) enTete.nombre else channels.size
                        enTete.titre = titreVoulu
                        enTete.nombre = nombre
                        val displayTitle = if (titreVoulu.isNotBlank()) titreVoulu else "Chaînes"
                        Text(text = "$displayTitle ($nombre)", style = MaterialTheme.typography.titleMedium, color = Color.White)
                        if (!statusMessage.isNullOrBlank()) {
                            Text(
                                text = statusMessage,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (onOpenEpgGuide != null) {
                        ScaledIconButton(
                            onClick = onOpenEpgGuide,
                            modifier = Modifier.focusRequester(epgFocusRequester).focusProperties {
                                down = listFocusRequester
                                left = sidebarFocusRequester ?: FocusRequester.Default
                                right = if (!isTv) searchFocusRequester else if (onAddRadio != null) addFocusRequester else if (onImportRadioFile != null) importFocusRequester else refreshUiFocusRequester
                            }
                        ) {
                            Icon(Icons.Default.CalendarMonth, "Guide EPG", tint = Color.White)
                        }
                    }

                    if (!isTv) {
                        ScaledIconButton(
                            onClick = { isSearchExpanded = true },
                            modifier = modifier
                                .focusRequester(searchFocusRequester)
                                .focusProperties {
                                    down = listFocusRequester
                                    left = if (onOpenEpgGuide != null) epgFocusRequester else sidebarFocusRequester ?: FocusRequester.Default
                                    right = if (onAddRadio != null) addFocusRequester else FocusRequester.Default
                                }
                        ) {
                            Icon(Icons.Default.Search, "Rechercher", tint = Color.White)
                        }
                    }

                    if (onAddRadio != null) {
                        ScaledIconButton(
                            onClick = onAddRadio,
                            modifier = Modifier.focusRequester(addFocusRequester).focusProperties {
                                down = listFocusRequester
                                left = if (onOpenEpgGuide != null) epgFocusRequester else sidebarFocusRequester ?: FocusRequester.Default
                                right = if (onImportRadioFile != null) importFocusRequester else refreshUiFocusRequester
                            }
                        ) {
                            Icon(Icons.Default.Add, "Ajouter", tint = MaterialTheme.colorScheme.primary)
                        }
                    }

                    if (onImportRadioFile != null) {
                        ScaledIconButton(
                            onClick = onImportRadioFile,
                            modifier = Modifier.focusRequester(importFocusRequester).focusProperties {
                                down = listFocusRequester
                                left = if (onAddRadio != null) addFocusRequester else if (onOpenEpgGuide != null) epgFocusRequester else sidebarFocusRequester ?: FocusRequester.Default
                                right = refreshUiFocusRequester
                            }
                        ) {
                            Icon(Icons.Default.FileOpen, "Importer", tint = Color.White)
                        }
                    }

                    // Bouton Actualiser l'affichage (UI Uniquement)
                    ScaledIconButton(
                        onClick = { viewModel.refreshUi() },
                        modifier = Modifier.focusRequester(refreshUiFocusRequester).focusProperties {
                            down = listFocusRequester
                            left = if (onImportRadioFile != null) importFocusRequester else if (onAddRadio != null) addFocusRequester else if (onOpenEpgGuide != null) epgFocusRequester else sidebarFocusRequester ?: FocusRequester.Default
                            right = if (onClearHistory != null) clearHistoryFocusRequester else FocusRequester.Default
                        }
                    ) {
                        Icon(Icons.Default.Refresh, "Actualiser l'affichage", tint = MaterialTheme.colorScheme.secondary)
                    }

                    if (onClearHistory != null && (screenTitle.contains("HISTORIQUE", ignoreCase = true) || screenTitle.contains("Dernières", ignoreCase = true))) {
                        ScaledIconButton(
                            onClick = onClearHistory,
                            modifier = Modifier.focusRequester(clearHistoryFocusRequester).focusProperties {
                                down = listFocusRequester
                                left = refreshUiFocusRequester
                            }
                        ) {
                            Icon(Icons.Default.DeleteSweep, "Vider", tint = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }

            if (isSearchExpanded) {
                var isSearchFocused by remember { mutableStateOf(false) }
                val remoteInput by viewModel.remoteText.collectAsState(initial = null)
                
                LaunchedEffect(isSearchFocused) {
                    viewModel.setImeActive(isSearchFocused)
                }
                
                LaunchedEffect(remoteInput) {
                    if (isSearchFocused) {
                        remoteInput?.let { onSearchQueryChange(it) }
                    }
                }
                
                LaunchedEffect(searchQuery) {
                    if (isSearchFocused) {
                        viewModel.updateCurrentInputText(searchQuery)
                    }
                }

                Column {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = onSearchQueryChange,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp)
                            .onFocusChanged { isSearchFocused = it.isFocused }
                            .focusRequester(searchFocusRequester)
                            .onKeyEvent { event ->
                                if (event.type == KeyEventType.KeyUp) {
                                    if (event.key == Key.Enter || event.key == Key.DirectionCenter) {
                                        viewModel.addToSearchHistory(searchQuery)
                                        if (isTv) {
                                            keyboardController?.hide()
                                            scope.launch {
                                                kotlinx.coroutines.delay(100)
                                                try { listFocusRequester.requestFocus() } catch (_: Exception) {}
                                            }
                                        }
                                        true
                                    } else if (event.key == Key.DirectionDown && isTv) {
                                        keyboardController?.hide()
                                        scope.launch {
                                            kotlinx.coroutines.delay(100)
                                            try { listFocusRequester.requestFocus() } catch (_: Exception) {}
                                        }
                                        true
                                    } else false
                                } else false
                            }
                            .focusProperties { down = listFocusRequester },
                        placeholder = { Text("Rechercher...") },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                viewModel.addToSearchHistory(searchQuery)
                                keyboardController?.hide()
                                scope.launch {
                                    kotlinx.coroutines.delay(100)
                                    try { listFocusRequester.requestFocus() } catch (_: Exception) {}
                                }
                            }
                        ),
                        trailingIcon = {
                            Row {
                                if (showSearchHistory && searchHistory.isNotEmpty()) {
                                    IconButton(onClick = { showSearchHistory = !showSearchHistory }) {
                                        Icon(Icons.Default.History, "Historique")
                                    }
                                }
                                IconButton(onClick = { 
                                    if (searchQuery.isNotBlank()) viewModel.addToSearchHistory(searchQuery)
                                    isSearchExpanded = false; onSearchQueryChange("") 
                                }) { Icon(Icons.Default.Close, null) }
                            }
                        }
                    )
                    if (showSearchHistory && searchHistory.isNotEmpty()) {
                        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Dernières recherches", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                            IconButton(onClick = { viewModel.clearSearchHistory() }, modifier = Modifier.size(24.dp)) {
                                Icon(Icons.Default.Delete, "Supprimer l'historique", tint = Color.Gray, modifier = Modifier.size(16.dp))
                            }
                        }
                        FlowRow(modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            searchHistory.forEach { query ->
                                androidx.compose.material3.SuggestionChip(
                                    onClick = { onSearchQueryChange(query); showSearchHistory = false },
                                    label = { Text(query) }
                                )
                            }
                        }
                    }
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp), color = Color.White.copy(alpha = 0.1f))

            Box(modifier = Modifier.weight(1f)) {
                if (isWorkInProgress && (channels.isEmpty() || isSearchExpanded)) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    }
                }

                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        // Place de la barre de défilement, à droite (télé)
                        .then(if (isTv) Modifier.padding(end = be.sebo.besoplayer.ui.components.LARGEUR_BARRE_TELE) else Modifier)
                        // CH+ / CH- (et Page haut / bas) depuis une ligne : un écran plus haut ou plus bas, le curseur garde
                        // sa place à l'écran ; touche tenue : de plus en plus loin, à partir de la ligne visée au saut d'avant
                        .then(if (isTv) Modifier.onPreviewKeyEvent { event ->
                            val sens = SautListe.sensDeTouche(event.key.nativeKeyCode) ?: return@onPreviewKeyEvent false
                            val natif = event.nativeKeyEvent
                            if (event.type == KeyEventType.KeyDown &&
                                SautListe.sautPermis(natif.repeatCount > 0, natif.eventTime, barre.dernierSaut)
                            ) {
                                barre.dernierSaut = natif.eventTime
                                val depart = if (natif.repeatCount > 0) barre.repere else indexAuCurseur()
                                val cible = sauterDepuis(depart, sens, natif.eventTime - natif.downTime)
                                barre.repere = cible
                                poserCurseurSur(idDeLigne(cible))
                            }
                            true
                        } else Modifier)
                        .then(if (isTv) Modifier.focusRequester(listFocusRequester) else Modifier)
                        .focusProperties {
                            up = if (onOpenEpgGuide != null) epgFocusRequester else if (onAddRadio != null) addFocusRequester else refreshUiFocusRequester
                            left = sidebarFocusRequester ?: FocusRequester.Default
                            right = FocusRequester.Default
                        },
                    verticalArrangement = Arrangement.spacedBy(1.dp)
                ) {
                    if (folders.isNotEmpty()) {
                    items(folders, key = { it.id }) { item ->
                        val sTitle = item.seriesTitle ?: item.title
                        val progress = seriesProgressMap[sTitle.uppercase(java.util.Locale.ROOT)]
                        val watchStatus = if (item.id.startsWith("folder_series_") || item.seriesTitle != null) {
                            getSeriesWatchStatus(progress, item.seasonNumber)
                        } else WatchStatus.NONE

                        FolderItem(
                            folder = item,
                            isFavorite = favorites.contains(item.id),
                            watchStatus = watchStatus,
                            onToggleFavorite = { onToggleFavorite(item) },
                            onClick = { onChannelClick(item) },
                            onLongClick = { selectedFolderForMenu = item },
                            onFocus = { onFocusItem(item); viewModel.saveFocusForContext(screenTitle, item.id) },
                            shouldRequestFocus = item.id == localFocusTargetId,
                            onFocusApplied = { localFocusTargetId = null; entreeDifferee.terminer() },
                            modifier = Modifier.memoireCurseur(memoireListe, item.id).then(versLaBarre)
                        )
                    }
                }

                if (groupedChannels.isNotEmpty()) {
                    val isSearching = searchQuery.isNotBlank() && isSearchExpanded
                    if (onBackToFolders != null || isSearching) {
                        items(elementsHorsDossiers, key = { it.id }) { channel ->
                            val uId = getUniversalId(channel)
                            val watchStatus = getWatchStatus(playbackProgressMap[uId] ?: playbackProgressMap[channel.id])
                            ChannelItem(
                                channel = channel,
                                title = viewModel.titreAffiche(channel),
                                isFavorite = favorites.contains(channel.id),
                                isPlaying = currentChannel?.id == channel.id,
                                watchStatus = watchStatus,
                                epgProgram = epgMap[channel.id],
                                onClick = { onChannelClick(channel) },
                                onToggleFavorite = { onToggleFavorite(channel) },
                                onLongClick = { onItemLongClick?.invoke(channel, screenTitle.contains("HISTORIQUE", ignoreCase = true) || screenTitle.contains("Dernières", ignoreCase = true)) },
                                onFocus = { onFocusItem(channel); viewModel.saveFocusForContext(screenTitle, channel.id) },
                                shouldRequestFocus = channel.id == localFocusTargetId,
                                onFocusApplied = { localFocusTargetId = null; entreeDifferee.terminer() },
                                modifier = Modifier.memoireCurseur(memoireListe, channel.id).then(versLaBarre)
                            )
                        }
                    } else {
                        groupedChannels.forEach { (group, groupChannels) ->
                            val isExpanded = expandedGroups[group] ?: false
                            item(key = "group_$group") {
                                FolderHeader(
                                    title = group, 
                                    count = groupChannels.size, 
                                    isExpanded = isExpanded, 
                                    onClick = { expandedGroups[group] = !isExpanded; viewModel.saveFocusForContext(screenTitle, "group_$group") },
                                    onLongClick = { selectedGroupForMenu = group },
                                    modifier = Modifier.memoireCurseur(memoireListe, "group_$group").then(versLaBarre)
                                )
                            }
                            if (isExpanded) {
                                items(groupChannels, key = { it.id + "_" + group }) { channel ->
                                    val uId = getUniversalId(channel)
                                    val watchStatus = getWatchStatus(playbackProgressMap[uId] ?: playbackProgressMap[channel.id])
                                    ChannelItem(
                                        channel = channel,
                                        title = viewModel.titreAffiche(channel),
                                        isFavorite = favorites.contains(channel.id),
                                        isPlaying = currentChannel?.id == channel.id,
                                        watchStatus = watchStatus,
                                        epgProgram = epgMap[channel.id],
                                        onClick = { onChannelClick(channel) },
                                        onToggleFavorite = { onToggleFavorite(channel) },
                                        onEdit = if (onEditRadio != null) { { onEditRadio(channel) } } else null,
                                        onLongClick = { onItemLongClick?.invoke(channel, screenTitle.contains("HISTORIQUE", ignoreCase = true) || screenTitle.contains("Dernières", ignoreCase = true)) },
                                        onFocus = { onFocusItem(channel); viewModel.saveFocusForContext(screenTitle, channel.id) },
                                        shouldRequestFocus = channel.id == localFocusTargetId,
                                        onFocusApplied = { localFocusTargetId = null; entreeDifferee.terminer() },
                                        modifier = Modifier.memoireCurseur(memoireListe, channel.id).then(versLaBarre)
                                    )
                                }
                            }
                        }
                    }
                }
            }

                // Barre de défilement (télé) au bord droit de la liste, puis le cadre de la ligne visée et sa bulle
                if (isTv) {
                    BarreDefilementTele(
                        listState = listState,
                        etat = barre,
                        focusRequester = barreFocusRequester,
                        onEntree = {
                            barre.departId = memoireListe.derniere
                            barre.departPremier = listState.firstVisibleItemIndex
                            barre.departDecalage = listState.firstVisibleItemScrollOffset
                            barre.repere = indexAuCurseur()
                        },
                        onGeste = { geste, dureeAppuiMs ->
                            when (geste) {
                                SautListe.Geste.MONTER -> barre.repere = sauterDepuis(barre.repere, -1, dureeAppuiMs)
                                SautListe.Geste.DESCENDRE -> barre.repere = sauterDepuis(barre.repere, 1, dureeAppuiMs)
                                SautListe.Geste.POSER -> poserCurseurSur(idDeLigne(barre.repere))
                                SautListe.Geste.ANNULER -> {
                                    // Retour : la liste revient où elle était, le curseur sur sa ligne de départ
                                    listState.requestScrollToItem(barre.departPremier, barre.departDecalage)
                                    poserCurseurSur(barre.departId ?: idDeLigne(barre.departPremier))
                                }
                                SautListe.Geste.AUTRE -> {}
                            }
                        },
                        modifier = Modifier.align(Alignment.CenterEnd)
                    )
                    RepereBarreTele(
                        listState = listState,
                        etat = barre,
                        titreDeLigne = { titreDeLigne(it) }
                    )
                }
        }
    }

        // Bord droit de la colonne discrète : un fondu vers la vidéo, au lieu d'une coupure nette (téléphone)
        if (surVideo && !isTv) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .width(be.sebo.besoplayer.util.ListeSurVideo.FONDU_DP.dp)
                    .background(
                        androidx.compose.ui.graphics.Brush.horizontalGradient(
                            0f to Color.Black.copy(alpha = be.sebo.besoplayer.util.ListeSurVideo.ALPHA_DROITE),
                            1f to Color.Transparent
                        )
                    )
            )
        }

        if (isTv && !isSplitMode) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .weight(1f)
                    .padding(16.dp),
                contentAlignment = Alignment.TopCenter
            ) {
                // Boutons Recherche et Actualiser au dessus de la vignette
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .zIndex(10f),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ScaledIconButton(
                        onClick = { isSearchExpanded = true },
                        modifier = Modifier
                            .focusRequester(searchFocusRequester)
                            .focusProperties {
                                left = listFocusRequester
                            }
                    ) {
                        Icon(Icons.Default.Search, "Rechercher", tint = Color.White, modifier = Modifier.size(28.dp))
                    }
                }

                if (previewDetail != null) {
                    val scrollState = rememberScrollState()
                    LaunchedEffect(previewDetail.item.id) {
                        scrollState.scrollTo(0)
                        // Attendre 8 secondes avant de commencer le défilement
                        kotlinx.coroutines.delay(8000)
                        
                        // Défilement lent et fluide jusqu'en bas
                        if (scrollState.maxValue > 0) {
                            val pixelsToScroll = scrollState.maxValue - scrollState.value
                            if (pixelsToScroll > 0) {
                                scrollState.animateScrollTo(
                                    value = scrollState.maxValue,
                                    animationSpec = tween(
                                        durationMillis = pixelsToScroll * 40, // 40ms par pixel pour un défilement très lent
                                        easing = LinearEasing
                                    )
                                )
                            }
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(top = 50.dp)
                            .verticalScroll(scrollState)
                    ) {
                        AsyncImage(
                            model = previewDetail.item.logo,
                            contentDescription = null,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(260.dp)
                                .clip(RoundedCornerShape(12.dp)),
                            contentScale = ContentScale.Fit
                        )
                        
                        Spacer(Modifier.height(12.dp))
                        
                        Text(
                            text = previewDetail.item.title,
                            style = MaterialTheme.typography.titleLarge,
                            color = Color.White,
                            fontWeight = FontWeight.Bold
                        )
                        
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(vertical = 4.dp)
                        ) {
                            if (previewDetail.rating != null && previewDetail.rating != "0") {
                                Icon(Icons.Default.Star, null, tint = Color(0xFFFFD700), modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(previewDetail.rating, color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                                Spacer(Modifier.width(16.dp))
                            }
                            if (previewDetail.releaseDate != null) {
                                Text(previewDetail.releaseDate, color = Color.Gray, style = MaterialTheme.typography.bodyMedium)
                            }
                        }

                        if (previewDetail.plot != null && previewDetail.plot.isNotBlank()) {
                            Text(
                                text = previewDetail.plot,
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White.copy(alpha = 0.8f),
                                lineHeight = 20.sp
                            )
                        }
                        
                        if (!previewDetail.director.isNullOrBlank()) {
                            Spacer(Modifier.height(12.dp))
                            Text("Réalisateur", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
                            Text(previewDetail.director, color = Color.White, style = MaterialTheme.typography.bodySmall)
                        }
                        
                        if (!previewDetail.cast.isNullOrBlank()) {
                            Spacer(Modifier.height(8.dp))
                            Text("Casting", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
                            Text(previewDetail.cast, color = Color.White, maxLines = 4, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}

/** Cible du garde-fou d'entrée quand la liste est encore vide (EntreeDifferee). */
private const val CHARGEMENT_LISTE = "__chargement_liste__"

@Composable
fun FolderItem(
    folder: PlaylistItem, 
    isFavorite: Boolean = false,
    watchStatus: WatchStatus = WatchStatus.NONE,
    onToggleFavorite: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
    onFocus: (() -> Unit)? = null,
    shouldRequestFocus: Boolean = false,
    onFocusApplied: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var isFocused by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(isFocused) {
        if (isFocused) {
            onFocus?.invoke()
        }
    }

    LaunchedEffect(shouldRequestFocus) {
        if (shouldRequestFocus) {
            try {
                focusRequester.requestFocus()
                onFocusApplied()
            } catch (_: Exception) {}
        }
    }

    Surface(
        modifier = modifier.fillMaxWidth().padding(vertical = 2.dp, horizontal = 4.dp)
            .focusRequester(focusRequester)
            .onFocusChanged { isFocused = it.isFocused }
            .scale(if (isFocused) 1.05f else 1f)
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyUp && isFocused) {
                    when (event.key) {
                        Key.Menu, Key.Info, Key.F3 -> {
                            onLongClick?.invoke()
                            true
                        }
                        Key.F1, Key.F2, Key.F4 -> {
                            onToggleFavorite?.invoke()
                            true
                        }
                        else -> false
                    }
                } else false
            }
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick ?: onToggleFavorite
            )
            .then(
                if (isFocused) Modifier.border(2.dp, Color.White, RoundedCornerShape(8.dp))
                else Modifier
            ),
        // Sous le curseur : fond blanc, texte et icônes noirs (08/12/2026, CurseurTv ; avant lavande clair et texte blanc)
        color = if (isFocused) CurseurTv.fond else Color.White.copy(0.05f),
        shape = RoundedCornerShape(8.dp),
        tonalElevation = if (isFocused) 8.dp else 0.dp
    ) {
        Row(modifier = Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Folder, null, tint = if (isFocused) CurseurTv.texte else MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
                    if (watchStatus != WatchStatus.NONE) {
                Surface(
                    modifier = Modifier
                        .padding(end = 8.dp)
                        .size(16.dp),
                    color = if (watchStatus == WatchStatus.FINISHED) Color(0xFF2E7D32) else Color.Red,
                    shape = RoundedCornerShape(4.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = "V",
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Black,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                    }
                }
            }
            // Titre coupé qui défile : sous le curseur à la télé, toujours sur un écran tactile (23/11/2026)
            val titreDefile = titreDefilantActif(isFocused)
            Text(
                folder.title,
                color = if (isFocused) CurseurTv.texte else Color.White,
                modifier = Modifier.weight(1f).titreDefilant(titreDefile),
                maxLines = 1,
                overflow = finDuTitre(titreDefile),
                fontWeight = if (isFocused) FontWeight.Bold else FontWeight.Normal
            )
            if (onToggleFavorite != null) {
                IconButton(onClick = onToggleFavorite, modifier = Modifier.size(32.dp)) {
                    Icon(if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder, null, tint = if (isFavorite) Color.Red else if (isFocused) CurseurTv.texteDiscret else Color.Gray, modifier = Modifier.size(18.dp))
                }
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = if (isFocused) CurseurTv.texte else Color.Gray, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun FolderHeader(
    title: String, 
    count: Int, 
    isExpanded: Boolean, 
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var isFocused by remember { mutableStateOf(false) }
    Surface(
        modifier = modifier.fillMaxWidth().padding(vertical = 2.dp, horizontal = 4.dp)
            .onFocusChanged { isFocused = it.isFocused }
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyUp && isFocused) {
                    when (event.key) {
                        Key.Menu, Key.Info, Key.F3 -> {
                            onLongClick?.invoke()
                            true
                        }
                        else -> false
                    }
                } else false
            }
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .scale(if (isFocused) 1.05f else 1f)
            .then(
                if (isFocused) Modifier.border(2.dp, Color.White, RoundedCornerShape(8.dp))
                else Modifier
            ),
        // Sous le curseur : fond blanc, texte et icônes noirs (08/12/2026, CurseurTv)
        color = if (isFocused) CurseurTv.fond else Color.White.copy(0.05f),
        shape = RoundedCornerShape(8.dp),
        tonalElevation = if (isFocused) 8.dp else 0.dp
    ) {
        Row(modifier = Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (isExpanded) Icons.Default.FolderOpen else Icons.Default.Folder, null, tint = if (isFocused) CurseurTv.texte else Color.Gray)
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, color = if (isFocused) CurseurTv.texte else Color.White, style = MaterialTheme.typography.bodyMedium, fontWeight = if (isFocused) FontWeight.Bold else FontWeight.Normal)
                Text("$count éléments", style = MaterialTheme.typography.labelSmall, color = if (isFocused) CurseurTv.texteDiscret else Color.Gray)
            }
            Icon(if (isExpanded) Icons.Default.KeyboardArrowDown else Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = if (isFocused) CurseurTv.texte else Color.Gray)
        }
    }
}
