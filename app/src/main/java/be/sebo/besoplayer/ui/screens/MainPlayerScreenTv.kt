package be.sebo.besoplayer.ui.screens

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
import be.sebo.besoplayer.viewmodel.PlayerViewModel
import be.sebo.besoplayer.viewmodel.PlayerUIState
import be.sebo.besoplayer.viewmodel.Screen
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
import be.sebo.besoplayer.data.model.PlaylistItem
import be.sebo.besoplayer.ui.AccountMenuScreen
import be.sebo.besoplayer.ui.components.TvPlaybackControls
import be.sebo.besoplayer.ui.components.MediaDetailOverlay
import be.sebo.besoplayer.util.DeviceUtils
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay

@androidx.media3.common.util.UnstableApi
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MainPlayerScreenTv(viewModel: PlayerViewModel) {
    val context = LocalContext.current
    val currentScreen by viewModel.currentScreen.collectAsStateWithLifecycle()
    val currentChannel by viewModel.currentChannel.collectAsStateWithLifecycle()
    // Émission en cours de la chaîne qui joue, pour la barre de lecture (01/12/2026, util/ProgrammeEnCours)
    val programmeEnCours by viewModel.programmeEnCours.collectAsStateWithLifecycle()
    val isMenuVisible by viewModel.isMenuVisible.collectAsStateWithLifecycle()
    val isMenuContentVisible by viewModel.isMenuContentVisible.collectAsStateWithLifecycle()
    val isImeActive by viewModel.isImeActive.collectAsStateWithLifecycle()
    val isSplitMode by viewModel.isSplitMode.collectAsStateWithLifecycle()
    val selectedMediaDetail by viewModel.selectedMediaDetail.collectAsStateWithLifecycle()
    val isGlobalSearchOpen by viewModel.isGlobalSearchOpen.collectAsStateWithLifecycle()
    // Page d'un acteur (10/12/2026, util/RechercheActeur) : par-dessus tout ; cachée sous une fiche ouverte depuis elle
    val pageActeur by viewModel.pageActeur.collectAsStateWithLifecycle()
    val pageActeurMasquee by viewModel.pageActeurMasquee.collectAsStateWithLifecycle()
    val retourActeur by viewModel.retourActeur.collectAsStateWithLifecycle()
    // Cachée seulement tant qu'une fiche la recouvre : sans fiche, elle se montre (jamais d'écran bloqué sans rien)
    val acteurVisible = pageActeur != null && (!pageActeurMasquee || selectedMediaDetail == null)
    val isDetailsExpanded by viewModel.isDetailsExpanded.collectAsStateWithLifecycle()
    val detailPlaylist by viewModel.detailPlaylist.collectAsStateWithLifecycle()
    val detailCurrentIndex by viewModel.detailCurrentIndex.collectAsStateWithLifecycle()
    val playbackProgressMap by viewModel.playbackProgressMap.collectAsStateWithLifecycle()
    val upcomingEpg by viewModel.upcomingEpg.collectAsStateWithLifecycle()
    val pendingLockedItem by viewModel.pendingLockedItem.collectAsStateWithLifecycle()
    val resumeRequest by viewModel.resumeRequest.collectAsStateWithLifecycle()
    val playerState by viewModel.playerState.collectAsStateWithLifecycle()
    val isWorkInProgress by viewModel.isWorkInProgress.collectAsStateWithLifecycle()
    be.sebo.besoplayer.ui.components.KeepScreenOn()
    val workMessage by viewModel.workMessage.collectAsStateWithLifecycle()
    val screenStatuses by viewModel.screenStatuses.collectAsStateWithLifecycle()
    val favorites by viewModel.favorites.collectAsStateWithLifecycle()
    // Film ou épisode gardé en pause sous les menus (touche retour, RetourEnPause, 22/11/2026)
    val menusSurVideoEnPause by viewModel.menusSurVideoEnPause.collectAsStateWithLifecycle()
    // Rappels d'émissions (08/12/2026, util/RappelsEmissions) : la carte en bas à droite et la fenêtre du choix de la chaîne
    val rappelAffiche by viewModel.rappelAffiche.collectAsStateWithLifecycle()
    val choixRappel by viewModel.choixRappel.collectAsStateWithLifecycle()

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

    // Position de la liste (et ses groupes ouverts) gardée pendant que la vidéo occupe tout l'écran, comme sur le
    // téléphone depuis le 25/11/2026. sebo1982, 06/12/2026 22:47 : « lors de la lecture d'une chaîne, j'appuie sur
    // retour, il repasse d'abord par le premier item avant de se rendre sur le nom de la chaîne ». Filmé sur M6 HD :
    // le menu et la liste sont effacés en plein écran, puis recréés au Retour, la liste en haut (TF1 HD) pendant
    // 0,37 s, puis 2 sauts jusqu'à M6 HD. Maintenant la liste revient telle qu'elle était, la chaîne déjà à sa place.
    // Une mémoire par section ; une seule clé pour tous les dossiers d'une section : sur la télé, la liste doit
    // survivre à l'ouverture d'un dossier (le curseur reste sur le dossier pendant le chargement, util/CurseurListe).
    val etatsDesListes = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    // Changer de section oublie la position de celle qu'on quitte : y revenir par le menu se passe comme avant (son
    // contenu a pu changer entre-temps, recherche générale ou autre compte). Seul le retour d'une vidéo la retrouve.
    val sectionQuittee = remember { object { var nom: String? = null } }
    LaunchedEffect(currentScreen) {
        sectionQuittee.nom?.takeIf { it != currentScreen.name }?.let { etatsDesListes.removeState(it) }
        sectionQuittee.nom = currentScreen.name
    }
    // Une cible par entrée du menu de gauche, et l'état du focus dans le contenu (PassageCurseur, 21/11/2026)
    val menuFocusRequesters = remember { be.sebo.besoplayer.util.PassageCurseur.ENTREES.associateWith { FocusRequester() } }
    val focusContenu = remember { be.sebo.besoplayer.util.EtatFocus() }
    // Entrée du menu qui a le curseur, et la dernière qui l'a eu : c'est là qu'il revient depuis le contenu
    val entreeMenu = remember { be.sebo.besoplayer.util.EntreeFocalisee() }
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
    val pleinEcranLibre = !isMenuVisible && currentChannel != null && selectedMediaDetail == null && !isGlobalSearchOpen && pageActeur == null
    LaunchedEffect(pleinEcranLibre) {
        if (pleinEcranLibre) {
            delay(100)
            try { rootFocusRequester.requestFocus() } catch (_: Exception) {}
        }
    }

    // Fiche d'un film ou d'une série, ou recherche globale, dessinée par-dessus le menu et le contenu : rien en
    // dessous ne doit prendre le curseur. sebo1982, 22/11/2026 : « lorsqu'un épisode est fini et qu'on retourne sur
    // la vignette », perte du curseur. À la fin d'un épisode lancé depuis une fiche, stopPlayback rouvre la fiche ET
    // réaffiche le menu : l'écran du dessous, recréé, redemande le curseur pour sa dernière ligne (ChannelListScreen,
    // 200 à 350 ms) ou sa première carte (HomeDashboard, 300 ms), après la fiche (200 ms) : le curseur partait sous
    // la fiche, invisible. « canFocus = false » ne suffisait pas : Compose (1.12.1, fetchFocusProperties) ne
    // l'applique qu'au cadre de l'écran, pas à ses lignes. La règle d'entrée, elle, est consultée pour toute demande
    // venue d'un élément intérieur (FocusTransactions.performCustomRequestFocus) et pour les flèches : on l'y refuse.
    val ficheParDessus = {
        viewModel.selectedMediaDetail.value != null || viewModel.isGlobalSearchOpen.value || viewModel.pageActeur.value != null
    }
    val refuserSousLaFiche: androidx.compose.ui.focus.FocusEnterExitScope.(String) -> Unit = { ou ->
        Log.w("TV", "Curseur : demande sous la fiche refusée ($ou)")
        cancelFocusChange()
    }

    // Fenêtre « Langue, sous-titres et image », ouverte par-dessus tout (barre de lecture, touches audio et
    // sous-titres de la télécommande, télécommande du téléphone)
    var showTrackSettingsGlobal by remember { mutableStateOf(false) }
    // Bouton de la barre qui l'ouvre : le curseur y revient quand elle se ferme
    val optionsLectureFocusRequester = remember { FocusRequester() }
    // Heure de la dernière touche, sans redessiner l'écran (lue par le minuteur de la barre)
    val activiteBarre = remember { object { var derniere = 0L } }

    // Minuteur d'inactivité pour cacher les contrôles : après la DERNIÈRE touche, et jamais pendant la fenêtre
    // des langues (27/11/2026). Avant, 15 s après l'apparition de la barre, même en pleine utilisation : la fenêtre
    // des langues, dessinée dans la barre, disparaissait avec elle (sebo1982 : « difficilement accessible »).
    // 10 s depuis le 07/12/2026 (barre discrète « comme sur le téléphone », même délai que lui : BarreLecture).
    LaunchedEffect(isMenuVisible, isMenuContentVisible, currentChannel, currentScreen, isImeActive, showTrackSettingsGlobal) {
        if (isMenuVisible && !isMenuContentVisible && currentChannel != null
            && currentScreen != Screen.ACCOUNTS && currentScreen != Screen.SETTINGS && !isImeActive
            && !showTrackSettingsGlobal) {
            activiteBarre.derniere = android.os.SystemClock.elapsedRealtime()
            while (android.os.SystemClock.elapsedRealtime() - activiteBarre.derniere <
                be.sebo.besoplayer.util.BarreLecture.DELAI_MASQUAGE_MS) {
                delay(1000L)
            }
            viewModel.hideMenu()
        }
    }

    val showTrackSelectionByVm by viewModel.showTrackSelection.collectAsStateWithLifecycle()
    val aspectRatioMode by viewModel.aspectRatioMode.collectAsStateWithLifecycle()

    LaunchedEffect(showTrackSelectionByVm) {
        if (showTrackSelectionByVm) {
            showTrackSettingsGlobal = true
            viewModel.hideTrackSelection()
        }
    }

    var showExitConfirmation by remember { mutableStateOf(false) }

    val scope = rememberCoroutineScope()

    // ── Menus discrets par-dessus une vidéo (sebo1982, 05/12/2026 18:21 : « 2 », util/ListeSurVideo) ──────────────
    // Une vidéo est derrière les menus : chaîne en direct (écran scindé) ou film et épisode en pause. Pas la radio.
    val videoDerriere = be.sebo.besoplayer.util.ListeSurVideo.videoDerriereTele(
        chaineLancee = currentChannel != null,
        radio = currentChannel?.let { it.isRadio || it.id.startsWith("radio_") } == true
    )
    // Une fenêtre de la liste, de l'Accueil ou du Guide est ouverte (options d'un dossier, confirmation, télécommande,
    // fiche d'une émission) : signalée par l'écran lui-même (onFenetre), comme sur le téléphone
    var fenetreEcran by remember { mutableStateOf(false) }
    val fenetreOuverte = fenetreEcran || itemWithOptions != null || showAddRadioDialog || radioToEdit != null ||
        groupToDelete != null || pendingLockedItem != null || resumeRequest != null || showExitConfirmation ||
        showTrackSettingsGlobal || selectedMediaDetail != null || isGlobalSearchOpen || choixRappel != null || pageActeur != null
    val menusEffacables = be.sebo.besoplayer.util.ListeSurVideo.effacableTele(isSplitMode, currentScreen, videoDerriere)
    // Chaîne en direct, menus discrets : 10 s sans touche (toute touche passe par la racine : activiteBarre), ils
    // s'effacent et la chaîne passe en plein écran, comme au 2e appui sur OK ; Retour les rouvre au même endroit.
    // Jamais pendant une fenêtre, une saisie, une fiche ou la recherche générale, ni quand la vidéo n'avance pas
    // (pause, chargement, erreur). Réglages et Comptes ne s'effacent pas.
    LaunchedEffect(menusEffacables, isMenuVisible, isMenuContentVisible, currentChannel, currentScreen, isImeActive, fenetreOuverte) {
        if (!menusEffacables || !isMenuVisible || isImeActive || fenetreOuverte) return@LaunchedEffect
        activiteBarre.derniere = android.os.SystemClock.elapsedRealtime()
        while (true) {
            delay(500L)
            val cacher = be.sebo.besoplayer.util.ListeSurVideo.aCacher(
                discrete = true,
                videoQuiAvance = exoPlayer.isPlaying,
                saisie = viewModel.isImeActive.value,
                fenetreOuverte = false,
                depuisDernierGesteMs = android.os.SystemClock.elapsedRealtime() - activiteBarre.derniere
            )
            if (cacher) {
                Log.w("TV", "Menus discrets : 10 s sans touche, la chaîne passe en plein écran")
                viewModel.pleinEcranDirect()
                break
            }
        }
    }

    // Fonds des menus quand une vidéo est derrière : un dégradé sous le menu de gauche, puis celui de l'écran ouvert
    // (ListeSurVideo.fondTele). Sans vidéo, rien ne change.
    val fondMenuGauche = if (videoDerriere) Modifier.background(
        androidx.compose.ui.graphics.Brush.horizontalGradient(
            0f to Color.Black.copy(alpha = be.sebo.besoplayer.util.ListeSurVideo.TELE_MENU_BORD),
            1f to Color.Black.copy(alpha = be.sebo.besoplayer.util.ListeSurVideo.TELE_MENU_LISTE)
        )
    ) else Modifier
    fun fondContenu(ecranScinde: Boolean): Modifier {
        if (!videoDerriere) return Modifier
        return when (be.sebo.besoplayer.util.ListeSurVideo.fondTele(currentScreen)) {
            be.sebo.besoplayer.util.ListeSurVideo.FondTele.DEGRADE -> Modifier.background(
                androidx.compose.ui.graphics.Brush.horizontalGradient(
                    *be.sebo.besoplayer.util.ListeSurVideo.degradeTele(ecranScinde)
                        .map { (position, opacite) -> position to Color.Black.copy(alpha = opacite) }
                        .toTypedArray()
                )
            )
            be.sebo.besoplayer.util.ListeSurVideo.FondTele.GUIDE -> Modifier
            be.sebo.besoplayer.util.ListeSurVideo.FondTele.FORMULAIRE ->
                Modifier.background(Color.Black.copy(alpha = be.sebo.besoplayer.util.ListeSurVideo.TELE_FORMULAIRE))
        }
    }

    // Ferme la fenêtre des langues et rend le curseur au bouton qui l'ouvre (barre affichée), sinon à la racine
    // (plein écran, où les touches de lecture passent par elle) : il ne reste pas sur une ligne disparue.
    fun fermerOptionsLecture() {
        if (!showTrackSettingsGlobal) return
        showTrackSettingsGlobal = false
        scope.launch {
            delay(60)
            val barreAffichee = isMenuVisible && !isMenuContentVisible && currentChannel != null
            try {
                if (barreAffichee) optionsLectureFocusRequester.requestFocus() else rootFocusRequester.requestFocus()
            } catch (_: Exception) {}
        }
    }

    // Ramène un curseur perdu (sur la racine invisible, menus affichés) DIRECTEMENT dans le contenu : la règle
    // d'entrée de l'écran choisit la bonne ligne. sebo1982, 06/12/2026 : « il passe par le menu de gauche et
    // revient sur l'item de la chaîne » ; avant, le filet passait exprès par l'entrée du menu (« Chaînes »), visible
    // 0,2 à 0,5 s sur les films de la télé. Le menu ne sert plus que si le contenu ne prend pas le curseur. Une
    // liste qui attend sa nouvelle liste (consigne d'un dossier, util/CurseurListe) le retient au plus 2 s : on
    // patiente avec elle ; sinon 0,8 s, le temps qu'une liste fasse défiler la ligne visée jusqu'à l'écran.
    fun ramenerCurseur() {
        scope.launch {
            kotlinx.coroutines.delay(50)
            // Fiche ou recherche par-dessus : c'est elle qui a le curseur, pas le menu caché dessous
            if (ficheParDessus()) return@launch
            val attente = viewModel.consigneCurseur.value?.attendListe == true
            val pris = be.sebo.besoplayer.util.PassageCurseur.insister(
                aLeFocus = { focusContenu.actif || entreeMenu.ecran != null || ficheParDessus() },
                demander = { contentFocusRequester.requestFocus() },
                essais = if (attente) 22 else 8
            )
            if (!pris) {
                Log.w("TV", "Curseur : le contenu ne l'a pas pris, il va sur le menu")
                try { menuFocusRequesters[entreeMenu.retour(currentScreen)]?.requestFocus() } catch (_: Exception) {}
            }
        }
    }

    // Filet de sécurité : curseur dans le contenu mais sur aucun élément visible (pas de position à l'écran)
    // pendant une demi-seconde : nouvel essai, puis l'entrée ouverte du menu, où il se voit toujours.
    val surveillanceCurseur = remember { object { var job: kotlinx.coroutines.Job? = null } }
    fun surveillerCurseurVisible() {
        if (surveillanceCurseur.job?.isActive == true) return
        surveillanceCurseur.job = scope.launch {
            kotlinx.coroutines.delay(500)
            if (focusContenu.actif && !focusContenu.visible) {
                // Nouvel essai SANS passer par le menu (06/12/2026) : la racine, invisible, dont le filet
                // ramenerCurseur redemande le contenu (une demande à un écran qui croit déjà avoir le curseur ne
                // ferait rien). Avant, l'entrée du menu s'allumait au passage.
                Log.w("TV", "Curseur : dans le contenu sans élément visible, nouvel essai")
                try { rootFocusRequester.requestFocus() } catch (_: Exception) {}
                kotlinx.coroutines.delay(1_000)
                if (focusContenu.actif && !focusContenu.visible) {
                    Log.w("TV", "Curseur : toujours invisible, retour au menu")
                    try { menuFocusRequesters[entreeMenu.retour(currentScreen)]?.requestFocus() } catch (_: Exception) {}
                }
            }
        }
    }

    // Taille de la fenêtre, pour savoir si l'élément qui a le curseur est bien à l'écran
    val vueAndroid = androidx.compose.ui.platform.LocalView.current
    // Retour d'Android (BackHandler), appelé par la racine pour la touche retour de la télécommande (22/11/2026)
    val retourAndroid = androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher

    BackHandler(enabled = true) {
        // Fiche ou recherche ouverte : le curseur passe d'abord sur la racine (invisible), puis la fiche se ferme.
        // Sinon le bouton de la fiche disparaît avec le curseur, Compose le lâche (FocusTargetNode.onDetach), la
        // racine le reprend en différé et le filet ramenerCurseur repasse par le menu : constaté le 22/11/2026 à
        // 18:58, retour sur « L'Odyssée » au lieu de la vignette d'où venait la fiche. Depuis la racine, la règle
        // d'entrée de l'écran (insister, plus bas) remet le curseur sur la vignette ou la ligne de départ.
        if (ficheParDessus()) {
            try { rootFocusRequester.requestFocus() } catch (_: Exception) {}
        }
        // Curseur dans le contenu : le Retour peut d'abord refermer un serveur déplié (07/12/2026, util/RetourServeur)
        val handled = viewModel.handleBack(curseurDansLaListe = focusContenu.actif)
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
                // Retour qui rouvre une fiche (vidéo arrêtée sur l'accueil, lancée depuis une fiche) : la fiche
                // garde le curseur, on n'insiste pas vers le contenu caché dessous (22/11/2026)
                be.sebo.besoplayer.util.PassageCurseur.insister(
                    aLeFocus = { focusContenu.actif || ficheParDessus() },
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
            containerColor = Color(0xFF1A1A1A),
            titleContentColor = Color.White,
            textContentColor = Color.White,
            // Boutons lisibles sous le curseur (08/12/2026) ; le curseur arrive sur « Annuler »
            confirmButton = {
                be.sebo.besoplayer.ui.components.BoutonChoixTv("Quitter", onClick = {
                    showExitConfirmation = false
                    (context as? Activity)?.finish()
                })
            },
            dismissButton = {
                be.sebo.besoplayer.ui.components.BoutonChoixTv("Annuler", onClick = { showExitConfirmation = false }, focusInitial = true)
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
                    val menuAffiche = (isSplitMode || (isMenuVisible && isMenuContentVisible)) && !ficheParDessus()
                    Log.w("TV", "Curseur : racine${if (menuAffiche) ", menu affiché : je le ramène" else ""}")
                    if (menuAffiche) ramenerCurseur()
                }
            }
            .focusRequester(rootFocusRequester)
            .focusable()
            // Toute touche repousse le masquage de la barre de lecture (27/11/2026)
            .onPreviewKeyEvent { event ->
                activiteBarre.derniere = android.os.SystemClock.elapsedRealtime()
                // Carte d'un rappel d'émission affichée (08/12/2026, util/RappelsEmissions) : OK = y aller, Retour =
                // fermer, où que soit le curseur (la carte ne le prend pas : on garde sa place dans les menus). Gardé
                // ici, avant l'élément qui a le curseur ; appui gardé aussi, geste au relâchement. Pas pendant une saisie.
                // Les fenêtres (choix de la chaîne, options) sont d'autres fenêtres Android : leurs touches n'arrivent pas ici.
                val toucheRappel = when (event.key) {
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> be.sebo.besoplayer.util.RappelsEmissions.Touche.OK
                    Key.Back -> be.sebo.besoplayer.util.RappelsEmissions.Touche.RETOUR
                    else -> be.sebo.besoplayer.util.RappelsEmissions.Touche.AUTRE
                }
                val gesteRappel = be.sebo.besoplayer.util.RappelsEmissions.geste(
                    toucheRappel,
                    carteAffichee = rappelAffiche != null,
                    saisie = isImeActive,
                    fenetreOuverte = choixRappel != null
                )
                if (gesteRappel == be.sebo.besoplayer.util.RappelsEmissions.Geste.AUCUN) return@onPreviewKeyEvent false
                if (event.type == KeyEventType.KeyUp && !event.nativeKeyEvent.isCanceled) {
                    Log.w("TV", "Carte de rappel : $gesteRappel")
                    if (gesteRappel == be.sebo.besoplayer.util.RappelsEmissions.Geste.Y_ALLER) viewModel.allerAuRappel()
                    else viewModel.fermerRappel()
                }
                true
            }
            .onKeyEvent { event ->
                // Fenêtre « Langue, sous-titres et image » ouverte (27/11/2026) : Retour la ferme ; flèches et OK restent
                // à la fenêtre. Avant, plein écran, haut et bas y changeaient de chaîne au relâchement.
                if (showTrackSettingsGlobal) {
                    when (event.key) {
                        Key.Back -> {
                            if (event.type == KeyEventType.KeyUp && !event.nativeKeyEvent.isCanceled) fermerOptionsLecture()
                            return@onKeyEvent true
                        }
                        Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight,
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.Menu -> return@onKeyEvent false
                        else -> {}
                    }
                }
                // Touches « audio » et « sous-titres » de la télécommande, si elle en a : ouvrent la fenêtre des
                // langues pendant une vidéo (27/11/2026). Appui gardé aussi, geste au relâchement.
                if ((event.key == Key.MediaAudioTrack || event.key == Key.Captions) && currentChannel != null && !ficheParDessus()) {
                    if (event.type == KeyEventType.KeyUp && !event.nativeKeyEvent.isCanceled) {
                        Log.w("TV", "Touche ${if (event.key == Key.Captions) "sous-titres" else "audio"} : fenêtre des langues")
                        showTrackSettingsGlobal = true
                    }
                    return@onKeyEvent true
                }
                // Fenêtres « épisode suivant » et « passer l'intro » en plein écran : OK les accepte, Retour les masque,
                // que le curseur soit sur elles ou non (24/11/2026, util/FenetresLecture). Avant, resté sur cette
                // racine, le curseur envoyait OK aux menus et la fenêtre ne pouvait pas être choisie. Appui gardé,
                // geste au relâchement, comme les autres touches. Fenêtre qui a le curseur : son clic passe avant.
                val toucheFenetre = when (event.key) {
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> be.sebo.besoplayer.util.FenetresLecture.Touche.OK
                    Key.Back -> be.sebo.besoplayer.util.FenetresLecture.Touche.RETOUR
                    else -> be.sebo.besoplayer.util.FenetresLecture.Touche.AUTRE
                }
                val gesteFenetre = be.sebo.besoplayer.util.FenetresLecture.geste(
                    toucheFenetre,
                    suivantAffiche = showNextEpisodeSuggestion != null,
                    introAffichee = showSkipIntro,
                    menusAffiches = isMenuVisible || isMenuContentVisible || isSplitMode,
                    ficheOuverte = ficheParDessus()
                )
                if (gesteFenetre != be.sebo.besoplayer.util.FenetresLecture.Geste.AUCUN) {
                    if (event.type == KeyEventType.KeyUp && !event.nativeKeyEvent.isCanceled) {
                        Log.w("TV", "Fenêtre de lecture : $gesteFenetre")
                        when (gesteFenetre) {
                            be.sebo.besoplayer.util.FenetresLecture.Geste.EPISODE_SUIVANT -> viewModel.playNext()
                            be.sebo.besoplayer.util.FenetresLecture.Geste.MASQUER_SUIVANT -> viewModel.masquerEpisodeSuivant()
                            be.sebo.besoplayer.util.FenetresLecture.Geste.PASSER_INTRO -> viewModel.skipIntro()
                            be.sebo.besoplayer.util.FenetresLecture.Geste.MASQUER_INTRO -> viewModel.masquerPasserIntro()
                            be.sebo.besoplayer.util.FenetresLecture.Geste.AUCUN -> {}
                        }
                    }
                    return@onKeyEvent true
                }
                // Touche retour : Compose (1.12.1, FocusInteropUtils : Key.Back -> FocusDirection.Exit) s'en sert
                // d'abord pour « sortir » de l'élément qui a le curseur, vers le premier parent sélectionnable, ici
                // cette racine invisible. La touche était alors avalée : sur une fiche, le premier retour perdait le
                // curseur sans fermer la fiche, il en fallait un second (constaté sur la Bravia le 22/11/2026 à
                // 18:46, journal « Curseur : racine »). Dans les listes, il faisait sauter le curseur au menu.
                // On la garde donc ici et on la passe à Android au relâchement : le BackHandler le plus récent
                // (recherche, médias locaux, liste, sinon handleBack) la traite au premier appui, comme sur téléphone.
                if (event.key == Key.Back && retourAndroid != null) {
                    if (event.type == KeyEventType.KeyUp && !event.nativeKeyEvent.isCanceled) {
                        retourAndroid.onBackPressed()
                    }
                    return@onKeyEvent true
                }
                // Touches de lecture de la télécommande : traitées ici une seule fois, au relâchement, et leur APPUI est
                // gardé aussi. Avant, Android passait l'appui au service de lecture (Media3 agit à l'appui) : la touche
                // agissait deux fois, pause puis reprise aussitôt, avance rapide = épisode suivant (sebo1982,
                // 22/11/2026, voir TouchesLecture). La télécommande du téléphone, elle, commande le lecteur directement.
                val toucheLecture = when (event.key) {
                    Key.MediaPlay -> be.sebo.besoplayer.util.TouchesLecture.Touche.LECTURE
                    Key.MediaPause -> be.sebo.besoplayer.util.TouchesLecture.Touche.PAUSE
                    Key.MediaPlayPause -> be.sebo.besoplayer.util.TouchesLecture.Touche.LECTURE_PAUSE
                    Key.MediaStop -> be.sebo.besoplayer.util.TouchesLecture.Touche.STOP
                    Key.MediaPrevious -> be.sebo.besoplayer.util.TouchesLecture.Touche.PRECEDENT
                    Key.MediaRewind -> be.sebo.besoplayer.util.TouchesLecture.Touche.RETOUR_RAPIDE
                    Key.MediaNext -> be.sebo.besoplayer.util.TouchesLecture.Touche.SUIVANT
                    Key.MediaFastForward -> be.sebo.besoplayer.util.TouchesLecture.Touche.AVANCE_RAPIDE
                    else -> null
                }
                if (toucheLecture != null) {
                    val video = currentChannel
                    val fiche = ficheParDessus()
                    if (!be.sebo.besoplayer.util.TouchesLecture.traitee(toucheLecture, video != null, fiche)) {
                        return@onKeyEvent false
                    }
                    // Appui (et répétitions d'une touche tenue) : gardé, pour que le service de lecture ne le rejoue pas
                    if (event.type != KeyEventType.KeyUp) return@onKeyEvent true
                    val geste = be.sebo.besoplayer.util.TouchesLecture.geste(
                        toucheLecture,
                        videoChargee = video != null,
                        navigable = video != null && be.sebo.besoplayer.util.PositionDepart.garderPosition(video),
                        lectureDemandee = exoPlayer.playWhenReady,
                        ficheOuverte = fiche
                    )
                    Log.w("TV", "Touche de lecture : $toucheLecture -> $geste")
                    when (geste) {
                        be.sebo.besoplayer.util.TouchesLecture.Geste.LIRE -> exoPlayer.play()
                        be.sebo.besoplayer.util.TouchesLecture.Geste.METTRE_EN_PAUSE -> exoPlayer.pause()
                        be.sebo.besoplayer.util.TouchesLecture.Geste.ARRETER -> viewModel.stopAndShowMenu()
                        be.sebo.besoplayer.util.TouchesLecture.Geste.SUIVANT -> viewModel.playNext()
                        be.sebo.besoplayer.util.TouchesLecture.Geste.PRECEDENT_OU_DEBUT -> {
                            val maintenant = System.currentTimeMillis()
                            if (maintenant - lastPreviousPressTime < 500) viewModel.playPrevious() else exoPlayer.seekTo(0)
                            lastPreviousPressTime = maintenant
                        }
                        be.sebo.besoplayer.util.TouchesLecture.Geste.AVANCER -> {
                            exoPlayer.seekForward() // 10 s (PlayerModule), sans dépasser la fin
                            if (!isMenuVisible) viewModel.showMenu() // la barre montre la nouvelle position
                        }
                        be.sebo.besoplayer.util.TouchesLecture.Geste.RECULER -> {
                            exoPlayer.seekBack() // 10 s, sans passer sous zéro
                            if (!isMenuVisible) viewModel.showMenu()
                        }
                        be.sebo.besoplayer.util.TouchesLecture.Geste.GARDER,
                        be.sebo.besoplayer.util.TouchesLecture.Geste.RIEN -> {}
                    }
                    return@onKeyEvent true
                }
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
                        // Touches de lecture (lecture, pause, stop, suivant, précédent, avance et retour rapides) :
                        // traitées plus haut, appui compris (TouchesLecture, 22/11/2026)
                        else -> false
                    }
                } else false
            }
    ) {
        // 1. UNIQUE AndroidView / PlayerView réutilisé en permanence pour préserver la SurfaceView et le décodeur matériel TV
        // Écran scindé d'une chaîne en direct : la vidéo reste en plein écran, les menus discrets passent par-dessus
        // (05/12/2026, util/ListeSurVideo). Avant, elle rétrécissait en haut à droite, à côté d'un menu noir plein.
        Box(
            modifier = if (isSplitMode && !videoDerriere) {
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

        // Guide EPG en mode Split sous la vidéo. Vidéo en plein écran derrière les menus discrets (05/12/2026) : le
        // panneau « Programme TV » devient un bandeau en bas de l'image, à droite du menu (émission en cours, puis les
        // deux suivantes), sur un dégradé, au lieu d'un cadre noir qui cachait la moitié droite de la vidéo.
        if (isSplitMode && videoDerriere) {
            val channelEpgPrograms by viewModel.currentChannelEpgPrograms.collectAsStateWithLifecycle()
            ProgrammeDirectDiscret(
                programs = channelEpgPrograms,
                enCours = programmeEnCours?.takeIf { it.first == currentChannel?.id }?.second,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(start = LARGEUR_MENU_SCINDE)
                    .fillMaxWidth()
            )
        } else if (isSplitMode) {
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
        // s'allume donc jamais (sebo1982, 21/11/2026 : « le curseur passe par un menu intermédiaire »).
        // Les déplacements haut et bas DANS le menu ne passent pas par cette règle. Si la demande échoue,
        // l'entrée choisie par Compose garde le curseur. Ordre voulu : règle, puis groupe (elle s'applique au groupe).
        // Fiche ou recherche par-dessus : le menu, caché dessous, refuse le curseur (flèche gauche depuis la fiche,
        // filets de sécurité), 22/11/2026.
        val retourMenu = Modifier
            .focusProperties {
                onEnter = {
                    if (ficheParDessus()) {
                        refuserSousLaFiche("menu")
                    } else {
                        val cible = menuFocusRequesters[entreeMenu.retour(currentScreen)]
                        try { cible?.requestFocus() } catch (_: Exception) {}
                    }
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

        // 2. Interface TV : menu de gauche et écran ouvert, en UN SEUL exemplaire (06/12/2026). Avant, deux branches
        // (écran scindé d'une chaîne en direct, menu normal) avaient chacune leur menu et leur écran : lancer une chaîne
        // depuis la liste détruisait la liste avec le curseur dedans ; il retombait sur la racine, passait par
        // « Chaînes » dans le menu, puis finissait sur la flèche de retour de l'en-tête (filmé sur la Bravia, util/
        // CurseurListe). Maintenant seule la mise en page change : la liste, sa position et le curseur restent.
        if (isSplitMode || (isMenuVisible && isMenuContentVisible)) {
            val scinde = isSplitMode
            Box(
                modifier = if (scinde) {
                    // Écran scindé : menu complet à gauche (500 dp). Vidéo derrière (05/12/2026) : pas de fond noir
                    // opaque, le menu de gauche et l'écran ouvert posent leurs fonds discrets (fondMenuGauche, fondContenu)
                    Modifier
                        .width(LARGEUR_MENU_SCINDE)
                        .fillMaxHeight()
                        .background(if (videoDerriere) Color.Transparent else Color.Black)
                } else {
                    // Menu normal semi-transparent sur tout l'écran (avant : une Surface de la même couleur). Film ou
                    // épisode en pause derrière (05/12/2026) : les mêmes fonds discrets qu'en direct, plus sombres à
                    // droite sous l'aperçu (ListeSurVideo.degradeTele)
                    Modifier
                        .fillMaxSize()
                        .background(if (videoDerriere) Color.Transparent else Color.Black.copy(alpha = 0.8f))
                }
            ) {
                Row(modifier = Modifier.fillMaxSize()) {
                    // Menu de gauche
                    Box(modifier = Modifier
                        .fillMaxHeight()
                        .then(fondMenuGauche)
                        // Règle d'entrée du menu (retour direct sur la bonne entrée), AVANT le blocage : le blocage
                        // placé après le groupe s'applique ainsi toujours aux entrées elles-mêmes, comme avant
                        .then(retourMenu)
                        // Bloque seulement (recherche ou fiche ouverte) : « canFocus = vrai » ici rendait le cadre
                        // de l'écran enfant lui-même sélectionnable, à la place de ses éléments (curseur invisible,
                        // 21/11/2026 : les propriétés d'un parent s'appliquent après celles du focusGroup de l'enfant).
                        // La règle d'entrée du groupe (retourMenu) refuse déjà le curseur sous la fiche (22/11/2026).
                        .focusProperties { if (isGlobalSearchOpen || selectedMediaDetail != null || pageActeur != null) canFocus = false }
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

                    // Écran ouvert
                    Box(modifier = Modifier
                        .fillMaxSize()
                        .then(fondContenu(ecranScinde = scinde))
                        .padding(
                            if (scinde) PaddingValues(start = 0.dp, top = 8.dp, bottom = 8.dp, end = 8.dp)
                            else PaddingValues(16.dp)
                        )
                        // Bloque seulement (recherche ou fiche ouverte) : « canFocus = vrai » ici rendait le cadre
                        // de l'écran enfant lui-même sélectionnable, à la place de ses éléments (curseur invisible,
                        // 21/11/2026 : les propriétés d'un parent s'appliquent après celles du focusGroup de l'enfant).
                        // canFocus = false ne vaut que pour ce cadre : sa règle d'entrée, appliquée après celle de
                        // l'écran (qui choisit sa dernière ligne), refuse aussi ses lignes et cartes (22/11/2026).
                        .focusProperties {
                            if (isGlobalSearchOpen || selectedMediaDetail != null || pageActeur != null) {
                                canFocus = false
                                onEnter = { refuserSousLaFiche("contenu") }
                            }
                        }
                        .then(suiviFocusContenu)
                    ) {
                        TvMenuContent(
                            currentScreen = currentScreen,
                            viewModel = viewModel,
                            contentFocusRequester = contentFocusRequester,
                            // Écran scindé : les écrans ne visaient pas « Accueil » à gauche, comme avant
                            sidebarFocusRequester = if (scinde) null else sidebarFocusRequester,
                            showAddRadioDialog = { showAddRadioDialog = true },
                            filePickerLauncher = filePickerLauncher,
                            radioToEdit = { radioToEdit = it },
                            groupToDelete = { groupToDelete = it },
                            itemWithOptions = { itemWithOptions = it },
                            isSplitMode = scinde,
                            surVideo = videoDerriere,
                            onFenetre = { fenetreEcran = it },
                            etatsDesListes = etatsDesListes
                        )
                    }
                }
            }
        }

        // Film ou épisode gardé en pause sous les menus (RetourEnPause, 22/11/2026) : rappel discret en bas à droite,
        // là où les listes laissent la place. Il ne prend jamais le curseur ; la fiche et la recherche le recouvrent.
        if (menusSurVideoEnPause && isMenuVisible && isMenuContentVisible && !isSplitMode) {
            currentChannel?.let { video ->
                RappelVideoEnPause(
                    titre = be.sebo.besoplayer.util.BarreLecture.sansParenthesesVides(viewModel.getFormattedTitleForItem(video)),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 32.dp, bottom = 24.dp)
                )
            }
        }

        // 3. Interface TV : Contrôles de lecture (Barre basse). Barre discrète (07/12/2026) : collée au bord bas de
        // l'image, son dégradé monte de là ; ses textes et boutons gardent eux-mêmes la marge des télés.
        if (isMenuVisible && !isMenuContentVisible && currentChannel != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .focusProperties {
                        // Bloque seulement, sans rendre sélectionnable le cadre de la barre de lecture (21/11/2026),
                        // et refuse aussi ses boutons sous la fiche (22/11/2026)
                        if (isGlobalSearchOpen || selectedMediaDetail != null || pageActeur != null) {
                            canFocus = false
                            onEnter = { refuserSousLaFiche("barre") }
                        }
                        up = if (showSkipIntro) skipIntroFocusRequester else FocusRequester.Default
                    },
                contentAlignment = Alignment.BottomCenter
            ) {
                TvPlaybackControls(
                    player = exoPlayer,
                    title = currentChannel?.let { viewModel.getFormattedTitleForItem(it) },
                    programme = programmeEnCours?.takeIf { it.first == currentChannel?.id }?.second,
                    viewModel = viewModel,
                    playFocusRequester = playbackFocusRequester,
                    optionsFocusRequester = optionsLectureFocusRequester,
                    // La fenêtre est dessinée par l'écran, par-dessus tout : elle ne disparaît plus avec la barre
                    onOpenOptions = { showTrackSettingsGlobal = true }
                )
            }
        }

        // 4. Overlays (Détails, Parental, Resume, Recherche Globale)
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
                items = detailPlaylist,
                initialIndex = detailCurrentIndex,
                currentDetail = detail,
                playbackProgressMap = playbackProgressMap,
                getUniversalId = { viewModel.getUniversalId(it) },
                isDetailsExpanded = isDetailsExpanded,
                onToggleDetailsExpanded = { viewModel.toggleDetailsExpanded() },
                onItemChange = { viewModel.switchDetailItem(it) },
                showSearchButton = currentScreen == Screen.HOME,
                // Favori sur la fiche, comme sur le téléphone (22/11/2026) : avant, la fiche de la télé n'en avait pas
                isFavorite = favorites.contains(detail.item.id),
                onToggleFavorite = { viewModel.toggleFavorite(detail.item) },
                onSearch = { item -> viewModel.searchForItem(item) },
                onPlay = { episodeOrMovie ->
                    // La vidéo en pause sous les menus reprend là où elle était, sans rouvrir le flux (22/11/2026)
                    if (!viewModel.reprendreVideoEnPause(episodeOrMovie)) {
                        viewModel.dismissMediaDetail(forPlayback = true)
                        viewModel.playMediaDirectly(episodeOrMovie)
                    }
                },
                onPlayExternal = { item -> viewModel.dismissMediaDetail(forPlayback = true); viewModel.playWithExternalPlayer(item) },
                onDownload = { item -> viewModel.downloadItem(item) },
                onMarquerVu = { titres, vu, libelle, nomSerie -> viewModel.marquerVu(titres, vu, libelle, nomSerie) },
                onClose = { viewModel.dismissMediaDetail(forPlayback = false) }
            )
        }

        // Page d'un acteur ou d'un réalisateur (10/12/2026, util/RechercheActeur), par-dessus la recherche et la fiche
        pageActeur?.takeIf { acteurVisible }?.let { page ->
            be.sebo.besoplayer.ui.components.PageActeurOverlay(
                page = page,
                estTele = true,
                retourVers = retourActeur,
                onFermer = { viewModel.fermerPageActeur() },
                onTitre = { choisi, rangee -> viewModel.ouvrirTitreActeur(choisi.item, rangee.map { it.item }) },
                onAbsente = { oeuvre, rangee -> viewModel.ouvrirAbsenteActeur(oeuvre, rangee) }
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
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f),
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
                                        text = be.sebo.besoplayer.util.BarreLecture.sansParenthesesVides(
                                            viewModel.getFormattedTitleForItem(showNextEpisodeSuggestion!!)
                                        ),
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 16.sp
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Icon(Icons.Default.SkipNext, null, tint = Color.White)
                                }
                                // Mode d'emploi, seulement quand OK et Retour agissent sur la fenêtre (plein écran,
                                // sans la barre de lecture : util/FenetresLecture, 24/11/2026)
                                if (!isMenuVisible && !isSplitMode) {
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        "OK : regarder   ·   Retour : masquer",
                                        color = Color.White.copy(alpha = 0.9f),
                                        fontWeight = FontWeight.Medium,
                                        fontSize = 12.sp
                                    )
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
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(3.dp, Color.White),
                            tonalElevation = 8.dp
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                                horizontalAlignment = Alignment.End
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.KeyboardArrowUp, null, tint = Color.White)
                                    Spacer(Modifier.width(8.dp))
                                    Icon(Icons.Default.FastForward, null, tint = Color.White)
                                    Spacer(Modifier.width(12.dp))
                                    Text("PASSER L'INTRO", color = Color.White, fontWeight = FontWeight.Black)
                                }
                                // Même mode d'emploi que « épisode suivant » (24/11/2026)
                                if (!isMenuVisible && !isSplitMode) {
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        "OK : passer   ·   Retour : masquer",
                                        color = Color.White.copy(alpha = 0.9f),
                                        fontWeight = FontWeight.Medium,
                                        fontSize = 12.sp
                                    )
                                }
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

            // Boutons de choix de la télé (sebo1982 07/12/2026 22:29 : « la couleur du bouton de choix est difficile à
            // reconnaître à cause de sa lumière ») : celui qui a le curseur est plein blanc, texte noir, sans lueur ;
            // le curseur arrive sur « Reprendre ». Titre affiché sans parenthèses vides.
            AlertDialog(
                onDismissRequest = { viewModel.cancelResume() },
                title = { Text("Reprendre la lecture") },
                text = { Text("Voulez-vous reprendre \"${be.sebo.besoplayer.util.BarreLecture.sansParenthesesVides(item.title)}\" là où vous vous étiez arrêté ? ($timeStr)") },
                containerColor = Color(0xFF1A1A1A),
                titleContentColor = Color.White,
                textContentColor = Color.White,
                confirmButton = {
                    be.sebo.besoplayer.ui.components.BoutonChoixTv(
                        texte = "Reprendre",
                        onClick = { viewModel.confirmResume() },
                        focusInitial = true
                    )
                },
                dismissButton = {
                    be.sebo.besoplayer.ui.components.BoutonChoixTv(
                        texte = "Recommencer",
                        onClick = { viewModel.cancelResume() }
                    )
                }
            )
        }

        if (showTrackSettingsGlobal) {
            be.sebo.besoplayer.ui.components.TvTrackSelectionDialog(
                player = exoPlayer,
                viewModel = viewModel,
                onDismiss = { fermerOptionsLecture() }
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
                // Ouverte par un appui long sur OK : ni le relâchement ni la touche maintenue n'activent un bouton
                modifier = be.sebo.besoplayer.ui.components.rememberGardeAppuiLong(),
                onDismissRequest = { itemWithOptions = null },
                title = { Text("Options") },
                containerColor = Color(0xFF1A1A1A),
                titleContentColor = Color.White,
                textContentColor = Color.White,
                text = {
                    // Lignes lisibles sous le curseur : fond blanc, texte et icône noirs (08/12/2026, OptionMenu) ;
                    // le curseur arrive sur la première ligne
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        val estFavori = favorites.contains(item.id)
                        be.sebo.besoplayer.ui.components.OptionMenu(
                            texte = if (estFavori) "Retirer des favoris" else "Ajouter aux favoris",
                            icone = if (estFavori) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                            onClick = { viewModel.toggleFavorite(item); itemWithOptions = null },
                            focusInitial = true
                        )
                        // Un film sur l'accueil, avec son affiche et sa bulle (sebo1982, 07/12/2026) ; une radio aussi,
                        // avec son logo (07/12/2026 23:46)
                        if (viewModel.isMovieItem(item) || be.sebo.besoplayer.util.FichesDossiers.estRadio(item)) {
                            val epingles by viewModel.pinnedHomeFolders.collectAsStateWithLifecycle()
                            val dejaEpingle = epingles.any { it.element != null && it.id == item.id }
                            be.sebo.besoplayer.ui.components.OptionMenu(
                                texte = if (dejaEpingle) "Retirer de l'écran d'accueil" else "Ajouter à l'écran d'accueil",
                                icone = Icons.Default.Home,
                                onClick = { viewModel.basculerFilmAccueil(item); itemWithOptions = null }
                            )
                        }
                        if (etatVu?.proposerVu == true) be.sebo.besoplayer.ui.components.OptionMenu(
                            texte = "Marquer ${nomVu}comme vu$accordVu",
                            icone = Icons.Default.CheckCircle,
                            onClick = {
                                if (porteeVu == be.sebo.besoplayer.util.MarquageVu.Portee.TITRE) viewModel.marquerVu(listOf(item), true) else viewModel.marquerSerieVue(item, true)
                                itemWithOptions = null
                            }
                        )
                        if (etatVu?.proposerNonVu == true) be.sebo.besoplayer.ui.components.OptionMenu(
                            texte = "Marquer ${nomVu}comme non vu$accordVu",
                            icone = Icons.Default.Replay,
                            onClick = {
                                if (porteeVu == be.sebo.besoplayer.util.MarquageVu.Portee.TITRE) viewModel.marquerVu(listOf(item), false) else viewModel.marquerSerieVue(item, false)
                                itemWithOptions = null
                            }
                        )
                        be.sebo.besoplayer.ui.components.OptionMenu(
                            texte = "Lire avec VLC",
                            icone = Icons.Default.PlayArrow,
                            onClick = { viewModel.playWithExternalPlayer(item); itemWithOptions = null }
                        )
                        if (inHistory) be.sebo.besoplayer.ui.components.OptionMenu(
                            texte = "Supprimer l'historique",
                            icone = Icons.Default.History,
                            onClick = { viewModel.removeFromHistory(item); itemWithOptions = null }
                        )
                        if (viewModel.isMovieItem(item) || viewModel.isSeriesItem(item)) be.sebo.besoplayer.ui.components.OptionMenu(
                            texte = "Télécharger",
                            icone = Icons.Default.Download,
                            onClick = { viewModel.downloadItem(item); itemWithOptions = null }
                        )
                    }
                },
                confirmButton = { be.sebo.besoplayer.ui.components.BoutonFenetre("Fermer", onClick = { itemWithOptions = null }) }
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
                // Boutons lisibles sous le curseur (08/12/2026) ; le curseur arrive sur « Annuler »
                confirmButton = {
                    be.sebo.besoplayer.ui.components.BoutonChoixTv("Tout supprimer", onClick = {
                        viewModel.deleteRadioGroup(groupName)
                        groupToDelete = null
                    })
                },
                dismissButton = {
                    be.sebo.besoplayer.ui.components.BoutonChoixTv("Annuler", onClick = { groupToDelete = null }, focusInitial = true)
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
                        } else if (currentStatus != null && !be.sebo.besoplayer.util.MessagesEcrans.estEnCours(currentStatus)) {
                            // Message final sans ✅ ni ❌ (« Intro passée », « Mise à jour reportée à demain »…) : un « i »,
                            // plus le cercle qui laissait croire qu'un travail tournait encore (16/12/2026)
                            androidx.compose.material3.Icon(Icons.Default.Info, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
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

        // Carte d'un rappel d'émission (08/12/2026, util/RappelsEmissions) : au-dessus de tout, même en plein écran, un
        // peu plus haut que les messages pour ne pas les cacher. OK et Retour lui sont donnés par la racine (plus haut).
        rappelAffiche?.let { rappel ->
            Box(
                modifier = Modifier.fillMaxSize().padding(end = 32.dp, bottom = 100.dp).zIndex(10_000f),
                contentAlignment = Alignment.BottomEnd
            ) {
                be.sebo.besoplayer.ui.components.CarteRappel(
                    rappel = rappel,
                    tele = true,
                    onAller = { viewModel.allerAuRappel() },
                    onFermer = { viewModel.fermerRappel() }
                )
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


@androidx.media3.common.util.UnstableApi
@Composable
fun TvNavigationRail(
    viewModel: PlayerViewModel,
    sidebarFocusRequester: FocusRequester,
    contentFocusRequester: FocusRequester,
    menuFocusRequesters: Map<Screen, FocusRequester>,
    focusContenu: be.sebo.besoplayer.util.EtatFocus,
    // Entrée du menu qui a le curseur (null si aucune) : on cesse d'insister si la personne bouge dans le menu.
    // Tenue par MainPlayerScreenTv, dont la règle d'entrée du menu ramène le curseur sur la dernière entrée.
    entreeFocalisee: be.sebo.besoplayer.util.EntreeFocalisee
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
            val fini = be.sebo.besoplayer.util.PassageCurseur.insister(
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
    sidebarFocusRequester: FocusRequester? = null,
    // Une vidéo est derrière les menus : la liste, l'Accueil et le Guide prennent leur allure discrète (05/12/2026)
    surVideo: Boolean = false,
    // Une fenêtre de la liste, de l'Accueil ou du Guide est ouverte : les menus ne s'effacent pas dessous
    onFenetre: (Boolean) -> Unit = {},
    // Mémoire des listes pendant le plein écran (MainPlayerScreenTv, 06/12/2026 22:47) ; absente : comme avant
    etatsDesListes: androidx.compose.runtime.saveable.SaveableStateHolder? = null
) {
    val upcomingEpg by viewModel.upcomingEpg.collectAsStateWithLifecycle()
    val isInsideFolder by viewModel.isInsideFolder.collectAsStateWithLifecycle()

    when (currentScreen) {
        Screen.HOME -> HomeDashboard(
            viewModel = viewModel,
            onClose = { viewModel.hideMenu() },
            // Appui long sur une vignette de l'accueil : le menu d'options, comme sur le téléphone (01/12/2026)
            onItemLongClick = { item, inHistory -> itemWithOptions(item to inHistory) },
            sidebarFocusRequester = sidebarFocusRequester,
            onFenetre = onFenetre,
            surVideo = surVideo,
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

            // La liste retrouve sa position au retour d'une vidéo en plein écran (etatsDesListes, 06/12/2026 22:47)
            val liste: @Composable () -> Unit = {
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
                onPinFolder = { title, id, group, element -> viewModel.pinFolderToHome(title, id, currentScreen.name, group, currentAccount?.id, element) },
                isSplitMode = isSplitMode,
                sidebarFocusRequester = sidebarFocusRequester,
                surVideo = surVideo,
                onFenetre = onFenetre,
                onClose = { viewModel.hideMenu() },
                modifier = Modifier.focusRequester(contentFocusRequester)
            )
            }
            if (etatsDesListes != null) etatsDesListes.SaveableStateProvider(currentScreen.name) { liste() } else liste()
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
                surVideo = surVideo,
                onFenetre = onFenetre,
                modifier = Modifier.focusRequester(contentFocusRequester)
            )
        }
    }
}

/** Largeur du menu de gauche et de son écran, chaîne en direct (écran scindé). */
private val LARGEUR_MENU_SCINDE = 500.dp

/**
 * Programme de la chaîne en direct, en bas de l'image, à droite des menus discrets (sebo1982, 05/12/2026 18:21) :
 * l'émission en cours (la même que la barre de lecture : [enCours], guide ou serveur Enigma), ses heures et son
 * avancement, puis l'émission suivante. Sur un dégradé qui monte du bas, sans cadre : il remplace le panneau
 * « Programme TV » de l'écran scindé, noir, qui cachait la moitié droite de la vidéo. Il ne prend jamais le curseur.
 * Rien si aucune émission n'est connue.
 */
@Composable
fun ProgrammeDirectDiscret(
    programs: List<be.sebo.besoplayer.data.model.EpgProgram>,
    enCours: be.sebo.besoplayer.data.model.EpgProgram?,
    modifier: Modifier = Modifier
) {
    var maintenant by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            maintenant = System.currentTimeMillis()
        }
    }
    val emission = remember(programs, enCours, maintenant) {
        enCours?.takeIf { it.endTime > maintenant }
            ?: programs.firstOrNull { it.startTime <= maintenant && it.endTime > maintenant }
    }
    val suivante = remember(programs, emission, maintenant) {
        val apres = emission?.endTime ?: maintenant
        programs.filter { it.startTime >= apres && it.title.isNotBlank() }.minByOrNull { it.startTime }
    }
    if (emission == null && suivante == null) return

    // Ombre sous les textes : lisibles même sur une image claire, comme la barre du téléphone
    val ombre = androidx.compose.ui.graphics.Shadow(
        color = Color.Black.copy(alpha = 0.9f),
        offset = androidx.compose.ui.geometry.Offset(0f, 2f),
        blurRadius = 6f
    )
    Box(
        modifier = modifier
            .background(
                androidx.compose.ui.graphics.Brush.verticalGradient(
                    0f to Color.Transparent,
                    0.4f to Color.Black.copy(alpha = 0.5f),
                    1f to Color.Black.copy(alpha = 0.8f)
                )
            )
            .padding(start = 32.dp, end = 48.dp, top = 40.dp, bottom = 24.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            emission?.let { e ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(color = MaterialTheme.colorScheme.primary, shape = RoundedCornerShape(4.dp)) {
                        Text(
                            text = "EN DIRECT",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                            color = Color.Black,
                            fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = e.title.trim(),
                        style = MaterialTheme.typography.titleMedium.copy(shadow = ombre),
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = be.sebo.besoplayer.util.ProgrammeEnCours.heure(e.startTime),
                        style = MaterialTheme.typography.labelMedium.copy(shadow = ombre),
                        color = Color.White
                    )
                    LinearProgressIndicator(
                        progress = { be.sebo.besoplayer.util.ProgrammeEnCours.avancement(e, maintenant) },
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 12.dp)
                            .height(3.dp),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = Color.White.copy(alpha = 0.25f),
                        gapSize = 0.dp,
                        drawStopIndicator = {}
                    )
                    Text(
                        text = be.sebo.besoplayer.util.ProgrammeEnCours.heure(e.endTime),
                        style = MaterialTheme.typography.labelMedium.copy(shadow = ombre),
                        color = Color.White
                    )
                }
            }
            suivante?.let { s ->
                Text(
                    text = "Ensuite · ${be.sebo.besoplayer.util.ProgrammeEnCours.heure(s.startTime)} · ${s.title.trim()}",
                    style = MaterialTheme.typography.bodySmall.copy(shadow = ombre),
                    color = Color.White.copy(alpha = 0.85f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun SplitEpgPanel(
    programs: List<be.sebo.besoplayer.data.model.EpgProgram>,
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

/**
 * Rappel de la vidéo gardée en pause sous les menus (RetourEnPause, 22/11/2026). Simple affichage : il ne prend
 * jamais le curseur. La touche lecture la reprend en plein écran ; le retour, à la racine d'un écran, y ramène.
 */
@Composable
private fun RappelVideoEnPause(titre: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.widthIn(max = 560.dp),
        color = Color(0xFF1A1A1A).copy(alpha = 0.92f),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.7f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.Pause,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(32.dp)
            )
            Spacer(Modifier.width(14.dp))
            Column {
                Text(
                    text = titre,
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "En pause · Lecture ▶ pour reprendre, ou Retour",
                    color = Color.White.copy(alpha = 0.75f),
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
