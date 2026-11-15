package com.example.besoplayer.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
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
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.besoplayer.viewmodel.PlayerViewModel
import com.example.besoplayer.viewmodel.AspectRatioMode
import kotlinx.coroutines.delay

@OptIn(UnstableApi::class)
@Composable
fun TvPlaybackControls(
    player: Player,
    title: String?,
    viewModel: PlayerViewModel,
    modifier: Modifier = Modifier,
    playFocusRequester: FocusRequester = remember { FocusRequester() }
) {
    var isPlaying by remember { mutableStateOf(player.isPlaying) }
    var currentPosition by remember { mutableLongStateOf(player.currentPosition) }
    var duration by remember { mutableLongStateOf(player.duration) }
    
    var showTrackSettingsLocal by remember { mutableStateOf(false) }

    LaunchedEffect(player) {
        while (true) {
            isPlaying = player.isPlaying
            currentPosition = player.currentPosition
            duration = player.duration
            delay(1000)
        }
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 64.dp, vertical = 32.dp),
        color = Color.Black.copy(alpha = 0.85f),
        shape = RoundedCornerShape(24.dp)
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Titre
            if (!title.isNullOrBlank()) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineMedium, // Plus grand
                    color = Color.White,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 2, // Permettre 2 lignes
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Barre de progression
            if (duration > 0) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = formatTime(currentPosition),
                        color = Color.White,
                        fontSize = 14.sp
                    )
                    
                    LinearProgressIndicator(
                        progress = { if (duration > 0) currentPosition.toFloat() / duration.toFloat() else 0f },
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 16.dp)
                            .height(10.dp)
                            .clip(RoundedCornerShape(5.dp)),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = Color.White.copy(alpha = 0.2f)
                    )

                    Text(
                        text = formatTime(duration),
                        color = Color.White,
                        fontSize = 14.sp
                    )
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            // Boutons de contrôle (7 boutons)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                TvControlButton(
                    icon = Icons.Default.Settings,
                    contentDescription = "Pistes et Options",
                    onClick = { showTrackSettingsLocal = true }
                )

                TvControlButton(
                    icon = Icons.Default.SkipPrevious,
                    contentDescription = "Précédent",
                    onClick = { viewModel.playPrevious() }
                )

                TvControlButton(
                    icon = Icons.Default.Replay10,
                    contentDescription = "Reculer de 10s",
                    onClick = { player.seekTo(player.currentPosition - 10000) }
                )

                TvControlButton(
                    icon = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = if (isPlaying) "Pause" else "Lire",
                    isMainAction = true,
                    modifier = Modifier.focusRequester(playFocusRequester),
                    onClick = { if (isPlaying) player.pause() else player.play() }
                )

                TvControlButton(
                    icon = Icons.Default.Forward10,
                    contentDescription = "Avancer de 10s",
                    onClick = { player.seekTo(player.currentPosition + 10000) }
                )

                TvControlButton(
                    icon = Icons.Default.SkipNext,
                    contentDescription = "Suivant",
                    onClick = { viewModel.playNext() }
                )

                TvControlButton(
                    icon = Icons.Default.Stop,
                    contentDescription = "Arrêter",
                    onClick = { viewModel.stopAndShowMenu() }
                )

                if (showTrackSettingsLocal) {
                    TvTrackSelectionDialog(
                        player = player,
                        viewModel = viewModel,
                        onDismiss = { showTrackSettingsLocal = false }
                    )
                }
            }
        }
    }
}

