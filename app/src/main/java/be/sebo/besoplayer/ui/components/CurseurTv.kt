package be.sebo.besoplayer.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CheckboxColors
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import be.sebo.besoplayer.util.DeviceUtils

/**
 * Le curseur de la télé, lisible de loin (Sébastien, 08/12/2026 10:08 : « le menu "ajouter aux favoris", "ajouter à
 * l'écran d'accueil", etc. n'est pas très visible pour la sélection… vérifier les autres menus en même temps afin que
 * ce soit plus lisible sur la télé lorsque l'on se balade »).
 *
 * Constaté avant : la couleur principale de l'appli est un lavande très clair (Purple80, #D0BCFF). Sous le curseur,
 * beaucoup d'éléments passaient sur ce lavande avec un texte BLANC (lignes des Réglages, boutons et saisons des fiches,
 * menu de gauche, langues et sous-titres) : presque illisible de loin (photo des Réglages du 21/11). Et dans les
 * fenêtres d'options, tous les boutons étaient lavande : celui qui avait le curseur ne se distinguait pas des autres.
 *
 * Règle maintenant, comme les boutons de choix du 07/12 (BoutonChoixTv) et l'écran d'accueil de Google TV :
 * sous le curseur, fond BLANC, texte et icônes NOIRS. Le reste garde ses couleurs. Le téléphone n'est pas touché
 * (on n'y a pas de curseur, et les composants de ce fichier y gardent l'apparence d'avant).
 */
object CurseurTv {
    /** Fond de l'élément qui a le curseur. */
    val fond = Color.White
    /** Texte et icônes sur ce fond. */
    val texte = Color.Black
    /** Texte secondaire (durée, description) sur ce fond. */
    val texteDiscret = Color(0xFF3A3A3A)
    /** Fond d'une ligne de menu sans le curseur, dans une fenêtre sombre. */
    val fondLigne = Color.White.copy(alpha = 0.08f)
}

/**
 * Repeint en [couleur] tout ce que dessine le contenu (texte, icônes), quelle que soit leur couleur d'origine :
 * un bouton qui impose un texte blanc ne disparaît pas sur le fond blanc du curseur. null = rien ne change.
 * À poser sur le CONTENU, jamais sur le fond (il serait repeint aussi).
 */
fun Modifier.teinteForcee(couleur: Color?): Modifier =
    if (couleur == null) this
    else this
        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            drawRect(couleur, blendMode = BlendMode.SrcIn)
        }

/**
 * Fond blanc du curseur sous un élément qui suit lui-même son état (onFocusChanged). Rien quand [choisi] est faux.
 * À poser AVANT le clickable de l'élément, pour que le blanc soit dessous et le reste par-dessus.
 */
fun Modifier.fondCurseur(choisi: Boolean, forme: Shape = RoundedCornerShape(12.dp)): Modifier =
    if (choisi) this.background(CurseurTv.fond, forme) else this

/** Interrupteur posé sur le fond blanc du curseur : piste noire et rond blanc s'il est allumé, piste grise sinon. */
@Composable
fun couleursInterrupteurCurseur(): SwitchColors = SwitchDefaults.colors(
    checkedThumbColor = Color.White,
    checkedTrackColor = CurseurTv.texte,
    checkedBorderColor = CurseurTv.texte,
    uncheckedThumbColor = Color(0xFF5A5A5A),
    uncheckedTrackColor = Color(0xFFDDDDDD),
    uncheckedBorderColor = Color(0xFF5A5A5A)
)

/** Case à cocher posée sur le fond blanc du curseur : noire, coche blanche. */
@Composable
fun couleursCaseCurseur(): CheckboxColors = CheckboxDefaults.colors(
    checkedColor = CurseurTv.texte,
    uncheckedColor = CurseurTv.texte,
    checkmarkColor = Color.White
)

/**
 * Une ligne d'un menu déroulant (ex. le « + » des comptes). Sous le curseur de la télé : fond blanc, texte et icône
 * noirs (avant : un voile clair à peine visible). Sans curseur (téléphone), exactement la ligne Material d'avant.
 */
