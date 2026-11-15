package com.example.besoplayer.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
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
import com.example.besoplayer.ui.WatchStatus

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MediaPosterItem(
    title: String,
    posterUrl: String?,
    rating: String? = null,
    watchStatus: WatchStatus = WatchStatus.NONE,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var isFocused by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .width(95.dp)
            .onFocusChanged { isFocused = it.isFocused }
            .scale(if (isFocused) 1.1f else 1f)
            .combinedClickable(
                onClick = onClick,
                onLongClick = { onLongClick?.invoke() }
            ),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            contentAlignment = Alignment.TopEnd,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .border(
                    width = if (isFocused) 4.dp else 1.dp, // Plus épais quand focus
                    color = if (isFocused) Color.White else Color.White.copy(alpha = 0.15f), // Blanc pour le focus
                    shape = RoundedCornerShape(8.dp)
                )
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .aspectRatio(2f / 3f)
                    .fillMaxWidth()
                    .background(Color(0xFF222222))
            ) {
                // Icône de remplacement : visible tant que l'affiche manque, se charge ou ne se charge pas
                Icon(
                    imageVector = Icons.Default.Movie,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.35f),
                    modifier = Modifier.size(32.dp)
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
            }

            // Note/Rating en haut à gauche
            if (!rating.isNullOrBlank() && rating != "0" && rating != "0.0") {
                Surface(
                    modifier = Modifier.align(Alignment.TopStart).padding(4.dp),
                    color = Color.Black.copy(alpha = 0.8f),
                    shape = RoundedCornerShape(4.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Star, null, tint = Color(0xFFFFD700), modifier = Modifier.size(10.dp))
                        Spacer(Modifier.width(2.dp))
                        Text(rating, color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            if (watchStatus != WatchStatus.NONE) {
                Surface(
                    modifier = Modifier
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
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = if (isFocused) FontWeight.Bold else FontWeight.Normal
            ),
            color = if (isFocused) Color.White else Color.White.copy(alpha = 0.8f),
            maxLines = if (isFocused) 1 else 2,
            overflow = if (isFocused) TextOverflow.Clip else TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            lineHeight = 14.sp,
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
