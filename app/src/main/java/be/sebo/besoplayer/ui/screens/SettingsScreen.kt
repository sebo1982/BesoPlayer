@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package be.sebo.besoplayer.ui.screens

import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.draw.scale
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.shape.CircleShape
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.text.SimpleDateFormat
import java.util.Locale
import java.io.File
import android.app.Activity
import androidx.compose.ui.platform.LocalContext
import be.sebo.besoplayer.R
import be.sebo.besoplayer.viewmodel.PlayerViewModel
import be.sebo.besoplayer.viewmodel.Screen
import coil.compose.AsyncImage

import be.sebo.besoplayer.ui.components.*
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.focusable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import be.sebo.besoplayer.util.DeviceUtils
import be.sebo.besoplayer.util.ReglageNombre

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun SettingsScreen(
    viewModel: PlayerViewModel,
    sidebarFocusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val tvModeOverride by viewModel.tvModeOverride.collectAsStateWithLifecycle("system")
    val isTv = remember(tvModeOverride) { DeviceUtils.isTv(context, tvModeOverride) }
    val sleepTimerRemaining by viewModel.sleepTimerRemaining.collectAsStateWithLifecycle()
    val lastSleepDuration by viewModel.lastSleepDurationMinutes.collectAsStateWithLifecycle()
    val selectedDnsId by viewModel.selectedDnsId.collectAsStateWithLifecycle(be.sebo.besoplayer.data.network.DnsProvider.SYSTEM.name)
    val customDnsProviders by viewModel.customDnsProviders.collectAsStateWithLifecycle(emptySet())
    val hiddenDnsProviders by viewModel.hiddenDnsProviders.collectAsStateWithLifecycle(emptySet())
    val isDnsFallbackActive by viewModel.isDnsFallbackActive.collectAsStateWithLifecycle()
    val isTraktLoggedIn by viewModel.isTraktLoggedIn.collectAsStateWithLifecycle(false)
    val traktHasKey by viewModel.traktHasClientCredentials.collectAsStateWithLifecycle(false)
    val traktKeyHint by viewModel.traktClientIdHint.collectAsStateWithLifecycle(null)
    val traktHasCustomKey by viewModel.traktHasCustomKey.collectAsStateWithLifecycle(false)
    val traktDeviceCode by viewModel.traktDeviceCode.collectAsStateWithLifecycle()
    val traktQrCode by viewModel.traktQrCode.collectAsStateWithLifecycle()
    val syncQrCode by viewModel.syncQrCode.collectAsStateWithLifecycle()
    val isBesoLinkServerActive by viewModel.isBesoLinkServerActive.collectAsStateWithLifecycle(false)
    val availableLocalBackups by viewModel.availableLocalBackups.collectAsStateWithLifecycle()
    // Clé TMDB personnelle seulement (la clé intégrée à BesoPlayer ne s'affiche jamais).
    val tmdbCustomKey by viewModel.tmdbCustomKey.collectAsStateWithLifecycle(null)
    val defaultPlayer by viewModel.defaultPlayer.collectAsStateWithLifecycle("internal")
    val defaultAudioLang by viewModel.defaultAudioLang.collectAsStateWithLifecycle("system")
    val defaultVideoLang by viewModel.defaultVideoLang.collectAsStateWithLifecycle("system")
    val installedPlayers by viewModel.installedPlayers.collectAsStateWithLifecycle()
    val epgSources by viewModel.epgSources.collectAsStateWithLifecycle(emptyList())
    val allAccounts by viewModel.allAccounts.collectAsStateWithLifecycle(emptyList())
    val history by viewModel.history.collectAsStateWithLifecycle()
    val isParentalUnlocked by viewModel.isParentalUnlocked.collectAsStateWithLifecycle()
    val isPipEnabled by viewModel.isPipEnabled.collectAsStateWithLifecycle(true)
    val screenStatuses by viewModel.screenStatuses.collectAsStateWithLifecycle()
    val latestStatus = screenStatuses[Screen.SETTINGS]

    var includeEpg by remember { mutableStateOf(true) }
    var includeFavorites by remember { mutableStateOf(true) }
    var includeDns by remember { mutableStateOf(true) }
    var includeTrakt by remember { mutableStateOf(true) }
    var includeTmdb by remember { mutableStateOf(true) }
    var includeHistory by remember { mutableStateOf(true) }
    var includeProgress by remember { mutableStateOf(true) }
    var includeRadios by remember { mutableStateOf(true) }
    val selectedAccountIds = remember { mutableStateListOf<Long>() }

    // Initialiser la sélection de tous les comptes par défaut
    LaunchedEffect(allAccounts) {
        if (selectedAccountIds.isEmpty() && allAccounts.isNotEmpty()) {
            selectedAccountIds.addAll(allAccounts.map { it.id })
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        uri?.let {
            context.contentResolver.openOutputStream(it)?.let { out ->
                viewModel.exportData(
                    selectedAccountIds = selectedAccountIds.toSet(),
                    includeEpg = includeEpg,
                    includeFavorites = includeFavorites,
                    includeDns = includeDns,
                    includeTrakt = includeTrakt,
                    includeTmdb = includeTmdb,
                    includeHistory = includeHistory,
                    includeProgress = includeProgress,
                    includeRadios = includeRadios,
                    outputStream = out
                )
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let {
            context.contentResolver.openInputStream(it)?.let { input ->
                viewModel.importData(input)
            }
        }
    }

    var expandedCategory by remember { mutableStateOf<String?>(null) }
    var expandedSubCategory by remember { mutableStateOf<String?>(null) }
    var expandedNestedLecture by remember { mutableStateOf<String?>(null) }
    var showExitDialog by remember { mutableStateOf(false) }
    var showResetDialog by remember { mutableStateOf(false) }
    val listFocusRequester = remember { FocusRequester() }

    // La sauvegarde reçue d'un autre appareil se confirme maintenant au-dessus de tout l'écran (MainActivity,
    // SauvegardeRecue, 24/11/2026), et plus seulement quand les réglages sont ouverts.

    if (availableLocalBackups.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { viewModel.dismissLocalBackups() },
            title = { Text("Choisir une sauvegarde") },
            text = {
                LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 400.dp)) {
                    items(availableLocalBackups) { file ->
                        val date = remember(file) { 
                            SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(java.util.Date(file.lastModified()))
                        }
                        if (isTv) {
                            // Télé : une ligne lisible sous le curseur (fond blanc, texte noir, 08/12/2026)
                            OptionMenu(
                                texte = "${file.name} · $date",
                                icone = Icons.Default.Backup,
                                onClick = { viewModel.importLocalFile(file) },
                                modifier = Modifier.padding(vertical = 4.dp),
                                focusInitial = file == availableLocalBackups.first()
                            )
                        } else {
                            ListItem(
                                headlineContent = { Text(file.name, color = Color.White) },
                                supportingContent = { Text(date, color = Color.Gray) },
                                leadingContent = { Icon(Icons.Default.Backup, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                                modifier = Modifier.clickable { viewModel.importLocalFile(file) },
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent)
                            )
                        }
                    }
                }
            },
            containerColor = Color(0xFF1A1A1A),
            titleContentColor = Color.White,
            confirmButton = {
                BoutonFenetre("Annuler", onClick = { viewModel.dismissLocalBackups() })
            }
        )
    }

    if (showExitDialog) {
        AlertDialog(
            onDismissRequest = { showExitDialog = false },
            title = { Text("Quitter") },
            text = { Text("Voulez-vous vraiment fermer BesoPlayer ?") },
            containerColor = Color(0xFF1A1A1A),
            titleContentColor = Color.White,
            textContentColor = Color.White,
            // Télé : boutons lisibles sous le curseur, curseur sur « Non » (08/12/2026)
            confirmButton = {
                BoutonFenetre("Oui", onClick = { (context as? Activity)?.finish() }, principal = true)
            },
            dismissButton = {
                BoutonFenetre("Non", onClick = { showExitDialog = false }, focusInitial = true)
            }
        )
    }

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            title = { Text("Réinitialiser l'application") },
            text = { Text("Attention : Cette action supprimera tous vos comptes, favoris, historiques et réglages. Cette action est irréversible.") },
            containerColor = Color(0xFF1A1A1A),
            titleContentColor = Color.White,
            textContentColor = Color.White,
            // Télé : boutons lisibles sous le curseur, curseur sur « Annuler » (08/12/2026) ; téléphone : comme avant
            confirmButton = {
                if (isTv) {
                    BoutonChoixTv("Tout supprimer", onClick = {
                        viewModel.resetApp()
                        showResetDialog = false
                    })
                } else {
                    Button(
                        onClick = {
                            viewModel.resetApp()
                            showResetDialog = false
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color.Red)
                    ) { Text("Tout supprimer") }
                }
            },
            dismissButton = {
                BoutonFenetre("Annuler", onClick = { showResetDialog = false }, focusInitial = true)
            }
        )
    }

    // Entrée dans les réglages (21/11/2026, Sébastien : « il repasse toujours par le premier item avant de se rendre
    // sur le dernier ») : retour DIRECT sur la dernière ligne où était le curseur, sinon sur la liste. Outil officiel
    // focusRestorer, sur le groupe de l'écran (AVANT focusGroup) et sur la liste : chacun retient son enfant qui avait
    // le curseur quand il le perd, et le redemande sans attendre à l'entrée (les lignes sont des enfants directs de
    // la liste). Remplace la demande lancée juste après l'entrée, qui laissait d'abord s'allumer un autre élément.
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.9f))
            .then(if (isTv) Modifier.focusRestorer(listFocusRequester).focusGroup().focusProperties {
                left = sidebarFocusRequester ?: FocusRequester.Default
            } else Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { })
            .padding(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Paramètres",
                style = if (isTv) MaterialTheme.typography.headlineLarge else MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.primary
            )
            if (!isTv) {
                IconButton(onClick = { showExitDialog = true }) {
                    Icon(
                        imageVector = Icons.Default.PowerSettingsNew,
                        contentDescription = "Quitter",
                        tint = Color.Red,
                        modifier = Modifier.size(32.dp)
                    )
                }
            }
        }
        
        latestStatus?.let {
            Card(
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (it.contains("❌")) 
                        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.2f)
                    else 
                        MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.2f)
                ),
                shape = RoundedCornerShape(4.dp)
            ) {
                Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = if (it.contains("✅")) Icons.Default.CheckCircle 
                                     else if (it.contains("❌")) Icons.Default.Error 
                                     else Icons.Default.Info,
                        contentDescription = null,
                        tint = if (it.contains("✅")) Color.Green 
                               else if (it.contains("❌")) MaterialTheme.colorScheme.error 
                               else MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = Color.White)
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        LazyColumn(
            // focusRestorer : la liste retient sa dernière ligne (voir l'entrée de l'écran ci-dessus)
            modifier = Modifier.fillMaxSize().focusRequester(listFocusRequester).focusRestorer(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                val activeProfile by viewModel.activeProfile.collectAsStateWithLifecycle()
                var showProfileOverlayInSettings by remember { mutableStateOf(false) }

                SettingsFolder(
                    title = "Profils Utilisateurs (${activeProfile.name})",
                    icon = Icons.Default.SwitchAccount,
                    isExpanded = expandedCategory == "PROFILES",
                    onClick = { expandedCategory = if (expandedCategory == "PROFILES") null else "PROFILES" }
                ) {
                    Column(modifier = Modifier.padding(bottom = 16.dp)) {
                        Text(
                            "Chaque profil possède son propre historique de lecture et ses favoris distincts. Les comptes et radios sont partagés.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.Gray,
                            modifier = Modifier.padding(bottom = 12.dp)
                        )
                        ScaledButton(
                            onClick = { showProfileOverlayInSettings = true },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Icon(Icons.Default.SwitchAccount, null)
                            Spacer(Modifier.width(8.dp))
                            Text("Changer ou gérer les profils")
                        }
                    }

                    if (showProfileOverlayInSettings) {
                        val userProfiles by viewModel.userProfiles.collectAsStateWithLifecycle()
                        val activeProfileId by viewModel.activeProfileId.collectAsStateWithLifecycle()
                        val askProfileOnStartup by viewModel.askProfileOnStartup.collectAsStateWithLifecycle()

                        be.sebo.besoplayer.ui.components.ProfileSelectionOverlay(
                            profiles = userProfiles,
                            activeProfileId = activeProfileId,
                            askProfileOnStartup = askProfileOnStartup,
                            onSelectProfile = { viewModel.switchProfile(it) },
                            onAddProfile = { name, color -> viewModel.addProfile(name = name, colorHex = color) },
                            onRenameProfile = { id, name, color -> viewModel.renameProfile(id, name, colorHex = color) },
                            onDeleteProfile = { viewModel.deleteProfile(it) },
                            onToggleAskOnStartup = { viewModel.setAskProfileOnStartup(it) },
                            onDismiss = { showProfileOverlayInSettings = false }
                        )
                    }
                }
            }

            item {
                SettingsFolder(
                    title = "Mes Comptes IPTV",
                    icon = Icons.Default.AccountCircle,
                    isExpanded = expandedCategory == "ACCOUNTS",
                    onClick = { expandedCategory = if (expandedCategory == "ACCOUNTS") null else "ACCOUNTS" }
                ) {
                    Column(modifier = Modifier.padding(bottom = 16.dp)) {
                        SettingsSubSection(
                            title = "Gestion des comptes",
                            icon = Icons.Default.ManageAccounts,
                            isExpanded = expandedSubCategory == "MANAGE_ACCOUNTS",
                            onToggle = { expandedSubCategory = if (expandedSubCategory == "MANAGE_ACCOUNTS") null else "MANAGE_ACCOUNTS" }
                        ) {
                            Column(modifier = Modifier.padding(bottom = 8.dp)) {
                                Text(
                                    "Gérez vos abonnements et listes de lecture.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.Gray,
                                    modifier = Modifier.padding(bottom = 8.dp)
                                )
                                ScaledButton(
                                    onClick = { viewModel.navigateTo(Screen.ACCOUNTS) },
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Icon(Icons.Default.ManageAccounts, null)
                                    Spacer(Modifier.width(8.dp))
                                    Text("Ouvrir la gestion des comptes")
                                }
                            }
                        }

                        HorizontalDivider(color = Color.White.copy(alpha = 0.05f))

                        SettingsSubSection(
                            title = "Gestion des historiques",
                            icon = Icons.Default.History,
                            isExpanded = expandedSubCategory == "MANAGE_HISTORY",
                            onToggle = { expandedSubCategory = if (expandedSubCategory == "MANAGE_HISTORY") null else "MANAGE_HISTORY" }
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                HistoryCategoryRow("Chaînes TV", Screen.CHANNELS, history, viewModel)
                                HistoryCategoryRow("Films", Screen.MOVIES, history, viewModel)
                                HistoryCategoryRow("Séries", Screen.SERIES, history, viewModel)
                                HistoryCategoryRow("Radios", Screen.RADIO, history, viewModel)

                                ScaledButton(
                                    onClick = { viewModel.clearHistoryForCategory(Screen.CHANNELS, silent = false) // Ou définir une action globale selon besoin
                                              viewModel.clearHistoryForCategory(Screen.MOVIES, silent = true)
                                              viewModel.clearHistoryForCategory(Screen.SERIES, silent = true)
                                              viewModel.clearHistoryForCategory(Screen.RADIO, silent = true) },
                                    colors = ButtonDefaults.buttonColors(containerColor = Color.Red.copy(alpha = 0.8f)),
                                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                                ) {
                                    Icon(Icons.Default.DeleteForever, null)
                                    Spacer(Modifier.width(8.dp))
                                    Text("Tout vider")
                                }
                            }
                        }
                    }
                }
            }

            item {
                SettingsFolder(
                    title = "Sources EPG (Guide TV)",
                    icon = Icons.AutoMirrored.Filled.MenuBook,
                    isExpanded = expandedCategory == "EPG",
                    onClick = { expandedCategory = if (expandedCategory == "EPG") null else "EPG" }
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            "Gérez vos sources XMLTV. Les programmes sont actualisés toutes les 24h.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.Gray
                        )

                        epgSources.forEach { source ->
                            EpgSourceRow(
                                source = source,
                                onToggle = { viewModel.updateEpgSource(source.copy(enabled = !source.enabled)) },
                                onRefresh = { viewModel.forceRefreshEpg(source) },
                                onDelete = { viewModel.deleteEpgSource(source) }
                            )
                        }

                        HorizontalDivider(color = Color.White.copy(alpha = 0.1f))

                        var newSourceName by remember { mutableStateOf("") }
                        var newSourceUrl by remember { mutableStateOf("") }
                        val focusRequester = remember { FocusRequester() }

                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            TvTextField(
                                value = newSourceName,
                                onValueChange = { newSourceName = it },
                                label = "Nom de la source",
                                modifier = Modifier.focusRequester(focusRequester),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next)
                            )
                            TvTextField(
                                value = newSourceUrl,
                                onValueChange = { newSourceUrl = it.trim() },
                                label = "URL XMLTV (.xml ou .xml.gz)",
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done)
                            )
                            ScaledButton(
                                onClick = {
                                    viewModel.addEpgSource(newSourceName, newSourceUrl)
                                    newSourceName = ""
                                    newSourceUrl = ""
                                },
                                enabled = newSourceName.isNotBlank() && newSourceUrl.isNotBlank(),
                                modifier = Modifier.align(Alignment.End)
                            ) {
                                Icon(Icons.Default.Add, null)
                                Spacer(Modifier.width(8.dp))
                                Text("Ajouter")
                            }
                        }
                    }
                }
            }

            item {
                SettingsFolder(
                    title = "Extinction automatique",
                    icon = Icons.Default.Timer,
                    isExpanded = expandedCategory == "SLEEP_TIMER",
                    onClick = { expandedCategory = if (expandedCategory == "SLEEP_TIMER") null else "SLEEP_TIMER" }
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            "Programmez l'arrêt automatique de l'application.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.Gray,
                            modifier = Modifier.padding(bottom = 8.dp)
                        )
                        if (sleepTimerRemaining != null && sleepTimerRemaining!! > 0) {
                            Text(
                                text = "Extinction dans : ${formatDuration(sleepTimerRemaining!!)}",
                                color = if (sleepTimerRemaining!! <= 60000) Color.Red else MaterialTheme.colorScheme.primary,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(bottom = 8.dp)
                            )
                        }
                        var sliderValue by remember(lastSleepDuration) { mutableFloatStateOf(lastSleepDuration?.toFloat() ?: 0f) }
                        if (isTv) {
                            // Télé (07/12/2026) : le curseur glissant prenait aussi haut et bas (bloqué sur la ligne,
                            // et chaque appui sur bas raccourcissait la minuterie de 5 min et la relançait)
                            ReglageNombreTv(
                                titre = "Durée",
                                valeurTexte = if (sliderValue == 0f) "Désactivé" else "${sliderValue.toInt()} minutes",
                                valeur = sliderValue.toInt(),
                                min = 0,
                                max = 120,
                                pas = 5,
                                onChange = { sliderValue = it.toFloat() },
                                onFini = { viewModel.setSleepTimer(if (sliderValue < 5f) null else sliderValue.toInt()) }
                            )
                        } else {
                            Text(text = if (sliderValue == 0f) "Désactivé" else "${sliderValue.toInt()} minutes", color = Color.White, style = MaterialTheme.typography.bodyLarge)
                            Slider(
                                value = sliderValue,
                                onValueChange = { sliderValue = it },
                                onValueChangeFinished = { viewModel.setSleepTimer(if (sliderValue < 5f) null else sliderValue.toInt()) },
                                valueRange = 0f..120f,
                                steps = 23,
                                colors = SliderDefaults.colors(thumbColor = MaterialTheme.colorScheme.primary, activeTrackColor = MaterialTheme.colorScheme.primary)
                            )
                        }
                    }
                }
            }

            item {
                SettingsFolder(
                    title = "Options",
                    icon = Icons.Default.Tune,
                    isExpanded = expandedCategory == "OPTIONS",
                    onClick = { expandedCategory = if (expandedCategory == "OPTIONS") null else "OPTIONS" }
                ) {
                    val langOptions = listOf(
                        "system" to "Langue du système",
                        "fr" to "Français",
                        "en" to "Anglais",
                        "nl" to "Néerlandais",
                        "de" to "Allemand",
                        "es" to "Espagnol"
                    )

                    Column(modifier = Modifier.padding(bottom = 16.dp)) {
                        SettingsSubSection(
                            title = "Lecture",
                            icon = Icons.Default.PlayCircle,
                            isExpanded = expandedSubCategory == "SUB_LECTURE",
                            onToggle = { expandedSubCategory = if (expandedSubCategory == "SUB_LECTURE") null else "SUB_LECTURE" }
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                SettingsNestedItem(
                                    title = "Audio",
                                    icon = Icons.Default.Audiotrack,
                                    isExpanded = expandedNestedLecture == "AUDIO",
                                    onToggle = { expandedNestedLecture = if (expandedNestedLecture == "AUDIO") null else "AUDIO" }
                                ) {
                                    Column(modifier = Modifier.padding(bottom = 8.dp)) {
                                        Text("Choisir la langue audio par défaut.", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                                        Spacer(Modifier.height(8.dp))
                                        langOptions.forEach { (code, label) ->
                                            Row(
                                                modifier = Modifier.fillMaxWidth().clickable { viewModel.setDefaultAudioLang(code) }.padding(vertical = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                RadioButton(selected = defaultAudioLang == code, onClick = { viewModel.setDefaultAudioLang(code) })
                                                Spacer(Modifier.width(8.dp))
                                                Text(label, color = if (defaultAudioLang == code) MaterialTheme.colorScheme.primary else Color.White)
                                            }
                                        }
                                    }
                                }

                                HorizontalDivider(color = Color.White.copy(alpha = 0.05f))

                                SettingsNestedItem(
                                    title = "Vidéo",
                                    icon = Icons.Default.Movie,
                                    isExpanded = expandedNestedLecture == "VIDEO",
                                    onToggle = { expandedNestedLecture = if (expandedNestedLecture == "VIDEO") null else "VIDEO" }
                                ) {
                                    Column(modifier = Modifier.padding(bottom = 8.dp)) {
                                        Text("Choisir la langue de flux par défaut.", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                                        Spacer(Modifier.height(8.dp))
                                        langOptions.forEach { (code, label) ->
                                            Row(
                                                modifier = Modifier.fillMaxWidth().clickable { viewModel.setDefaultVideoLang(code) }.padding(vertical = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                RadioButton(selected = defaultVideoLang == code, onClick = { viewModel.setDefaultVideoLang(code) })
                                                Spacer(Modifier.width(8.dp))
                                                Text(label, color = if (defaultVideoLang == code) MaterialTheme.colorScheme.primary else Color.White)
                                            }
                                        }
                                    }
                                }

                                HorizontalDivider(color = Color.White.copy(alpha = 0.05f))

                                // Télé seulement (07/12/2026, util/RepriseReveil) : la chaîne qui jouait à la mise en
                                // veille repart quand BesoPlayer revient à l'écran. Le téléphone n'a pas cette reprise.
                                if (isTv) {
                                    val relanceReveil by viewModel.relanceReveilTele.collectAsStateWithLifecycle()
                                    LigneInterrupteur(
                                        titre = "Relancer la chaîne au réveil de la télé",
                                        detail = "Si une chaîne jouait quand la télé s'est mise en veille",
                                        coche = relanceReveil,
                                        isTv = isTv,
                                        onChange = { viewModel.setRelanceReveilTele(it) }
                                    )

                                    HorizontalDivider(color = Color.White.copy(alpha = 0.05f))
                                }

                                // Téléphone seulement (11/12/2026, util/PaysageVideo) : paysage dès qu'une vidéo joue,
                                // même rotation automatique coupée. Allumé par défaut (Sébastien, 11/12/2026 14:34).
                                if (!isTv) {
                                    val paysageVideo by viewModel.paysageVideo.collectAsStateWithLifecycle()
                                    LigneInterrupteur(
                                        titre = "Paysage pendant les vidéos",
                                        detail = "Même si la rotation automatique du téléphone est coupée",
                                        coche = paysageVideo != false,
                                        isTv = isTv,
                                        onChange = { viewModel.setPaysageVideo(it) }
                                    )

                                    HorizontalDivider(color = Color.White.copy(alpha = 0.05f))
                                }

                                val autoSkipIntros by viewModel.autoSkipIntros.collectAsStateWithLifecycle(false)
                                LigneInterrupteur(
                                    titre = "Passer automatiquement les intros",
                                    detail = "S'applique si la durée est mémorisée pour la série",
                                    coche = autoSkipIntros,
                                    isTv = isTv,
                                    onChange = { viewModel.setAutoSkipIntros(it) }
                                )

                                HorizontalDivider(color = Color.White.copy(alpha = 0.05f))

                                val autoPlayNext by viewModel.autoPlayNext.collectAsStateWithLifecycle(false)
                                LigneInterrupteur(
                                    titre = "Lire automatiquement l'épisode suivant",
                                    detail = "Enchaîne les épisodes d'une même saison",
                                    coche = autoPlayNext,
                                    isTv = isTv,
                                    onChange = { viewModel.setAutoPlayNext(it) }
                                )

                                if (autoPlayNext) {
                                    HorizontalDivider(color = Color.White.copy(alpha = 0.05f))

                                    val limit by viewModel.consecutiveEpisodesCountLimit.collectAsStateWithLifecycle(0)
                                    val limiteTexte = when (limit) { 0 -> "Illimité"; 1 -> "1 épisode"; else -> "$limit épisodes" }
                                    if (isTv) {
                                        // Télé (07/12/2026, Sébastien : « je n'arrive pas à descendre, il reste bloqué
                                        // sur la ligne ») : le curseur glissant prenait les quatre flèches
                                        ReglageNombreTv(
                                            titre = "Nombre d'épisodes consécutifs",
                                            valeurTexte = limiteTexte,
                                            valeur = limit,
                                            min = 0,
                                            max = 10,
                                            onChange = { viewModel.setConsecutiveEpisodesCountLimit(it) }
                                        )
                                    } else {
                                        Column(modifier = Modifier.padding(vertical = 8.dp)) {
                                            Text("Nombre d'épisodes consécutifs", color = Color.White, style = MaterialTheme.typography.bodyMedium)
                                            Text(limiteTexte, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                            Slider(
                                                value = limit.toFloat(),
                                                onValueChange = { viewModel.setConsecutiveEpisodesCountLimit(it.toInt()) },
                                                valueRange = 0f..10f,
                                                steps = 9
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        HorizontalDivider(color = Color.White.copy(alpha = 0.05f))

                        SettingsSubSection(
                            title = "Lecteur par défaut",
                            icon = Icons.AutoMirrored.Filled.OpenInNew,
                            isExpanded = expandedSubCategory == "SUB_OPEN_WITH",
                            onToggle = { expandedSubCategory = if (expandedSubCategory == "SUB_OPEN_WITH") null else "SUB_OPEN_WITH" }
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Choisissez le lecteur utilisé par défaut pour les vidéos.", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                                installedPlayers.forEach { playerInfo ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth().clickable { viewModel.setDefaultPlayer(playerInfo.packageName) }.padding(vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        RadioButton(selected = defaultPlayer == playerInfo.packageName, onClick = { viewModel.setDefaultPlayer(playerInfo.packageName) })
                                        Spacer(Modifier.width(8.dp))
                                        Text(playerInfo.name, color = if (defaultPlayer == playerInfo.packageName) MaterialTheme.colorScheme.primary else Color.White)
                                    }
                                }
                            }
                        }

                        HorizontalDivider(color = Color.White.copy(alpha = 0.05f))

                        SettingsSubSection(
                            title = "Contrôle Parental",
                            icon = Icons.Default.Security,
                            isExpanded = expandedSubCategory == "SUB_PARENTAL",
                            onToggle = { expandedSubCategory = if (expandedSubCategory == "SUB_PARENTAL") null else "SUB_PARENTAL" }
                        ) {
                            Column {
                                Text("Le code PIN protège l'accès aux catégories restreintes.", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                                Row(modifier = Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(text = if (isParentalUnlocked) "Statut : Déverrouillé" else "Statut : Verrouillé", color = if (isParentalUnlocked) MaterialTheme.colorScheme.primary else Color.Red, style = MaterialTheme.typography.bodyMedium)
                                    if (isParentalUnlocked) { Button(onClick = { viewModel.lockParental() }) { Text("Re-verrouiller") } }
                                }
                            }
                        }

                        HorizontalDivider(color = Color.White.copy(alpha = 0.05f))

                        SettingsSubSection(
                            title = "Caster la vidéo",
                            icon = Icons.Default.Cast,
                            isExpanded = expandedSubCategory == "SUB_CAST",
                            onToggle = { expandedSubCategory = if (expandedSubCategory == "SUB_CAST") null else "SUB_CAST" }
                        ) {
                            Column(modifier = Modifier.padding(bottom = 8.dp)) {
                                Text(
                                    "Envoyez la vidéo vers un autre écran (Chromecast, Android TV, etc.).",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.Gray,
                                    modifier = Modifier.padding(bottom = 8.dp)
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("Rechercher des appareils", color = Color.White)
                                    be.sebo.besoplayer.ui.components.CastButton(
                                        modifier = Modifier.size(48.dp)
                                    )
                                }
                            }
                        }

                        HorizontalDivider(color = Color.White.copy(alpha = 0.05f))

                        SettingsSubSection(
                            title = "Picture-in-Picture (PiP)",
                            icon = Icons.Default.PictureInPicture,
                            isExpanded = expandedSubCategory == "SUB_PIP",
                            onToggle = { expandedSubCategory = if (expandedSubCategory == "SUB_PIP") null else "SUB_PIP" }
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().clickable { viewModel.setPipEnabled(!isPipEnabled) },
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Switch(checked = isPipEnabled, onCheckedChange = { viewModel.setPipEnabled(it) })
                                Spacer(Modifier.width(8.dp))
                                Text("Activer le mode PiP lors de la réduction", color = Color.White)
                            }
                        }

                        HorizontalDivider(color = Color.White.copy(alpha = 0.05f))

                        SettingsSubSection(
                            title = "Mode TV",
                            icon = Icons.Default.Tv,
                            isExpanded = expandedSubCategory == "SUB_TV_MODE",
                            onToggle = { expandedSubCategory = if (expandedSubCategory == "SUB_TV_MODE") null else "SUB_TV_MODE" }
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    "Forcer l'affichage et la navigation TV ou Mobile (nécessite un redémarrage de l'application).",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.Gray
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    listOf("ask" to "Demander au démarrage", "system" to "Automatique", "forced_tv" to "Mode TV", "forced_mobile" to "Mode Mobile").forEach { (code, label) ->
                                        FilterChip(
                                            selected = tvModeOverride == code,
                                            onClick = { viewModel.setTvModeOverride(code) },
                                            label = { Text(label) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item {
                SettingsFolder(
                    title = "Options avancées",
                    icon = Icons.Default.SettingsSuggest,
                    isExpanded = expandedCategory == "ADVANCED_OPTIONS",
                    onClick = { expandedCategory = if (expandedCategory == "ADVANCED_OPTIONS") null else "ADVANCED_OPTIONS" }
                ) {
                    Column(modifier = Modifier.padding(bottom = 16.dp)) {
                        if (!isTv) {
                            SettingsSubSection(
                                title = "Barre de menu",
                                icon = Icons.Default.Menu,
                                isExpanded = expandedSubCategory == "SUB_MENU_BAR",
                                onToggle = {
                                    expandedSubCategory =
                                        if (expandedSubCategory == "SUB_MENU_BAR") null else "SUB_MENU_BAR"
                                }
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        "Position de la barre de navigation principale.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.Gray
                                    )
                                    val currentPos by viewModel.menuPosition.collectAsStateWithLifecycle()
                                    listOf(
                                        be.sebo.besoplayer.viewmodel.MenuPosition.LEFT to "Gauche",
                                        be.sebo.besoplayer.viewmodel.MenuPosition.TOP to "Haut",
                                        be.sebo.besoplayer.viewmodel.MenuPosition.RIGHT to "Droite",
                                        be.sebo.besoplayer.viewmodel.MenuPosition.BOTTOM to "Bas"
                                    ).forEach { (pos, label) ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth().clickable { viewModel.setMenuPosition(pos) }
                                                .padding(vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            RadioButton(
                                                selected = currentPos == pos,
                                                onClick = { viewModel.setMenuPosition(pos) })
                                            Spacer(Modifier.width(8.dp))
                                            Text(
                                                label,
                                                color = if (currentPos == pos) MaterialTheme.colorScheme.primary else Color.White
                                            )
                                        }
                                    }
                                }
                            }

                            HorizontalDivider(color = Color.White.copy(alpha = 0.05f))
                        }

                        SettingsSubSection(
                            title = "Paramètres DNS (DoH)",
                            icon = Icons.Default.Dns,
                            isExpanded = expandedSubCategory == "SUB_DNS",
                            onToggle = { expandedSubCategory = if (expandedSubCategory == "SUB_DNS") null else "SUB_DNS" }
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                    StatusLegend(color = Color.Green, label = "Actif")
                                    StatusLegend(color = Color.Yellow, label = "Secours")
                                    StatusLegend(color = Color.White, label = "Système")
                                }
                                if (hiddenDnsProviders.isNotEmpty() || customDnsProviders.isNotEmpty()) {
                                    TextButton(onClick = { viewModel.resetDnsToDefaults() }, modifier = Modifier.align(Alignment.End)) {
                                        Text("Réinitialiser", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                                var newHostname by remember { mutableStateOf("") }
                                be.sebo.besoplayer.data.network.DnsProvider.entries.filter { it != be.sebo.besoplayer.data.network.DnsProvider.SYSTEM }.forEach { provider ->
                                    if (!hiddenDnsProviders.contains(provider.name)) {
                                        val isSelected = selectedDnsId == provider.name
                                        DnsOptionRow(name = provider.displayName, description = provider.url, isSelected = isSelected, isActive = isSelected && !isDnsFallbackActive, isFallback = isSelected && isDnsFallbackActive, onSelect = { viewModel.setDnsProvider(provider.name) }, onEdit = { newHostname = provider.url?.substringAfter("://")?.substringBefore("/") ?: "" }, onDelete = { viewModel.removeDnsProvider(provider.name) })
                                    }
                                }
                                customDnsProviders.forEach { hostname ->
                                    val isSelected = selectedDnsId == hostname
                                    DnsOptionRow(name = hostname, description = "Source personnalisée", isSelected = isSelected, isActive = isSelected && !isDnsFallbackActive, isFallback = isSelected && isDnsFallbackActive, onSelect = { viewModel.setDnsProvider(hostname) }, onEdit = { newHostname = hostname }, onDelete = { viewModel.removeDnsProvider(hostname) })
                                }
                                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TvTextField(value = newHostname, onValueChange = { newHostname = it.trim().lowercase().filter { char -> char.isLetterOrDigit() || char == '.' || char == '-' } }, label = "Ajouter un hôte", modifier = Modifier.weight(1f), trailingIcon = { if (newHostname.contains(".")) { IconButton(onClick = { viewModel.addCustomDns(newHostname); newHostname = "" }) { Icon(imageVector = if (customDnsProviders.contains(newHostname)) Icons.Default.Check else Icons.Default.Add, contentDescription = null, tint = MaterialTheme.colorScheme.primary) } } })
                                }
                                val isSystemSelected = selectedDnsId == be.sebo.besoplayer.data.network.DnsProvider.SYSTEM.name
                                DnsOptionRow(name = be.sebo.besoplayer.data.network.DnsProvider.SYSTEM.displayName, description = "DNS de votre connexion Android", isSelected = isSystemSelected, isActive = isSystemSelected, isSystem = true, onSelect = { viewModel.setDnsProvider(be.sebo.besoplayer.data.network.DnsProvider.SYSTEM.name) })
                            }
                        }

                        HorizontalDivider(color = Color.White.copy(alpha = 0.05f))

                        SettingsSubSection(
                            title = "Comptes Externes",
                            icon = Icons.Default.CloudSync,
                            isExpanded = expandedSubCategory == "SUB_EXTERNAL",
                            onToggle = { expandedSubCategory = if (expandedSubCategory == "SUB_EXTERNAL") null else "SUB_EXTERNAL" }
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("Trakt.tv", style = MaterialTheme.typography.titleSmall, color = Color.White)
                                    // Avec la clé intégrée à BesoPlayer, on se connecte directement ; la saisie d'une
                                    // clé personnelle reste possible derrière « Utiliser ma propre clé Trakt ».
                                    var traktClePerso by remember { mutableStateOf(false) }
                                    // Code QR dans une fenêtre au-dessus des réglages (FenetreCodeTrakt, 23/11/2026).
                                    var traktFenetre by remember { mutableStateOf(false) }
                                    var traktAttenteConnexion by remember { mutableStateOf(false) }
                                    val traktFocusDeconnexion = remember { FocusRequester() }
                                    // Connexion validée : la fenêtre se ferme et le bouton « Connexion rapide » disparaît.
                                    // Sur la télé, le curseur passe sur « Se déconnecter » au lieu de se perdre.
                                    LaunchedEffect(isTraktLoggedIn) {
                                        if (isTraktLoggedIn && traktAttenteConnexion) {
                                            traktAttenteConnexion = false
                                            traktFenetre = false
                                            if (isTv) {
                                                kotlinx.coroutines.delay(100)
                                                runCatching { traktFocusDeconnexion.requestFocus() }
                                            }
                                        }
                                    }
                                    if (!traktHasKey || (traktClePerso && !traktHasCustomKey)) {
                                        TextButton(
                                            onClick = {
                                                val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://trakt.tv/oauth/applications/new"))
                                                context.startActivity(intent)
                                            },
                                            modifier = Modifier.fillMaxWidth(),
                                            contentPadding = PaddingValues(0.dp)
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Icon(Icons.AutoMirrored.Filled.HelpOutline, null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(8.dp))
                                                Text(
                                                    "Comment obtenir une clé Trakt ?",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                        }
                                        Text("Créez une application sur trakt.tv avec l'adresse de redirection urn:ietf:wg:oauth:2.0:oob, puis copiez son identifiant client et son secret client.", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                                        var newTraktId by remember { mutableStateOf("") }
                                        var newTraktSecret by remember { mutableStateOf("") }
                                        TvTextField(value = newTraktId, onValueChange = { newTraktId = it.trim() }, label = "Identifiant client Trakt (Client ID)", modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next))
                                        TvTextField(value = newTraktSecret, onValueChange = { newTraktSecret = it.trim() }, label = "Secret client Trakt (Client Secret)", modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done))
                                        ScaledButton(onClick = { viewModel.saveTraktClientCredentials(newTraktId, newTraktSecret); newTraktId = ""; newTraktSecret = ""; traktClePerso = false }, enabled = newTraktId.length > 20 && newTraktSecret.length > 20, modifier = Modifier.fillMaxWidth()) { Text("Valider la clé") }
                                        if (traktHasKey) {
                                            TextButton(onClick = { traktClePerso = false; newTraktId = ""; newTraktSecret = "" }, modifier = Modifier.fillMaxWidth()) { Text("Annuler") }
                                        }
                                    } else {
                                        if (traktHasCustomKey) {
                                            Text("Clé personnelle active : ••${traktKeyHint ?: ""} ✅", color = Color.Green, style = MaterialTheme.typography.bodySmall)
                                            ScaledButton(onClick = { viewModel.clearTraktClientCredentials() }, modifier = Modifier.fillMaxWidth()) {
                                                Text(if (viewModel.traktHasBuiltInKey) "Revenir à la clé de BesoPlayer" else "Supprimer la clé")
                                            }
                                        }
                                        if (isTraktLoggedIn) {
                                            Text("Connecté ✅", color = Color.Green, style = MaterialTheme.typography.bodySmall)
                                            ScaledButton(onClick = { viewModel.logoutFromTrakt() }, modifier = Modifier.fillMaxWidth().focusRequester(traktFocusDeconnexion)) { Text("Se déconnecter") }
                                        } else {
                                            // Ce bouton reste en place pendant l'attente : à la fermeture de la fenêtre, le curseur
                                            // de la télé le retrouve, et il rouvre le même code tant que Trakt l'attend.
                                            ScaledButton(
                                                onClick = {
                                                    traktFenetre = true
                                                    traktAttenteConnexion = true
                                                    if (traktDeviceCode == null) viewModel.startTraktDeviceAuth()
                                                },
                                                modifier = Modifier.fillMaxWidth(),
                                                shape = RoundedCornerShape(8.dp)
                                            ) {
                                                Icon(Icons.Default.QrCode, null)
                                                Spacer(Modifier.width(8.dp))
                                                Text(if (traktDeviceCode == null) "Connexion rapide (QR Code)" else "Afficher le code QR")
                                            }
                                            val codeTrakt = traktDeviceCode
                                            if (codeTrakt != null) {
                                                Text("Code en attente de validation sur Trakt…", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                                                if (traktFenetre) {
                                                    FenetreCodeTrakt(
                                                        adresse = codeTrakt.verificationUrl,
                                                        codeUtilisateur = codeTrakt.userCode,
                                                        imageCode = traktQrCode,
                                                        isTv = isTv,
                                                        onNouveauCode = { viewModel.startTraktDeviceAuth() },
                                                        onFermer = { traktFenetre = false }
                                                    )
                                                }
                                            } else {
                                                Spacer(Modifier.height(8.dp))
                                                Text("Ou méthode manuelle :", style = MaterialTheme.typography.labelSmall, color = Color.Gray)

                                                ScaledButton(onClick = { val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(viewModel.traktAuthUrl)); context.startActivity(intent) }, modifier = Modifier.fillMaxWidth()) { Text("1. Obtenir le code") }
                                                var authCode by remember { mutableStateOf("") }
                                                TvTextField(value = authCode, onValueChange = { authCode = it.trim() }, label = "2. Coller le code", modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done))
                                                ScaledButton(onClick = { viewModel.loginToTrakt(authCode) }, enabled = authCode.length > 5, modifier = Modifier.fillMaxWidth()) { Text("3. Valider la connexion") }
                                            }
                                        }
                                        if (!traktHasCustomKey && !isTraktLoggedIn && traktDeviceCode == null) {
                                            TextButton(onClick = { traktClePerso = true }, modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(0.dp)) {
                                                Text("Utiliser ma propre clé Trakt", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                                            }
                                        }
                                    }
                                }
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("TheMovieDB (TMDB)", style = MaterialTheme.typography.titleSmall, color = Color.White)
                                    // Avec la clé intégrée à BesoPlayer, rien à saisir ; une clé personnelle reste possible
                                    // derrière « Utiliser ma propre clé TMDB ».
                                    var tmdbClePerso by remember { mutableStateOf(false) }
                                    if (!tmdbCustomKey.isNullOrBlank()) {
                                        Text("Clé personnelle active : ••${tmdbCustomKey!!.takeLast(4)} ✅", color = Color.Green, style = MaterialTheme.typography.bodySmall)
                                        ScaledButton(onClick = { viewModel.clearTmdbApiKey() }, modifier = Modifier.fillMaxWidth()) {
                                            Text(if (viewModel.tmdbHasBuiltInKey) "Revenir à la clé de BesoPlayer" else "Supprimer la clé")
                                        }
                                    } else if (viewModel.tmdbHasBuiltInKey && !tmdbClePerso) {
                                        Text("Affiches, fiches et tendances actives ✅", color = Color.Green, style = MaterialTheme.typography.bodySmall)
                                        TextButton(onClick = { tmdbClePerso = true }, modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(0.dp)) {
                                            Text("Utiliser ma propre clé TMDB", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                                        }
                                    } else {
                                        TextButton(
                                            onClick = { 
                                                val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://developer.themoviedb.org/docs/getting-started"))
                                                context.startActivity(intent)
                                            },
                                            modifier = Modifier.fillMaxWidth(),
                                            contentPadding = PaddingValues(0.dp)
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Icon(Icons.AutoMirrored.Filled.HelpOutline, null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(8.dp))
                                                Text(
                                                    "Comment obtenir une clé API TMDB ?",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                        }
                                        var newKey by remember { mutableStateOf("") }
                                        TvTextField(value = newKey, onValueChange = { newKey = it.trim() }, label = "Clé API TMDB", modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done))
                                        ScaledButton(onClick = { viewModel.saveTmdbApiKey(newKey); newKey = ""; tmdbClePerso = false }, enabled = newKey.length > 20, modifier = Modifier.fillMaxWidth()) { Text("Valider la clé") }
                                        if (viewModel.tmdbHasBuiltInKey) {
                                            TextButton(onClick = { tmdbClePerso = false; newKey = "" }, modifier = Modifier.fillMaxWidth()) { Text("Annuler") }
                                        }
                                    }
                                }
                            }
                        }

                        HorizontalDivider(color = Color.White.copy(alpha = 0.05f))

                        // Fenêtre du rapport de plantage au démarrage (27/11/2026, demande de Sébastien).
                        // Propre à cet appareil : couper sur la télé ne la coupe pas sur le téléphone.
                        SettingsSubSection(
                            title = "Rapport de plantage",
                            icon = Icons.Default.BugReport,
                            isExpanded = expandedSubCategory == "SUB_CRASH_REPORT",
                            onToggle = { expandedSubCategory = if (expandedSubCategory == "SUB_CRASH_REPORT") null else "SUB_CRASH_REPORT" }
                        ) {
                            val afficherRapport by viewModel.showCrashReportOnStartup.collectAsStateWithLifecycle(true)
                            Row(
                                modifier = Modifier.fillMaxWidth().clickable { viewModel.setShowCrashReportOnStartup(!afficherRapport) }.padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Switch(checked = afficherRapport, onCheckedChange = { viewModel.setShowCrashReportOnStartup(it) })
                                Spacer(Modifier.width(12.dp))
                                Column {
                                    Text("Afficher le rapport au démarrage", color = Color.White)
                                    Text(
                                        "Après une fermeture imprévue, le rapport s'ouvre au démarrage suivant. " +
                                            "Coupé, il reste gardé sur cet appareil et s'affichera si vous le réactivez.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.Gray
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item {
                SettingsFolder(
                    title = "Sauvegarde & Restauration",
                    icon = Icons.Default.Backup,
                    isExpanded = expandedCategory == "BACKUP",
                    onClick = { expandedCategory = if (expandedCategory == "BACKUP") null else "BACKUP" }
                ) {
                    Column(modifier = Modifier.padding(bottom = 16.dp)) {
                        Text(
                            "Exportez vos comptes et réglages vers un fichier .json.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.Gray,
                            modifier = Modifier.padding(16.dp)
                        )

                        SettingsSubSection(
                            title = "Sélection des comptes",
                            icon = Icons.Default.AccountCircle,
                            isExpanded = expandedSubCategory == "BACKUP_ACCOUNTS",
                            onToggle = { expandedSubCategory = if (expandedSubCategory == "BACKUP_ACCOUNTS") null else "BACKUP_ACCOUNTS" }
                        ) {
                            Column(modifier = Modifier.padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (allAccounts.isNotEmpty()) {
                                    val allSelected = selectedAccountIds.size == allAccounts.size
                                    BackupOptionRow("Tout sélectionner", allSelected) { checked ->
                                        selectedAccountIds.clear()
                                        if (checked) {
                                            selectedAccountIds.addAll(allAccounts.map { it.id })
                                        }
                                    }

                                    HorizontalDivider(color = Color.White.copy(alpha = 0.05f), modifier = Modifier.padding(vertical = 4.dp))
                                    
                                    allAccounts.forEach { account ->
                                        BackupOptionRow(account.name, selectedAccountIds.contains(account.id)) { checked ->
                                            if (checked) selectedAccountIds.add(account.id) else selectedAccountIds.remove(account.id)
                                        }
                                    }
                                } else {
                                    Text("Aucun compte configuré.", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                                }
                            }
                        }

                        HorizontalDivider(color = Color.White.copy(alpha = 0.05f))

                        SettingsSubSection(
                            title = "Options de sauvegarde",
                            icon = Icons.Default.Tune,
                            isExpanded = expandedSubCategory == "BACKUP_OPTIONS",
                            onToggle = { expandedSubCategory = if (expandedSubCategory == "BACKUP_OPTIONS") null else "BACKUP_OPTIONS" }
                        ) {
                            Column(modifier = Modifier.padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                BackupOptionRow("Favoris", includeFavorites) { includeFavorites = it }
                                BackupOptionRow("Sources EPG", includeEpg) { includeEpg = it }
                                BackupOptionRow("Paramètres DNS", includeDns) { includeDns = it }
                                BackupOptionRow("Connexion Trakt", includeTrakt) { includeTrakt = it }
                                BackupOptionRow("Clé API TMDB", includeTmdb) { includeTmdb = it }
                                BackupOptionRow("Éléments vus (Historique)", includeHistory) { includeHistory = it }
                                BackupOptionRow("Éléments en cours (Reprise)", includeProgress) { includeProgress = it }
                                BackupOptionRow("Radios personnalisées", includeRadios) { includeRadios = it }
                            }
                        }

                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ScaledButton(onClick = { 
                                    if (isTv) {
                                        // Sur TV, on évite le sélecteur système qui manque souvent
                                        viewModel.exportToLocal(
                                            selectedAccountIds = selectedAccountIds.toSet(),
                                            includeEpg = includeEpg,
                                            includeFavorites = includeFavorites,
                                            includeDns = includeDns,
                                            includeTrakt = includeTrakt,
                                            includeTmdb = includeTmdb,
                                            includeHistory = includeHistory,
                                            includeProgress = includeProgress,
                                            includeRadios = includeRadios
                                        )
                                    } else {
                                        try {
                                            exportLauncher.launch("BesoPlayer_Backup.json") 
                                        } catch (e: Exception) {
                                            viewModel.exportToLocal(
                                                selectedAccountIds = selectedAccountIds.toSet(),
                                                includeEpg = includeEpg,
                                                includeFavorites = includeFavorites,
                                                includeDns = includeDns,
                                                includeTrakt = includeTrakt,
                                                includeTmdb = includeTmdb,
                                                includeHistory = includeHistory,
                                                includeProgress = includeProgress,
                                                includeRadios = includeRadios
                                            )
                                        }
                                    }
                                }, modifier = Modifier.weight(1f)) {
                                    Icon(Icons.Default.Save, null)
                                    Spacer(Modifier.width(8.dp))
                                    Text("Exporter")
                                }
                                ScaledButton(onClick = { 
                                    if (isTv) {
                                        // Sur TV, on utilise directement le dossier local
                                        viewModel.importFromLocal()
                                    } else {
                                        try {
                                            importLauncher.launch(arrayOf("application/json"))
                                        } catch (e: Exception) {
                                            viewModel.importFromLocal()
                                        }
                                    }
                                }, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary)) {
                                    Icon(Icons.Default.UploadFile, null)
                                    Spacer(Modifier.width(8.dp))
                                    Text("Importer")
                                }
                            }

                            if (isTv) {
                                Text(
                                    "Astuce TV : Si le sélecteur ne s'ouvre pas, placez votre fichier dans le dossier 'Downloads/BesoPlayer' de votre appareil.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.Gray
                                )
                            }
                        }

                        if (isTv) {
                            HorizontalDivider(color = Color.White.copy(alpha = 0.1f))

                            SettingsSubSection(
                                title = "Synchronisation",
                                icon = Icons.Default.Sync,
                                isExpanded = expandedSubCategory == "SYNC",
                                onToggle = { expandedSubCategory = if (expandedSubCategory == "SYNC") null else "SYNC" }
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            "Statut : ",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = Color.Gray
                                        )
                                        Text(
                                            if (isBesoLinkServerActive) "PRÊT ✅" else "INACTIF ❌",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (isBesoLinkServerActive) Color.Green else Color.Red,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Spacer(Modifier.width(16.dp))
                                        IconButton(
                                            onClick = { viewModel.restartBesoLinkServer() },
                                            modifier = Modifier.size(24.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Refresh,
                                                contentDescription = "Redémarrer le serveur",
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }

                                    Text(
                                        "Scannez ce QR Code avec votre smartphone pour envoyer une sauvegarde directement à cette TV.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.Gray
                                    )

                                    syncQrCode?.let { code ->
                                        Box(
                                            modifier = Modifier
                                                .size(200.dp)
                                                .background(Color.White)
                                                .padding(8.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            // Fabriqué sur l'appareil (CodeQr) : rien à charger, bords nets.
                                            Image(
                                                bitmap = remember(code) { code.asImageBitmap() },
                                                contentDescription = "QR Code Synchronisation",
                                                filterQuality = androidx.compose.ui.graphics.FilterQuality.None,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        }
                                        Text(
                                            "IP : ${DeviceUtils.getLocalIpAddress() ?: "Inconnue"}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color.White.copy(alpha = 0.5f)
                                        )
                                    } ?: run {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            if (!isBesoLinkServerActive) {
                                                Text("Le serveur BesoLink est arrêté.", color = Color.Red, style = MaterialTheme.typography.bodySmall)
                                                Text("Cliquez sur l'icône rafraîchir pour forcer le démarrage.", color = Color.Gray, style = MaterialTheme.typography.labelSmall)
                                            } else if (DeviceUtils.getLocalIpAddress() == null) {
                                                Text("Pas de connexion réseau détectée ⚠️", color = Color.Yellow, style = MaterialTheme.typography.bodySmall)
                                                Text("Connectez votre TV au Wi-Fi ou Ethernet.", color = Color.Gray, style = MaterialTheme.typography.labelSmall)
                                            } else {
                                                CircularProgressIndicator(modifier = Modifier.size(32.dp))
                                                Spacer(Modifier.height(8.dp))
                                                Text("Génération du QR Code...", color = Color.Gray)
                                            }
                                        }
                                    }
                                }
                            }

                            // Appareils appairés (24/11/2026) : seuls eux peuvent piloter cette TV ; « Oublier » les retire
                            be.sebo.besoplayer.ui.components.AppareilsAppaires(besoLink = viewModel.besoLink, isTv = true)
                        } else {
                            HorizontalDivider(color = Color.White.copy(alpha = 0.1f))

                            // La télécommande s'ouvre en plein écran par la navigation, comme depuis l'écran « Lecture
                            // sur votre TV ». Avant, elle était dessinée ici même, dans un élément de la liste des
                            // réglages (hauteur illimitée) : son défilement vertical faisait planter l'appli à chaque
                            // appui (journal du S25, 24/11/2026 18:56 : « Vertically scrollable component was measured
                            // with an infinity maximum height constraints »). La croix et Retour ramènent aux réglages.

                            Text(
                                "Télécommande & Sync",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(vertical = 8.dp)
                            )

                            ScaledButton(
                                onClick = { viewModel.navigateTo(Screen.REMOTE_CONTROL) },
                                modifier = Modifier.fillMaxWidth(),
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.8f)),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Icon(Icons.Default.SettingsRemote, null)
                                Spacer(Modifier.width(8.dp))
                                Text("Ouvrir la télécommande")
                            }

                            // Appareils appairés (24/11/2026) : la liaison avec eux est chiffrée ; « Oublier » les retire
                            be.sebo.besoplayer.ui.components.AppareilsAppaires(besoLink = viewModel.besoLink, isTv = false)

                            Spacer(modifier = Modifier.height(16.dp))

                            // --- SECTION ENVOYER ---
                            SettingsSubSection(
                                title = "Envoyer vers un autre appareil",
                                icon = Icons.Default.Backup,
                                isExpanded = expandedSubCategory == "SEND",
                                onToggle = { expandedSubCategory = if (expandedSubCategory == "SEND") null else "SEND" }
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Text(
                                        "Envoyez vos comptes, favoris et réglages vers une TV ou un autre smartphone.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.Gray
                                    )

                                    ScaledButton(
                                        onClick = { viewModel.scanQrCodeSync() },
                                        modifier = Modifier.fillMaxWidth(),
                                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.8f)),
                                        shape = RoundedCornerShape(8.dp)
                                    ) {
                                        Icon(Icons.Default.QrCodeScanner, null)
                                        Spacer(Modifier.width(8.dp))
                                        Text("Scanner le QR Code de l'autre appareil")
                                    }
                                    
                                    var manualIp by remember { mutableStateOf("") }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        TvTextField(
                                            value = manualIp,
                                            onValueChange = { manualIp = it.trim().filter { char -> char.isDigit() || char == '.' } },
                                            label = "IP de l'autre appareil",
                                            modifier = Modifier.weight(1f),
                                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done)
                                        )
                                        ScaledButton(
                                            onClick = { 
                                                viewModel.syncAllData(manualIp, 8080)
                                            },
                                            enabled = manualIp.split(".").size == 4,
                                            modifier = Modifier.height(56.dp)
                                        ) {
                                            Icon(Icons.AutoMirrored.Filled.Send, null)
                                        }
                                    }
                                    
                                    Text(
                                        "Entrez l'IP affichée sur l'autre appareil si le scan de QR Code ne fonctionne pas.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.Gray
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(8.dp))

                            // --- SECTION RECEVOIR ---
                            SettingsSubSection(
                                title = "Recevoir d'un autre appareil",
                                icon = Icons.Default.Sync,
                                isExpanded = expandedSubCategory == "RECEIVE",
                                onToggle = { expandedSubCategory = if (expandedSubCategory == "RECEIVE") null else "RECEIVE" }
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        "Activez la synchronisation entrante pour que cet appareil puisse recevoir des données.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.Gray,
                                        modifier = Modifier.align(Alignment.Start)
                                    )

                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            "Statut du récepteur : ",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = Color.Gray
                                        )
                                        Text(
                                            if (isBesoLinkServerActive) "PRÊT ✅" else "INACTIF ❌",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (isBesoLinkServerActive) Color.Green else Color.Red,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Spacer(Modifier.weight(1f))
                                        
                                        Switch(
                                            checked = isBesoLinkServerActive,
                                            onCheckedChange = { active ->
                                                if (active) {
                                                    viewModel.restartBesoLinkServer()
                                                } else {
                                                    viewModel.stopBesoLinkServer()
                                                }
                                            }
                                        )
                                    }

                                    if (isBesoLinkServerActive) {
                                        syncQrCode?.let { code ->
                                            Box(
                                                modifier = Modifier
                                                    .size(200.dp)
                                                    .background(Color.White)
                                                    .padding(8.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                // Fabriqué sur l'appareil (CodeQr) : rien à charger, bords nets.
                                                Image(
                                                    bitmap = remember(code) { code.asImageBitmap() },
                                                    contentDescription = "QR Code Synchronisation",
                                                    filterQuality = androidx.compose.ui.graphics.FilterQuality.None,
                                                    modifier = Modifier.fillMaxSize()
                                                )
                                            }
                                            Text(
                                                "IP de cet appareil : ${DeviceUtils.getLocalIpAddress() ?: "Inconnue"}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Color.White.copy(alpha = 0.5f)
                                            )
                                        } ?: run {
                                            if (DeviceUtils.getLocalIpAddress() == null) {
                                                Text("Pas de connexion réseau détectée ⚠️", color = Color.Yellow, style = MaterialTheme.typography.bodySmall)
                                                Text("Connectez votre appareil au Wi-Fi.", color = Color.Gray, style = MaterialTheme.typography.labelSmall)
                                            } else {
                                                CircularProgressIndicator(modifier = Modifier.size(32.dp))
                                                Spacer(Modifier.height(8.dp))
                                                Text("Génération du QR Code...", color = Color.Gray)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        
                        Spacer(modifier = Modifier.height(8.dp))
                        
                        ScaledButton(
                            onClick = { showResetDialog = true },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = Color.Red.copy(alpha = 0.7f)),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Icon(Icons.Default.Refresh, null)
                            Spacer(Modifier.width(8.dp))
                            Text("Réinitialiser l'application")
                        }
                    }
                }
            }

            item {
                SettingsFolder(
                    title = "À propos",
                    icon = Icons.Default.Info,
                    isExpanded = expandedCategory == "ABOUT",
                    onClick = { expandedCategory = if (expandedCategory == "ABOUT") null else "ABOUT" }
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Image(
                            // Logo à sa taille (320 px pour 80 dp), dans un dossier sans densité : avant le 26/11/2026,
                            // le logo de 1024 px, rangé comme pour les écrans les moins fins, était agrandi par Android
                            // avant l'affichage (environ 17 Mo de mémoire sur une télé, plus de 30 Mo sur un téléphone).
                            // Pas l'icône de l'appli : painterResource ne sait pas dessiner une icône adaptative.
                            painter = painterResource(id = R.drawable.logo_besoplayer),
                            contentDescription = "Logo BesoPlayer",
                            modifier = Modifier
                                .size(80.dp)
                                .clip(RoundedCornerShape(16.dp))
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(text = "BesoPlayer", style = MaterialTheme.typography.titleLarge, color = Color.White)
                        // Numéro lu dans l'appli elle-même (versionName de build.gradle.kts), plus écrit en dur :
                        // « À propos » affichait encore 0.95 après le passage en 0.96 (Sébastien, 25/11/2026).
                        // Depuis la 1.0, versionName ne contient que le numéro : « Version 1.0 » sous le nom.
                        Text(text = "Version ${be.sebo.besoplayer.BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                        // Mises à jour automatiques (11/12/2026, util/MiseAJour) : depuis le dépôt public
                        // sebo1982/BesoPlayer (depuis la 1.0.19). Absent des versions d'essai et du banc.
                        if (viewModel.majPossible) {
                            val etatMaj by viewModel.etatMiseAJour.collectAsStateWithLifecycle()
                            val majAuto by viewModel.majAuto.collectAsStateWithLifecycle()
                            val controle = viewModel.dernierControleMiseAJour().takeIf { it > 0L }?.let {
                                SimpleDateFormat("dd/MM 'à' HH:mm", Locale.FRANCE).format(java.util.Date(it))
                            }
                            val sansConfirmation = viewModel.majSansConfirmation
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = be.sebo.besoplayer.util.MiseAJour.texteEtat(etatMaj, controle, sansConfirmation),
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.8f),
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            val occupe = etatMaj is be.sebo.besoplayer.util.MiseAJour.Etat.Verification ||
                                etatMaj is be.sebo.besoplayer.util.MiseAJour.Etat.Telechargement ||
                                etatMaj is be.sebo.besoplayer.util.MiseAJour.Etat.Installation
                            val prete = etatMaj as? be.sebo.besoplayer.util.MiseAJour.Etat.Prete
                            if (prete != null) {
                                BoutonFenetre(
                                    "Installer la version ${prete.numero}",
                                    onClick = { viewModel.installerMiseAJour() },
                                    principal = true
                                )
                            } else {
                                BoutonFenetre(
                                    "Rechercher une mise à jour",
                                    onClick = { viewModel.verifierMiseAJour() },
                                    actif = !occupe
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            LigneInterrupteur(
                                titre = "Mises à jour automatiques",
                                // Selon l'appareil, pas selon téléphone ou télé : une télé Android 12+ s'installe seule
                                detail = if (sansConfirmation) "Les nouvelles versions s'installent seules quand rien ne joue"
                                    else "Les nouvelles versions se téléchargent seules ; Android demande de confirmer l'installation",
                                coche = majAuto,
                                isTv = isTv,
                                onChange = { viewModel.setMajAuto(it) }
                            )
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "Pour le plaisir de partager ;-)",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.7f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsSubSection(
    title: String,
    icon: ImageVector,
    isExpanded: Boolean,
    onToggle: () -> Unit,
    content: @Composable () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (isFocused) 1.05f else 1f, label = "scale")
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { isFocused = it.isFocused }
                .scale(scale)
                .clickable { onToggle() }
                .background(
                    // Sous le curseur : fond blanc, texte et icônes noirs (08/12/2026, CurseurTv ; avant gris lavande
                    // clair et texte blanc, peu lisible)
                    if (isFocused) CurseurTv.fond else Color.Transparent,
                    RoundedCornerShape(8.dp)
                )
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, null, tint = if (isFocused) CurseurTv.texte else MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(12.dp))
            Text(title, style = MaterialTheme.typography.titleSmall, color = if (isFocused) CurseurTv.texte else Color.White, fontWeight = if (isFocused) FontWeight.ExtraBold else FontWeight.Normal, modifier = Modifier.weight(1f))
            Icon(
                imageVector = if (isExpanded) Icons.Default.KeyboardArrowUp else Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = if (isFocused) CurseurTv.texte else Color.Gray,
                modifier = Modifier.size(20.dp)
            )
        }
        AnimatedVisibility(
            visible = isExpanded,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                content()
            }
        }
    }
}

@Composable
private fun SettingsNestedItem(
    title: String,
    icon: ImageVector,
    isExpanded: Boolean,
    onToggle: () -> Unit,
    content: @Composable () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (isFocused) 1.05f else 1f, label = "scale")
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { isFocused = it.isFocused }
                .scale(scale)
                .clickable { onToggle() }
                .background(
                    // Sous le curseur : fond blanc, texte et icônes noirs (08/12/2026, CurseurTv ; avant rose à 60 %)
                    if (isFocused) CurseurTv.fond else Color.Transparent,
                    RoundedCornerShape(8.dp)
                )
                .padding(vertical = 12.dp, horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, null, tint = if (isFocused) CurseurTv.texte else MaterialTheme.colorScheme.secondary, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(12.dp))
            Text(title, style = MaterialTheme.typography.bodyMedium, color = if (isFocused) CurseurTv.texte else Color.White, fontWeight = if (isFocused) FontWeight.Bold else FontWeight.Normal, modifier = Modifier.weight(1f))
            Icon(
                imageVector = if (isExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                contentDescription = null,
                tint = if (isFocused) CurseurTv.texte else Color.Gray,
                modifier = Modifier.size(18.dp)
            )
        }
        AnimatedVisibility(
            visible = isExpanded,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Box(modifier = Modifier.padding(start = 12.dp)) {
                content()
            }
        }
    }
}

@Composable
private fun HistoryCategoryRow(
    label: String,
    screen: Screen,
    history: List<be.sebo.besoplayer.data.model.PlaylistItem>,
    viewModel: PlayerViewModel
) {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (isFocused) 1.05f else 1f, label = "scale")
    val count = remember(history, screen) {
        history.filter { item ->
            when (screen) {
                Screen.CHANNELS -> !viewModel.isMovieItem(item) && !viewModel.isSeriesItem(item) && !item.id.startsWith("radio_") && !item.isRadio
                Screen.MOVIES -> viewModel.isMovieItem(item)
                Screen.SERIES -> viewModel.isSeriesItem(item)
                Screen.RADIO -> item.id.startsWith("radio_") || item.isRadio
                else -> false
            }
        }.size
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { isFocused = it.isFocused }
            .scale(scale),
        color = if (isFocused) Color.White.copy(alpha = 0.1f) else Color.Transparent,
        shape = RoundedCornerShape(8.dp),
        border = if (isFocused) BorderStroke(2.dp, Color.White) else null
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(label, color = if (isFocused) MaterialTheme.colorScheme.primary else Color.White, style = MaterialTheme.typography.bodyLarge, fontWeight = if (isFocused) FontWeight.Bold else FontWeight.Normal)
                Text("$count éléments", style = MaterialTheme.typography.labelSmall, color = if (isFocused) Color.White.copy(alpha = 0.8f) else Color.Gray)
            }
            if (count > 0) {
                ScaledButton(
                    onClick = { viewModel.clearHistoryForCategory(screen) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isFocused) Color.White else Color.Red.copy(alpha = 0.1f),
                        contentColor = if (isFocused) Color.Red else Color.Red
                    ),
                    modifier = Modifier.height(32.dp)
                ) {
                    Text("Vider", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

/**
 * Ligne à interrupteur des réglages (07/12/2026). Toute la ligne bascule et ne fait qu'UN arrêt du curseur sur la
 * télé, avec le même cadre blanc que les autres lignes des réglages ; l'interrupteur n'est plus un arrêt à part.
 * Sur le téléphone, même aspect qu'avant (toucher la ligne ou l'interrupteur bascule).
 */
@Composable
private fun LigneInterrupteur(
    titre: String,
    detail: String?,
    coche: Boolean,
    isTv: Boolean,
    onChange: (Boolean) -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (isFocused) 1.03f else 1f, label = "scale")
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { isFocused = it.isFocused }
            .scale(scale)
            .toggleable(value = coche, role = Role.Switch, onValueChange = onChange)
            .background(
                if (isFocused) Color.White.copy(alpha = 0.1f) else Color.Transparent,
                RoundedCornerShape(8.dp)
            )
            .then(
                if (isFocused) Modifier.border(2.dp, Color.White, RoundedCornerShape(8.dp))
                else Modifier
            )
            .padding(vertical = 4.dp, horizontal = if (isTv) 8.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // onCheckedChange = null : c'est la ligne qui bascule ; la taille garde la hauteur d'avant
        Switch(checked = coche, onCheckedChange = null, modifier = Modifier.minimumInteractiveComponentSize())
        Spacer(Modifier.width(12.dp))
        Column {
            Text(titre, color = Color.White, fontWeight = if (isFocused) FontWeight.Bold else FontWeight.Normal)
            if (detail != null) {
                Text(detail, style = MaterialTheme.typography.labelSmall, color = Color.Gray)
            }
        }
    }
}

/**
 * Réglage chiffré sur la télé (07/12/2026, util/ReglageNombre) : une seule ligne sous le curseur, sa valeur entre
 * deux flèches. Gauche et droite changent la valeur ; haut et bas passent à la ligne voisine. Remplace sur la télé
 * le curseur glissant de Material 3, qui prenait les quatre flèches : on restait bloqué sur la ligne.
 * [onFini] suit le relâchement d'une flèche appuyée sur cette ligne (comme la fin d'un glissé).
 */
@Composable
private fun ReglageNombreTv(
    titre: String,
    valeurTexte: String,
    valeur: Int,
    min: Int,
    max: Int,
    pas: Int = 1,
    onChange: (Int) -> Unit,
    onFini: () -> Unit = {}
) {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (isFocused) 1.03f else 1f, label = "scale")
    // Valeur la plus récente pour une flèche tenue (appuis répétés plus rapides que l'écran)
    val valeurActuelle by rememberUpdatedState(valeur)
    val onChangeActuel by rememberUpdatedState(onChange)
    val onFiniActuel by rememberUpdatedState(onFini)
    // Le relâchement d'une flèche qui a AMENÉ le curseur ici (depuis le menu) ne compte pas
    var appuiIci by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged {
                isFocused = it.isFocused
                if (!it.isFocused) appuiIci = false
            }
            .onKeyEvent { e ->
                val fleche = when (e.key) {
                    Key.DirectionLeft -> ReglageNombre.Fleche.GAUCHE
                    Key.DirectionRight -> ReglageNombre.Fleche.DROITE
                    else -> return@onKeyEvent false
                }
                when (e.type) {
                    KeyEventType.KeyDown -> {
                        val n = ReglageNombre.apresFleche(fleche, valeurActuelle, min, max, pas) ?: return@onKeyEvent false
                        appuiIci = true
                        if (n != valeurActuelle) onChangeActuel(n)
                        true
                    }
                    KeyEventType.KeyUp -> {
                        if (appuiIci) {
                            appuiIci = false
                            onFiniActuel()
                        }
                        true
                    }
                    else -> false
                }
            }
            .focusable()
            .scale(scale)
            .background(
                if (isFocused) Color.White.copy(alpha = 0.1f) else Color.Transparent,
                RoundedCornerShape(8.dp)
            )
            .then(
                if (isFocused) Modifier.border(2.dp, Color.White, RoundedCornerShape(8.dp))
                else Modifier
            )
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(titre, color = Color.White, style = MaterialTheme.typography.bodyMedium, fontWeight = if (isFocused) FontWeight.Bold else FontWeight.Normal)
            Text(
                "Flèches gauche et droite pour changer",
                style = MaterialTheme.typography.labelSmall,
                color = if (isFocused) Color.White.copy(alpha = 0.8f) else Color.Gray
            )
        }
        val teinte = if (isFocused) Color.White else Color.Gray
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowLeft,
            contentDescription = null,
            tint = if (ReglageNombre.peutDiminuer(valeur, min)) teinte else Color.Transparent,
            modifier = Modifier.size(24.dp)
        )
        Text(
            valeurTexte,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(min = 104.dp)
        )
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = if (ReglageNombre.peutAugmenter(valeur, max)) teinte else Color.Transparent,
            modifier = Modifier.size(24.dp)
        )
    }
}

@Composable
private fun BackupOptionRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (isFocused) 1.05f else 1f, label = "scale")
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { isFocused = it.isFocused }
            .clickable { onCheckedChange(!checked) }
            .scale(scale),
        color = if (isFocused) Color.White.copy(alpha = 0.1f) else Color.Transparent,
        shape = RoundedCornerShape(8.dp),
        border = if (isFocused) BorderStroke(2.dp, Color.White) else null
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically, 
            modifier = Modifier.fillMaxWidth().padding(8.dp)
        ) {
            Checkbox(
                checked = checked, 
                onCheckedChange = onCheckedChange,
                colors = CheckboxDefaults.colors(
                    checkedColor = MaterialTheme.colorScheme.primary,
                    uncheckedColor = if (isFocused) Color.White else Color.Gray
                )
            )
            Spacer(Modifier.width(8.dp))
            Text(label, color = if (isFocused) MaterialTheme.colorScheme.primary else Color.White, fontWeight = if (isFocused) FontWeight.Bold else FontWeight.Normal)
        }
    }
}

@Composable
private fun StatusLegend(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(modifier = Modifier.size(8.dp).background(color, CircleShape))
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = Color.Gray)
    }
}

@Composable
private fun EpgSourceRow(
    source: be.sebo.besoplayer.data.model.EpgSource,
    onToggle: () -> Unit,
    onRefresh: () -> Unit,
    onDelete: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (isFocused) 1.05f else 1f, label = "scale")
    val lastUpdateStr = if (source.lastUpdated > 0) {
        val date = java.util.Date(source.lastUpdated)
        SimpleDateFormat("dd/MM HH:mm", Locale.FRANCE).format(date)
    } else "Jamais"

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { isFocused = it.isFocused }
            .scale(scale),
        color = if (isFocused) Color.White.copy(alpha = 0.1f) else Color.Transparent,
        shape = RoundedCornerShape(8.dp),
        border = if (isFocused) BorderStroke(2.dp, Color.White) else null
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Switch(
                checked = source.enabled,
                onCheckedChange = { onToggle() },
                modifier = Modifier.scale(0.8f)
            )
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(source.name, color = if (isFocused) MaterialTheme.colorScheme.primary else Color.White, style = MaterialTheme.typography.bodyLarge, fontWeight = if (isFocused) FontWeight.Bold else FontWeight.Normal)
                Text(
                    "Mis à jour: $lastUpdateStr",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isFocused) Color.White.copy(alpha = 0.8f) else Color.Gray
                )
            }
            IconButton(onClick = onRefresh) {
                Icon(Icons.Default.Refresh, "Actualiser", tint = if (isFocused) Color.White else MaterialTheme.colorScheme.primary)
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Default.Delete, "Supprimer", tint = if (isFocused) Color.White.copy(alpha = 0.7f) else MaterialTheme.colorScheme.error.copy(alpha = 0.7f))
            }
        }
    }
}

