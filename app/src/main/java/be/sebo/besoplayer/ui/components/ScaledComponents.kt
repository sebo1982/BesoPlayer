package be.sebo.besoplayer.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

// Curseur de la télé (08/12/2026, voir CurseurTv) : sous le curseur, ces boutons passent en fond BLANC, contenu NOIR.
// Avant : le bouton lavande clair gardait sa couleur avec un fin contour blanc (bouton plein), ou un voile blanc à 10 %
// (bouton texte) : on voyait mal lequel avait le curseur. Le contenu est repeint en noir (teinteForcee) même quand
// l'appelant impose un texte blanc ou une couleur de l'appli. Sur un écran tactile, rien ne prend le curseur : inchangé.

/** Le contenu d'un bouton, repeint en noir sous le curseur, disposé comme le fait le bouton lui-même. */
@Composable
private fun RowScope.ContenuCurseur(isFocused: Boolean, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = Modifier.teinteForcee(if (isFocused) CurseurTv.texte else null),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
        content = content
    )
}

@Composable
fun ScaledButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: ButtonColors = ButtonDefaults.buttonColors(),
    shape: androidx.compose.ui.graphics.Shape = ButtonDefaults.shape,
    content: @Composable RowScope.() -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (isFocused) 1.08f else 1f, label = "scale")

    Button(
        onClick = onClick,
        modifier = modifier
            .scale(scale)
            .onFocusChanged { isFocused = it.isFocused },
        enabled = enabled,
        colors = if (isFocused) ButtonDefaults.buttonColors(containerColor = CurseurTv.fond, contentColor = CurseurTv.texte) else colors,
        shape = shape
    ) {
        ContenuCurseur(isFocused, content)
    }
}

@Composable
fun ScaledOutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: ButtonColors = ButtonDefaults.outlinedButtonColors(),
    shape: androidx.compose.ui.graphics.Shape = ButtonDefaults.shape,
    border: BorderStroke? = ButtonDefaults.outlinedButtonBorder,
    content: @Composable RowScope.() -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (isFocused) 1.08f else 1f, label = "scale")

    OutlinedButton(
        onClick = onClick,
        modifier = modifier
            .scale(scale)
            .onFocusChanged { isFocused = it.isFocused },
        enabled = enabled,
        colors = if (isFocused) ButtonDefaults.outlinedButtonColors(containerColor = CurseurTv.fond, contentColor = CurseurTv.texte) else colors,
        shape = shape,
        border = if (isFocused) BorderStroke(2.dp, CurseurTv.fond) else border
    ) {
        ContenuCurseur(isFocused, content)
    }
}

@Composable
fun ScaledIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: IconButtonColors = IconButtonDefaults.iconButtonColors(),
    autoHighlight: Boolean = true,
    content: @Composable () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (isFocused) 1.25f else 1f, label = "scale")

    CompositionLocalProvider(
        LocalContentColor provides if (isFocused && autoHighlight) CurseurTv.texte else LocalContentColor.current
    ) {
        IconButton(
            onClick = onClick,
            modifier = modifier
                .scale(scale)
                .onFocusChanged { isFocused = it.isFocused }
                // 21/11/2026 : un voile blanc à 25 % ne se voyait presque pas sur la télé (curseur « perdu »).
                // 08/12/2026 : rond BLANC et icône NOIRE (avant : lavande clair et icône blanche, peu lisible).
                .then(
                    if (isFocused) Modifier.background(CurseurTv.fond, RoundedCornerShape(50))
                    else Modifier
                ),
            enabled = enabled,
            colors = colors
        ) {
            // L'icône garde sa place exacte ; seule sa couleur change sous le curseur, même si l'appelant l'impose
            Box(
                modifier = Modifier.teinteForcee(if (isFocused && autoHighlight) CurseurTv.texte else null),
                contentAlignment = Alignment.Center
            ) { content() }
        }
    }
}

@Composable
fun ScaledTextButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: ButtonColors = ButtonDefaults.textButtonColors(),
    shape: androidx.compose.ui.graphics.Shape = ButtonDefaults.shape,
    content: @Composable RowScope.() -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (isFocused) 1.1f else 1f, label = "scale")

    TextButton(
        onClick = onClick,
        modifier = modifier
            .scale(scale)
            .onFocusChanged { isFocused = it.isFocused },
        enabled = enabled,
        colors = if (isFocused) ButtonDefaults.textButtonColors(containerColor = CurseurTv.fond, contentColor = CurseurTv.texte) else colors,
        shape = shape
    ) {
        ContenuCurseur(isFocused, content)
    }
}
