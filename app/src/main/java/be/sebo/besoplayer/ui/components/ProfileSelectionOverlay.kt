package be.sebo.besoplayer.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import be.sebo.besoplayer.data.model.UserProfile
import be.sebo.besoplayer.util.DeviceUtils

// Curseur de la télé (08/12/2026, voir CurseurTv) : la carte, le bouton ou la ligne qui a le curseur passe en fond
// BLANC, texte et icônes NOIRS. Avant : un voile lavande à 30-40 % avec un texte clair, peu visible de loin.
// Le téléphone garde son apparence (rien n'y prend le curseur, sauf le champ du nom, laissé tel quel).

val PROFILE_COLORS = listOf(
    "#3F51B5", "#E91E63", "#9C27B0", "#673AB7",
    "#009688", "#4CAF50", "#FF9800", "#FF5722"
)

fun parseHexColor(hex: String): Color {
    return try {
        Color(android.graphics.Color.parseColor(hex))
    } catch (e: Exception) {
        Color(0xFF3F51B5)
    }
}

@Composable
fun ProfileSelectionOverlay(
    profiles: List<UserProfile>,
    activeProfileId: String,
    askProfileOnStartup: Boolean,
    onSelectProfile: (String) -> Unit,
    onAddProfile: (name: String, colorHex: String) -> Unit,
    onRenameProfile: (profileId: String, newName: String, newColorHex: String) -> Unit,
    onDeleteProfile: (profileId: String) -> Unit,
    onToggleAskOnStartup: (Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var showAddDialog by remember { mutableStateOf(false) }
    var editingProfile by remember { mutableStateOf<UserProfile?>(null) }
    val context = LocalContext.current
    val estTele = remember { DeviceUtils.isTv(context) }
    var ligneDemandeChoisie by remember { mutableStateOf(false) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.9f)
                .wrapContentHeight(),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 8.dp
        ) {
            Column(
                modifier = Modifier
                    .padding(24.dp)
                    .fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Title
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Qui regarde BesoPlayer ?",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 22.sp
                        ),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    ScaledIconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Fermer")
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))

                // Profile Grid
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 130.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp)
                ) {
                    items(profiles) { profile ->
                        ProfileCard(
                            profile = profile,
                            isActive = profile.id == activeProfileId,
                            onSelect = {
                                onSelectProfile(profile.id)
                                onDismiss()
                            },
                            onEdit = { editingProfile = profile },
                            onDelete = { onDeleteProfile(profile.id) }
                        )
                    }

                    // Add Profile Card
                    item {
                        AddProfileCard(onClick = { showAddDialog = true })
                    }
                }

                Spacer(modifier = Modifier.height(24.dp))

                // Option ask on startup
                // Télé : la ligne entière prend le curseur (blanche) et l'interrupteur la suit sans être un 2e arrêt
                // (onCheckedChange = null) ; OK sur la ligne bascule le réglage. Téléphone : comme avant.
                val ligneBlanche = estTele && ligneDemandeChoisie
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .onFocusChanged { ligneDemandeChoisie = it.isFocused }
                        .fondCurseur(ligneBlanche)
                        .clickable { onToggleAskOnStartup(!askProfileOnStartup) }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.SwitchAccount,
                            contentDescription = null,
                            tint = if (ligneBlanche) CurseurTv.texte else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "Demander le profil au démarrage",
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (ligneBlanche) CurseurTv.texte else MaterialTheme.colorScheme.onSurface,
                            fontWeight = if (ligneBlanche) FontWeight.Bold else null
                        )
                    }
                    Switch(
                        checked = askProfileOnStartup,
                        onCheckedChange = if (estTele) null else onToggleAskOnStartup,
                        colors = if (ligneBlanche) couleursInterrupteurCurseur() else SwitchDefaults.colors()
                    )
                }
            }
        }
    }

    // Add Profile Dialog
    if (showAddDialog) {
        AddOrEditProfileDialog(
            title = "Ajouter un profil",
            initialName = "",
            initialColor = PROFILE_COLORS[profiles.size % PROFILE_COLORS.size],
            onConfirm = { name, color ->
                onAddProfile(name, color)
                showAddDialog = false
            },
            onDismiss = { showAddDialog = false }
        )
    }

    // Edit Profile Dialog
    editingProfile?.let { profile ->
        AddOrEditProfileDialog(
            title = "Modifier le profil",
            initialName = profile.name,
            initialColor = profile.avatarColorHex,
            onConfirm = { name, color ->
                onRenameProfile(profile.id, name, color)
                editingProfile = null
            },
            onDismiss = { editingProfile = null }
        )
    }
}

