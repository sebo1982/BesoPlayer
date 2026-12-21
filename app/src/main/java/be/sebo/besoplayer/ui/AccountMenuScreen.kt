@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package be.sebo.besoplayer.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import be.sebo.besoplayer.util.AdresseEnigma
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.media3.common.util.UnstableApi
import be.sebo.besoplayer.data.model.M3UAccount
import be.sebo.besoplayer.ui.components.*
import be.sebo.besoplayer.util.DeviceUtils
import be.sebo.besoplayer.viewmodel.AccountViewModel
import be.sebo.besoplayer.viewmodel.AccountUiState
import be.sebo.besoplayer.viewmodel.StepStatus
import be.sebo.besoplayer.viewmodel.ValidationStep
import be.sebo.besoplayer.viewmodel.PlayerViewModel

@Composable
fun AccountMenuActions(
    onShowAddM3u: () -> Unit,
    onShowAddLocalM3u: () -> Unit,
    onShowAddXtream: () -> Unit,
    onShowAddEnigma: () -> Unit,
    onShowAddStalker: () -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        ScaledIconButton(
            onClick = { expanded = true }
        ) {
            Icon(Icons.Default.Add, "Ajouter un compte", tint = Color.White)
        }

        // Lignes du menu : blanches à texte noir sous le curseur de la télé (ElementMenuDeroulant, 08/12/2026)
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.background(MaterialTheme.colorScheme.surface)
        ) {
            ElementMenuDeroulant("Compte M3U (URL)", Icons.Default.Link) { onShowAddM3u(); expanded = false }
            ElementMenuDeroulant("Fichier M3U Local", Icons.Default.FileOpen) { onShowAddLocalM3u(); expanded = false }
            ElementMenuDeroulant("Compte Xtream", Icons.Default.Dns) { onShowAddXtream(); expanded = false }
            // Enigma : seul le serveur du fournisseur est proposé (sebo1982, 22/11/2026 : « tu peux enlever
            // enigma décodeur »). Un décodeur déjà enregistré garde sa fenêtre de modification (EditEnigmaDialog).
            ElementMenuDeroulant("Serveur Enigma (fournisseur)", Icons.Default.Cloud) { onShowAddEnigma(); expanded = false }
            ElementMenuDeroulant("Compte Stalker", Icons.Default.Tv) { onShowAddStalker(); expanded = false }
        }
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@UnstableApi
@Composable
fun AccountMenuScreen(
    modifier: Modifier = Modifier,
    sidebarFocusRequester: FocusRequester? = null,
    onDismiss: () -> Unit = {},
    viewModel: AccountViewModel = hiltViewModel(),
    playerViewModel: PlayerViewModel = hiltViewModel()
) {
    // null tant que les comptes ne sont pas lus (21/11/2026) : à l'ouverture par OK, la liste vide du départ envoyait
    // le curseur sur « + » une demi-seconde avant la liste. Pendant la lecture, l'entrée attend sur le menu (Cancel).
    val comptesLus by viewModel.allAccounts.collectAsState(initial = null)
    val accounts = comptesLus ?: emptyList()
    // Listes refusées 2 fois de suite par compte (util/EchecsListes, 07/12/2026)
    val listesEnErreur by playerViewModel.listesEnErreur.collectAsState()

    var showAddM3u by remember { mutableStateOf(false) }
    var showAddLocalM3u by remember { mutableStateOf(false) }
    var showAddXtream by remember { mutableStateOf(false) }
    var showAddEnigma by remember { mutableStateOf(false) }
    var showAddStalker by remember { mutableStateOf(false) }
    var accountToDelete by remember { mutableStateOf<M3UAccount?>(null) }
    var accountToEdit by remember { mutableStateOf<M3UAccount?>(null) }
    var accountForBouquets by remember { mutableStateOf<M3UAccount?>(null) }

    val addFocusRequester = remember { FocusRequester() }
    val listFocusRequester = remember { FocusRequester() }

    // Demander le focus à l'ouverture de l'écran
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(200) // Petit délai pour laisser la transition se faire
        // Attendre que les comptes soient lus (comptesLus est relu à chaque fois : c'est un état)
        val lus = androidx.compose.runtime.snapshotFlow { comptesLus }.first { it != null } ?: emptyList()
        try {
            if (lus.isEmpty()) {
                addFocusRequester.requestFocus()
            } else {
                listFocusRequester.requestFocus()
            }
        } catch (_: Exception) {}
    }

    // Entrée dans les comptes (21/11/2026, sebo1982 : « il repasse toujours par le premier item avant de se rendre
    // sur le dernier ») : retour DIRECT sur le dernier bouton où était le curseur, sinon sur la liste (ou sur « + »
    // sans compte). Outil officiel focusRestorer, sur le groupe de l'écran (AVANT focusGroup) et sur la liste :
    // chacun retient son enfant qui avait le curseur, et le redemande sans attendre à l'entrée. Remplace la demande
    // lancée juste après l'entrée, qui laissait d'abord s'allumer un autre élément.
    Column(
        modifier = modifier
            .fillMaxSize()
            .focusRestorer(
                when {
                    comptesLus == null -> FocusRequester.Cancel
                    accounts.isEmpty() -> addFocusRequester
                    else -> listFocusRequester
                }
            )
            .focusGroup()
            .focusProperties {
                left = sidebarFocusRequester ?: FocusRequester.Default
            }
            .background(Color.Black.copy(0.9f))
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp), 
            horizontalArrangement = Arrangement.SpaceBetween, 
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Gestion des comptes", style = MaterialTheme.typography.headlineMedium, color = Color.White)
            
            // On applique le focusRequester sur un composant focusable (ici l'IconButton via AccountMenuActions)
            AccountMenuActions(
                onShowAddM3u = { showAddM3u = true }, 
                onShowAddLocalM3u = { showAddLocalM3u = true },
                onShowAddXtream = { showAddXtream = true }, 
                onShowAddEnigma = { showAddEnigma = true },
                onShowAddStalker = { showAddStalker = true },
                modifier = Modifier
                    .focusRequester(addFocusRequester)
                    .focusProperties { down = listFocusRequester }
                    .background(Color.White.copy(0.05f), shape = RoundedCornerShape(50)) // Visibilité du focus
            )
        }

        if (accounts.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Aucun compte configuré. Cliquez sur le + pour en ajouter un.", color = Color.Gray)
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp)
                    .focusRequester(listFocusRequester)
                    // focusRestorer : la liste retient son dernier bouton (voir l'entrée de l'écran ci-dessus)
                    .focusRestorer()
                    .focusProperties { up = addFocusRequester },
                contentPadding = PaddingValues(bottom = 32.dp)
            ) {
                items(accounts) { account ->
                    AccountItem(
                        account = account, 
                        onToggleActive = { active -> viewModel.toggleAccountActivation(account, active) },
                        onRefresh = { playerViewModel.refreshAccount(account) },
                        onEdit = { accountToEdit = account },
                        onDelete = { accountToDelete = account },
                        onManageBouquets = { accountForBouquets = account },
                        erreur = listesEnErreur[account.id]
                    )
                }
            }
        }
    }

    // Dialogs d'ajout
    if (showAddM3u) AddM3uDialog(viewModel) { showAddM3u = false }
    if (showAddLocalM3u) AddLocalM3uDialog(viewModel) { showAddLocalM3u = false }
    if (showAddXtream) AddXtreamDialog(viewModel) { showAddXtream = false }
    if (showAddEnigma) AddEnigmaApiDialog(viewModel) { showAddEnigma = false }
    if (showAddStalker) AddStalkerDialog(viewModel) { showAddStalker = false }
    
    accountToEdit?.let { account ->
        EditAccountDialog(account, viewModel) { accountToEdit = null }
    }
    
    accountToDelete?.let { account ->
        AlertDialog(
            onDismissRequest = { accountToDelete = null },
            title = { Text("Supprimer le compte") },
            text = { Text("Voulez-vous vraiment supprimer le compte '${account.name}' ?") },
            containerColor = Color(0xFF1A1A1A),
            titleContentColor = Color.White,
            textContentColor = Color.White,
            confirmButton = {
                ScaledButton(onClick = { viewModel.deleteAccount(account); accountToDelete = null }) {
                    Text("Supprimer")
                }
            },
            dismissButton = {
                ScaledTextButton(onClick = { accountToDelete = null }) { Text("Annuler") }
            }
        )
    }

    accountForBouquets?.let { account ->
        BouquetManagementDialog(
            account = account,
            viewModel = viewModel,
            onDismiss = { accountForBouquets = null }
        )
    }
}

