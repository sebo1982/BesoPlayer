@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package be.sebo.besoplayer.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.TrackSelectionOverride
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import be.sebo.besoplayer.viewmodel.PlayerViewModel
import be.sebo.besoplayer.viewmodel.AspectRatioMode
import kotlinx.coroutines.delay

/** Nom du bouton qui ouvre la fenêtre des langues, affiché sous la barre quand il a le curseur. */
const val LIBELLE_OPTIONS_LECTURE = "Langue, sous-titres et image"

/**
 * Barre de lecture de la télé.
 *
 * 27/11/2026 (Sébastien : « il m'est difficilement accessible le menu durant la lecture… le curseur n'est pas très
 * visible ») : la fenêtre des langues n'est plus dessinée DANS la barre, où elle disparaissait avec elle ; l'écran
 * télé l'ouvre par-dessus tout (onOpenOptions). Le bouton a une icône de sous-titres, et le nom du bouton qui a le
 * curseur s'affiche sous les boutons.
 *
 * 07/12/2026 (Sébastien : « rendre plus discrète la barre de lecture comme sur le téléphone ») : comme la barre du
 * téléphone couché (util/BarreLecture, 05/12/2026). Plus de cadre noir à 85 % posé au-dessus du bas de l'écran : un
 * dégradé qui monte du bord bas de l'image et s'efface vers le haut. Le nom et l'émission en cours sur UNE ligne,
 * « TF1 HD · Grands reportages », à gauche ; dessous, les heures de l'émission (direct) ou la position (film,
 * épisode) en trait fin ; les boutons plus petits, à droite, sans fond tant qu'ils n'ont pas le curseur. Les textes
 * et boutons restent dans la zone sûre des télés (48 dp sur les côtés, 27 dp en bas) ; le dégradé, lui, va jusqu'au
 * bord. Pas de défilement du titre (pas d'animation par-dessus la vidéo de la télé) : une ligne trop longue finit par
 * « … ».
 */
