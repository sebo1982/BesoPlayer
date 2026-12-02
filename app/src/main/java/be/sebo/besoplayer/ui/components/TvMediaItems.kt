@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package be.sebo.besoplayer.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.request.videoFramePercent
import be.sebo.besoplayer.ui.WatchStatus

@Composable
fun TvMediaVignetteItem(
    title: String,
    posterUrl: String?,
    modifier: Modifier = Modifier,
    rating: String? = null,
    plot: String? = null,
    watchStatus: WatchStatus = WatchStatus.NONE,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
) {
    var isFocused by remember { mutableStateOf(false) }
    val scale by androidx.compose.animation.core.animateFloatAsState(if (isFocused) 1.15f else 1f)
    val borderColor = if (isFocused) Color.White else Color.White.copy(alpha = 0.15f)
    val borderThickness = if (isFocused) 5.dp else 1.dp

    Column(
        modifier = modifier
            .width(160.dp) // Plus grand sur TV
            .scale(scale)
            .onFocusChanged { state -> isFocused = state.isFocused }
            // Appui long sur OK : le menu d'options (avant le 01/12/2026, onLongClick était reçu mais jamais branché)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(8.dp))
                .border(borderThickness, borderColor, RoundedCornerShape(8.dp))
                .background(Color(0xFF222222))
        ) {
            // Icône de remplacement : visible tant que l'affiche manque, se charge ou ne se charge pas
            Icon(
                imageVector = Icons.Default.Movie,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.35f),
                modifier = Modifier.size(36.dp)
            )
            if (!posterUrl.isNullOrBlank()) {
                AsyncImage(
                    model = ImageRequest.Builder(LocalContext.current)
                        .data(posterUrl).videoFramePercent(0.1) // vidéo du téléphone : image prise à 10 %, la première est souvent noire
                        .crossfade(true)
                        .build(),
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            }

            if (!rating.isNullOrBlank() && rating != "0.0") {
                Surface(
                    modifier = Modifier.align(Alignment.TopStart).padding(4.dp),
                    color = Color.Black.copy(alpha = 0.8f),
                    shape = RoundedCornerShape(4.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Star, null, tint = Color(0xFFFFD700), modifier = Modifier.size(12.dp))
                        Spacer(Modifier.width(2.dp))
                        Text(rating, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            if (watchStatus != WatchStatus.NONE) {
                Surface(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(if (watchStatus == WatchStatus.FINISHED) 18.dp else 12.dp),
                    color = if (watchStatus == WatchStatus.FINISHED) Color(0xFF2E7D32) else Color.Red,
                    shape = androidx.compose.foundation.shape.CircleShape
                ) {
                    if (watchStatus == WatchStatus.FINISHED) {
                        Box(contentAlignment = Alignment.Center) {
                            Text("V", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Black)
                        }
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall.copy(
                fontWeight = if (isFocused) FontWeight.Bold else FontWeight.Normal
            ),
            color = if (isFocused) Color.White else Color.White.copy(alpha = 0.8f),
            maxLines = if (isFocused) 1 else 2,
            overflow = if (isFocused) TextOverflow.Clip else TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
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
        if (isFocused && !plot.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = plot,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.sp),
                color = Color.Gray,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
        }
    }
    
    // Gestion du clic long (Menu contextuel sur TV)
    // On pourrait utiliser un intercepteur de touches D-pad Center long press
}

@Composable
fun TvMediaPosterItem(
    title: String,
    posterUrl: String?,
    modifier: Modifier = Modifier,
    rating: String? = null,
    watchStatus: WatchStatus = WatchStatus.NONE,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
) {
    var isFocused by remember { mutableStateOf(false) }
    val scale by androidx.compose.animation.core.animateFloatAsState(if (isFocused) 1.15f else 1f)
    val borderColor = if (isFocused) Color.White else Color.White.copy(alpha = 0.15f)
    val borderThickness = if (isFocused) 5.dp else 1.dp

    Column(
        modifier = modifier
            .width(120.dp)
            .scale(scale)
            .onFocusChanged { state -> isFocused = state.isFocused }
            // Appui long sur OK : le menu d'options (avant le 01/12/2026, onLongClick était reçu mais jamais branché)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(8.dp))
                .border(borderThickness, borderColor, RoundedCornerShape(8.dp))
                .background(Color.White.copy(alpha = 0.1f))
        ) {
            AsyncImage(
                model = ImageRequest.Builder(LocalContext.current)
                    .data(posterUrl).videoFramePercent(0.1) // vidéo du téléphone : image prise à 10 %, la première est souvent noire
                    .crossfade(true)
                    .build(),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                placeholder = androidx.compose.ui.res.painterResource(id = android.R.drawable.ic_menu_report_image),
                error = androidx.compose.ui.res.painterResource(id = android.R.drawable.ic_menu_report_image)
            )

            if (!rating.isNullOrBlank() && rating != "0.0") {
                Surface(
                    modifier = Modifier.align(Alignment.TopStart).padding(4.dp),
                    color = Color.Black.copy(alpha = 0.8f),
                    shape = RoundedCornerShape(4.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Star, null, tint = Color(0xFFFFD700), modifier = Modifier.size(12.dp))
                        Spacer(Modifier.width(2.dp))
                        Text(rating, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            if (watchStatus != WatchStatus.NONE) {
                Surface(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(if (watchStatus == WatchStatus.FINISHED) 18.dp else 12.dp),
                    color = if (watchStatus == WatchStatus.FINISHED) Color(0xFF2E7D32) else Color.Red,
                    shape = androidx.compose.foundation.shape.CircleShape
                ) {
                    if (watchStatus == WatchStatus.FINISHED) {
                        Box(contentAlignment = Alignment.Center) {
                            Text("V", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Black)
                        }
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall.copy(
                fontWeight = if (isFocused) FontWeight.Bold else FontWeight.Normal
            ),
            color = if (isFocused) Color.White else Color.White.copy(alpha = 0.8f),
            maxLines = if (isFocused) 1 else 2,
            overflow = if (isFocused) TextOverflow.Clip else TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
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
    }
}
