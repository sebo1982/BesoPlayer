package be.sebo.besoplayer.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Replay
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.input.key.*
import coil.compose.AsyncImage
import coil.request.ImageRequest
import be.sebo.besoplayer.data.model.PlaylistItem
import be.sebo.besoplayer.data.model.EpgProgram
import be.sebo.besoplayer.ui.WatchStatus
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ChannelItem(
    channel: PlaylistItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    title: String = channel.title,
    isFavorite: Boolean = false,
    isPlaying: Boolean = false,
    watchStatus: WatchStatus = WatchStatus.NONE,
    epgProgram: EpgProgram? = null,
    onToggleFavorite: (() -> Unit)? = null,
    onEdit: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    onFocus: (() -> Unit)? = null,
    shouldRequestFocus: Boolean = false,
    onFocusApplied: () -> Unit = {}
) {
    val timeFormat = remember { SimpleDateFormat("HH'h'mm", Locale.FRANCE) }
    var isFocused by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }
    // Titre coupé qui défile : sous le curseur à la télé, toujours sur un écran tactile (TitreDefilant.kt)
    val titreDefile = titreDefilantActif(isFocused)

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
    
    val backgroundColor by animateColorAsState(
        targetValue = when {
            isFocused -> CurseurTv.fond // Blanc, texte noir : lisible de loin (08/12/2026, CurseurTv ; avant lavande clair et texte blanc)
            isPlaying -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.4f)
            else -> Color.Black.copy(alpha = 0.2f)
        },
        label = "backgroundColor"
    )

    Card(
        modifier = modifier
            .fillMaxWidth()
            .focusRequester(focusRequester)
            .onFocusChanged { isFocused = it.isFocused }
            .scale(if (isFocused) 1.05f else 1f)
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyUp && isFocused) {
                    when (event.key) {
                        Key.F1, Key.F2, Key.F3, Key.F4 -> {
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
            ),
        shape = RoundedCornerShape(8.dp),
        border = if (isFocused) {
            BorderStroke(3.dp, Color.White) // Bordure blanche pour contraste maximal
        } else if (isPlaying) {
            BorderStroke(2.dp, MaterialTheme.colorScheme.secondary)
        } else BorderStroke(1.dp, Color.White.copy(alpha = 0.15f)),
        colors = CardDefaults.cardColors(
            containerColor = backgroundColor,
            contentColor = if (isFocused) CurseurTv.texte else MaterialTheme.colorScheme.onSurface
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = if (isFocused) 12.dp else 0.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp), // Un peu plus de padding
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Logo
            Box(contentAlignment = Alignment.Center) {
                AsyncImage(
                    model = ImageRequest.Builder(LocalContext.current)
                        .data(channel.logo)
                        .crossfade(true)
                        .build(),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .size(40.dp) // Un peu plus grand
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color.White.copy(alpha = 0.1f))
                        .padding(4.dp)
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            // Titre et EPG
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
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
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium, // Plus grand
                        fontWeight = if (isFocused || isPlaying) FontWeight.Bold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = finDuTitre(titreDefile),
                        modifier = Modifier.weight(1f, fill = false).titreDefilant(titreDefile),
                        color = if (isFocused) CurseurTv.texte else if (isPlaying) MaterialTheme.colorScheme.secondary else Color.White
                    )
                    if (channel.isLocked) {
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.Default.Lock, null, tint = Color.Red, modifier = Modifier.size(16.dp))
                    }
                    val hasCatchup = !channel.catchup.isNullOrBlank() || (channel.catchupDays != null && channel.catchupDays > 0)
                    if (hasCatchup) {
                        Spacer(Modifier.width(4.dp))
                        Box(
                            modifier = Modifier
                                .size(18.dp)
                                .background(
                                    color = if (isFocused) CurseurTv.texte else MaterialTheme.colorScheme.secondary,
                                    shape = androidx.compose.foundation.shape.CircleShape
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "R",
                                color = if (isFocused) CurseurTv.fond else Color.Black,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }
                }
                
                if (epgProgram != null) {
                    val start = timeFormat.format(java.util.Date(epgProgram.startTime))
                    val stop = timeFormat.format(java.util.Date(epgProgram.endTime))
                    Text(
                        text = "$start - \"${epgProgram.title}\" - $stop",
                        style = MaterialTheme.typography.bodySmall, // Un peu plus grand que labelSmall
                        color = if (isFocused) CurseurTv.texteDiscret else Color.White.copy(alpha = 0.8f),
                        maxLines = 1,
                        // Le programme défile comme le titre (23/11/2026, Sébastien : « il manque juste le défilement
                        // des chaînes ») : sous le curseur à la télé, toujours sur un écran tactile. C'est presque
                        // toujours cette ligne qui est coupée, le nom de la chaîne tenant le plus souvent en entier.
                        overflow = finDuTitre(titreDefile),
                        modifier = Modifier.padding(top = 2.dp).titreDefilant(titreDefile)
                    )
                }
            }

            // Favori
            if (onToggleFavorite != null) {
                IconButton(onClick = onToggleFavorite) {
                    Icon(
                        imageVector = if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        contentDescription = "Favori",
                        tint = if (isFavorite) Color.Red else if (isFocused) CurseurTv.texteDiscret else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                    )
                }
            }

            // Modifier
            if (onEdit != null) {
                IconButton(onClick = onEdit) {
                    Icon(
                        imageVector = Icons.Default.Edit,
                        contentDescription = "Modifier",
                        tint = if (isFocused) CurseurTv.texte else MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)
                    )
                }
            }
        }
    }
}
