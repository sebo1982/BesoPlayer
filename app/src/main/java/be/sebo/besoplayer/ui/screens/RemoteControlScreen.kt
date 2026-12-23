package be.sebo.besoplayer.ui.screens

import android.net.nsd.NsdServiceInfo
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import be.sebo.besoplayer.service.BesoLinkManager

import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import be.sebo.besoplayer.viewmodel.PlayerViewModel
import be.sebo.besoplayer.viewmodel.LocalPlayerViewModel
import kotlinx.coroutines.launch
import kotlinx.coroutines.isActive
import kotlinx.coroutines.delay
import android.content.Intent
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import androidx.lifecycle.repeatOnLifecycle

@OptIn(ExperimentalLayoutApi::class)
@androidx.media3.common.util.UnstableApi
@Composable
fun RemoteControlScreen(
    besoLink: BesoLinkManager,
    onClose: () -> Unit,
    viewModel: PlayerViewModel? = LocalPlayerViewModel.current
) {
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    val discoveredTvs by besoLink.discoveredTvs.collectAsState()
    var selectedTv by remember { mutableStateOf<NsdServiceInfo?>(null) }
    val haptic = LocalHapticFeedback.current
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    
    // Tenter de reconnecter automatiquement la TV sauvegardée ou découverte
    LaunchedEffect(discoveredTvs) {
        if (viewModel != null) {
            try {
                val savedIp = viewModel.settingsDataStore.lastTvIp.firstOrNull()
                val savedName = viewModel.settingsDataStore.lastTvName.firstOrNull()
                val savedPort = viewModel.settingsDataStore.lastTvPort.firstOrNull() ?: 8080

                val cleanSaved = cleanServiceName(savedName)

                // On cherche la TV la plus récente (lastOrNull) correspondant au nom nettoyé (sans le suffixe "(2)") ou à l'IP
                val matchingTv = discoveredTvs.lastOrNull { 
                    cleanServiceName(it.serviceName) == cleanSaved || (it.host?.hostAddress != null && it.host?.hostAddress == savedIp) 
                } ?: discoveredTvs.firstOrNull { cleanServiceName(it.serviceName) == cleanSaved }

                if (matchingTv != null) {
                    selectedTv = matchingTv
                    matchingTv.host?.hostAddress?.let { currentIp ->
                        viewModel.saveLastTvInfo(currentIp, matchingTv.port, matchingTv.serviceName ?: "TV")
                    }
                } else if (selectedTv == null) {
                    if (!savedIp.isNullOrEmpty()) {
                        val dummyInfo = NsdServiceInfo().apply {
                            serviceName = savedName ?: "TV"
                            setServiceType("_besolink._tcp")
                            try {
                                host = java.net.InetAddress.getByName(savedIp)
                            } catch (e: Exception) {}
                            port = savedPort
                        }
                        selectedTv = dummyInfo
                    } else if (discoveredTvs.isNotEmpty()) {
                        val autoTv = discoveredTvs.last()
                        selectedTv = autoTv
                        autoTv.host?.hostAddress?.let { ip ->
                            viewModel.saveLastTvInfo(ip, autoTv.port, autoTv.serviceName ?: "TV")
                        }
                    }
                }
            } catch (e: Exception) {}
        }
    }
    
    // État de connexion
    var isTvResponding by remember { mutableStateOf(true) }

    // États pour le suivi de la lecture TV
    var tvPosition by remember { mutableLongStateOf(0L) }
    var tvDuration by remember { mutableLongStateOf(0L) }
    var tvIsPlaying by remember { mutableStateOf(false) }
    var tvTitle by remember { mutableStateOf<String?>(null) }
    var isUserSeeking by remember { mutableStateOf(false) }
    var sliderValue by remember { mutableFloatStateOf(0f) }
    var textInput by remember { mutableStateOf("") }
    
    // Dernier état gardé par BesoLink : la liaison ne rejoue plus le dernier ordre (20/11/2026)
    val tvPlaybackState by (viewModel?.tvPlaybackState ?: besoLink.lastState).collectAsState()

    LaunchedEffect(Unit) {
        besoLink.startDiscovery()
        // Sur mobile, on active aussi le serveur BesoLink pour recevoir les retours d'état de la TV
        besoLink.startServer(force = true)
    }

    // Réagir aux mises à jour de tvPlaybackState en temps réel
    LaunchedEffect(tvPlaybackState) {
        val state = tvPlaybackState
        if (state != null) {
            isTvResponding = true
            if (!isUserSeeking) {
                tvPosition = state.position
                tvDuration = state.duration
                tvIsPlaying = state.isPlaying
                if (!state.title.isNullOrBlank()) {
                    tvTitle = state.title
                }
                if (state.duration > 0) {
                    sliderValue = state.position.toFloat() / state.duration.toFloat()
                }
                
                // Mettre à jour les informations sur le Widget d'écran d'accueil
                viewModel?.let { vm ->
                    launch {
                        vm.settingsDataStore.savePlaybackState(state.title, state.position, state.duration)
                        
                        if (!state.mac.isNullOrEmpty()) {
                            val currentIp = vm.settingsDataStore.lastTvIp.firstOrNull()
                            val currentPort = vm.settingsDataStore.lastTvPort.firstOrNull() ?: 8080
                            val currentName = vm.settingsDataStore.lastTvName.firstOrNull() ?: "TV"
                            if (!currentIp.isNullOrEmpty()) {
                                vm.settingsDataStore.saveLastTv(currentIp, currentPort, currentName, state.mac)
                            }
                        }

                        // Mise à jour directe du module, avec ses outils internes
                        // (un module fabriqué ici n'avait pas ses réglages et ne se mettait pas à jour)
                        be.sebo.besoplayer.widget.RemoteWidgetProvider.updateWidgetsNow(
                            context = context,
                            title = state.title,
                            positionMs = state.position,
                            durationMs = state.duration,
                            isPlaying = state.isPlaying
                        )
                    }
                }
            }
        }
    }

    // Ticker local pour faire défiler le temps et la barre de progression chaque seconde pendant la lecture
    LaunchedEffect(tvIsPlaying, isUserSeeking) {
        if (tvIsPlaying && !isUserSeeking) {
            while (isActive) {
                delay(1000)
                if (tvDuration > 0 && tvPosition < tvDuration) {
                    tvPosition += 1000L
                    sliderValue = (tvPosition.toFloat() / tvDuration.toFloat()).coerceIn(0f, 1f)
                }
            }
        }
    }

    // Écouter les retours de clavier et autres événements de la TV
    LaunchedEffect(Unit) {
        besoLink.receivedCommand.collect { command ->
            if (command is BesoLinkManager.BesoLinkCommand.State) {
                isTvResponding = true
            } else if (command is BesoLinkManager.BesoLinkCommand.KeyboardState) {
                isTvResponding = true
                if (command.isFocused) {
                    textInput = command.text ?: ""
                    focusRequester.requestFocus()
                } else {
                    focusManager.clearFocus()
                    textInput = ""
                }
            }
        }
    }

    // Charger l'état de lecture préexistant depuis le DataStore au démarrage si disponible
    LaunchedEffect(Unit) {
        viewModel?.let { vm ->
            try {
                val cachedTitle = vm.settingsDataStore.lastPlayingTitle.firstOrNull()
                val cachedPos = vm.settingsDataStore.lastPlayingPosition.firstOrNull() ?: 0L
                val cachedDur = vm.settingsDataStore.lastPlayingDuration.firstOrNull() ?: 0L
                if (!cachedTitle.isNullOrBlank() && tvTitle == null) {
                    tvTitle = cachedTitle
                    tvPosition = cachedPos
                    tvDuration = cachedDur
                    if (cachedDur > 0) {
                        sliderValue = cachedPos.toFloat() / cachedDur.toFloat()
                    }
                }
            } catch (e: Exception) {}
        }
    }

    // Demander l'état de lecture à la TV sélectionnée : tout de suite, puis toutes les 15 s (avant : 3 s).
    // La télé prévient d'elle-même à chaque changement, et la barre avance seule chaque seconde.
    // Seulement quand l'écran est visible (mesure du 21/11/2026 : téléphone verrouillé sur cet écran, la boucle
    // questionnait encore la télé toutes les 15 s ; elle ne s'arrêtait pas avec l'appli). Écran éteint ou autre
    // appli : la boucle s'arrête, le service de l'écran verrouillé prend le relais (une question par minute) ;
    // au retour, une question part tout de suite.
    // Appairage dès l'ouverture (24/11/2026, demande de sebo1982) : la première question qui joint la télé peut
    // ouvrir l'appairage (avant : seulement à la première touche) ; une seule fois par ouverture et par télé, et
    // rien d'autre ne part pendant la saisie du code (util/OuvertureTelecommande.kt).
    val ouverture = remember { be.sebo.besoplayer.util.OuvertureTelecommande() }
    suspend fun questionnerTele(tv: NsdServiceInfo) {
        val hote = tv.host?.hostAddress ?: viewModel?.settingsDataStore?.lastTvIp?.firstOrNull()
        if (hote.isNullOrBlank()) return
        val port = if (tv.host != null) tv.port else (viewModel?.settingsDataStore?.lastTvPort?.firstOrNull() ?: 8080)
        when (ouverture.prochaine(hote)) {
            be.sebo.besoplayer.util.OuvertureTelecommande.Question.OUVERTURE ->
                besoLink.questionOuvertureTelecommande(hote, port) { jointe -> ouverture.terminer(hote, jointe) }
            be.sebo.besoplayer.util.OuvertureTelecommande.Question.ORDINAIRE ->
                if (tv.host != null) besoLink.sendGetStateCommand(tv) else besoLink.sendGetStateCommandToHost(hote, port)
            be.sebo.besoplayer.util.OuvertureTelecommande.Question.AUCUNE -> {}
        }
    }
    val cycleDeVie = androidx.lifecycle.compose.LocalLifecycleOwner.current
    LaunchedEffect(selectedTv, cycleDeVie) {
        val tv = selectedTv
        if (tv != null) {
            cycleDeVie.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
                while (isActive) {
                    questionnerTele(tv)
                    delay(be.sebo.besoplayer.util.RythmeBesoLink.QUESTION_TELECOMMANDE_MS)
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            besoLink.stopDiscovery()
            // On ne coupe pas forcément le serveur ici pour laisser les autres services tourner
        }
    }

    // Fonction d'envoi de commande sécurisée
    val sendCommand = { key: String ->
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        selectedTv?.let { tv ->
            besoLink.sendRemoteCommand(tv, key) { success ->
                isTvResponding = success
            }
        }
    }

    // Saisie sur le téléphone (sebo1982, 08/12/2026 10:48 : « il y a un chevauchement entre le clavier et la
    // télécommande du tel quand on écrit sur l'écran du téléphone »).
    // Cause : l'appli dessine tout l'écran elle-même (enableEdgeToEdge) ; Android ne remonte donc plus rien quand le
    // clavier s'ouvre, et le clavier se posait par-dessus la croix de direction et les boutons.
    // Maintenant : l'écran s'arrête au bord du clavier (imePadding), et tant que le clavier est ouvert, la télécommande
    // se replie : le champ en haut, puis une rangée Retour / flèches / OK posée juste au-dessus du clavier, pour aller
    // aux résultats sans fermer le clavier. Clavier fermé : la télécommande complète revient, à sa place de défilement.
    // Le champ reste au même endroit du code : il garde le curseur (et le clavier) quand l'écran se replie.
    val saisieEnCours = WindowInsets.isImeVisible && selectedTv != null
    val defilement = rememberScrollState()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0F0F0F))
            .imePadding()
            .then(if (saisieEnCours) Modifier else Modifier.verticalScroll(defilement))
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // En-tête
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onClose) {
                Icon(Icons.Default.Close, contentDescription = "Fermer", tint = Color.White)
            }
            Text(
                "TÉLÉCOMMANDE",
                style = MaterialTheme.typography.titleMedium,
                color = Color.White.copy(alpha = 0.7f),
                fontWeight = FontWeight.Bold,
                letterSpacing = 2.sp
            )
            IconButton(onClick = {
                besoLink.startDiscovery()
                selectedTv?.let { tv ->
                    // Actualiser : si la télé ne connaît pas encore ce téléphone, l'appairage se propose de nouveau
                    ouverture.reprendre()
                    scope.launch { questionnerTele(tv) }
                }
            }) {
                Icon(Icons.Default.Refresh, contentDescription = "Actualiser", tint = Color.White)
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Sélection de la TV
        if (selectedTv == null) {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1E1E1E)),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Recherche de TV...", color = Color.White, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(16.dp))
                    if (discoveredTvs.isEmpty()) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp), color = MaterialTheme.colorScheme.primary)
                    } else {
                        discoveredTvs.forEach { tv ->
                            Button(
                                onClick = { 
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    selectedTv = tv 
                                    isTvResponding = true
                                    
                                    // Sauvegarder les informations pour le Widget d'écran d'accueil
                                    tv.host?.hostAddress?.let { ip ->
                                        viewModel?.let { vm ->
                                            scope.launch {
                                                // Résoudre l'adresse MAC à partir de la table ARP pour le WakeOnLan
                                                val mac = be.sebo.besoplayer.util.DeviceUtils.getMacAddressFromIp(ip)
                                                vm.settingsDataStore.saveLastTv(ip, tv.port, tv.serviceName ?: "TV", mac)
                                                
                                                // Demander la mise à jour immédiate du Widget
                                                try {
                                                    val widgetIntent = Intent(android.appwidget.AppWidgetManager.ACTION_APPWIDGET_UPDATE).apply {
                                                        val component = android.content.ComponentName(context, be.sebo.besoplayer.widget.RemoteWidgetProvider::class.java)
                                                        val ids = android.appwidget.AppWidgetManager.getInstance(context).getAppWidgetIds(component)
                                                        putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
                                                    }
                                                    context.sendBroadcast(widgetIntent)
                                                } catch (e: Exception) {
                                                    android.util.Log.e("RemoteControlWidget", "Erreur maj widget: ${e.message}")
                                                }
                                            }
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF333333)), // Changé de 0xFF2C2C2C vers 0xFF333333 pour plus de contraste
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Default.Tv, contentDescription = null, modifier = Modifier.size(18.dp), tint = Color.White)
                                Spacer(Modifier.width(8.dp))
                                Text(tv.serviceName ?: "TV Inconnue", color = Color.White)
                            }
                        }
                    }
                }
            }
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .background(Color(0xFF1E1E1E), RoundedCornerShape(20.dp))
                    .padding(horizontal = 12.dp, vertical = 4.dp)
            ) {
                Box(modifier = Modifier.size(8.dp).background(if (isTvResponding) Color.Green else Color.Red, CircleShape))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (isTvResponding) (selectedTv?.serviceName ?: "Connecté") else "TV Non Réactive...",
                    color = if (isTvResponding) Color.White else Color.Red,
                    fontSize = 12.sp
                )
                TextButton(onClick = { selectedTv = null }) {
                    Text("Changer", fontSize = 12.sp)
                }
            }
            
            if (!isTvResponding) {
                Text(
                    "Tente de rétablir la connexion...",
                    color = Color.Red.copy(alpha = 0.7f),
                    fontSize = 10.sp,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }

            // Bouton de récupération de lecture (PULL) ; masqué pendant la saisie, pour laisser la place au clavier
            if (tvPlaybackState != null && viewModel != null && !saisieEnCours) {
                Button(
                    onClick = { 
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        viewModel.pullFromTv(selectedTv)
                        onClose() // Fermer la télécommande pour voir la vidéo
                    },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.8f)),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Default.Smartphone, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(12.dp))
                    Text("RÉCUPÉRER LA LECTURE SUR CE TÉLÉPHONE", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = textInput,
                            onValueChange = {
                                // Texte collé : sans retour à la ligne ni caractère invisible (util/TexteTelecommande)
                                val texte = be.sebo.besoplayer.util.TexteTelecommande.nettoyer(it)
                                textInput = texte
                                // ENVOI EN TEMPS RÉEL
                                selectedTv?.let { tv ->
                                    besoLink.sendTextCommand(tv, texte)
                                }
                            },
                            placeholder = { Text("Écrire URL, recherche, etc...", color = Color.Gray, fontSize = 14.sp) },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White,
                                cursorColor = MaterialTheme.colorScheme.primary,
                                focusedBorderColor = MaterialTheme.colorScheme.primary,
                                unfocusedBorderColor = Color.Gray
                            ),
                            modifier = Modifier.weight(1f).focusRequester(focusRequester),
                            keyboardOptions = KeyboardOptions(
                                imeAction = ImeAction.Search
                            ),
                            keyboardActions = KeyboardActions(
                                onSearch = {
                                    focusManager.clearFocus()
                                    sendCommand("OK")
                                },
                                onDone = {
                                    focusManager.clearFocus()
                                    sendCommand("OK")
                                }
                            )
                        )
                        Spacer(Modifier.width(8.dp))
                        IconButton(
                            onClick = {
                                textInput = ""
                                selectedTv?.let { tv ->
                                    besoLink.sendTextCommand(tv, "")
                                }
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Default.Clear,
                                contentDescription = "Effacer",
                                tint = Color.Gray
                            )
                        }
                    }

            if (saisieEnCours) {
                // Clavier ouvert : la rangée de touches se pose en bas, juste au-dessus du clavier
                Spacer(modifier = Modifier.weight(1f))
                BarreSaisie(onTouche = { touche -> sendCommand(touche) })
            } else {
            // Clavier fermé : la télécommande complète (le bloc garde son retrait d'avant)
            Spacer(modifier = Modifier.height(24.dp))

            // Haut de la télécommande (Power / Mute)
            Row(
                modifier = Modifier.fillMaxWidth(0.8f),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                RemoteCircleButton(Icons.Default.PowerSettingsNew, "STOP", tint = Color.Red, onClick = { sendCommand("STOP") })
                RemoteCircleButton(Icons.AutoMirrored.Filled.VolumeOff, "MUTE", onClick = { sendCommand("MUTE") })
            }

            Spacer(modifier = Modifier.height(24.dp))

            // D-PAD Ergonomique
            Box(
                modifier = Modifier
                    .size(240.dp)
                    .background(Color(0xFF1E1E1E), CircleShape)
                    .padding(12.dp),
                contentAlignment = Alignment.Center
            ) {
                // Boutons directionnels
                RemoteDirectionButton(Modifier.align(Alignment.TopCenter), Icons.Default.KeyboardArrowUp, "UP", onClick = { sendCommand("UP") })
                RemoteDirectionButton(Modifier.align(Alignment.BottomCenter), Icons.Default.KeyboardArrowDown, "DOWN", onClick = { sendCommand("DOWN") })
                RemoteDirectionButton(Modifier.align(Alignment.CenterStart), Icons.AutoMirrored.Filled.KeyboardArrowLeft, "LEFT", onClick = { sendCommand("LEFT") })
                RemoteDirectionButton(Modifier.align(Alignment.CenterEnd), Icons.AutoMirrored.Filled.KeyboardArrowRight, "RIGHT", onClick = { sendCommand("RIGHT") })
                
                // OK Button (Central)
                Box(
                    modifier = Modifier
                        .size(80.dp)
                        .background(if (isTvResponding) MaterialTheme.colorScheme.primary else Color.Gray, CircleShape)
                        .clickable { sendCommand("OK") },
                    contentAlignment = Alignment.Center
                ) {
                    Text("OK", color = Color.White, fontWeight = FontWeight.Black, fontSize = 20.sp)
                }
            }

            Spacer(modifier = Modifier.height(32.dp))

            // Boutons Système
            Row(
                modifier = Modifier.fillMaxWidth(0.9f),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                RemoteCircleButton(Icons.AutoMirrored.Filled.ArrowBack, "BACK", onClick = { sendCommand("BACK") })
                RemoteCircleButton(Icons.Default.Home, "HOME", onClick = { sendCommand("HOME") })
                RemoteCircleButton(Icons.Default.Menu, "MENU", onClick = { sendCommand("MENU") })
            }

            Spacer(modifier = Modifier.height(32.dp))

            // Contrôles Volume et Chaînes (Rockers)
            Row(
                modifier = Modifier.fillMaxWidth(0.9f),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                // Bloc Volume
                Column(
                    modifier = Modifier
                        .width(70.dp)
                        .background(Color(0xFF1E1E1E), RoundedCornerShape(35.dp))
                        .padding(vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    IconButton(onClick = { sendCommand("VOL_UP") }) {
                        Icon(Icons.Default.Add, null, tint = Color.White)
                    }
                    Text("VOL", color = Color.Gray, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    IconButton(onClick = { sendCommand("VOL_DOWN") }) {
                        Icon(Icons.Default.Remove, null, tint = Color.White)
                    }
                }

                // On retire le bloc de l'ancienne section Playback centralisée
                Spacer(modifier = Modifier.height(0.dp))

                // Bloc Chaînes / Suivant-Précédent
                Column(
                    modifier = Modifier
                        .width(70.dp)
                        .background(Color(0xFF1E1E1E), RoundedCornerShape(35.dp))
                        .padding(vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    IconButton(onClick = { sendCommand("NEXT") }) {
                        Icon(Icons.Default.KeyboardArrowUp, null, tint = Color.White)
                    }
                    Text("CH", color = Color.Gray, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    IconButton(onClick = { sendCommand("PREVIOUS") }) {
                        Icon(Icons.Default.KeyboardArrowDown, null, tint = Color.White)
                    }
                }
            }

            Spacer(modifier = Modifier.height(32.dp))

            // Barre de Recherche / Rewind
            Column(
                modifier = Modifier
                    .fillMaxWidth(0.95f)
                    .background(Color(0xFF1E1E1E), RoundedCornerShape(16.dp))
                    .padding(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Titre du média actuel (si dispo)
                val displayTitle = if (!tvTitle.isNullOrBlank()) tvTitle else tvPlaybackState?.title
                if (!displayTitle.isNullOrBlank()) {
                    Text(
                        displayTitle, 
                        color = Color.White, 
                        fontSize = 14.sp, 
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                }

                // Curseur de timing (Slider)
                if (tvDuration > 0) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp)
                    ) {
                        Text(formatTime(tvPosition), color = Color.Gray, fontSize = 10.sp)
                        Slider(
                            value = sliderValue,
                            onValueChange = { 
                                sliderValue = it
                                isUserSeeking = true
                            },
                            onValueChangeFinished = {
                                isUserSeeking = false
                                selectedTv?.let { tv ->
                                    val newPos = (sliderValue * tvDuration).toLong()
                                    tvPosition = newPos
                                    besoLink.sendSeekCommand(tv, newPos)
                                }
                            },
                            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                            colors = SliderDefaults.colors(
                                thumbColor = MaterialTheme.colorScheme.primary,
                                activeTrackColor = MaterialTheme.colorScheme.primary
                            )
                        )
                        Text(formatTime(tvDuration), color = Color.Gray, fontSize = 10.sp)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    IconButton(onClick = { sendCommand("PREVIOUS") }) {
                        Icon(Icons.Default.SkipPrevious, null, tint = Color.White)
                    }
                    IconButton(onClick = { sendCommand("REWIND") }) {
                        Icon(Icons.Default.Replay10, null, tint = Color.White)
                    }
                    
                    // Bouton Play/Pause
                    IconButton(
                        onClick = {
                            val newPlaying = !tvIsPlaying
                            tvIsPlaying = newPlaying
                            sendCommand(if (newPlaying) "PLAY" else "PAUSE")
                        },
                        modifier = Modifier.size(56.dp).background(Color(0xFF2C2C2C), CircleShape)
                    ) {
                        Icon(
                            imageVector = if (tvIsPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (tvIsPlaying) "PAUSE" else "PLAY",
                            tint = Color.White
                        )
                    }

                    IconButton(onClick = { sendCommand("STOP") }) {
                        Icon(Icons.Default.Stop, null, tint = Color.White)
                    }
                    IconButton(onClick = { sendCommand("FAST_FORWARD") }) {
                        Icon(Icons.Default.Forward10, null, tint = Color.White)
                    }
                    IconButton(onClick = { sendCommand("NEXT") }) {
                        Icon(Icons.Default.SkipNext, null, tint = Color.White)
                    }
                }
            }

            Spacer(modifier = Modifier.height(32.dp))
            }
        }
    }
}

/**
 * Rangée de touches de la télécommande pendant la saisie au clavier du téléphone : Retour, les 4 flèches et OK, pour
 * aller aux résultats ou fermer le clavier de la télé sans fermer celui du téléphone. Toucher un bouton ne prend pas
 * le curseur du champ : le clavier reste ouvert.
 */
@Composable
private fun BarreSaisie(onTouche: (String) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF1E1E1E), RoundedCornerShape(32.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        RemoteCircleButton(Icons.AutoMirrored.Filled.ArrowBack, "BACK", size = 48.dp, onClick = { onTouche("BACK") })
        RemoteCircleButton(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "LEFT", size = 48.dp, onClick = { onTouche("LEFT") })
        RemoteCircleButton(Icons.Default.KeyboardArrowUp, "UP", size = 48.dp, onClick = { onTouche("UP") })
        RemoteCircleButton(Icons.Default.KeyboardArrowDown, "DOWN", size = 48.dp, onClick = { onTouche("DOWN") })
        RemoteCircleButton(Icons.AutoMirrored.Filled.KeyboardArrowRight, "RIGHT", size = 48.dp, onClick = { onTouche("RIGHT") })
        Box(
            modifier = Modifier
                .size(48.dp)
                .background(MaterialTheme.colorScheme.primary, CircleShape)
                .clickable { onTouche("OK") },
            contentAlignment = Alignment.Center
        ) {
            Text("OK", color = Color.White, fontWeight = FontWeight.Black, fontSize = 16.sp)
        }
    }
}

private fun formatTime(ms: Long): String {
    if (ms < 0) return "00:00"
    val totalSeconds = ms / 1000
    val seconds = totalSeconds % 60
    val minutes = (totalSeconds / 60) % 60
    val hours = totalSeconds / 3600
    return if (hours > 0) "%02d:%02d:%02d".format(hours, minutes, seconds) else "%02d:%02d".format(minutes, seconds)
}

private fun cleanServiceName(name: String?): String {
    if (name.isNullOrBlank()) return ""
    return name.replace(Regex("""\s*\(\d+\)$"""), "").trim()
}

@Composable
fun RemoteDirectionButton(modifier: Modifier, icon: ImageVector, key: String, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        modifier = modifier.size(64.dp)
    ) {
        Icon(icon, contentDescription = key, tint = Color.White, modifier = Modifier.size(40.dp))
    }
}

@Composable
fun RemoteCircleButton(
    icon: ImageVector, 
    key: String, 
    size: androidx.compose.ui.unit.Dp = 56.dp,
    tint: Color = Color.White,
    onClick: () -> Unit
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(size).background(Color(0xFF2C2C2C), CircleShape)
    ) {
        Icon(icon, contentDescription = key, tint = tint)
    }
}