@Composable
private fun DnsOptionRow(
    name: String,
    description: String?,
    isSelected: Boolean,
    isActive: Boolean = false,
    isFallback: Boolean = false,
    isSystem: Boolean = false,
    onSelect: () -> Unit,
    onEdit: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null
) {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (isFocused) 1.05f else 1f, label = "scale")
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { isFocused = it.isFocused }
            .clickable { onSelect() }
            .scale(scale),
        color = if (isFocused) Color.White.copy(alpha = 0.1f) else Color.Transparent,
        shape = RoundedCornerShape(8.dp),
        border = if (isFocused) BorderStroke(2.dp, Color.White) else null
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RadioButton(
                selected = isSelected,
                onClick = onSelect,
                colors = RadioButtonDefaults.colors(
                    selectedColor = MaterialTheme.colorScheme.primary,
                    unselectedColor = if (isFocused) Color.White else Color.Gray
                )
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(name, color = if (isFocused) MaterialTheme.colorScheme.primary else Color.White, style = MaterialTheme.typography.bodyLarge, fontWeight = if (isFocused) FontWeight.Bold else FontWeight.Normal)
                    
                    if (isSelected) {
                        Spacer(Modifier.width(8.dp))
                        val statusColor = when {
                            isSystem -> Color.White
                            isFallback -> Color.Yellow
                            isActive -> Color.Green
                            else -> null
                        }
                        
                        statusColor?.let {
                            Box(modifier = Modifier.size(8.dp).background(it, CircleShape))
                        }
                    }
                }
                if (description != null) {
                    Text(description, style = MaterialTheme.typography.labelSmall, color = if (isFocused) Color.White.copy(alpha = 0.8f) else Color.Gray)
                }
            }
            
            if (onEdit != null) {
                IconButton(onClick = onEdit) {
                    Icon(
                        imageVector = Icons.Default.Edit, 
                        contentDescription = "Modifier", 
                        tint = if (isFocused) Color.White else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }

            if (onDelete != null) {
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Default.Delete, 
                        contentDescription = "Supprimer", 
                        tint = if (isFocused) Color.White.copy(alpha = 0.8f) else MaterialTheme.colorScheme.error.copy(alpha = 0.8f),
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsFolder(
    title: String,
    icon: ImageVector,
    isExpanded: Boolean,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (isFocused) 1.05f else 1f, label = "scale")
    Card(
        modifier = Modifier.fillMaxWidth().scale(scale),
        colors = CardDefaults.cardColors(
            containerColor = if (isExpanded) Color.White.copy(alpha = 0.05f) else Color.Transparent
        ),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { isFocused = it.isFocused }
                    .clickable { onClick() }
                    .background(
                        // Sous le curseur : fond blanc, texte et icônes noirs (08/12/2026, CurseurTv ; avant lavande
                        // clair et texte blanc : « Profils Utilisateurs » presque illisible, photo du 21/11)
                        if (isFocused) CurseurTv.fond else Color.Transparent,
                        RoundedCornerShape(12.dp)
                    )
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (isFocused) CurseurTv.texte else if (isExpanded) MaterialTheme.colorScheme.primary else Color.White
                )
                Spacer(modifier = Modifier.width(16.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (isFocused) FontWeight.ExtraBold else FontWeight.Bold,
                    color = if (isFocused) CurseurTv.texte else if (isExpanded) MaterialTheme.colorScheme.primary else Color.White,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = if (isExpanded) Icons.Default.KeyboardArrowDown else Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = if (isFocused) CurseurTv.texte else Color.Gray
                )
            }
            
            AnimatedVisibility(
                visible = isExpanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                content()
            }
        }
    }
}

