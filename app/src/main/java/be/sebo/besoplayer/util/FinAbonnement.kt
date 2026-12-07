package be.sebo.besoplayer.util

import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Date de fin d'un abonnement, telle qu'un portail Stalker la donne à chaque connexion (get_main_info, champ « phone »
 * ou « expire_at »), et ce qu'on peut en conclure (07/12/2026).
 *
 * Règle de Sébastien (07/12/2026 13:31, « oui » à la proposition de 12:50) : si la date de fin est passée, un refus de
 * liste met le compte en erreur dès le 1er refus, avec « Abonnement fini le … », sans attendre 24 h de plus
 * (util/EchecsListes). Prudence : on ne conclut jamais sur une date douteuse (texte non reconnu, « Unlimited »,
 * 0000-00-00, année absurde) ni sur une date lue il y a plus de 24 h (l'abonnement a pu être renouvelé entre-temps).
 * Formats repris de l'écran Comptes (formatExpiryDate), qui affiche déjà cette date.
 */
object FinAbonnement {

    /** Une date lue par le portail il y a plus longtemps ne sert pas à conclure. */
    const val FRAICHEUR_MS = 24L * 60 * 60 * 1000

    private const val JOUR_MS = 24L * 60 * 60 * 1000

    /** Dates plausibles : du 01/01/2000 au 01/01/2100 (une date mal lue tombe hors de ces bornes). */
    private const val AN_2000 = 946_684_800_000L
    private const val AN_2100 = 4_102_444_800_000L

    /** Motifs reconnus, avec ou sans heure. Le texte doit être lu en entier par l'un d'eux. */
    private val MOTIFS = listOf(
        "MMMM d, yyyy, h:mm a", // Stalker, ex. « December 31, 2026, 11:59 pm »
        "MMMM d, yyyy h:mm a",
        "yyyy-MM-dd HH:mm:ss",
        "yyyy-MM-dd HH:mm",
        "yyyy-MM-dd",
        "dd/MM/yyyy HH:mm",
        "dd/MM/yyyy",
        "dd.MM.yyyy",
        "MMMM d, yyyy",
        "MMM d, yyyy"
    )

    /**
     * Instant de fin de l'abonnement, ou null si le texte n'est pas une date sûre. Une date sans heure vaut jusqu'à la
     * fin de ce jour. Un nombre est lu en secondes depuis 1970 (ou en millisecondes s'il est très grand).
     */
    fun lire(texte: String?, fuseau: TimeZone = TimeZone.getDefault()): Long? {
        val t = texte?.trim().orEmpty()
        if (t.isEmpty() || t.equals("null", ignoreCase = true) || t.startsWith("0000")) return null
        if (t.all { it.isDigit() }) {
            val n = t.toLongOrNull() ?: return null
            val ms = if (n > 100_000_000_000L) n else n * 1000L
            return ms.takeIf { plausible(it) }
        }
        for (motif in MOTIFS) {
            val format = SimpleDateFormat(motif, Locale.US).apply {
                isLenient = false
                timeZone = fuseau
            }
            val position = ParsePosition(0)
            val date = format.parse(t, position) ?: continue
            if (position.index != t.length) continue
            val avecHeure = motif.contains('H') || motif.contains('h')
            val fin = if (avecHeure) date.time else date.time + JOUR_MS - 1
            if (plausible(fin)) return fin
        }
        return null
    }

    /**
     * L'abonnement est-il fini, d'après une date lue par le portail à l'instant [lu] ? L'instant de fin si la date est
     * sûre, lue il y a moins de 24 h, et déjà passée ; sinon null (rien à conclure, la règle des 2 refus s'applique).
     */
    fun finie(texte: String?, lu: Long, maintenant: Long, fuseau: TimeZone = TimeZone.getDefault()): Long? {
        if (maintenant - lu > FRAICHEUR_MS || lu - maintenant > FRAICHEUR_MS) return null
        val fin = lire(texte, fuseau) ?: return null
        return fin.takeIf { it < maintenant }
    }

    /** Raison notée sur le compte : « Abonnement fini le 05/12/2026 ». */
    fun raison(fin: Long, fuseau: TimeZone = TimeZone.getDefault()): String {
        val format = SimpleDateFormat("dd/MM/yyyy", Locale.FRANCE).apply { timeZone = fuseau }
        return EchecsListes.RAISON_FIN + format.format(Date(fin))
    }

    private fun plausible(ms: Long): Boolean = ms in AN_2000..AN_2100
}