@Composable
fun ElementMenuDeroulant(texte: String, icone: ImageVector, onClick: () -> Unit) {
    var choisi by remember { mutableStateOf(false) }
    DropdownMenuItem(
        text = {
            Text(
                text = texte,
                color = if (choisi) CurseurTv.texte else Color.Unspecified,
                fontWeight = if (choisi) FontWeight.Bold else null
            )
        },
        onClick = onClick,
        leadingIcon = {
            Icon(icone, null, tint = if (choisi) CurseurTv.texte else LocalContentColor.current)
        },
        modifier = Modifier
            .onFocusChanged { choisi = it.isFocused }
            .fondCurseur(choisi, RoundedCornerShape(8.dp))
    )
}

/**
 * Une ligne d'un menu d'options (appui long : favoris, écran d'accueil, vu / non vu, VLC, télécharger…).
 * Télé : ligne sombre, texte blanc ; sous le curseur, ligne blanche, texte et icône noirs, un peu agrandie, sans lueur.
 * Téléphone : le bouton plein d'avant, inchangé.
 * [focusInitial] : la ligne prend le curseur à l'ouverture de la fenêtre.
 */
@Composable
fun OptionMenu(
    texte: String,
    onClick: () -> Unit,
    icone: ImageVector? = null,
    modifier: Modifier = Modifier,
    focusInitial: Boolean = false
) {
    val context = LocalContext.current
    val estTele = remember { DeviceUtils.isTv(context) }
    if (!estTele) {
        Button(modifier = modifier.fillMaxWidth(), onClick = onClick) {
            if (icone != null) {
                Icon(icone, null)
                Spacer(Modifier.width(8.dp))
            }
            Text(texte)
        }
        return
    }
    var choisi by remember { mutableStateOf(false) }
    val echelle by animateFloatAsState(if (choisi) 1.03f else 1f, label = "echelleOption")
    val demande = remember { FocusRequester() }
    val forme = RoundedCornerShape(12.dp)
    val couleur = if (choisi) CurseurTv.texte else Color.White
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .scale(echelle)
            .focusRequester(demande)
            .onFocusChanged { choisi = it.isFocused }
            .clip(forme)
            .background(if (choisi) CurseurTv.fond else CurseurTv.fondLigne)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .heightIn(min = 52.dp)
            .padding(horizontal = 18.dp, vertical = 12.dp)
    ) {
        if (icone != null) {
            Icon(icone, null, tint = couleur, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(14.dp))
        }
        Text(
            text = texte,
            color = couleur,
            fontSize = 17.sp,
            fontWeight = if (choisi) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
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

/**
 * Bouton du bas d'une fenêtre (Fermer, Annuler, Oui, Quitter…).
 * Télé : le bouton de choix blanc sous le curseur (BoutonChoixTv). Téléphone : bouton plein si [principal], sinon
 * bouton texte, comme avant.
 * [actif] faux : bouton grisé qui ne fait rien (ex. « Enregistrer » tant que le nom est vide) ; sur la télé il garde
 * le curseur (pour ne pas le perdre), mais pâli. [modifier] : par exemple le focusRequester de la fenêtre.
 */
@Composable
fun BoutonFenetre(
    texte: String,
    onClick: () -> Unit,
    principal: Boolean = false,
    focusInitial: Boolean = false,
    actif: Boolean = true,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val estTele = remember { DeviceUtils.isTv(context) }
    when {
        estTele -> BoutonChoixTv(
            texte = texte,
            onClick = { if (actif) onClick() },
            modifier = modifier.alpha(if (actif) 1f else 0.4f),
            focusInitial = focusInitial
        )
        principal -> Button(onClick = onClick, enabled = actif, modifier = modifier) { Text(texte) }
        else -> TextButton(onClick = onClick, enabled = actif, modifier = modifier) { Text(texte) }
    }
}
