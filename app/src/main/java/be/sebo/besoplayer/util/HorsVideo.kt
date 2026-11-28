package be.sebo.besoplayer.util

import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Mises à jour de listes de la télé tenues hors des vidéos (28/11/2026).
 *
 * Le 27/11, la règle était regardée une seule fois, au départ : une mise à jour commencée sans vidéo (à l'ouverture
 * de l'appli, entre deux chaînes) continuait ensuite pendant toute la vidéo, avec ses minutes de calcul et ses
 * ménages de mémoire sur la Bravia. Désormais :
 *  - elle ne démarre qu'après [CALME_MS] de suite sans vidéo : un changement de chaîne ne suffit pas à la lancer ;
 *  - si une vidéo démarre pendant qu'elle tourne, elle s'arrête tout de suite, libère ce qu'elle tenait et
 *    recommence depuis le début au calme suivant (la liste de la veille reste affichée en attendant).
 * Le travail doit pouvoir s'arrêter sans dégât : une liste n'est remplacée et notée « à jour » qu'à la fin.
 */
object HorsVideo {

    /** Temps sans vidéo avant de lancer une mise à jour. */
    const val CALME_MS = 30_000L

    /** Attend [calmeMs] de suite sans vidéo. */
    suspend fun attendreCalme(videoEnCours: StateFlow<Boolean>, calmeMs: Long = CALME_MS) {
        while (true) {
            videoEnCours.first { !it }
            val reprise = withTimeoutOrNull(calmeMs) { videoEnCours.first { it } }
            if (reprise == null) return
        }
    }

    /**
     * Fait [travail] hors vidéo : attend le calme, le lance, l'arrête si une vidéo démarre et le recommence au calme
     * suivant. [noter] reçoit « reportée : vidéo en cours », « je la fais » et « interrompue : … ».
     * Une erreur du travail, ou l'arrêt de l'appelant, sont transmis tels quels. Rend le nombre d'interruptions.
     */
    suspend fun faire(
        videoEnCours: StateFlow<Boolean>,
        calmeMs: Long = CALME_MS,
        noter: (String) -> Unit = {},
        travail: suspend () -> Unit
    ): Int {
        var interruptions = 0
        while (true) {
            if (videoEnCours.value) noter("reportée : vidéo en cours")
            attendreCalme(videoEnCours, calmeMs)
            noter("je la fais")
            val interrompue = AtomicBoolean(false)
            val termine = coroutineScope {
                val tache = async { travail() }
                val veille = launch {
                    videoEnCours.first { it }
                    interrompue.set(true)
                    tache.cancel(CancellationException("Une vidéo démarre"))
                }
                try {
                    tache.await()
                    // Fini avant que la vidéo ne l'arrête : c'est fait, même si elle démarre au même instant
                    true
                } catch (e: CancellationException) {
                    // Arrêt venu de l'appelant (compte changé, écran fermé) : on le transmet
                    currentCoroutineContext().ensureActive()
                    if (!interrompue.get()) throw e
                    false
                } finally {
                    veille.cancel()
                }
            }
            if (termine) return interruptions
            interruptions++
            noter("interrompue : une vidéo démarre, je la referai après")
        }
    }
}
