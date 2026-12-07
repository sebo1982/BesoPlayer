package be.sebo.besoplayer.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Bouton de choix d'une fenêtre sur la télé (« Reprendre » / « Recommencer », « Retirer » / « Annuler »).
 *
 * Sébastien, 07/12/2026 22:29 : « lorsque je reprends une lecture où elle en était, la couleur du bouton de choix est
 * difficile à reconnaître à cause de sa lumière ». Avant : un bouton plein lavande à côté d'un bouton texte lavande, et
 * la lueur claire de Material par-dessus celui qui avait le curseur : on ne voyait plus lequel était choisi.
 * Maintenant, comme le curseur de la barre de lecture : le bouton choisi est plein BLANC, texte NOIR, un peu agrandi ;
 * l'autre n'a qu'un contour fin et son texte blanc. Aucune lueur (indication = null).
 *
 * [focusInitial] : ce bouton prend le curseur à l'ouverture de la fenêtre.
 */
@Composable
fun BoutonChoixTv(
    texte: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    focusInitial: Boolean = false
) {
    var choisi by remember { mutableStateOf(false) }
    val echelle by animateFloatAsState(if (choisi) 1.08f else 1f, label = "echelleChoix")
    val demande = remember { FocusRequester() }
    val forme = RoundedCornerShape(50)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .scale(echelle)
            .focusRequester(demande)
            .onFocusChanged { choisi = it.isFocused }
            .clip(forme)
            .background(if (choisi) Color.White else Color.Transparent)
            .border(2.dp, if (choisi) Color.White else Color.White.copy(alpha = 0.45f), forme)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 22.dp, vertical = 10.dp)
    ) {
        Text(
            text = texte,
            color = if (choisi) Color.Black else Color.White,
            fontSize = 16.sp,
            fontWeight = if (choisi) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1
        )
    }
    if (focusInitial) {
        LaunchedEffect(Unit) {
            // La fenêtre peut ne pas être encore posée au premier passage : quelques essais courts
            repeat(5) {
                if (runCatching { demande.requestFocus() }.isSuccess) return@LaunchedEffect
                kotlinx.coroutines.delay(60)
            }
        }
    }
}
