package be.sebo.besoplayer.ui.components

import androidx.compose.foundation.basicMarquee
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.text.style.TextOverflow

/**
 * Titres coupés qui défilent (23/11/2026, demande de Sébastien : « faire défiler le titre lorsqu'il n'est pas
 * visible complètement à l'écran », pour les chaînes, les films, les séries et les radios).
 *
 * - Télécommande ou clavier (la télé) : seul l'élément sous le curseur défile. Une seule animation à la fois,
 *   la télé reste fluide.
 * - Écran tactile (le téléphone) : il n'y a pas de curseur ; chaque titre coupé défile lentement, avec une pause
 *   entre deux passages.
 * Un titre qui tient en entier ne bouge pas : basicMarquee n'anime que ce qui dépasse.
 */
@Composable
fun titreDefilantActif(sousLeCurseur: Boolean): Boolean =
    sousLeCurseur || LocalInputModeManager.current.inputMode == InputMode.Touch

/** Fait défiler le texte s'il dépasse, quand [actif] ; sinon ne change rien. */
fun Modifier.titreDefilant(actif: Boolean): Modifier =
    if (actif) this.basicMarquee(
        iterations = Int.MAX_VALUE,
        initialDelayMillis = 1000,
        repeatDelayMillis = 2000
    ) else this

/** Fin du texte quand il ne défile pas : « … » ; pendant le défilement, rien (le texte est entier). */
fun finDuTitre(actif: Boolean): TextOverflow = if (actif) TextOverflow.Clip else TextOverflow.Ellipsis