@Composable
fun TvPlaybackControls(
    player: Player,
    title: String?,
    viewModel: PlayerViewModel,
    /** Émission en cours d'une chaîne en direct (01/12/2026, util/ProgrammeEnCours) ; null : rien sous le titre. */
    programme: be.sebo.besoplayer.data.model.EpgProgram? = null,
    modifier: Modifier = Modifier,
    playFocusRequester: FocusRequester = remember { FocusRequester() },
    optionsFocusRequester: FocusRequester = remember { FocusRequester() },
    onOpenOptions: () -> Unit = {}
) {
    var isPlaying by remember { mutableStateOf(player.isPlaying) }
    var currentPosition by remember { mutableLongStateOf(player.currentPosition) }
    var duration by remember { mutableLongStateOf(player.duration) }
    // Nom du bouton qui a le curseur
    var boutonSousCurseur by remember { mutableStateOf("") }

    LaunchedEffect(player) {
        while (true) {
            isPlaying = player.isPlaying
            currentPosition = player.currentPosition
            duration = player.duration
            delay(1000)
        }
    }

    val ligne = be.sebo.besoplayer.util.BarreLecture.ligne(title, programme?.title)
    // Ombre légère sous les textes : lisibles même sur une image claire (comme sur le téléphone)
    val styleOmbre = LocalTextStyle.current.merge(
        TextStyle(shadow = Shadow(color = Color.Black.copy(alpha = 0.7f), blurRadius = 8f))
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    0f to Color.Transparent,
                    0.45f to Color.Black.copy(alpha = 0.5f),
                    1f to Color.Black.copy(alpha = 0.8f)
                )
            )
            .padding(start = 48.dp, end = 48.dp, top = 40.dp, bottom = 27.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            // ── À gauche : ce qui joue, puis l'émission ou la position ──────────────────────────────────────────
            Column(modifier = Modifier.weight(1f).padding(end = 32.dp)) {
                if (!ligne.vide) {
                    Text(
                        text = buildAnnotatedString {
                            withStyle(SpanStyle(color = Color.White, fontWeight = FontWeight.SemiBold)) { append(ligne.titre) }
                            ligne.emission?.let { emission ->
                                withStyle(SpanStyle(color = Color.White.copy(alpha = 0.75f))) {
                                    append(be.sebo.besoplayer.util.BarreLecture.SEPARATEUR + emission)
                                }
                            }
                        },
                        style = styleOmbre,
                        fontSize = 20.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Émission en cours d'une chaîne en direct (01/12/2026) : ses heures autour d'un trait fin, son titre
                // étant déjà sur la ligne du nom (un direct n'a pas de position)
                if (programme != null) {
                    Spacer(modifier = Modifier.height(6.dp))
                    HeuresEmission(
                        emission = programme,
                        taillePolice = 14.sp,
                        hauteurBarre = 3.dp,
                        style = styleOmbre,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                // Film ou épisode : sa position, en trait fin (10 dp avant)
                if (duration > 0) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = formatTime(currentPosition),
                            color = Color.White.copy(alpha = 0.85f),
                            fontSize = 14.sp,
                            style = styleOmbre
                        )
                        LinearProgressIndicator(
                            progress = { (currentPosition.toFloat() / duration.toFloat()).coerceIn(0f, 1f) },
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 10.dp)
                                .height(3.dp)
                                .clip(RoundedCornerShape(1.5.dp)),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = Color.White.copy(alpha = 0.25f),
                            gapSize = 0.dp,
                            drawStopIndicator = {}
                        )
                        Text(
                            text = formatTime(duration),
                            color = Color.White.copy(alpha = 0.85f),
                            fontSize = 14.sp,
                            style = styleOmbre
                        )
                    }
                }
            }

            // ── À droite : les boutons, et sous eux le nom de celui qui a le curseur ──────────────────────────
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TvControlButton(
                    icon = Icons.Default.Subtitles,
                    contentDescription = LIBELLE_OPTIONS_LECTURE,
                    modifier = Modifier.focusRequester(optionsFocusRequester),
                    onFocused = { boutonSousCurseur = it },
                    onClick = onOpenOptions
                )

                TvControlButton(
                    icon = Icons.Default.SkipPrevious,
                    contentDescription = "Précédent",
                    onFocused = { boutonSousCurseur = it },
                    onClick = { viewModel.playPrevious() }
                )

                TvControlButton(
                    icon = Icons.Default.Replay10,
                    contentDescription = "Reculer de 10 s",
                    onFocused = { boutonSousCurseur = it },
                    onClick = { player.seekTo(player.currentPosition - 10000) }
                )

                TvControlButton(
                    icon = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = if (isPlaying) "Pause" else "Lire",
                    isMainAction = true,
                    modifier = Modifier.focusRequester(playFocusRequester),
                    onFocused = { boutonSousCurseur = it },
                    onClick = { if (isPlaying) player.pause() else player.play() }
                )

                TvControlButton(
                    icon = Icons.Default.Forward10,
                    contentDescription = "Avancer de 10 s",
                    onFocused = { boutonSousCurseur = it },
                    onClick = { player.seekTo(player.currentPosition + 10000) }
                )

                TvControlButton(
                    icon = Icons.Default.SkipNext,
                    contentDescription = "Suivant",
                    onFocused = { boutonSousCurseur = it },
                    onClick = { viewModel.playNext() }
                )

                TvControlButton(
                    icon = Icons.Default.Stop,
                    contentDescription = "Arrêter",
                    onFocused = { boutonSousCurseur = it },
                    onClick = { viewModel.stopAndShowMenu() }
                )
            }

            // Nom du bouton qui a le curseur : sur la télé, les icônes seules ne disent pas où sont les langues.
            // Hauteur gardée même vide (minLines), pour que la barre ne bouge pas quand le curseur arrive.
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = boutonSousCurseur,
                color = Color.White.copy(alpha = 0.9f),
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                style = styleOmbre,
                maxLines = 1,
                minLines = 1
            )
            }
        }
    }
}

