package be.sebo.besoplayer.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import be.sebo.besoplayer.data.model.EpgProgram
import be.sebo.besoplayer.util.ProgrammeEnCours
import kotlinx.coroutines.delay

/** L'avancement de l'émission suit l'horloge à ce rythme : assez pour une barre de quelques centimètres. */
private const val PAS_HORLOGE_MS = 30_000L

/**
 * Émission en cours d'une chaîne en direct, dans la barre de lecture de la télé et du téléphone (Sébastien,
 * 01/12/2026 : « voir le titre joué dans la barre de lecture (le programme joué pour une chaîne) »).
 *
 * Le titre de l'émission, puis ses heures de début et de fin autour d'une barre d'avancement : un direct n'a pas de
 * barre de position. [defilant] : le titre trop long défile (téléphone, comme les listes) ; sinon il tient sur
 * [maxLignesTitre] lignes (télé : pas d'animation par-dessus la vidéo).
 */
@Composable
fun EmissionEnCours(
    emission: EpgProgram,
    defilant: Boolean,
    styleTitre: TextStyle,
    taillePoliceHeures: TextUnit,
    hauteurBarre: Dp,
    modifier: Modifier = Modifier,
    maxLignesTitre: Int = 1
) {
    var maintenant by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(emission) {
        while (true) {
            maintenant = System.currentTimeMillis()
            delay(PAS_HORLOGE_MS)
        }
    }

    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = emission.title.trim(),
            style = styleTitre,
            color = Color.White.copy(alpha = 0.85f),
            maxLines = if (defilant) 1 else maxLignesTitre,
            overflow = finDuTitre(defilant),
            textAlign = TextAlign.Center,
            modifier = Modifier.titreDefilant(defilant)
        )

        Spacer(modifier = Modifier.height(6.dp))

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = ProgrammeEnCours.heure(emission.startTime),
                color = Color.White,
                fontSize = taillePoliceHeures
            )
            LinearProgressIndicator(
                progress = { ProgrammeEnCours.avancement(emission, maintenant) },
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 12.dp)
                    .height(hauteurBarre)
                    .clip(RoundedCornerShape(hauteurBarre / 2)),
                color = MaterialTheme.colorScheme.primary,
                trackColor = Color.White.copy(alpha = 0.2f)
            )
            Text(
                text = ProgrammeEnCours.heure(emission.endTime),
                color = Color.White,
                fontSize = taillePoliceHeures
            )
        }
    }
}