@Composable
fun BouquetManagementDialog(
    account: M3UAccount,
    viewModel: AccountViewModel,
    onDismiss: () -> Unit
) {
    var liveGroups by remember { mutableStateOf<List<String>>(emptyList()) }
    var vodGroups by remember { mutableStateOf<List<String>>(emptyList()) }
    var seriesGroups by remember { mutableStateOf<List<String>>(emptyList()) }
    var hiddenGroups by remember { mutableStateOf(viewModel.getHiddenGroups(account)) }
    var selectedTab by remember { mutableIntStateOf(0) }
    var searchQuery by remember { mutableStateOf("") }
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val estTele = remember { DeviceUtils.isTv(context) }

    LaunchedEffect(account) {
        viewModel.fetchCategorizedGroupsForAccount(account) { live, vod, series ->
            liveGroups = live
            vodGroups = vod
            seriesGroups = series
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { 
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.List, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(12.dp))
                Text("Bouquets : ${account.name}")
            }
        },
        containerColor = Color(0xFF1A1A1A),
        titleContentColor = Color.White,
        textContentColor = Color.White,
        text = {
            Column(modifier = Modifier.fillMaxWidth().heightIn(max = 550.dp)) {
                if (uiState is AccountUiState.Loading) {
                    Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                } else {
                    if (estTele) {
                        // Télé : le champ commun (blanc sous le curseur), et le téléphone appairé peut y taper
                        TvTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            label = "Rechercher un bouquet",
                            modifier = Modifier.padding(bottom = 8.dp),
                            trailingIcon = if (searchQuery.isNotEmpty()) {
                                { ScaledIconButton(onClick = { searchQuery = "" }) { Icon(Icons.Default.Close, "Effacer") } }
                            } else null
                        )
                    } else {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                            placeholder = { Text("Rechercher un bouquet...") },
                            leadingIcon = { Icon(Icons.Default.Search, null) },
                            trailingIcon = if (searchQuery.isNotEmpty()) {
                                { IconButton(onClick = { searchQuery = "" }) { Icon(Icons.Default.Close, null) } }
                            } else null,
                            singleLine = true
                        )
                    }

                    TabRow(
                        selectedTabIndex = selectedTab,
                        containerColor = Color.Transparent,
                        contentColor = MaterialTheme.colorScheme.primary,
                        divider = {}
                    ) {
                        OngletCurseur("TV (${liveGroups.size})", selectedTab == 0) { selectedTab = 0; searchQuery = "" }
                        OngletCurseur("Films (${vodGroups.size})", selectedTab == 1) { selectedTab = 1; searchQuery = "" }
                        OngletCurseur("Séries (${seriesGroups.size})", selectedTab == 2) { selectedTab = 2; searchQuery = "" }
                    }

                    val fullList = when(selectedTab) {
                        0 -> liveGroups
                        1 -> vodGroups
                        else -> seriesGroups
                    }
                    
                    val filteredList = if (searchQuery.isBlank()) fullList 
                                       else fullList.filter { it.contains(searchQuery, ignoreCase = true) }

                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // ScaledTextButton : blanc à texte noir sous le curseur de la télé (avant : voile à peine visible)
                        ScaledTextButton(
                            onClick = {
                                val newHidden = hiddenGroups - filteredList.toSet()
                                hiddenGroups = newHidden
                                viewModel.updateHiddenGroups(account, newHidden)
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Tout cocher")
                        }
                        ScaledTextButton(
                            onClick = {
                                val newHidden = hiddenGroups + filteredList.toSet()
                                hiddenGroups = newHidden
                                viewModel.updateHiddenGroups(account, newHidden)
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Tout décocher")
                        }
                    }

                    LazyColumn(modifier = Modifier.weight(1f)) {
                        items(filteredList) { group ->
                            val isHidden = hiddenGroups.contains(group)
                            LigneCase(
                                coche = !isHidden,
                                onBascule = { coche ->
                                    val newHidden = if (!coche) hiddenGroups + group else hiddenGroups - group
                                    hiddenGroups = newHidden
                                    viewModel.updateHiddenGroups(account, newHidden)
                                },
                                texte = group,
                                couleurTexte = if (isHidden) Color.Gray else Color.White,
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            ScaledButton(onClick = onDismiss) { Text("Terminer") }
        }
    )
}

/**
 * Onglet d'une fenêtre (TV / Films / Séries des bouquets). Sous le curseur de la télé : fond blanc, texte noir (avant :
 * un voile clair à peine visible). Sans curseur, l'onglet Material d'avant, avec ses couleurs.
 */
@Composable
private fun OngletCurseur(texte: String, selectionne: Boolean, onClick: () -> Unit) {
    var choisi by remember { mutableStateOf(false) }
    Tab(
        selected = selectionne,
        onClick = onClick,
        modifier = Modifier
            .onFocusChanged { choisi = it.isFocused }
            .fondCurseur(choisi, RoundedCornerShape(12.dp))
    ) {
        Text(
            text = texte,
            color = if (choisi) CurseurTv.texte else Color.Unspecified,
            fontWeight = if (choisi) FontWeight.Bold else null,
            modifier = Modifier.padding(8.dp)
        )
    }
}

/**
 * Ligne avec une case à cocher (bouquets, transcodage Enigma).
 * Télé : un seul arrêt du curseur, la ligne ; elle devient blanche, texte et case noirs, et OK bascule la case. Avant,
 * la ligne et la case prenaient chacune le curseur, sans que rien ne se voie sur la ligne.
 * Téléphone : la ligne et la case restent cliquables, avec leur apparence d'avant.
 */
@Composable
private fun LigneCase(
    coche: Boolean,
    onBascule: (Boolean) -> Unit,
    texte: String,
    couleurTexte: Color,
    style: androidx.compose.ui.text.TextStyle,
    modifier: Modifier = Modifier,
    margeVerticale: androidx.compose.ui.unit.Dp = 4.dp,
    margeTexte: androidx.compose.ui.unit.Dp = 8.dp
) {
    val context = LocalContext.current
    val estTele = remember { DeviceUtils.isTv(context) }
    var choisi by remember { mutableStateOf(false) }
    val blanc = estTele && choisi
    Row(
        modifier = modifier
            .onFocusChanged { choisi = it.isFocused }
            .fondCurseur(blanc, RoundedCornerShape(8.dp))
            .clickable { onBascule(!coche) }
            .padding(vertical = margeVerticale)
            .padding(end = if (estTele) 12.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(
            checked = coche,
            onCheckedChange = if (estTele) null else onBascule,
            colors = if (blanc) couleursCaseCurseur() else CheckboxDefaults.colors()
        )
        Text(
            text = texte,
            color = if (blanc) CurseurTv.texte else couleurTexte,
            fontWeight = if (blanc) FontWeight.Bold else null,
            modifier = Modifier.padding(start = margeTexte),
            style = style
        )
    }
}

/**
 * Ligne « ▶ Options box MAG (facultatif) » qui déplie les champs avancés. Sous le curseur de la télé : fond blanc,
 * texte noir (avant : rien ne changeait, on ne savait pas que le curseur y était).
 */
@Composable
private fun LigneDepliable(texte: String, onClick: () -> Unit) {
    val context = LocalContext.current
    val estTele = remember { DeviceUtils.isTv(context) }
    var choisi by remember { mutableStateOf(false) }
    val blanc = estTele && choisi
    Text(
        text = texte,
        color = if (blanc) CurseurTv.texte else Color(0xFF80CBC4),
        fontWeight = if (blanc) FontWeight.Bold else null,
        modifier = Modifier
            .onFocusChanged { choisi = it.isFocused }
            .fondCurseur(blanc, RoundedCornerShape(8.dp))
            .clickable { onClick() }
            .padding(vertical = 4.dp)
            .padding(horizontal = if (estTele) 8.dp else 0.dp)
    )
}

/** Texte de la ligne qui déplie les options de la box d'un compte Stalker (21/12/2026 : dit ce qu'on y trouve). */
private fun texteOptionsBox(deplie: Boolean): String =
    (if (deplie) "▼ " else "▶ ") + "Box MAG : modèle, connexion, agent (facultatif)"

/**
 * Ligne de choix « Titre : valeur ▾ » qui ouvre un menu déroulant (21/12/2026 : modèle de box, connexion d'un compte
 * Stalker). Sous le curseur de la télé : fond blanc, texte noir, comme LigneDepliable ; dans le menu, le choix actuel
 * est marqué et prend le curseur de la télé à l'ouverture. Téléphone : la ligne se touche, le menu s'ouvre dessous.
 */
@Composable
private fun LigneChoix(titre: String, valeur: String, choix: List<String>, actuel: Int, onChoix: (Int) -> Unit) {
    val context = LocalContext.current
    val estTele = remember { DeviceUtils.isTv(context) }
    var choisi by remember { mutableStateOf(false) }
    var ouvert by remember { mutableStateOf(false) }
    val blanc = estTele && choisi
    Box {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { choisi = it.isFocused }
                .fondCurseur(blanc, RoundedCornerShape(8.dp))
                .clickable { ouvert = true }
                .padding(vertical = 8.dp)
                .padding(horizontal = if (estTele) 8.dp else 0.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "$titre : ",
                color = if (blanc) CurseurTv.texte else Color.Gray,
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                text = valeur,
                color = if (blanc) CurseurTv.texte else Color.White,
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f)
            )
            Icon(Icons.Default.ArrowDropDown, contentDescription = null, tint = if (blanc) CurseurTv.texte else Color.White)
        }
        DropdownMenu(
            expanded = ouvert,
            onDismissRequest = { ouvert = false },
            modifier = Modifier.background(MaterialTheme.colorScheme.surface)
        ) {
            choix.forEachIndexed { i, texte ->
                ElementChoix(texte = texte, coche = i == actuel, focusInitial = estTele && i == actuel) {
                    ouvert = false
                    onChoix(i)
                }
            }
        }
    }
}

/** Une ligne du menu de LigneChoix : rond plein pour le choix actuel ; sous le curseur de la télé, fond blanc. */
@Composable
private fun ElementChoix(texte: String, coche: Boolean, focusInitial: Boolean, onClick: () -> Unit) {
    var choisi by remember { mutableStateOf(false) }
    val demande = remember { FocusRequester() }
    DropdownMenuItem(
        text = {
            Text(
                text = texte,
                color = if (choisi) CurseurTv.texte else Color.Unspecified,
                fontWeight = if (choisi || coche) FontWeight.Bold else null
            )
        },
        onClick = onClick,
        leadingIcon = {
            Icon(
                if (coche) Icons.Default.RadioButtonChecked else Icons.Default.RadioButtonUnchecked,
                contentDescription = null,
                tint = if (choisi) CurseurTv.texte else LocalContentColor.current
            )
        },
        modifier = Modifier
            .focusRequester(demande)
            .onFocusChanged { choisi = it.isFocused }
            .fondCurseur(choisi, RoundedCornerShape(8.dp))
    )
    if (focusInitial) {
        LaunchedEffect(Unit) {
            // Le menu peut ne pas être encore posé au premier passage : quelques essais courts (comme BoutonChoixTv)
            repeat(5) {
                if (runCatching { demande.requestFocus() }.isSuccess) return@LaunchedEffect
                kotlinx.coroutines.delay(60)
            }
        }
    }
}

/**
 * Options de la box MAG d'un compte Stalker, sous la ligne dépliable (ajout et modification du compte).
 * 21/12/2026, sebo1982 : « modifier l'agent et le type de connection dans les parametres pour ajouter un compte stalker.
 * ex : MAG254 et link: Ethernet ». Modèle dans une liste (ou « Autre… » à écrire), connexion Wi-Fi ou Ethernet, agent
 * personnalisé, puis sn et device_id ; en bas, en gris, exactement ce qui partira vers le portail (mêmes fonctions que
 * les demandes, util/StalkerIdentite). Tout laissé par défaut = ce que BesoPlayer envoyait avant (MAG250, Wi-Fi).
 */
@Composable
private fun OptionsBoxMag(
    stbType: String, onStbType: (String) -> Unit,
    lien: String, onLien: (String) -> Unit,
    agent: String, onAgent: (String) -> Unit,
    sn: String, onSn: (String) -> Unit,
    deviceId: String, onDeviceId: (String) -> Unit,
    deviceId2: String, onDeviceId2: (String) -> Unit
) {
    val identite = be.sebo.besoplayer.util.StalkerIdentite
    val modeles = identite.MODELES
    val connu = modeles.indexOfFirst { it.equals(stbType.trim(), ignoreCase = true) }
    var autre by remember { mutableStateOf(stbType.isNotBlank() && connu < 0) }
    val choixModeles = listOf("${modeles.first()} (par défaut)") + modeles.drop(1) + "Autre…"
    val actuelModele = when {
        autre -> choixModeles.lastIndex
        connu > 0 -> connu
        else -> 0
    }
    LigneChoix(
        titre = "Modèle de box",
        valeur = if (autre) "Autre" else choixModeles[actuelModele],
        choix = choixModeles,
        actuel = actuelModele
    ) { i ->
        when (i) {
            0 -> { autre = false; onStbType("") }
            choixModeles.lastIndex -> { if (!autre) onStbType(""); autre = true }
            else -> { autre = false; onStbType(modeles[i]) }
        }
    }
    if (autre) {
        Spacer(Modifier.height(8.dp))
        TvTextField(value = stbType, onValueChange = onStbType, label = "Modèle de box (ex: MAG540)")
    }
    Spacer(Modifier.height(8.dp))
    val ethernet = identite.lien(lien) == identite.LIEN_ETHERNET
    LigneChoix(
        titre = "Connexion",
        valeur = if (ethernet) "Ethernet" else "Wi-Fi (par défaut)",
        choix = listOf("Wi-Fi (par défaut)", "Ethernet"),
        actuel = if (ethernet) 1 else 0
    ) { i ->
        onLien(if (i == 1) identite.LIEN_ETHERNET else "")
    }
    Spacer(Modifier.height(8.dp))
    TvTextField(value = agent, onValueChange = onAgent, label = "Agent personnalisé (facultatif)")
    Spacer(Modifier.height(8.dp))
    TvTextField(value = sn, onValueChange = onSn, label = "Numéro de série (sn)")
    Spacer(Modifier.height(8.dp))
    TvTextField(value = deviceId, onValueChange = onDeviceId, label = "Device ID 1")
    Spacer(Modifier.height(8.dp))
    TvTextField(value = deviceId2, onValueChange = onDeviceId2, label = "Device ID 2")
    Spacer(Modifier.height(8.dp))
    Text(
        text = "Envoyé au portail :\n" + identite.xUserAgent(stbType, lien) + "\n" + identite.userAgent(stbType, agent),
        color = Color.Gray,
        style = MaterialTheme.typography.bodySmall
    )
}

@Composable
fun AccountItem(
    account: M3UAccount, 
    onToggleActive: (Boolean) -> Unit,
    onRefresh: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onManageBouquets: () -> Unit,
    erreur: be.sebo.besoplayer.util.EchecsListes.Erreur? = null
) {
    // hasFocus est vrai si l'élément ou l'un de ses enfants a le focus
    var hasFocus by remember { mutableStateOf(false) }
    var isSwitchFocused by remember { mutableStateOf(false) }
    
    val expiryDateFormatted = remember(account.expiryDate) {
        formatExpiryDate(account.expiryDate)
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .onFocusChanged { hasFocus = it.hasFocus }
            .scale(if (hasFocus) 1.05f else 1f),
        colors = CardDefaults.cardColors(
            containerColor = if (hasFocus) Color.White.copy(0.12f)
                            else if (account.isActive) MaterialTheme.colorScheme.primary.copy(0.1f) 
                            else Color.White.copy(0.05f)
        ),
        border = if (hasFocus) BorderStroke(3.dp, Color.White) else null,
        elevation = CardDefaults.cardElevation(defaultElevation = if (hasFocus) 12.dp else 0.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp)
        ) {
            // Ligne 1 : Nom du compte (gauche) et Expiration (droite)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = account.name,
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f, fill = false)
                )

                if (expiryDateFormatted.isNotBlank()) {
                    Text(
                        text = expiryDateFormatted,
                        color = if (hasFocus) Color.White.copy(alpha = 0.9f) else MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                        style = MaterialTheme.typography.labelSmall,
                        textAlign = TextAlign.End
                    )
                }
            }

            // Ligne 2 : URL du serveur
            Text(
                text = account.url,
                color = if (hasFocus) Color.White.copy(alpha = 0.8f) else Color.Gray,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp)
            )

            // Compte en erreur (util/EchecsListes, 07/12/2026) : liste refusée 2 fois de suite par le serveur, compte
            // désactivé ; la carte dit depuis quand et pourquoi. Le réactiver, ou Actualiser (flèche ronde), réessaie.
            if (erreur != null) {
                Text(
                    text = be.sebo.besoplayer.util.EchecsListes.messageCarte(erreur, account.isActive),
                    color = Color(0xFFFFB74D),
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }

            Spacer(Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Curseur d'activation/désactivation à gauche
                // 08/12/2026 : sous le curseur, pastille BLANCHE et interrupteur noir (allumé) ou gris (éteint) ;
                // avant : voile blanc à 20 % et interrupteur blanc sur blanc, on lisait mal s'il était allumé.
                Box(
                    modifier = Modifier
                        .padding(end = 12.dp)
                        .scale(if (isSwitchFocused) 1.15f else 1f)
                        .onFocusChanged { isSwitchFocused = it.isFocused }
                        .background(
                            if (isSwitchFocused) CurseurTv.fond else Color.Transparent,
                            RoundedCornerShape(24.dp)
                        )
                        .padding(4.dp)
                ) {
                    Switch(
                        checked = account.isActive,
                        onCheckedChange = { onToggleActive(it) },
                        colors = if (isSwitchFocused) couleursInterrupteurCurseur() else SwitchDefaults.colors(
                            checkedThumbColor = Color.Green,
                            checkedTrackColor = Color.Green.copy(alpha = 0.3f),
                            uncheckedThumbColor = Color.Gray,
                            uncheckedTrackColor = Color.Gray.copy(alpha = 0.3f)
                        )
                    )
                }

                // Espaceur pour pousser les boutons vers la droite
                Spacer(modifier = Modifier.weight(1f))

                // Bouton Bouquets (Sans fond fixe, utilisant ScaledIconButton pour le focus propre)
                ScaledIconButton(onClick = onManageBouquets) {
                    Icon(
                        imageVector = Icons.Default.SettingsSuggest, 
                        contentDescription = "Bouquets", 
                        tint = MaterialTheme.colorScheme.primary
                    )
                }

                // Bouton Actualiser
                ScaledIconButton(onClick = onRefresh) {
                    Icon(
                        imageVector = Icons.Default.Refresh, 
                        contentDescription = "Actualiser", 
                        tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.8f)
                    )
                }

                // Bouton Modifier
                ScaledIconButton(onClick = onEdit) {
                    Icon(Icons.Default.Edit, "Modifier", tint = Color.White.copy(0.8f))
                }

                // Bouton Supprimer
                ScaledIconButton(onClick = onDelete) {
                    Icon(Icons.Default.Delete, "Supprimer", tint = Color.Red.copy(0.8f))
                }
            }
        }
    }
}

