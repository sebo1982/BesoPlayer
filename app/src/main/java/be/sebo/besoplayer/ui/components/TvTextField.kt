package be.sebo.besoplayer.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import be.sebo.besoplayer.util.DeviceUtils
import kotlinx.coroutines.flow.onSubscription

/**
 * À placer dans un champ tant qu'il a le curseur : le texte écrit ou collé dans la télécommande du téléphone remplace
 * son contenu (23/12/2026, util/TexteTelecommande). Le champ se déclare au moment précis où il écoute, et se retire
 * dès qu'il perd le curseur ou disparaît.
 * Chaque texte reçu est appliqué, même identique au précédent. Avant, coller 2 fois le même titre (après avoir vidé le
 * champ depuis la télé) ne faisait rien la 2e fois.
 */
@androidx.media3.common.util.UnstableApi
@Composable
fun TexteDuTelephone(viewModel: be.sebo.besoplayer.viewmodel.PlayerViewModel, onTexte: (String) -> Unit) {
    val onTexteActuel by rememberUpdatedState(onTexte)
    LaunchedEffect(viewModel) {
        val jeton = Any()
        try {
            viewModel.remoteText
                .onSubscription { viewModel.champSelectionne(jeton, true) }
                .collect { onTexteActuel(it) }
        } finally {
            viewModel.champSelectionne(jeton, false)
        }
    }
}

@androidx.media3.common.util.UnstableApi
@Composable
fun TvTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    isError: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = true,
    trailingIcon: @Composable (() -> Unit)? = null
) {
    val viewModel = be.sebo.besoplayer.viewmodel.LocalPlayerViewModel.current
    var isFocused by remember { mutableStateOf(false) }

    if (isFocused && viewModel != null) {
        LaunchedEffect(Unit) {
            viewModel.setImeActive(true)
        }
        DisposableEffect(Unit) {
            onDispose { viewModel.setImeActive(false) }
        }

        TexteDuTelephone(viewModel, onValueChange)

        LaunchedEffect(value) {
            viewModel.updateCurrentInputText(value)
        }
    }

    // Curseur de la télé (08/12/2026, voir CurseurTv) : sous le curseur, le champ passe en fond BLANC, texte et curseur
    // de frappe NOIRS, comme la barre de recherche de Google TV (avant : voile blanc à 15 %, curseur de frappe lavande).
    // L'étiquette monte alors sur le bord du champ, donc sur le fond sombre de la fenêtre : elle reste blanche.
    // Téléphone : rien ne change (le champ y prend aussi le curseur quand on tape).
    val context = LocalContext.current
    val estTele = remember { DeviceUtils.isTv(context) }
    val couleursAvant = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = Color.White,
        unfocusedBorderColor = Color.Transparent,
        focusedTextColor = Color.White,
        unfocusedTextColor = Color.White,
        cursorColor = MaterialTheme.colorScheme.primary,
        focusedContainerColor = Color.White.copy(alpha = 0.15f),
        unfocusedContainerColor = Color.Transparent
    )
    val couleurs = if (!estTele) couleursAvant else couleursAvant.copy(
        focusedTextColor = CurseurTv.texte,
        cursorColor = CurseurTv.texte,
        focusedContainerColor = CurseurTv.fond,
        focusedLeadingIconColor = CurseurTv.texte,
        focusedTrailingIconColor = CurseurTv.texte,
        textSelectionColors = TextSelectionColors(
            handleColor = CurseurTv.texte,
            backgroundColor = CurseurTv.texte.copy(alpha = 0.25f)
        )
    )
    // Un bouton au bout du champ (effacer, ajouter) dont l'appelant impose la couleur (blanc, lavande) disparaîtrait sur
    // le blanc : il est repeint en noir tant que le champ a le curseur.
    val iconeFin: @Composable (() -> Unit)? = trailingIcon?.let { icone ->
        {
            Box(
                modifier = Modifier.teinteForcee(if (estTele && isFocused) CurseurTv.texte else null),
                contentAlignment = Alignment.Center
            ) { icone() }
        }
    }

    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = {
            Text(
                text = label,
                color = if (isFocused) Color.White else Color.Gray,
                fontWeight = if (isFocused) FontWeight.Bold else FontWeight.Normal
            )
        },
        modifier = modifier
            .fillMaxWidth()
            .onFocusChanged { state -> isFocused = state.isFocused }
            .border(
                width = if (isFocused) 3.dp else 1.dp,
                color = if (isFocused) Color.White else Color.White.copy(alpha = 0.2f),
                shape = RoundedCornerShape(8.dp)
            ),
        shape = RoundedCornerShape(8.dp),
        isError = isError,
        visualTransformation = visualTransformation,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        singleLine = singleLine,
        trailingIcon = iconeFin,
        colors = couleurs
    )
}
