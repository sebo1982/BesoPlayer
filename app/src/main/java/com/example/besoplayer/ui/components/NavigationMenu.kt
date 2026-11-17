package com.example.besoplayer.ui.components

import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.focusable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.input.key.*
import com.example.besoplayer.viewmodel.MenuPosition
import com.example.besoplayer.viewmodel.Screen

data class MenuItem(
    val screen: Screen,
    val label: String,
    val icon: ImageVector
)

@Composable
fun NavigationMenu(
    currentScreen: Screen,
    menuPosition: MenuPosition, // Conservé pour la compatibilité d'appel
    indexingStatuses: Map<Screen, String> = emptyMap(),
    homeFocusRequester: FocusRequester? = null,
    activeProfile: com.example.besoplayer.data.model.UserProfile? = null,
    onNavigate: (Screen) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val profileColor = remember(activeProfile?.avatarColorHex) {
        activeProfile?.avatarColorHex?.let { hex ->
            try {
                Color(android.graphics.Color.parseColor(hex))
            } catch (e: Exception) {
                null
            }
        }
    }

    val menuItems = listOf(
        MenuItem(Screen.HOME, "Accueil", Icons.Default.Home),
        MenuItem(Screen.CHANNELS, "Chaînes", Icons.Default.LiveTv),
        MenuItem(Screen.MOVIES, "Films", Icons.Default.Movie),
        MenuItem(Screen.SERIES, "Séries", Icons.Default.Tv),
        MenuItem(Screen.RADIO, "Radio", Icons.Default.Radio),
        MenuItem(Screen.SETTINGS, "Paramètres", Icons.Default.Settings)
    )

    // Pour exposer le FocusRequester de l'accueil à l'extérieur
    val homeFocusRequester = homeFocusRequester ?: remember { FocusRequester() }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .focusGroup(),
        color = Color.Black.copy(alpha = 0.4f), // Léger fond pour la lisibilité
        tonalElevation = 0.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp, horizontal = 4.dp)
                .selectableGroup(),
            horizontalArrangement = Arrangement.SpaceAround,
            verticalAlignment = Alignment.CenterVertically
        ) {
            menuItems.forEach { item ->
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    MenuButton(
                        item = item,
                        selected = currentScreen == item.screen,
                        profileColor = profileColor,
                        statusText = indexingStatuses[item.screen],
                        modifier = if (item.screen == Screen.HOME && homeFocusRequester != null) Modifier.focusRequester(homeFocusRequester) else Modifier,
                        onClick = { onNavigate(item.screen) }
                    )
                }
            }
        }
    }
}

@Composable
private fun MenuButton(
    item: MenuItem,
    selected: Boolean,
    profileColor: Color? = null,
    statusText: String? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    
    val scale by animateFloatAsState(if (isFocused) 1.15f else 1f)
    
    val themeColor = profileColor ?: MaterialTheme.colorScheme.primary

    val contentColor = when {
        isFocused -> Color.White
        selected -> themeColor
        else -> Color.White.copy(alpha = 0.6f)
    }

    val backgroundColor = if (isFocused) {
        themeColor
    } else {
        Color.Transparent
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .scale(scale)
            .clip(RoundedCornerShape(12.dp))
            .background(backgroundColor)
            .then(
                if (isFocused) Modifier.border(2.dp, Color.White, RoundedCornerShape(12.dp))
                else Modifier
            )
            .onFocusChanged { focusState -> isFocused = focusState.isFocused }
            .clickable(
                onClick = onClick,
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null
            )
            .focusable()
            .onKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && (event.key == Key.DirectionCenter || event.key == Key.Enter)) {
                    onClick()
                    true
                } else false
            }
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Icon(
            imageVector = item.icon,
            contentDescription = item.label,
            tint = contentColor,
            modifier = Modifier.size(28.dp)
        )
        Text(
            text = item.label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = if (selected || isFocused) FontWeight.ExtraBold else FontWeight.Medium,
                fontSize = 11.sp
            ),
            color = contentColor,
            maxLines = 1
        )

        // Indicateur discret pour l'onglet actif quand il n'est pas focalisé
        if (selected && !isFocused) {
            Box(
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(4.dp)
                    .clip(CircleShape)
                    .background(themeColor)
            )
        } else {
            Spacer(modifier = Modifier.height(6.dp))
        }

        // Indicateur d'indexation sous le texte du menu
        AnimatedVisibility(
            visible = statusText != null,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                LinearProgressIndicator(
                    modifier = Modifier.width(30.dp).height(2.dp).padding(top = 2.dp),
                    color = if (isFocused) Color.White else themeColor,
                    trackColor = Color.Transparent
                )
                Text(
                    text = "Sync...",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp),
                    color = if (isFocused) Color.White else themeColor
                )
            }
        }
    }
}