/**
 * Formate la date d'expiration en français (ex: 17 septembre 2026)
 */
private fun formatExpiryDate(dateStr: String?): String {
    if (dateStr.isNullOrBlank() || dateStr == "null") return ""
    
    // Si c'est déjà en français ou format spécial, on tente de le normaliser
    val input = dateStr.trim()
    
    return try {
        val inputFormats = listOf(
            java.text.SimpleDateFormat("MMMM d, yyyy, h:mm a", java.util.Locale.US), // Stalker
            java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US),
            java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US),
            java.text.SimpleDateFormat("dd/MM/yyyy", java.util.Locale.US),
            java.text.SimpleDateFormat("MMM d, yyyy", java.util.Locale.US)
        )
        
        var date: java.util.Date? = null
        
        // Tentative de parsing avec les formats connus
        for (format in inputFormats) {
            try {
                date = format.parse(input)
                if (date != null) break
            } catch (e: Exception) {}
        }
        
        // Si c'est un timestamp numérique (Xtream)
        if (date == null) {
            val ts = input.toLongOrNull()
            if (ts != null && ts > 0) {
                // Xtream envoie souvent des secondes
                date = java.util.Date(if (ts > 1000000000000L) ts else ts * 1000L)
            }
        }
        
        if (date != null) {
            val outputFormat = java.text.SimpleDateFormat("d MMMM yyyy", java.util.Locale.FRENCH)
            outputFormat.format(date)
        } else {
            input // Retourne tel quel si non reconnu
        }
    } catch (e: Exception) {
        input
    }
}

