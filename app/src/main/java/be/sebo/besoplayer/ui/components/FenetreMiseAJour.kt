package be.sebo.besoplayer.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import be.sebo.besoplayer.util.MiseAJour
import kotlinx.coroutines.launch

/**
 * Fenêtre de mise à jour (16/12/2026, sebo1982 : « proposer la mise à jour au lancement de l'apk plutôt que lorsqu'elle
 * se ferme », puis « une note explicative pour la nouvelle version serait top avec la proposition de mise à jour »).
 *  - Proposition : « BesoPlayer 1.2.2 est disponible », ce qui change depuis la version de l'appareil (la note de
 *    chaque version), ce qui va se passer, « Mettre à jour » (le curseur de la télé y arrive) et « Plus tard ».
 *    Pendant le téléchargement, une barre ; une erreur s'affiche et « Mettre à jour » devient « Réessayer ».
 *  - Après l'installation : « BesoPlayer est passé en version 1.2.1 », ce qui a changé, « OK ».
 * Télé : la note défile aux flèches quand elle dépasse (cadre blanc quand elle a le curseur) ; Retour = « Plus tard ».
 * Téléphone : toucher à côté ne ferme pas la fenêtre (pas de « Plus tard » par mégarde) ; le retour d'Android, oui.
 */
@Composable
fun FenetreMiseAJour(
    fenetre: MiseAJour.Fenetre,
    etat: MiseAJour.Etat,
    tele: Boolean,
    texteInstallation: String,
    onMettreAJour: () -> Unit,
    onPlusTard: () -> Unit,
    onFermer: () -> Unit
) {
    val proposition = fenetre.sorte == MiseAJour.Sorte.PROPOSITION
    val occupe = proposition && (
        etat is MiseAJour.Etat.Telechargement ||
            etat is MiseAJour.Etat.Installation ||
            etat is MiseAJour.Etat.Verification
        )
    val echec = if (proposition) etat as? MiseAJour.Etat.Echec else null
    val taillePoints = if (tele) 16.sp else 15.sp
    val boutonPlusTard: (@Composable () -> Unit)? = if (proposition) {
        { BoutonFenetre("Plus tard", onClick = onPlusTard, actif = !occupe) }
    } else {
        null
    }

    AlertDialog(
        onDismissRequest = {
            when {
                !proposition -> onFermer()
                !occupe -> onPlusTard()
            }
        },
        properties = DialogProperties(dismissOnClickOutside = false),
        containerColor = Color(0xFF1A1A1A),
        titleContentColor = Color.White,
        textContentColor = Color.White,
        title = {
            Text(
                if (proposition) "BesoPlayer ${fenetre.numero} est disponible"
                else "BesoPlayer est passé en version ${fenetre.numero}",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val entree = when {
                    proposition && fenetre.nouveautes.isNotEmpty() -> "Vous avez la version ${fenetre.avant}. Voici ce qui change :"
                    proposition -> "Vous avez la version ${fenetre.avant}."
                    else -> "Voici ce qui change :"
                }
                Text(entree, color = Color.White.copy(alpha = 0.8f), fontSize = 15.sp)
                if (fenetre.nouveautes.isNotEmpty()) {
                    NoteVersions(fenetre.nouveautes, tele, taillePoints)
                }
                if (proposition) {
                    EtatInstallation(etat, fenetre, texteInstallation)
                }
            }
        },
        confirmButton = {
            if (proposition) {
                BoutonFenetre(
                    if (echec != null) "Réessayer" else "Mettre à jour",
                    onClick = onMettreAJour,
                    principal = true,
                    focusInitial = true,
                    actif = !occupe
                )
            } else {
                BoutonFenetre("OK", onClick = onFermer, principal = true, focusInitial = true)
            }
        },
        dismissButton = boutonPlusTard
    )
}

/** Ce qui va se passer, puis la barre de téléchargement, l'installation ou l'erreur. */
@Composable
private fun EtatInstallation(etat: MiseAJour.Etat, fenetre: MiseAJour.Fenetre, texteInstallation: String) {
    val discret = Color.White.copy(alpha = 0.7f)
    when (etat) {
        is MiseAJour.Etat.Telechargement -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            LinearProgressIndicator(progress = { etat.pourcent / 100f }, modifier = Modifier.fillMaxWidth())
            Text("Téléchargement… ${etat.pourcent} %", color = discret, fontSize = 13.sp)
        }
        is MiseAJour.Etat.Installation -> Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(10.dp))
            Text("Installation… $texteInstallation", color = discret, fontSize = 13.sp)
        }
        is MiseAJour.Etat.Verification -> Text("Vérification de la version…", color = discret, fontSize = 13.sp)
        is MiseAJour.Etat.Echec -> Text(etat.message, color = Color(0xFFFFB4A9), fontSize = 13.sp)
        else -> {
            val taille = MiseAJour.texteTaille(fenetre.taille)
            Text(
                if (taille.isNotEmpty()) "$taille. $texteInstallation" else texteInstallation,
                color = discret,
                fontSize = 13.sp
            )
        }
    }
}

/**
 * La note de chaque version, un point par ligne, la plus récente d'abord (avec son numéro s'il y en a plusieurs).
 * Télé : elle prend le curseur seulement si elle dépasse, et défile alors aux flèches haut et bas ; arrivée en bas,
 * la flèche bas rend le curseur aux boutons.
 */
@Composable
private fun NoteVersions(nouveautes: List<MiseAJour.Nouveautes>, tele: Boolean, taille: androidx.compose.ui.unit.TextUnit) {
    val defilement = rememberScrollState()
    val portee = rememberCoroutineScope()
    var choisie by remember { mutableStateOf(false) }
    val pas = with(LocalDensity.current) { 80.dp.toPx() }
    val modeTele = if (tele) {
        Modifier
            .border(2.dp, if (choisie) Color.White else Color.Transparent, RoundedCornerShape(10.dp))
            .onFocusChanged { choisie = it.isFocused }
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (e.key) {
                    Key.DirectionDown -> if (defilement.canScrollForward) {
                        portee.launch { defilement.animateScrollBy(pas) }
                        true
                    } else false
                    Key.DirectionUp -> if (defilement.canScrollBackward) {
                        portee.launch { defilement.animateScrollBy(-pas) }
                        true
                    } else false
                    else -> false
                }
            }
            .focusable(enabled = defilement.maxValue > 0)
    } else {
        Modifier
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = if (tele) 200.dp else 320.dp)
            .then(modeTele)
            .verticalScroll(defilement)
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        nouveautes.forEachIndexed { i, version ->
            if (nouveautes.size > 1) {
                Text(
                    "Version ${version.numero}",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = taille,
                    modifier = Modifier.padding(top = if (i > 0) 8.dp else 0.dp)
                )
            }
            version.points.forEach { point ->
                Row {
                    Text("•", color = Color.White, fontSize = taille)
                    Spacer(Modifier.width(8.dp))
                    Text(point, color = Color.White, fontSize = taille)
                }
            }
        }
    }
}
