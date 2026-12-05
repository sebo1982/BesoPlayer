package be.sebo.besoplayer.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.focusable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import be.sebo.besoplayer.data.model.EpgProgram
import be.sebo.besoplayer.data.model.PlaylistItem
import be.sebo.besoplayer.ui.components.ScaledIconButton
import be.sebo.besoplayer.ui.components.finDuTitre
import be.sebo.besoplayer.ui.components.titreDefilant
import java.text.SimpleDateFormat
import java.util.*
import kotlinx.coroutines.launch
import androidx.compose.foundation.lazy.rememberLazyListState

/** Place d'« Aujourd'hui » dans le bandeau des jours : après les 3 jours passés du guide. */
private const val INDEX_AUJOURDHUI = 3

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EpgGuideScreen(
    upcomingEpg: Map<PlaylistItem, List<EpgProgram>>,
    onChannelClick: (PlaylistItem, EpgProgram?) -> Unit,
    onClose: () -> Unit,
    onRefreshEpg: (() -> Unit)? = null,
    // Par-dessus une vidéo (téléphone, puis télé le 05/12/2026 18:21) : fond qui laisse voir la vidéo (util/ListeSurVideo)
    surVideo: Boolean = false,
    // La fiche d'une émission est ouverte : le Guide ne s'efface pas dessous
    onFenetre: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val dayFormat = remember { SimpleDateFormat("EEE dd MMM", Locale.FRANCE) }
    val hourFormat = remember { SimpleDateFormat("HH:mm", Locale.FRANCE) }

    val scope = rememberCoroutineScope()
    
    var focusedProgram by remember { mutableStateOf<EpgProgram?>(null) }
    var selectedProgramForDetails by remember { mutableStateOf<Pair<PlaylistItem, EpgProgram>?>(null) }
    // Prévenir l'écran principal : sa minuterie d'effacement attend que la fiche de l'émission soit refermée
    val ficheOuverte = selectedProgramForDetails != null
    val onFenetreActuel by androidx.compose.runtime.rememberUpdatedState(onFenetre)
    LaunchedEffect(ficheOuverte) { onFenetreActuel(ficheOuverte) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { onFenetreActuel(false) } }

    val calendar = Calendar.getInstance().apply {
        add(Calendar.DAY_OF_YEAR, -3) // Alignement sur les 3 jours du repo
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    val weekStart = calendar.timeInMillis
    
    val days = remember {
        (0..5).map { offset -> // 6 jours (3 passés, aujourd'hui, et 2 futurs)
            Calendar.getInstance().apply {
                timeInMillis = weekStart
                add(Calendar.DAY_OF_YEAR, offset)
            }.time
        }
    }
    
    val minuteWidth = 2.dp 
    val dayWidth = (24 * 60 * 2).dp
    val channelColumnWidth = 120.dp
    val rowHeight = 50.dp
    
    val horizontalScrollState = rememberScrollState()
    val density = LocalDensity.current

    // Grille déjà placée (sur maintenant, ou par un choix de jour) : avant, son début ne veut pas dire « 3 jours avant ».
    var grillePlacee by remember { mutableStateOf(false) }

    // Jour visible, recalculé seulement quand il change (pas à chaque image du défilement).
    // Tant que la grille n'est pas placée (chargement du guide), c'est aujourd'hui (23/11/2026).
    val dayPxWidth = with(density) { dayWidth.toPx() }
    val currentVisibleDayIndex by remember(dayPxWidth, days.size) {
        derivedStateOf {
            if (!grillePlacee && horizontalScrollState.value == 0) INDEX_AUJOURDHUI
            else (horizontalScrollState.value / dayPxWidth).toInt().coerceIn(0, days.size - 1)
        }
    }

    LaunchedEffect(upcomingEpg) {
        if (upcomingEpg.isNotEmpty() && horizontalScrollState.value == 0) {
            val now = System.currentTimeMillis()
            val minutesSinceStart = (now - weekStart) / 60000
            val scrollPx = with(density) { (minutesSinceStart.toFloat() * minuteWidth.value).dp.toPx() }
            horizontalScrollState.scrollTo((scrollPx - with(density) { 200.dp.toPx() }).toInt().coerceAtLeast(0))
        }
        if (upcomingEpg.isNotEmpty()) grillePlacee = true
    }

    // Le jour en surbrillance reste visible dans le bandeau, sans le faire glisser (demande de Sébastien, 23/11/2026) :
    // le bandeau s'ouvre sur la veille, aujourd'hui et la suite, puis suit le jour que montre la grille.
    // Sur un écran assez large pour les six jours, rien ne bouge.
    val bandeauJours = rememberLazyListState(initialFirstVisibleItemIndex = INDEX_AUJOURDHUI - 1)
    LaunchedEffect(currentVisibleDayIndex) {
        val infos = bandeauJours.layoutInfo
        val puce = infos.visibleItemsInfo.firstOrNull { it.index == currentVisibleDayIndex }
        val entiere = puce != null &&
            puce.offset >= infos.viewportStartOffset &&
            puce.offset + puce.size <= infos.viewportEndOffset
        if (!entiere) bandeauJours.animateScrollToItem((currentVisibleDayIndex - 1).coerceAtLeast(0))
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            // Par-dessus une vidéo (téléphone) : noir 80 % -> 65 %, la vidéo se voit à travers ; sinon comme avant
            .then(
                if (surVideo) Modifier.background(
                    androidx.compose.ui.graphics.Brush.horizontalGradient(
                        0f to Color.Black.copy(alpha = be.sebo.besoplayer.util.ListeSurVideo.GUIDE_GAUCHE),
                        1f to Color.Black.copy(alpha = be.sebo.besoplayer.util.ListeSurVideo.GUIDE_DROITE)
                    )
                ) else Modifier.background(Color(0xFF0A0A0A))
            )
    ) {
        // 1. Zone de Détails (Focus TV)
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .height(70.dp),
            color = Color.Black.copy(alpha = 0.5f)
        ) {
            Row(modifier = Modifier.padding(8.dp)) {
                Column(modifier = Modifier.weight(1f)) {
                    focusedProgram?.let { prog ->
                        Text(
                            text = prog.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${hourFormat.format(Date(prog.startTime))} - ${hourFormat.format(Date(prog.endTime))}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = prog.description ?: "Pas de description",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.LightGray,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    } ?: Text(
                            text = "Grille des programmes",
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White
                        )
                }
                
                ScaledIconButton(onClick = onClose, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Default.Close, "Fermer", tint = Color.White)
                }
            }
        }

        // 2. Sélecteur de jour
        LazyRow(
            state = bandeauJours,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(days.size) { index ->
                val date = days[index]
                val isToday = index == INDEX_AUJOURDHUI // Aujourd'hui vient après les 3 jours passés

                // Ce jour est-il celui actuellement "visible" (approximativement)
                val isSelected = index == currentVisibleDayIndex

                FilterChip(
                    selected = isSelected,
                    onClick = {
                        grillePlacee = true
                        scope.launch {
                            val targetPx = with(density) { (index * dayWidth.toPx()).toInt() }
                            horizontalScrollState.animateScrollTo(targetPx)
                        }
                    },
                    label = { 
                        Text(
                            text = if (isToday) "Aujourd'hui" else dayFormat.format(date).replaceFirstChar { it.uppercase() },
                            fontSize = 12.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                        ) 
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.2f) else Color.White.copy(alpha = 0.1f),
                        labelColor = if (isSelected) MaterialTheme.colorScheme.primary else Color.White,
                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                        selectedLabelColor = Color.Black
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = isSelected,
                        borderColor = Color.White.copy(alpha = 0.2f),
                        selectedBorderColor = MaterialTheme.colorScheme.primary
                    )
                )
            }
        }

        val sortedEntries = remember(upcomingEpg) { upcomingEpg.entries.toList() }
        val hasPrograms = sortedEntries.any { it.value.isNotEmpty() }

        if (upcomingEpg.isEmpty() || !hasPrograms) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.padding(32.dp)
                ) {
                    if (upcomingEpg.isEmpty()) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                        Text("Chargement du guide EPG...", color = Color.White)
                    } else {
                        Icon(Icons.Default.Replay, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(48.dp))
                        Text("Aucun programme EPG disponible", color = Color.White, style = MaterialTheme.typography.titleMedium)
                        Text("Vérifiez vos sources EPG dans les paramètres ou relancez le téléchargement.", color = Color.Gray, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                        if (onRefreshEpg != null) {
                            Button(onClick = onRefreshEpg) {
                                Text("Forcer la mise à jour EPG")
                            }
                        }
                    }
                }
            }
        } else {
            Box(modifier = Modifier.fillMaxSize()) {
                Column {
                    // 3. Barre de temps
                    Row(modifier = Modifier.fillMaxWidth().background(if (surVideo) Color.Black.copy(alpha = 0.4f) else Color.Black)) {
                        Spacer(modifier = Modifier.width(channelColumnWidth))
                        Row(
                            modifier = Modifier
                                .horizontalScroll(horizontalScrollState, enabled = false)
                                .height(30.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            (0 until days.size).forEach { dayOffset -> // S'adapte à la durée configurée
                                (0..23).forEach { hour ->
                                    val hourTs = weekStart + (dayOffset * 86400000L) + (hour * 3600000L)
                                    Box(
                                        modifier = Modifier.width((60 * minuteWidth.value).dp),
                                        contentAlignment = Alignment.CenterStart
                                    ) {
                                        Text(
                                            text = hourFormat.format(Date(hourTs)),
                                            color = Color.Gray,
                                            fontSize = 10.sp,
                                            modifier = Modifier.padding(start = 4.dp)
                                        )
                                        Box(modifier = Modifier.fillMaxHeight().width(1.dp).background(Color.White.copy(alpha = 0.15f)))
                                    }
                                }
                            }
                        }
                    }

                    // 4. Grille principale
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        items(sortedEntries, key = { it.key.id }) { entry ->
                            EpgGridRow(
                                channel = entry.key,
                                programs = entry.value,
                                weekStart = weekStart,
                                daysCount = days.size,
                                channelColumnWidth = channelColumnWidth,
                                rowHeight = rowHeight,
                                scrollState = horizontalScrollState,
                                minuteWidth = minuteWidth,
                                onProgramFocused = { focusedProgram = it },
                                onChannelClick = { program -> onChannelClick(entry.key, program) },
                                onProgramLongClick = { program -> selectedProgramForDetails = entry.key to program },
                                surVideo = surVideo
                            )
                        }
                    }
                }
                
                // 5. Ligne "Maintenant"
                val now = System.currentTimeMillis()
                if (now >= weekStart && now < weekStart + (days.size * 86400000L)) {
                    val minutesSinceStart = (now - weekStart) / 60000
                    val offsetPx = with(density) { (minutesSinceStart.toFloat() * minuteWidth.value).dp.toPx() }
                    val channelColumnPx = with(density) { channelColumnWidth.toPx() }

                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .width(2.dp)
                            .padding(top = 30.dp)
                            // Défilement lu au placement, pas à la composition : la grille ne se redessine plus à chaque image.
                            .offset { IntOffset((channelColumnPx + offsetPx - horizontalScrollState.value).roundToInt(), 0) }
                            .background(Color.Red)
                    )
                }
            }
        }
    }

    // Popup de détails du programme
    selectedProgramForDetails?.let { (channel, program) ->
        val now = System.currentTimeMillis()
        val isPast = program.endTime < now
        val isLive = now in program.startTime..program.endTime
        val hasCatchup = !channel.catchup.isNullOrBlank() || (channel.catchupDays != null && channel.catchupDays > 0)

        AlertDialog(
            onDismissRequest = { selectedProgramForDetails = null },
            title = {
                Column {
                    Text(
                        text = program.title,
                        style = MaterialTheme.typography.titleLarge,
                        color = Color.White,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = channel.title,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "${hourFormat.format(Date(program.startTime))} - ${hourFormat.format(Date(program.endTime))}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.LightGray,
                        fontWeight = FontWeight.Bold
                    )
                    
                    if (!program.description.isNullOrBlank()) {
                        Box(modifier = Modifier.heightIn(max = 200.dp).verticalScroll(rememberScrollState())) {
                            Text(
                                text = program.description,
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White.copy(alpha = 0.8f)
                            )
                        }
                    } else {
                        Text("Aucune description disponible", color = Color.Gray, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            containerColor = Color(0xFF1A1A1A),
            titleContentColor = Color.White,
            textContentColor = Color.White,
            confirmButton = {
                if (isLive || (isPast && hasCatchup)) {
                    Button(
                        onClick = {
                            selectedProgramForDetails = null
                            onChannelClick(channel, program)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                    ) {
                        Icon(if (isLive) Icons.Default.PlayArrow else Icons.Default.Replay, null)
                        Spacer(Modifier.width(8.dp))
                        Text(if (isLive) "REGARDER EN DIRECT" else "REGARDER LE REPLAY")
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { selectedProgramForDetails = null }) {
                    Text("FERMER")
                }
            }
        )
    }
}

@Composable
private fun EpgGridRow(
    channel: PlaylistItem,
    programs: List<EpgProgram>,
    weekStart: Long,
    daysCount: Int,
    channelColumnWidth: androidx.compose.ui.unit.Dp,
    rowHeight: androidx.compose.ui.unit.Dp,
    scrollState: ScrollState,
    minuteWidth: androidx.compose.ui.unit.Dp,
    onProgramFocused: (EpgProgram) -> Unit,
    onChannelClick: (EpgProgram?) -> Unit,
    onProgramLongClick: (EpgProgram) -> Unit,
    surVideo: Boolean = false
) {
    var isChannelFocused by remember { mutableStateOf(false) }
    val hasCatchup = !channel.catchup.isNullOrBlank() || (channel.catchupDays != null && channel.catchupDays > 0)

    Row(modifier = Modifier.height(rowHeight).fillMaxWidth()) {
        Surface(
            modifier = Modifier
                .width(channelColumnWidth)
                .fillMaxHeight()
                .onFocusChanged { isChannelFocused = it.isFocused }
                .focusable()
                .clickable { onChannelClick(null) },
            // Par-dessus une vidéo : la colonne des chaînes reste plus sombre que la grille, sans être pleine
            color = if (isChannelFocused) MaterialTheme.colorScheme.primary
                else if (surVideo) Color.Black.copy(alpha = 0.35f) else Color(0xFF151515),
            border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.1f))
        ) {
            Row(
                modifier = Modifier.padding(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Nom de chaîne coupé (23/11/2026) : sous le curseur, une seule ligne qui défile ; sinon deux lignes
                // et « … », comme avant. Une seule animation à la fois dans la grille, qui reste fluide.
                Text(
                    text = channel.title,
                    color = if (isChannelFocused) Color.Black else Color.White,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = if (isChannelFocused) 1 else 2,
                    overflow = finDuTitre(isChannelFocused),
                    modifier = Modifier.weight(1f).titreDefilant(isChannelFocused)
                )
                if (hasCatchup) {
                    Spacer(Modifier.width(4.dp))
                    Box(
                        modifier = Modifier
                            .size(14.dp)
                            .background(
                                color = if (isChannelFocused) Color.Black else MaterialTheme.colorScheme.secondary,
                                shape = androidx.compose.foundation.shape.CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "R",
                            color = if (isChannelFocused) Color.White else Color.Black,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxHeight()
                .horizontalScroll(scrollState)
        ) {
            var lastEndTime = weekStart
            programs.forEach { program ->
                val gapMin = ((program.startTime - lastEndTime) / 60000).toInt()
                if (gapMin > 0) {
                    Spacer(modifier = Modifier.width((gapMin * minuteWidth.value).dp))
                }

                val durationMin = ((program.endTime - program.startTime) / 60000).toInt()
                if (durationMin > 0) {
                    EpgProgramCard(
                        program = program,
                        minuteWidth = minuteWidth,
                        hasCatchup = hasCatchup,
                        onFocused = { onProgramFocused(program) },
                        onPlayRequest = { onChannelClick(program) },
                        onLongClick = { onProgramLongClick(program) }
                    )
                }
                lastEndTime = program.endTime
            }
            
            val endOfWeek = weekStart + (daysCount * 86400000L)
            val finalGap = ((endOfWeek - lastEndTime) / 60000).toInt()
            if (finalGap > 0) {
                Spacer(modifier = Modifier.width((finalGap * minuteWidth.value).dp))
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EpgProgramCard(
    program: EpgProgram,
    minuteWidth: androidx.compose.ui.unit.Dp,
    hasCatchup: Boolean = false,
    onFocused: () -> Unit,
    onPlayRequest: () -> Unit,
    onLongClick: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (isFocused) 1.02f else 1f, label = "scale")
    val durationMin = ((program.endTime - program.startTime) / 60000).toInt()
    val now = System.currentTimeMillis()
    val isPast = program.endTime < now
    
    val backgroundColor by animateColorAsState(
        targetValue = when {
            isFocused -> MaterialTheme.colorScheme.primary
            isPast -> Color.White.copy(alpha = 0.02f)
            else -> Color.White.copy(alpha = 0.05f)
        },
        label = "bg"
    )

    Box(
        modifier = Modifier
            .width((durationMin * minuteWidth.value).dp)
            .fillMaxHeight()
            .padding(0.5.dp)
            .scale(scale)
            .clip(RoundedCornerShape(2.dp))
            .onFocusChanged { 
                isFocused = it.isFocused 
                if (it.isFocused) onFocused()
            }
            .focusable()
            .background(backgroundColor)
            .combinedClickable(
                onClick = onPlayRequest,
                onLongClick = onLongClick
            )
            .padding(4.dp)
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = program.title,
                    color = when {
                        isFocused -> Color.Black
                        isPast -> Color.White.copy(alpha = 0.4f)
                        else -> Color.White
                    },
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (isPast && hasCatchup) {
                    Spacer(Modifier.width(4.dp))
                    Surface(
                        modifier = Modifier.size(16.dp),
                        color = if (isFocused) Color.Black else MaterialTheme.colorScheme.secondary,
                        shape = RoundedCornerShape(4.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = "R",
                                color = if (isFocused) Color.White else Color.Black,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }
                }
            }
            if (durationMin > 20) {
                Text(
                    text = program.description ?: "",
                    color = when {
                        isFocused -> Color.Black.copy(alpha = 0.7f)
                        isPast -> Color.Gray.copy(alpha = 0.5f)
                        else -> Color.Gray
                    },
                    fontSize = 9.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