@Composable
fun EditAccountDialog(account: M3UAccount, viewModel: AccountViewModel, onDismiss: () -> Unit) {
    val type = account.getAccountType()
    
    when (type) {
        be.sebo.besoplayer.data.model.AccountType.M3U -> EditM3uDialog(account, viewModel, onDismiss)
        be.sebo.besoplayer.data.model.AccountType.XTREAM -> EditXtreamDialog(account, viewModel, onDismiss)
        be.sebo.besoplayer.data.model.AccountType.STALKER -> EditStalkerDialog(account, viewModel, onDismiss)
        be.sebo.besoplayer.data.model.AccountType.ENIGMA ->
            if (AdresseEnigma.estServeur(account.url)) EditEnigmaServeurDialog(account, viewModel, onDismiss)
            else EditEnigmaDialog(account, viewModel, onDismiss)
    }
}

@Composable
fun EditM3uDialog(account: M3UAccount, viewModel: AccountViewModel, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(account.name) }
    var url by remember { mutableStateOf(account.url) }
    
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Modifier Compte M3U") },
        containerColor = Color(0xFF1A1A1A),
        titleContentColor = Color.White,
        textContentColor = Color.White,
        text = {
            Column {
                TvTextField(value = name, onValueChange = { name = it }, label = "Nom")
                Spacer(Modifier.height(8.dp))
                TvTextField(value = url, onValueChange = { url = it }, label = "URL du fichier M3U")
            }
        },
        confirmButton = {
            ScaledButton(onClick = { 
                viewModel.updateM3uAccount(account.id, name, url)
                onDismiss()
            }) { Text("Enregistrer") }
        },
        dismissButton = {
            ScaledTextButton(onClick = onDismiss) { Text("Annuler") }
        }
    )
}

