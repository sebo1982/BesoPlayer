package be.sebo.besoplayer.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import be.sebo.besoplayer.data.model.EpgProgram
import be.sebo.besoplayer.data.model.PlaylistItem
import be.sebo.besoplayer.util.RappelsEmissions
import kotlinx.coroutines.delay

/**
 * Carte d'un rappel d'émission, en bas à droite (08/12/2026, util/RappelsEmissions), télé et téléphone.
 *
 * Télé : la carte ne prend pas le curseur (on ne perd pas sa place dans les menus) ; OK et Retour lui sont donnés par la
 * racine de l'écran, où que soit le curseur, comme la fenêtre « épisode suivant ». Le mode d'emploi est écrit dessus.
 * Téléphone : deux boutons, « Fermer » et « Y aller » ; le retour d'Android la ferme aussi.
 */
@Composable
fun CarteRappel(
    rappel: RappelsEmissions.Rappel,
    tele: Boolean,
    onAller: () -> Unit,
    onFermer: () -> Unit,
    modifier: Modifier = Modifier
) {
    // « Dans 2 min » devient « Dans 1 min », puis « Commence maintenant »
    var maintenant by remember(rappel) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(rappel) {
        while (true) {
            maintenant = System.currentTimeMillis()
            delay(5_000L)
        }
    }
    if (!tele) BackHandler(onBack = onFermer)
    val heures = remember(rappel) { RappelsEmissions.heures(rappel.debut, rappel.fin) }

    Surface(
        modifier = modifier.widthIn(max = if (tele) 440.dp else 340.dp),
        color = Color(0xFF1A1A1A).copy(alpha = 0.95f),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(2.dp, Color.White),
        tonalElevation = 8.dp,
        shadowElevation = 8.dp
    ) {
        Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.NotificationsActive, null, tint = Color.White, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("RAPPEL", color = Color.White.copy(alpha = 0.85f), fontWeight = FontWeight.Black, fontSize = 12.sp)
            }
            Spacer(Modifier.height(6.dp))
            Text(
                RappelsEmissions.quand(rappel, maintenant),
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = if (tele) 17.sp else 15.sp
            )
            Text(
                rappel.titre,
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = if (tele) 20.sp else 17.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(heures, color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp)
            Spacer(Modifier.height(10.dp))
            if (tele) {
                Text(
                    "OK : y aller   ·   Retour : fermer",
                    color = Color.White.copy(alpha = 0.9f),
                    fontWeight = FontWeight.Medium,
                    fontSize = 13.sp
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onFermer) { Text("Fermer", color = Color.White) }
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = onAller) { Text("Y aller") }
                }
            }
        }
    }
}

/**
 * Fenêtre d'une émission à venir de la recherche générale : « Me rappeler » (ou « Retirer le rappel ») et
 * « Voir les chaînes ». Sur la télé, le curseur arrive sur la première ligne, en blanc (OptionMenu).
 */
@Composable
fun FenetreEmission(
    programme: EpgProgram,
    rappelPose: Boolean,
    onRappel: () -> Unit,
    onChaines: () -> Unit,
    onFermer: () -> Unit
) {
    val maintenant = remember(programme) { System.currentTimeMillis() }
    val quand = remember(programme) {
        RappelsEmissions.jour(programme.startTime, maintenant) + " " + RappelsEmissions.heures(programme.startTime, programme.endTime)
    }
    AlertDialog(
        onDismissRequest = onFermer,
        containerColor = Color(0xFF1A1A1A),
        titleContentColor = Color.White,
        textContentColor = Color.White,
        title = { Text(programme.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "$quand · ${programme.channelId}",
                    color = Color.White.copy(alpha = 0.75f),
                    fontSize = 15.sp
                )
                if (rappelPose) {
                    Text("🔔 Un rappel est posé pour cette émission.", color = Color.White, fontSize = 14.sp)
                }
                Spacer(Modifier.height(2.dp))
                OptionMenu(
                    texte = if (rappelPose) "Retirer le rappel" else "Me rappeler 2 min avant",
                    onClick = onRappel,
                    icone = if (rappelPose) Icons.Default.NotificationsOff else Icons.Default.NotificationsActive,
                    focusInitial = true
                )
                OptionMenu(texte = "Voir les chaînes", onClick = onChaines, icone = Icons.Default.LiveTv)
            }
        },
        confirmButton = { BoutonFenetre("Fermer", onClick = onFermer) }
    )
}

/**
 * Fenêtre du choix de la chaîne (« Y aller » d'un rappel, ou « Voir les chaînes ») : une ligne par chaîne et par
 * compte, « |FR| TF1 HD · Prime ». OK sur une ligne : elle joue.
 */
@Composable
fun FenetreChoixChaine(
    choix: RappelsEmissions.Choix,
    onChoisir: (PlaylistItem) -> Unit,
    onFermer: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onFermer,
        containerColor = Color(0xFF1A1A1A),
        titleContentColor = Color.White,
        textContentColor = Color.White,
        title = { Text(choix.titre, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (choix.chargement) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                        Spacer(Modifier.width(12.dp))
                        Text("Recherche de « ${choix.chaine} » dans les comptes actifs…", color = Color.White.copy(alpha = 0.85f))
                    }
                } else {
                    Text("Sur quelle chaîne ?", color = Color.White.copy(alpha = 0.75f), fontSize = 15.sp)
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 360.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        itemsIndexed(choix.chaines, key = { _, c -> c.item.id }) { index, c ->
                            OptionMenu(
                                texte = c.libelle,
                                onClick = { onChoisir(c.item) },
                                icone = Icons.Default.LiveTv,
                                focusInitial = index == 0
                            )
                        }
                    }
                }
            }
        },
        // Pendant la recherche, le curseur de la télé attend sur « Fermer » : il a toujours une place
        confirmButton = { BoutonFenetre("Fermer", onClick = onFermer, focusInitial = choix.chargement) }
    )
}