@OptIn(UnstableApi::class)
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

    LaunchedEffect(Unit) {
        delay(400) // Laisser le temps à l'overlay de s'afficher
        try {
            firstItemFocusRequester.requestFocus()
        } catch (_: Exception) {}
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
            .background(Color.Black.copy(alpha = 0.9f))
            .clickable(onClick = onDismiss),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier
                .width(400.dp)
                .heightIn(max = 500.dp)
                .clickable(enabled = false) {}, // Empêche la fermeture au clic sur le contenu
            color = Color(0xFF1A1A1A),
            shape = RoundedCornerShape(16.dp),
            shadowElevation = 8.dp
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    "Options de lecture", 
                    style = MaterialTheme.typography.titleLarge, 
                    color = Color.White,
                    modifier = Modifier.padding(bottom = 16.dp)
                )
                
                val audioGroups = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
                val textGroups = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }

                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item {
                        Text("Audio", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(vertical = 8.dp))
                    }
                    
                    if (audioGroups.isEmpty()) {
                        item { Text("Aucune piste audio disponible", color = Color.Gray, style = MaterialTheme.typography.bodySmall) }
                    } else {
                        var firstAudio = true
                        audioGroups.forEach { group ->
                            for (i in 0 until group.length) {
                                val format = group.getTrackFormat(i)
                                val isSelected = group.isTrackSelected(i)
                                val isFirst = firstAudio
                                if (isFirst) firstAudio = false
                                
                                item {
                                    val langName = getLanguageName(format.language)
                                    TvSelectionItem(
                                        label = "$langName (${format.label ?: format.sampleMimeType?.substringAfter("/") ?: "Audio"})",
                                        isSelected = isSelected,
                                        modifier = if (isFirst) Modifier.focusRequester(firstItemFocusRequester) else Modifier,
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

                    item { Spacer(Modifier.height(16.dp)) }

                    item {
                        Text("Sous-titres", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(vertical = 8.dp))
                    }

                    val isTextDisabled = trackParams.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)

                    item {
                        TvSelectionItem(
                            label = "Désactivés",
                            isSelected = isTextDisabled,
                            modifier = if (audioGroups.isEmpty()) Modifier.focusRequester(firstItemFocusRequester) else Modifier,
                            onClick = {
                                player.trackSelectionParameters = player.trackSelectionParameters
                                    .buildUpon()
                                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                                    .build()
                            }
                        )
                    }

                    textGroups.forEach { group ->
                        for (i in 0 until group.length) {
                            val format = group.getTrackFormat(i)
                            val isSelected = group.isTrackSelected(i) && !isTextDisabled
                            val langName = getLanguageName(format.language)
                            item {
                                TvSelectionItem(
                                    label = "$langName (${format.label ?: "Texte"})",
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

                    item { Spacer(Modifier.height(16.dp)) }

                    item {
                        Text("Format d'image", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(vertical = 8.dp))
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
                
                Button(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth().padding(top = 16.dp)
                ) { Text("Fermer") }
            }
        }
    }
}

@Composable
fun TvSelectionItem(
    label: String,
    isSelected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (isFocused) 1.05f else 1f, label = "scale")
    val backgroundColor by animateColorAsState(
        targetValue = if (isFocused) MaterialTheme.colorScheme.primary.copy(alpha = 0.2f) else Color.Transparent
    )

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .scale(scale)
            .focusable() // Ajout explicite pour le focus TV
            .onFocusChanged { isFocused = it.isFocused }
            .clickable { onClick() },
        color = backgroundColor,
        shape = RoundedCornerShape(8.dp),
        border = if (isFocused) BorderStroke(3.dp, Color.White) else null
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RadioButton(
                selected = isSelected,
                onClick = null,
                colors = RadioButtonDefaults.colors(selectedColor = MaterialTheme.colorScheme.primary)
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = label,
                color = if (isSelected) MaterialTheme.colorScheme.primary else Color.White,
                style = MaterialTheme.typography.bodyLarge
            )
        }
    }
}


@Composable
fun TvControlButton(
    icon: ImageVector,
    contentDescription: String,
    modifier: Modifier = Modifier,
    isMainAction: Boolean = false,
    onClick: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (isFocused) 1.25f else 1f)
    val backgroundColor by animateColorAsState(
        targetValue = if (isFocused) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.15f)
    )
    val contentColor by animateColorAsState(
        targetValue = if (isFocused) Color.White else Color.White.copy(alpha = 0.8f)
    )

    val size = if (isMainAction) 72.dp else 56.dp
    val iconSize = if (isMainAction) 44.dp else 32.dp

    Box(
        modifier = modifier
            .size(size)
            .scale(scale)
            .clip(CircleShape)
            .background(backgroundColor)
            .then(if (isFocused) Modifier.border(3.dp, Color.White, CircleShape) else Modifier)
            .onFocusChanged { isFocused = it.isFocused }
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