@Composable
fun EditXtreamDialog(account: M3UAccount, viewModel: AccountViewModel, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(account.name) }
    
    // Extraire host et port de l'URL Xtream
    val uri = android.net.Uri.parse(account.url)
    val host = uri.host ?: ""
    val port = if (uri.port != -1) uri.port.toString() else "80"
    
    var hostState by remember { mutableStateOf(host) }
    var portState by remember { mutableStateOf(port) }
    var user by remember { mutableStateOf(account.username ?: "") }
    var pass by remember { mutableStateOf(account.password ?: "") }
    
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Modifier Compte Xtream") },
        containerColor = Color(0xFF1A1A1A),
        titleContentColor = Color.White,
        textContentColor = Color.White,
        text = {
            Column {
                TvTextField(value = name, onValueChange = { name = it }, label = "Nom")
                Spacer(Modifier.height(8.dp))
                TvTextField(value = hostState, onValueChange = { hostState = it }, label = "URL/Hôte")
                Spacer(Modifier.height(8.dp))
                TvTextField(value = portState, onValueChange = { portState = it }, label = "Port")
                Spacer(Modifier.height(8.dp))
                TvTextField(value = user, onValueChange = { user = it }, label = "Utilisateur")
                Spacer(Modifier.height(8.dp))
                TvTextField(value = pass, onValueChange = { pass = it }, label = "Mot de passe")
            }
        },
        confirmButton = {
            ScaledButton(onClick = { 
                viewModel.updateXtreamAccount(account.id, name, hostState, portState, user, pass)
                onDismiss()
            }) { Text("Enregistrer") }
        },
        dismissButton = {
            ScaledTextButton(onClick = onDismiss) { Text("Annuler") }
        }
    )
}

@Composable
fun EditStalkerDialog(account: M3UAccount, viewModel: AccountViewModel, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(account.name) }
    var url by remember { mutableStateOf(account.url) }
    var mac by remember { mutableStateOf(account.macAddress ?: "") }
    var sn by remember { mutableStateOf(account.stalkerSn ?: "") }
    var deviceId by remember { mutableStateOf(account.stalkerDeviceId ?: "") }
    var deviceId2 by remember { mutableStateOf(account.stalkerDeviceId2 ?: "") }
    var stbType by remember { mutableStateOf(account.stalkerStbType ?: "") }
    var lien by remember { mutableStateOf(account.stalkerLink ?: "") }
    var agent by remember { mutableStateOf(account.stalkerUserAgent ?: "") }
    var showAdv by remember {
        mutableStateOf(
            account.stalkerSn != null || account.stalkerDeviceId != null || account.stalkerDeviceId2 != null ||
                account.stalkerStbType != null || account.stalkerLink != null || account.stalkerUserAgent != null
        )
    }

    val playerViewModel = be.sebo.besoplayer.viewmodel.LocalPlayerViewModel.current
    val isImeActive by playerViewModel?.isImeActive?.collectAsState() ?: remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = if (isImeActive) ({}) else onDismiss,
        title = { Text("Modifier Compte Stalker") },
        containerColor = Color(0xFF1A1A1A),
        titleContentColor = Color.White,
        textContentColor = Color.White,
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                TvTextField(value = name, onValueChange = { name = it }, label = "Nom")
                Spacer(Modifier.height(8.dp))
                TvTextField(value = url, onValueChange = { url = it }, label = "URL Portail")
                Spacer(Modifier.height(8.dp))
                TvTextField(value = mac, onValueChange = { mac = it }, label = "Adresse MAC")
                Spacer(Modifier.height(8.dp))
                LigneDepliable(
                    texte = texteOptionsBox(showAdv),
                    onClick = { showAdv = !showAdv }
                )
                if (showAdv) {
                    Spacer(Modifier.height(8.dp))
                    OptionsBoxMag(
                        stbType = stbType, onStbType = { stbType = it },
                        lien = lien, onLien = { lien = it },
                        agent = agent, onAgent = { agent = it },
                        sn = sn, onSn = { sn = it },
                        deviceId = deviceId, onDeviceId = { deviceId = it },
                        deviceId2 = deviceId2, onDeviceId2 = { deviceId2 = it }
                    )
                }
            }
        },
        confirmButton = {
            ScaledButton(onClick = {
                viewModel.updateStalkerAccount(account.id, name, url, mac, sn, deviceId, deviceId2, stbType, lien, agent)
                onDismiss()
            }) { Text("Enregistrer") }
        },
        dismissButton = {
            ScaledTextButton(onClick = onDismiss) { Text("Annuler") }
        }
    )
}