@Composable
private fun ProfileCard(
    profile: UserProfile,
    isActive: Boolean,
    onSelect: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val avatarColor = parseHexColor(profile.avatarColorHex)
    val echelle by animateFloatAsState(if (isFocused) 1.05f else 1f, label = "echelleProfil")

    // Avant : .focusable() puis .clickable() = deux arrêts du curseur l'un dans l'autre, et la touche OK arrivait sur
    // le premier, qui ne sait pas cliquer. Le clickable seul prend le curseur et reçoit OK.
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .scale(echelle)
            .clip(RoundedCornerShape(16.dp))
            .background(
                if (isFocused) CurseurTv.fond
                else if (isActive) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.2f)
                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)
            )
            .border(
                width = if (isActive && !isFocused) 2.dp else 1.dp,
                color = if (isFocused) CurseurTv.fond
                else if (isActive) MaterialTheme.colorScheme.primary
                else Color.Transparent,
                shape = RoundedCornerShape(16.dp)
            )
            .onFocusChanged { isFocused = it.isFocused }
            .clickable { onSelect() }
            .padding(12.dp)
    ) {
        // Avatar Circle
        Box(
            modifier = Modifier
                .size(72.dp)
                .clip(CircleShape)
                .background(avatarColor),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = profile.name.take(1).uppercase(),
                style = MaterialTheme.typography.titleLarge.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 32.sp,
                    color = Color.White
                )
            )
            if (isActive) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = "Actif",
                        tint = Color.White,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Profile Name
        Text(
            text = profile.name,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontWeight = if (isActive || isFocused) FontWeight.Bold else FontWeight.Normal
            ),
            color = if (isFocused) CurseurTv.texte else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            textAlign = TextAlign.Center
        )

        // Actions (Edit / Delete) : sous le curseur, chacun devient un rond blanc à icône noire (ScaledIconButton) ;
        // sur la carte blanche, leurs icônes claires passent en gris foncé et en rouge foncé pour rester visibles.
        Row(
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.padding(top = 4.dp)
        ) {
            ScaledIconButton(
                onClick = onEdit,
                modifier = Modifier.size(28.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Edit,
                    contentDescription = "Modifier",
                    tint = if (isFocused) CurseurTv.texteDiscret else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    modifier = Modifier.size(16.dp)
                )
            }
            if (!profile.isDefault && profile.id != "default") {
                ScaledIconButton(
                    onClick = onDelete,
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = "Supprimer",
                        tint = if (isFocused) Color(0xFFB3261E) else MaterialTheme.colorScheme.error.copy(alpha = 0.7f),
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun AddProfileCard(onClick: () -> Unit) {
    var isFocused by remember { mutableStateOf(false) }
    val echelle by animateFloatAsState(if (isFocused) 1.05f else 1f, label = "echelleNouveauProfil")

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .scale(echelle)
            .clip(RoundedCornerShape(16.dp))
            .background(
                if (isFocused) CurseurTv.fond
                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.2f)
            )
            .border(
                width = 1.dp,
                color = if (isFocused) CurseurTv.fond else MaterialTheme.colorScheme.outlineVariant,
                shape = RoundedCornerShape(16.dp)
            )
            .onFocusChanged { isFocused = it.isFocused }
            .clickable { onClick() }
            .padding(12.dp)
            .height(130.dp)
    ) {
        Box(
            modifier = Modifier
                .size(60.dp)
                .clip(CircleShape)
                .background(if (isFocused) Color(0xFFE0E0E0) else MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.Add,
                contentDescription = "Ajouter",
                tint = if (isFocused) CurseurTv.texte else MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(32.dp)
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = "Nouveau profil",
            style = MaterialTheme.typography.bodyMedium,
            color = if (isFocused) CurseurTv.texte else MaterialTheme.colorScheme.primary,
            fontWeight = if (isFocused) FontWeight.Bold else null,
            textAlign = TextAlign.Center
        )
    }
}

@androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
@Composable
private fun AddOrEditProfileDialog(
    title: String,
    initialName: String,
    initialColor: String,
    onConfirm: (name: String, colorHex: String) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf(initialName) }
    var selectedColor by remember { mutableStateOf(initialColor) }
    val context = LocalContext.current
    val estTele = remember { DeviceUtils.isTv(context) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = title) },
        text = {
            Column {
                if (estTele) {
                    // Le champ commun de la télé : blanc sous le curseur, et le téléphone appairé peut y taper
                    TvTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = "Nom du profil",
                        singleLine = true
                    )
                } else {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Nom du profil") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = "Couleur de l'avatar",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    PROFILE_COLORS.take(6).forEach { colorHex ->
                        val color = parseHexColor(colorHex)
                        // Télé : la pastille sous le curseur grossit avec un anneau blanc épais ; la couleur choisie
                        // porte une coche, pour ne pas la confondre avec celle qui a le curseur.
                        var pastilleChoisie by remember { mutableStateOf(false) }
                        val echelle by animateFloatAsState(if (pastilleChoisie) 1.25f else 1f, label = "echellePastille")
                        val estChoisie = selectedColor == colorHex
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(36.dp)
                                .scale(echelle)
                                .onFocusChanged { pastilleChoisie = it.isFocused }
                                .clip(CircleShape)
                                .background(color)
                                .border(
                                    width = if (pastilleChoisie) 4.dp else if (estChoisie) 3.dp else 0.dp,
                                    color = if (pastilleChoisie) CurseurTv.fond
                                    else if (estChoisie) MaterialTheme.colorScheme.onSurface
                                    else Color.Transparent,
                                    shape = CircleShape
                                )
                                .clickable { selectedColor = colorHex }
                        ) {
                            if (estTele && estChoisie) {
                                Icon(Icons.Default.Check, contentDescription = "Choisie", tint = Color.White, modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            BoutonFenetre(
                texte = "Enregistrer",
                onClick = {
                    if (name.isNotBlank()) {
                        onConfirm(name, selectedColor)
                    }
                },
                principal = true,
                actif = name.isNotBlank()
            )
        },
        dismissButton = {
            BoutonFenetre(texte = "Annuler", onClick = onDismiss)
        }
    )
}
