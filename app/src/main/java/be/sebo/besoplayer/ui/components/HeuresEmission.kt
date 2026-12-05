package be.sebo.besoplayer.ui.components

import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import be.sebo.besoplayer.data.model.EpgProgram
import be.sebo.besoplayer.util.ProgrammeEnCours
import kotlinx.coroutines.delay

/** L'avancement suit l'horloge à ce rythme : assez pour une barre de quelques centimètres. */
private const val PAS_HORLOGE_HEURES_MS = 30_000L

/**
 * Heures de l'émission en cours autour d'une barre d'avancement fine : « 14h50 ▬▬── 16h10 ». Sert à la barre de
 * lecture discrète du téléphone (05/12/2026), où le titre de l'émission est déjà sur la ligne du nom de la chaîne.
 * La télé garde [EmissionEnCours], qui affiche aussi le titre.
 */
@Composable
fun HeuresEmission(
    emission: EpgProgram,
    taillePolice: TextUnit,
    hauteurBarre: Dp,
    style: TextStyle,
    modifier: Modifier = Modifier
) {
    var maintenant by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(emission) {
        while (true) {
            maintenant = System.currentTimeMillis()
            delay(PAS_HORLOGE_HEURES_MS)
        }
    }

    Row(verticalAlignment = Alignment.CenterVertically, modifier = modifier) {
        Text(
            text = ProgrammeEnCours.heure(emission.startTime),
            color = Color.White.copy(alpha = 0.85f),
            fontSize = taillePolice,
            style = style
        )
        LinearProgressIndicator(
            progress = { ProgrammeEnCours.avancement(emission, maintenant) },
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 10.dp)
                .height(hauteurBarre)
                .clip(RoundedCornerShape(hauteurBarre / 2)),
            color = MaterialTheme.colorScheme.primary,
            trackColor = Color.White.copy(alpha = 0.25f),
            gapSize = 0.dp,
            drawStopIndicator = {}
        )
        Text(
            text = ProgrammeEnCours.heure(emission.endTime),
            color = Color.White.copy(alpha = 0.85f),
            fontSize = taillePolice,
            style = style
        )
    }
}