@Composable
fun AddM3uDialog(viewModel: AccountViewModel, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    val playerViewModel = be.sebo.besoplayer.viewmodel.LocalPlayerViewModel.current
    val isImeActive by playerViewModel?.isImeActive?.collectAsState() ?: remember { mutableStateOf(false) }

    val uiState by viewModel.uiState.collectAsState()
    val steps by viewModel.validationSteps.collectAsState()

    LaunchedEffect(Unit) { viewModel.clearValidationSteps() }

    val isProcessing = uiState is AccountUiState.LoadingAccounts || uiState is AccountUiState.Success

    AlertDialog(
        onDismissRequest = if (isProcessing || isImeActive) ({}) else onDismiss,
        title = { Text(if (isProcessing) "Validation..." else "Nouveau Compte M3U") },
        containerColor = Color(0xFF1A1A1A),
        titleContentColor = Color.White,
        textContentColor = Color.White,
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                if (isProcessing) {
                    ValidationStepsOverlay(steps = steps)
                    if (uiState is AccountUiState.Success) {
                        Text("Compte validé avec succès ✅", color = Color.Green, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 16.dp, start = 16.dp))
                    }
                } else {
                    TvTextField(value = name, onValueChange = { name = it }, label = "Nom (ex: Mon IPTV)")
                    Spacer(Modifier.height(8.dp))
                    TvTextField(value = url, onValueChange = { url = it }, label = "URL du fichier M3U")
                    
                    if (uiState is AccountUiState.Error) {
                        Text((uiState as AccountUiState.Error).message, color = Color.Red, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
                    }
                }
            }
        },
        confirmButton = {
            if (uiState is AccountUiState.Success) {
                ScaledButton(onClick = { 
                    viewModel.clearValidationSteps()
                    onDismiss() 
                }) { Text("Terminer") }
            } else if (uiState !is AccountUiState.LoadingAccounts) {
                ScaledButton(onClick = { 
                    if (name.isNotBlank() && url.isNotBlank()) {
                        viewModel.addM3uAccount(name, url)
                    }
                }) { Text("Ajouter") }
            }
        },
        dismissButton = {
            if (!isProcessing) {
                ScaledTextButton(onClick = onDismiss) { Text("Annuler") }
            }
        }
    )
}

@Composable
fun AddXtreamDialog(viewModel: AccountViewModel, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var port by remember { mutableStateOf("80") }
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    
    val playerViewModel = be.sebo.besoplayer.viewmodel.LocalPlayerViewModel.current
    val isImeActive by playerViewModel?.isImeActive?.collectAsState() ?: remember { mutableStateOf(false) }

    val uiState by viewModel.uiState.collectAsState()
    val steps by viewModel.validationSteps.collectAsState()

    LaunchedEffect(Unit) { viewModel.clearValidationSteps() }

    val isProcessing = uiState is AccountUiState.LoadingAccounts || uiState is AccountUiState.Success

    AlertDialog(
        onDismissRequest = if (isProcessing || isImeActive) ({}) else onDismiss,
        title = { Text(if (isProcessing) "Validation..." else "Nouveau Compte Xtream") },
        containerColor = Color(0xFF1A1A1A),
        titleContentColor = Color.White,
        textContentColor = Color.White,
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                if (isProcessing) {
                    ValidationStepsOverlay(steps = steps)
                    if (uiState is AccountUiState.Success) {
                        Text("Compte validé avec succès ✅", color = Color.Green, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 16.dp, start = 16.dp))
                    }
                } else {
                    TvTextField(value = name, onValueChange = { name = it }, label = "Nom")
                    Spacer(Modifier.height(8.dp))
                    TvTextField(value = url, onValueChange = { url = it }, label = "URL/Hôte (ex: http://iptv.com)")
                    Spacer(Modifier.height(8.dp))
                    TvTextField(value = port, onValueChange = { port = it }, label = "Port (ex: 8080)")
                    Spacer(Modifier.height(8.dp))
                    TvTextField(value = user, onValueChange = { user = it }, label = "Utilisateur")
                    Spacer(Modifier.height(8.dp))
                    TvTextField(value = pass, onValueChange = { pass = it }, label = "Mot de passe")

                    if (uiState is AccountUiState.Error) {
                        Text((uiState as AccountUiState.Error).message, color = Color.Red, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
                    }
                }
            }
        },
        confirmButton = {
            if (uiState is AccountUiState.Success) {
                ScaledButton(onClick = { 
                    viewModel.clearValidationSteps()
                    onDismiss() 
                }) { Text("Terminer") }
            } else if (uiState !is AccountUiState.LoadingAccounts) {
                ScaledButton(onClick = { 
                    if (name.isNotBlank() && url.isNotBlank() && user.isNotBlank() && pass.isNotBlank()) {
                        viewModel.addXtreamAccount(name, url, port, user, pass)
                    }
                }) { Text("Ajouter") }
            }
        },
        dismissButton = {
            if (!isProcessing) {
                ScaledTextButton(onClick = onDismiss) { Text("Annuler") }
            }
        }
    )
}

