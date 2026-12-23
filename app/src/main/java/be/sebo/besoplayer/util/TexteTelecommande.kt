package be.sebo.besoplayer.util

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicLong

/**
 * Texte écrit ou collé dans la télécommande du téléphone, et reçu par la télé (23/12/2026, sebo1982 : « le
 * copier/coller ne fonctionne pas dans le mode recherche de la télécommande »).
 *
 * Le téléphone envoie tout le contenu de son champ à chaque changement : une fois par lettre tapée, mais une seule
 * fois pour un collage. La télé l'écrivait par deux chemins à la fois quand son propre clavier était fermé : le texte
 * entier dans le champ, et les lettres une par une comme sur un clavier. Lettre après lettre les deux tombaient
 * d'accord ; pour un collage, les lettres arrivaient encore alors que le texte entier était déjà posé, et le champ
 * finissait avec un mélange des deux. Maintenant, un texte prend un seul chemin, choisi par [destination].
 *
 * Logique pure, testable sans Android.
 */
object TexteTelecommande {

    /** Où va un texte reçu du téléphone. Un seul chemin à la fois. */
    enum class Destination {
        /** Le champ de BesoPlayer qui a le curseur : son contenu est remplacé. */
        CHAMP,

        /** Recherche globale ouverte, curseur sorti du champ (sur les onglets ou les résultats). */
        RECHERCHE_GLOBALE,

        /** Liste de chaînes, films ou séries sans champ sélectionné : elle se filtre. */
        LISTE,

        /** Rien de BesoPlayer n'attend ce texte : les lettres sont envoyées comme des touches. */
        TOUCHES
    }

    /**
     * [champSelectionne] : un champ de BesoPlayer a le curseur, que le clavier de la télé soit ouvert ou fermé (avant,
     * seul le clavier ouvert comptait). [rechercheGlobale] : elle est ouverte et rien ne la recouvre.
     */
    fun destination(champSelectionne: Boolean, rechercheGlobale: Boolean, liste: Boolean): Destination = when {
        champSelectionne -> Destination.CHAMP
        rechercheGlobale -> Destination.RECHERCHE_GLOBALE
        liste -> Destination.LISTE
        else -> Destination.TOUCHES
    }

    /** Au-delà, ce n'est plus une recherche ni une adresse : un article entier figerait le champ de la télé. */
    const val LONGUEUR_MAX = 4_000

    private const val BLANCS = " \\u00A0\\t\\r\\n\\u000B\\u000C\\u0085\\u2028\\u2029"
    private const val SAUTS = "\\t\\r\\n\\u000B\\u000C\\u0085\\u2028\\u2029"
    private val SAUT_DE_LIGNE = Regex("[$BLANCS]*[$SAUTS][$BLANCS]*")

    // Caractères sans dessin que les pages web glissent dans un texte copié. Les liants (200C, 200D) restent : ils
    // tiennent certains emojis et certaines écritures.
    private val INVISIBLES = Regex("[\\u00AD\\u200B\\u200E\\u200F\\u202A-\\u202E\\u2060\\uFEFF]")

    /**
     * Texte copié ailleurs, prêt pour un champ d'une seule ligne : les retours à la ligne et tabulations du début et
     * de la fin disparaissent, ceux du milieu deviennent une espace, les caractères invisibles sont retirés.
     * Un texte tapé au clavier revient tel quel, espace de fin comprise (la lettre suivante arrive).
     */
    fun nettoyer(texte: String): String {
        val sansInvisibles = INVISIBLES.replace(texte.take(LONGUEUR_MAX), "")
        val uneLigne = SAUT_DE_LIGNE.replace(sansInvisibles) { trouve ->
            val auBord = trouve.range.first == 0 || trouve.range.last == sansInvisibles.lastIndex
            if (auBord) "" else " "
        }
        return uneLigne.replace('\u00A0', ' ')
    }
}

/**
 * Ordre des envois du champ de la télécommande (23/12/2026). Chaque envoi ouvre sa propre connexion : deux textes
 * partis coup sur coup pouvaient arriver dans le désordre, et l'ancien effaçait le nouveau. Ici ils partent l'un
 * après l'autre, et un texte déjà dépassé par un plus récent n'est plus envoyé.
 */
class OrdreTexte {
    private val verrou = Mutex()
    private val dernier = AtomicLong()

    /**
     * À appeler quand le champ change, depuis le fil de l'écran : le texte prend aussitôt sa place dans la file, puis
     * [envoi] part sur un fil réseau, après l'envoi précédent, si aucun texte plus récent n'attend.
     * Unconfined pour prendre sa place sans attendre, et changement de fil ici même : [portee] est déjà sur le
     * répartiteur réseau, et un départ immédiat (CoroutineStart.UNDISPATCHED) gardait alors le réseau sur le fil de
     * l'écran, ce qu'Android refuse (vu sur l'émulateur le 23/12/2026).
     */
    fun lancer(portee: CoroutineScope, envoi: suspend () -> Unit): Job {
        val numero = dernier.incrementAndGet()
        return portee.launch(Dispatchers.Unconfined) {
            verrou.withLock {
                if (numero == dernier.get()) withContext(Dispatchers.IO) { envoi() }
            }
        }
    }

    /** Pour une touche (OK, Rechercher) : elle laisse passer le texte en cours d'envoi, sans l'attendre plus que [delaiMs]. */
    suspend fun laisserPasserTexte(delaiMs: Long) {
        if (verrou.isLocked) withTimeoutOrNull(delaiMs) { verrou.withLock { } }
    }
}