/**
 * Fenêtre « Langue, sous-titres et image » de la télé.
 *
 * 27/11/2026 : chaque ligne était faite de DEUX éléments qui prenaient le curseur (.focusable() puis .clickable()).
 * Le curseur se posait d'abord sur le premier, qui ne s'éclairait pas et ne réagissait pas à OK ; c'est là que la
 * fenêtre le plaçait à l'ouverture. Le fond prenait aussi le curseur (invisible) et OK y fermait la fenêtre.
 * Maintenant : un seul élément par ligne, bien éclairé ; le curseur entre sur la langue en cours et ne sort pas de
 * la fenêtre ; Retour ou « Fermer » la ferment.
 */
@Composable
fun TvTrackSelectionDialog(
    player: Player,
    viewModel: PlayerViewModel,
    onDismiss: () -> Unit
) {
    var tracks by remember { mutableStateOf(player.currentTracks) }
    var trackParams by remember { mutableStateOf(player.trackSelectionParameters) }
    val selectedAspectRatio by viewModel.aspectRatioMode.collectAsStateWithLifecycle()
    val firstItemFocusRequester = remember { FocusRequester() }
    // Le curseur est-il déjà dans la fenêtre ? (lu par l'entrée ci-dessous, sans redessiner)
    val curseur = remember { object { var dedans = false } }

    // Retour ferme la fenêtre : la racine de l'écran télé passe la touche à Android, qui appelle le plus récent
    BackHandler(onBack = onDismiss)

    LaunchedEffect(Unit) {
        // Le curseur entre sur la langue en cours ; on insiste tant qu'il n'est pas dans la fenêtre
        repeat(8) { essai ->
            delay(if (essai == 0) 250L else 150L)
            if (curseur.dedans) return@LaunchedEffect
            try {
                firstItemFocusRequester.requestFocus()
            } catch (_: Exception) {}
        }
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onTracksChanged(t: Tracks) {
                tracks = t
            }
            override fun onTrackSelectionParametersChanged(p: TrackSelectionParameters) {
                trackParams = p
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.75f)),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier
                .width(560.dp)
                .heightIn(max = 480.dp)
                .onFocusChanged { curseur.dedans = it.hasFocus }
                // Le curseur ne sort pas de la fenêtre : les flèches restent dedans
                .focusProperties { onExit = { cancelFocusChange() } }
                .focusGroup(),
            color = Color(0xFF1A1A1A),
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.2f)),
            shadowElevation = 8.dp
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Text(
                    LIBELLE_OPTIONS_LECTURE,
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "OK : choisir   ·   Retour : fermer",
                    color = Color.White.copy(alpha = 0.7f),
                    fontSize = 13.sp,
                    modifier = Modifier.padding(top = 4.dp, bottom = 12.dp)
                )

                val audioGroups = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
                val textGroups = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
                // Le curseur entre sur la langue en cours (groupe, piste), sinon sur la première
                val audioEnCours: Pair<Int, Int>? = audioGroups.withIndex().firstNotNullOfOrNull { (g, group) ->
                    (0 until group.length).firstOrNull { group.isTrackSelected(it) }?.let { g to it }
                } ?: if (audioGroups.isNotEmpty() && audioGroups[0].length > 0) 0 to 0 else null

                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    item {
                        TitreSection("Audio")
                    }

                    if (audioGroups.isEmpty()) {
                        item { Text("Aucune piste audio disponible", color = Color.Gray, style = MaterialTheme.typography.bodySmall) }
                    } else {
                        var numero = 0
                        audioGroups.forEachIndexed { g, group ->
                            for (i in 0 until group.length) {
                                numero++
                                val format = group.getTrackFormat(i)
                                val isSelected = group.isTrackSelected(i)
                                val label = libelleAudio(format, numero)
                                val estCible = audioEnCours == (g to i)
                                item {
                                    TvSelectionItem(
                                        label = label,
                                        isSelected = isSelected,
                                        modifier = if (estCible) Modifier.focusRequester(firstItemFocusRequester) else Modifier,
                                        onClick = {
                                            player.trackSelectionParameters = player.trackSelectionParameters
                                                .buildUpon()
                                                .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, i))
                                                .build()
                                        }
                                    )
                                }
                            }
                        }
                    }

                    item { Spacer(Modifier.height(10.dp)) }

                    item {
                        TitreSection("Sous-titres")
                    }

                    val isTextDisabled = trackParams.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)

                    item {
                        TvSelectionItem(
                            label = "Désactivés",
                            isSelected = isTextDisabled,
                            modifier = if (audioEnCours == null) Modifier.focusRequester(firstItemFocusRequester) else Modifier,
                            onClick = {
                                player.trackSelectionParameters = player.trackSelectionParameters
                                    .buildUpon()
                                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                                    .build()
                            }
                        )
                    }

                    var numeroTexte = 0
                    textGroups.forEach { group ->
                        for (i in 0 until group.length) {
                            numeroTexte++
                            val format = group.getTrackFormat(i)
                            val isSelected = group.isTrackSelected(i) && !isTextDisabled
                            val label = libelleSousTitre(format, numeroTexte)
                            item {
                                TvSelectionItem(
                                    label = label,
                                    isSelected = isSelected,
                                    onClick = {
                                        player.trackSelectionParameters = player.trackSelectionParameters
                                            .buildUpon()
                                            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                                            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, i))
                                            .build()
                                    }
                                )
                            }
                        }
                    }

                    item { Spacer(Modifier.height(10.dp)) }

                    item {
                        TitreSection("Format d'image")
                    }

                    AspectRatioMode.entries.forEach { mode ->
                        val isSelected = selectedAspectRatio == mode
                        item {
                            TvSelectionItem(
                                label = mode.label,
                                isSelected = isSelected,
                                onClick = {
                                    viewModel.setAspectRatioMode(mode)
                                }
                            )
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))
                TvSelectionItem(
                    label = "Fermer",
                    isSelected = false,
                    showRadio = false,
                    onClick = onDismiss
                )
            }
        }
    }
}