/**
 * Connexion Trakt par code QR, dans une fenêtre au-dessus des réglages (23/11/2026). Sébastien : « Ne pourrait-il
 * pas s'ouvrir comme un popup qu'on enlèverait avec un simple appui sur retour ». Sur la télé (960 x 540 points),
 * le code était dessiné au bas d'une longue liste : il fallait jouer des flèches pour le voir en entier.
 * Ici il prend toute la hauteur de l'écran, à côté des explications.
 * Fermer (Retour) cache seulement la fenêtre : l'appli attend toujours la validation sur Trakt jusqu'à
 * l'expiration du code (PlayerViewModel l'efface alors), et le bouton des réglages rouvre le même code.
 */
@Composable
private fun FenetreCodeTrakt(
    adresse: String,
    codeUtilisateur: String,
    imageCode: android.graphics.Bitmap?,
    isTv: Boolean,
    onNouveauCode: () -> Unit,
    onFermer: () -> Unit
) {
    val context = LocalContext.current
    val focusFermer = remember { FocusRequester() }
    // Page d'activation avec le code déjà rempli : la même adresse que celle du code QR.
    val adresseComplete = remember(adresse, codeUtilisateur) {
        try {
            android.net.Uri.parse(adresse).buildUpon().appendQueryParameter("user_code", codeUtilisateur).build().toString()
        } catch (e: Exception) {
            adresse
        }
    }
    val adresseCourte = adresse.removePrefix("https://").removePrefix("http://").removeSuffix("/")
    Dialog(
        onDismissRequest = onFermer,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        if (isTv) {
            // Curseur sur « Fermer » à l'ouverture : un OK par mégarde ferme sans changer de code.
            LaunchedEffect(Unit) {
                kotlinx.coroutines.delay(100)
                runCatching { focusFermer.requestFocus() }
            }
        }
        Surface(
            modifier = (if (isTv) Modifier.fillMaxSize().padding(24.dp) else Modifier.fillMaxWidth().padding(16.dp))
                // Retour ferme d'un seul appui, au relâchement comme toute fenêtre Android. Sans cela, Compose peut se
                // servir du premier appui pour faire sortir le curseur du bouton (« sortie ») au lieu de fermer.
                .onPreviewKeyEvent { e ->
                    if (e.key == Key.Back || e.key == Key.Escape) {
                        if (e.type == KeyEventType.KeyUp) onFermer()
                        true
                    } else {
                        false
                    }
                },
            shape = RoundedCornerShape(16.dp),
            color = Color(0xFF141414),
            contentColor = Color.White
        ) {
            BoxWithConstraints(modifier = Modifier.padding(20.dp), contentAlignment = Alignment.Center) {
                val paysage = maxWidth > maxHeight
                // Télé : environ 420 points de côté sur 540, soit près de 80 % de la hauteur de l'écran.
                val cote = if (paysage) minOf(maxHeight, maxWidth * 0.48f, 420.dp) else minOf(maxWidth, 320.dp)
                val codeQr: @Composable () -> Unit = {
                    Box(
                        modifier = Modifier
                            .size(cote)
                            .background(Color.White, RoundedCornerShape(8.dp))
                            .padding(cote / 24),
                        contentAlignment = Alignment.Center
                    ) {
                        if (imageCode != null) {
                            // Fabriqué sur l'appareil (CodeQr) : rien à charger, bords nets.
                            Image(
                                bitmap = remember(imageCode) { imageCode.asImageBitmap() },
                                contentDescription = "Code QR de connexion Trakt",
                                filterQuality = androidx.compose.ui.graphics.FilterQuality.None,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            CircularProgressIndicator(color = Color.Black)
                        }
                    }
                }
                val explications: @Composable ColumnScope.() -> Unit = {
                    Text(
                        "Connexion à Trakt",
                        style = if (isTv) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        if (isTv) "1. Scannez ce code avec votre téléphone." else "1. Scannez ce code depuis un autre appareil, ou ouvrez la page Trakt.",
                        style = MaterialTheme.typography.bodyLarge
                    )
                    Text("2. Ou allez sur $adresseCourte et entrez ce code :", style = MaterialTheme.typography.bodyLarge)
                    Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(6.dp)) {
                        Text(
                            text = codeUtilisateur,
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Text("En attente de validation sur Trakt…", style = MaterialTheme.typography.bodyMedium, color = Color.Gray)
                    }
                    if (!isTv) {
                        ScaledButton(
                            onClick = {
                                try {
                                    context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(adresseComplete)))
                                } catch (e: Exception) {
                                    android.util.Log.w("TraktAuth", "Page d'activation impossible à ouvrir", e)
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, null)
                            Spacer(Modifier.width(8.dp))
                            Text("Ouvrir la page Trakt")
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        ScaledButton(onClick = onFermer, modifier = Modifier.focusRequester(focusFermer)) { Text("Fermer") }
                        ScaledOutlinedButton(onClick = onNouveauCode) { Text("Nouveau code") }
                    }
                    if (isTv) {
                        Text(
                            "Touche Retour pour fermer. Une fois le code validé sur le téléphone, la connexion se fait même fenêtre fermée.",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.Gray
                        )
                    }
                }
                if (paysage) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(32.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        codeQr()
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) { explications() }
                    }
                } else {
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        codeQr()
                        explications()
                    }
                }
            }
        }
    }
}

private fun formatDuration(ms: Long): String {
    val seconds = (ms / 1000) % 60
    val minutes = (ms / (1000 * 60)) % 60
    val hours = (ms / (1000 * 60 * 60)) % 24
    return if (hours > 0) "%02dh %02dm %02ds".format(hours, minutes, seconds)
    else "%02dm %02ds".format(minutes, seconds)
}