@Composable
fun AddStalkerDialog(viewModel: AccountViewModel, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var mac by remember { mutableStateOf("00:1A:79:") }
    var sn by remember { mutableStateOf("") }
    var deviceId by remember { mutableStateOf("") }
    var deviceId2 by remember { mutableStateOf("") }
    var stbType by remember { mutableStateOf("") }
    var lien by remember { mutableStateOf("") }
    var agent by remember { mutableStateOf("") }
    var showAdv by remember { mutableStateOf(false) }

    val playerViewModel = be.sebo.besoplayer.viewmodel.LocalPlayerViewModel.current
    val isImeActive by playerViewModel?.isImeActive?.collectAsState() ?: remember { mutableStateOf(false) }

    val uiState by viewModel.uiState.collectAsState()
    val steps by viewModel.validationSteps.collectAsState()

    LaunchedEffect(Unit) { viewModel.clearValidationSteps() }

    val isProcessing = uiState is AccountUiState.LoadingAccounts || uiState is AccountUiState.Success

    AlertDialog(
        onDismissRequest = if (isProcessing || isImeActive) ({}) else onDismiss,
        title = { Text(if (isProcessing) "Validation..." else "Nouveau Compte Stalker") },
        containerColor = Color(0xFF1A1A1A),
        titleContentColor = Color.White,
        textContentColor = Color.White,
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                if (isProcessing) {
                    ValidationStepsOverlay(steps = steps)
                    if (uiState is AccountUiState.Success) {
                        Text("Compte validé avec succès ✅", color = Color.Green, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 16.dp, start = 16.dp))
                    }
                } else {
                    TvTextField(value = name, onValueChange = { name = it }, label = "Nom")
                    Spacer(Modifier.height(8.dp))
                    TvTextField(value = url, onValueChange = { url = it }, label = "URL Portail")
                    Spacer(Modifier.height(8.dp))
                    TvTextField(value = mac, onValueChange = { mac = it }, label = "Adresse MAC")
                    Spacer(Modifier.height(8.dp))
                    LigneDepliable(
                        texte = texteOptionsBox(showAdv),
                        onClick = { showAdv = !showAdv }
                    )
                    if (showAdv) {
                        Spacer(Modifier.height(8.dp))
                        OptionsBoxMag(
                            stbType = stbType, onStbType = { stbType = it },
                            lien = lien, onLien = { lien = it },
                            agent = agent, onAgent = { agent = it },
                            sn = sn, onSn = { sn = it },
                            deviceId = deviceId, onDeviceId = { deviceId = it },
                            deviceId2 = deviceId2, onDeviceId2 = { deviceId2 = it }
                        )
                    }

                    if (uiState is AccountUiState.Error) {
                        Text((uiState as AccountUiState.Error).message, color = Color.Red, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
                    }
                }
            }
        },
        confirmButton = {
            if (uiState is AccountUiState.Success) {
                ScaledButton(onClick = { 
                    viewModel.clearValidationSteps()
                    onDismiss() 
                }) { Text("Terminer") }
            } else if (uiState !is AccountUiState.LoadingAccounts) {
                ScaledButton(onClick = { 
                    if (name.isNotBlank() && url.isNotBlank() && mac.isNotBlank()) {
                        viewModel.addStalkerAccount(name, url, mac, sn, deviceId, deviceId2, stbType, lien, agent)
                    }
                }) { Text("Ajouter") }
            }
        },
        dismissButton = {
            if (!isProcessing) {
                ScaledTextButton(onClick = onDismiss) { Text("Annuler") }
            }
        }
    )
}

@Composable
fun ValidationStepsOverlay(steps: List<ValidationStep>) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp)
            .background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("Validation en cours...", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(8.dp))
        steps.forEach { step ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                when (step.status) {
                    StepStatus.PENDING -> Icon(Icons.Default.Schedule, null, tint = Color.Gray, modifier = Modifier.size(16.dp))
                    StepStatus.LOADING -> CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    StepStatus.SUCCESS -> Icon(Icons.Default.CheckCircle, null, tint = Color.Green, modifier = Modifier.size(16.dp))
                    StepStatus.ERROR -> Icon(Icons.Default.Error, null, tint = Color.Red, modifier = Modifier.size(16.dp))
                }
                Spacer(Modifier.width(12.dp))
                Text(step.name, color = Color.White, style = MaterialTheme.typography.bodyMedium)
                if (step.code != null) {
                    Spacer(Modifier.width(8.dp))
                    Surface(
                        color = if (step.code in 200..299) Color(0xFF2E7D32) else Color.Red,
                        shape = RoundedCornerShape(4.dp)
                    ) {
                        Text(
                            " ${step.code} ", 
                            color = Color.White, 
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                if (step.message != null) {
                    Text(" : ${step.message}", color = Color.Gray, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
fun AddLocalM3uDialog(viewModel: AccountViewModel, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var selectedUri by remember { mutableStateOf<android.net.Uri?>(null) }
    val uiState by viewModel.uiState.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current

    val filePickerLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.GetContent()
    ) { uri ->
        selectedUri = uri
        if (uri != null && name.isBlank()) {
            // Tenter d'extraire le nom du fichier
            val fileName = try {
                val cursor = context.contentResolver.query(uri, null, null, null, null)
                cursor?.use {
                    if (it.moveToFirst()) {
                        val nameIndex = it.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                        if (nameIndex != -1) it.getString(nameIndex) else null
                    } else null
                }
            } catch (e: Exception) { null }
            
            name = fileName ?: uri.lastPathSegment ?: "M3U Local"
        }
    }

    LaunchedEffect(Unit) { viewModel.clearValidationSteps() }

    val isProcessing = uiState is AccountUiState.LoadingAccounts || uiState is AccountUiState.Success

    AlertDialog(
        onDismissRequest = if (isProcessing) ({}) else onDismiss,
        title = { Text(if (isProcessing) "Importation..." else "Fichier M3U Local") },
        containerColor = Color(0xFF1A1A1A),
        titleContentColor = Color.White,
        textContentColor = Color.White,
        text = {
            Column {
                if (isProcessing) {
                    Box(Modifier.fillMaxWidth().height(100.dp), contentAlignment = Alignment.Center) {
                        if (uiState is AccountUiState.Success) {
                            Text("Importé avec succès ✅", color = Color.Green)
                        } else {
                            CircularProgressIndicator()
                        }
                    }
                } else {
                    TvTextField(value = name, onValueChange = { name = it }, label = "Nom du compte")
                    Spacer(Modifier.height(16.dp))
                    
                    if (selectedUri == null) {
                        ScaledButton(
                            onClick = { filePickerLauncher.launch("*/*") },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.FileOpen, null)
                            Spacer(Modifier.width(8.dp))
                            Text("Choisir un fichier .m3u")
                        }
                    } else {
                        Row(
                            verticalAlignment = Alignment.CenterVertically, 
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Color.White.copy(alpha = 0.1f), RoundedCornerShape(8.dp))
                                .padding(8.dp)
                        ) {
                            Icon(Icons.Default.Description, null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = selectedUri?.lastPathSegment ?: "Fichier sélectionné", 
                                style = MaterialTheme.typography.bodySmall, 
                                maxLines = 1, 
                                overflow = TextOverflow.Ellipsis, 
                                modifier = Modifier.weight(1f),
                                color = Color.White
                            )
                            ScaledIconButton(onClick = { selectedUri = null }) {
                                Icon(Icons.Default.Close, null, tint = Color.Gray)
                            }
                        }
                    }

                    if (uiState is AccountUiState.Error) {
                        Text((uiState as AccountUiState.Error).message, color = Color.Red, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
                    }
                    
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Le fichier sera copié dans le stockage interne de l'application.",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.Gray
                    )
                }
            }
        },
        confirmButton = {
            if (uiState is AccountUiState.Success) {
                ScaledButton(onClick = { 
                    viewModel.clearValidationSteps()
                    onDismiss() 
                }) { Text("Terminer") }
            } else if (uiState !is AccountUiState.LoadingAccounts) {
                ScaledButton(
                    onClick = { 
                        selectedUri?.let { viewModel.importM3UFromUri(it, name) }
                    },
                    enabled = name.isNotBlank() && selectedUri != null
                ) { Text("Importer") }
            }
        },
        dismissButton = {
            if (!isProcessing) {
                ScaledTextButton(onClick = onDismiss) { Text("Annuler") }
            }
        }
    )
}

/** Modification d'un serveur Enigma de fournisseur (enigma2.php) : son adresse reste celle d'un serveur. */
@Composable
fun EditEnigmaServeurDialog(account: M3UAccount, viewModel: AccountViewModel, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(account.name) }
    var url by remember { mutableStateOf(account.url) }
    var user by remember { mutableStateOf(account.username ?: "") }
    var pass by remember { mutableStateOf(account.password ?: "") }
    var erreur by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Modifier Serveur Enigma") },
        containerColor = Color(0xFF1A1A1A),
        titleContentColor = Color.White,
        textContentColor = Color.White,
        text = {
            LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 500.dp)) {
                item {
                    TvTextField(value = name, onValueChange = { name = it }, label = "Nom")
                    Spacer(Modifier.height(8.dp))
                    TvTextField(value = url, onValueChange = { url = it }, label = "URL du serveur")
                    Spacer(Modifier.height(8.dp))
                    TvTextField(value = user, onValueChange = { user = it }, label = "Utilisateur")
                    Spacer(Modifier.height(8.dp))
                    TvTextField(value = pass, onValueChange = { pass = it }, label = "Mot de passe")
                    erreur?.let {
                        Text(it, color = Color.Red, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
                    }
                }
            }
        },
        confirmButton = {
            ScaledButton(onClick = {
                erreur = viewModel.updateEnigmaServeur(account.id, name, url, user, pass)
                if (erreur == null) onDismiss()
            }) { Text("Enregistrer") }
        },
        dismissButton = {
            ScaledTextButton(onClick = onDismiss) { Text("Annuler") }
        }
    )
}