@Composable
private fun TitreSection(texte: String) {
    Text(
        texte,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 4.dp, bottom = 4.dp)
    )
}

/**
 * Une ligne de la fenêtre des langues. UN SEUL élément prend le curseur (le clic) : avant le 27/11/2026, un
 * .focusable() en plus en faisait deux, dont le premier, invisible, ne réagissait pas à OK.
 * Ligne qui a le curseur : fond plein de la couleur de l'appli, bord blanc, texte blanc en gras.
 */
@Composable
fun TvSelectionItem(
    label: String,
    isSelected: Boolean,
    modifier: Modifier = Modifier,
    showRadio: Boolean = true,
    onClick: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (isFocused) 1.03f else 1f, label = "taille")
    val backgroundColor by animateColorAsState(
        targetValue = if (isFocused) CurseurTv.fond else Color.White.copy(alpha = 0.06f), // blanc sous le curseur (08/12/2026)
        label = "fond"
    )
    val couleurTexte = when {
        isFocused -> CurseurTv.texte
        isSelected -> MaterialTheme.colorScheme.primary
        else -> Color.White
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .scale(scale)
            .onFocusChanged { isFocused = it.isFocused }
            .clickable { onClick() },
        color = backgroundColor,
        shape = RoundedCornerShape(10.dp),
        border = null
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (showRadio) Arrangement.Start else Arrangement.Center
        ) {
            if (showRadio) {
                RadioButton(
                    selected = isSelected,
                    onClick = null,
                    colors = RadioButtonDefaults.colors(
                        selectedColor = if (isFocused) CurseurTv.texte else MaterialTheme.colorScheme.primary,
                        unselectedColor = if (isFocused) CurseurTv.texteDiscret else Color.White.copy(alpha = 0.7f)
                    )
                )
                Spacer(Modifier.width(12.dp))
            }
            Text(
                text = label,
                color = couleurTexte,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (isFocused || isSelected) FontWeight.Bold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = if (showRadio) Modifier.weight(1f) else Modifier
            )
            if (showRadio && isSelected) {
                Spacer(Modifier.width(8.dp))
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = "Choisi",
                    tint = if (isFocused) CurseurTv.texte else MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}


/**
 * Un bouton de la barre de lecture de la télé. Barre discrète (07/12/2026) : plus petit (40 dp, 52 dp pour
 * lecture/pause, contre 56 et 72), sans fond tant qu'il n'a pas le curseur. Le curseur : rond BLANC plein, icône
 * NOIRE, agrandi (Sébastien, 07/12/2026 22:09 : l'icône blanche sur le rond lavande clair ressortait peu de loin).
 */
@Composable
fun TvControlButton(
    icon: ImageVector,
    contentDescription: String,
    modifier: Modifier = Modifier,
    isMainAction: Boolean = false,
    onFocused: (String) -> Unit = {},
    onClick: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (isFocused) 1.2f else 1f)
    val backgroundColor by animateColorAsState(
        targetValue = if (isFocused) Color.White else Color.Transparent
    )
    val contentColor by animateColorAsState(
        targetValue = if (isFocused) Color.Black else Color.White.copy(alpha = 0.9f)
    )

    val size = if (isMainAction) 52.dp else 40.dp
    val iconSize = if (isMainAction) 36.dp else 26.dp

    Box(
        modifier = modifier
            .size(size)
            .scale(scale)
            .clip(CircleShape)
            .background(backgroundColor)
            .onFocusChanged {
                isFocused = it.isFocused
                if (it.isFocused) onFocused(contentDescription)
            }
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = contentColor,
            modifier = Modifier.size(iconSize)
        )
    }
}

