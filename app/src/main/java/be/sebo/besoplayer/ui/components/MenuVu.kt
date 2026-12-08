package be.sebo.besoplayer.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.unit.dp
import be.sebo.besoplayer.util.MarquageVu
import kotlinx.coroutines.delay

/**
 * Garde des fenêtres ouvertes par un appui long (01/12/2026). À la télé, l'appui long sur OK ouvre la fenêtre
 * pendant que la touche est encore enfoncée : ses répétitions arriveraient sur le bouton qui a le curseur, et Compose
 * l'activerait au relâchement (dans Clickable, une répétition compte comme un premier appui pour un bouton qui n'a pas
 * vu le vrai). La fenêtre ignore donc toutes les touches pendant 400 ms, puis les répétitions d'une touche maintenue.
 * Sans effet sur un écran tactile.
 */
@Composable
fun rememberGardeAppuiLong(): Modifier {
    var pret by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(400)
        pret = true
    }
    return Modifier.onPreviewKeyEvent { event -> !pret || event.nativeKeyEvent.repeatCount > 0 }
}

/**
 * Menu d'options d'un épisode ou d'une saison de la fiche (appui long) : « Marquer comme vu » et « Marquer comme
 * non vu », selon ce qui a déjà été regardé ([etat], util/MarquageVu). [quoi] vaut par exemple « » pour un épisode
 * ou « la saison » ; [feminin] accorde « vue ».
 */
@Composable
fun MenuVuDialog(
    titre: String,
    etat: MarquageVu.Etat,
    quoi: String = "",
    feminin: Boolean = false,
    enChargement: Boolean = false,
    onVu: () -> Unit,
    onNonVu: () -> Unit,
    onDismiss: () -> Unit
) {
    val accord = if (feminin) "e" else ""
    val sujet = if (quoi.isBlank()) "" else "$quoi "
    AlertDialog(
        modifier = rememberGardeAppuiLong(),
        onDismissRequest = onDismiss,
        title = { Text(titre) },
        containerColor = Color(0xFF1A1A1A),
        titleContentColor = Color.White,
        textContentColor = Color.White,
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (enChargement) {
                    Text("Les épisodes se chargent encore : réessayez dans un instant.")
                } else {
                    // Télé : lignes lisibles sous le curseur, curseur d'emblée sur la première (08/12/2026, OptionMenu)
                    if (etat.proposerVu) {
                        OptionMenu(
                            texte = "Marquer ${sujet}comme vu$accord",
                            icone = Icons.Default.CheckCircle,
                            onClick = onVu,
                            focusInitial = true
                        )
                    }
                    if (etat.proposerNonVu) {
                        OptionMenu(
                            texte = "Marquer ${sujet}comme non vu$accord",
                            icone = Icons.Default.Replay,
                            onClick = onNonVu,
                            focusInitial = !etat.proposerVu
                        )
                    }
                }
            }
        },
        confirmButton = { BoutonFenetre("Fermer", onClick = onDismiss, focusInitial = enChargement) }
    )
}