@Composable
fun EditEnigmaDialog(account: M3UAccount, viewModel: AccountViewModel, onDismiss: () -> Unit) {
    // Relu sans Android : avant, un décodeur enregistré sans port affichait « -1 » comme port web
    val lu = remember(account.url) {
        AdresseEnigma.lireDecodeur(account.url)
            ?: AdresseEnigma.Decodeur("", AdresseEnigma.PORT_WEB, AdresseEnigma.PORT_STREAM, false)
    }
    var name by remember { mutableStateOf(account.name) }
    var host by remember { mutableStateOf(lu.hote) }
    var webPort by remember { mutableStateOf(lu.portWeb) }
    var streamPort by remember { mutableStateOf(lu.portStream) }
    var user by remember { mutableStateOf(account.username ?: "") }
    var pass by remember { mutableStateOf(account.password ?: "") }
    var transcode by remember { mutableStateOf(lu.transcodage) }
    var erreur by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Modifier Décodeur Enigma2") },
        containerColor = Color(0xFF1A1A1A),
        titleContentColor = Color.White,
        textContentColor = Color.White,
        text = {
            LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 500.dp)) {
                item {
                    TvTextField(value = name, onValueChange = { name = it }, label = "Nom")
                    Spacer(Modifier.height(8.dp))
                    TvTextField(value = host, onValueChange = { host = it }, label = "Adresse IP")
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TvTextField(value = webPort, onValueChange = { webPort = it }, label = "Port Web", modifier = Modifier.weight(1f),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                        TvTextField(value = streamPort, onValueChange = { streamPort = it }, label = "Port Stream", modifier = Modifier.weight(1f),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    }
                    Spacer(Modifier.height(8.dp))
                    TvTextField(value = user, onValueChange = { user = it }, label = "Utilisateur (optionnel)")
                    Spacer(Modifier.height(8.dp))
                    TvTextField(value = pass, onValueChange = { pass = it }, label = "Mot de passe (optionnel)")

                    LigneCase(
                        coche = transcode,
                        onBascule = { transcode = it },
                        texte = "Utiliser le transcodage (Port 8002)",
                        couleurTexte = Color.White,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 8.dp),
                        margeVerticale = 0.dp,
                        margeTexte = 0.dp
                    )

                    erreur?.let {
                        Text(it, color = Color.Red, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
                    }
                }
            }
        },
        confirmButton = {
            ScaledButton(onClick = {
                erreur = viewModel.updateEnigmaAccount(account.id, name, host, webPort, streamPort, user, pass, transcode)
                if (erreur == null) onDismiss()
            }) { Text("Enregistrer") }
        },
        dismissButton = {
            ScaledTextButton(onClick = onDismiss) { Text("Annuler") }
        }
    )
}

@Composable
fun AddEnigmaApiDialog(viewModel: AccountViewModel, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var host by remember { mutableStateOf("") }
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    
    val uiState by viewModel.uiState.collectAsState()
    val steps by viewModel.validationSteps.collectAsState()

    LaunchedEffect(Unit) { viewModel.clearValidationSteps() }

    val isProcessing = uiState is AccountUiState.LoadingAccounts || uiState is AccountUiState.Success

    AlertDialog(
        onDismissRequest = if (isProcessing) ({}) else onDismiss,
        title = { Text(if (isProcessing) "Validation..." else "Nouveau Serveur Enigma") },
        containerColor = Color(0xFF1A1A1A),
        titleContentColor = Color.White,
        textContentColor = Color.White,
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                if (isProcessing) {
                    ValidationStepsOverlay(steps = steps)
                } else {
                    TvTextField(value = name, onValueChange = { name = it }, label = "Nom")
                    Spacer(Modifier.height(8.dp))
                    TvTextField(value = host, onValueChange = { host = it }, label = "URL du serveur (ex : http://serveur:8080)")
                    Spacer(Modifier.height(8.dp))
                    TvTextField(value = user, onValueChange = { user = it }, label = "Utilisateur")
                    Spacer(Modifier.height(8.dp))
                    TvTextField(value = pass, onValueChange = { pass = it }, label = "Mot de passe")

                    if (uiState is AccountUiState.Error) {
                        Text((uiState as AccountUiState.Error).message, color = Color.Red, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
                    }
                }
            }
        },
        confirmButton = {
            if (uiState is AccountUiState.Success) {
                ScaledButton(onClick = { 
                    viewModel.clearValidationSteps()
                    onDismiss() 
                }) { Text("Terminer") }
            } else if (uiState !is AccountUiState.LoadingAccounts) {
                ScaledButton(onClick = {
                    // Serveur de fournisseur : le modèle vérifie les champs et affiche ce qui manque
                    // (avant : rien ne se passait si un champ était vide, et une IP donnait « IP:API »)
                    viewModel.addEnigmaAccount(name, host, "", "", user, pass, false, serveur = true)
                }) { Text("Ajouter") }
            }
        },
        dismissButton = {
            if (!isProcessing) {
                ScaledTextButton(onClick = onDismiss) { Text("Annuler") }
            }
        }
    )
}