/** « Français · AAC stéréo », « Anglais · Dolby Digital 5.1 » ; langue inconnue : « Piste 2 · AAC stéréo ». */
private fun libelleAudio(format: Format, numero: Int): String {
    val langue = if (format.language == null || format.language == "und") "Piste $numero" else getLanguageName(format.language)
    val codec = when (format.sampleMimeType) {
        "audio/mp4a-latm" -> "AAC"
        "audio/ac3" -> "Dolby Digital"
        "audio/eac3", "audio/eac3-joc" -> "Dolby Digital Plus"
        "audio/vnd.dts", "audio/vnd.dts.hd" -> "DTS"
        "audio/true-hd" -> "Dolby TrueHD"
        "audio/mpeg", "audio/mpeg-L1", "audio/mpeg-L2" -> "MPEG"
        "audio/opus" -> "Opus"
        else -> null
    }
    val canaux = when (format.channelCount) {
        1 -> "mono"
        2 -> "stéréo"
        6 -> "5.1"
        8 -> "7.1"
        else -> null
    }
    val technique = listOfNotNull(codec, canaux).joinToString(" ").ifBlank { null }
    val nom = format.label?.takeIf { it.isNotBlank() && !it.equals(langue, ignoreCase = true) }
    return listOfNotNull(langue, nom, technique).joinToString("  ·  ")
}

/** « Français », « Anglais · forcés » ; langue inconnue : « Sous-titres 2 ». */
private fun libelleSousTitre(format: Format, numero: Int): String {
    val langue = if (format.language == null || format.language == "und") "Sous-titres $numero" else getLanguageName(format.language)
    val nom = format.label?.takeIf { it.isNotBlank() && !it.equals(langue, ignoreCase = true) }
    val forces = if ((format.selectionFlags and C.SELECTION_FLAG_FORCED) != 0) "forcés" else null
    return listOfNotNull(langue, nom, forces).joinToString("  ·  ")
}

private fun getLanguageName(code: String?): String {
    if (code == null || code == "und") return "Inconnu"
    val displayName = try {
        val locale = java.util.Locale.forLanguageTag(code)
        val name = locale.getDisplayLanguage(java.util.Locale.FRANCE)
        if (name.isEmpty() || name == code) {
            java.util.Locale.Builder().setLanguage(code).build().getDisplayLanguage(java.util.Locale.FRANCE)
        } else name
    } catch (e: Exception) {
        code
    }
    return displayName.replaceFirstChar { it.uppercase() }
}

private fun formatTime(ms: Long): String {
    if (ms < 0) return "00:00"
    val totalSeconds = ms / 1000
    val seconds = totalSeconds % 60
    val minutes = (totalSeconds / 60) % 60
    val hours = totalSeconds / 3600
    return if (hours > 0) "%02d:%02d:%02d".format(hours, minutes, seconds) else "%02d:%02d".format(minutes, seconds)
}
