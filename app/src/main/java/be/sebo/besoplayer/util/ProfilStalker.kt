package be.sebo.besoplayer.util

/**
 * Ce que le profil d'un portail Stalker dit de la box, et quand refaire l'identification (lot listes-gardees, 14/12/2026).
 *
 * Constaté le 14/12/2026 à 11:03 (compte « pure », enregistrement des échanges, MAC jamais affichée) : le portail donnait
 * une session à la box, puis un profil PAR DÉFAUT (id 0, verified 0, status 1, aucune date d'abonnement), et des réponses
 * « 200 OK » au corps vide à toutes les demandes de listes. Il ne reconnaissait donc plus la MAC.
 * Dans le même temps, BesoPlayer refaisait toute l'identification 3 fois en 40 s : chaque liste revenue sans « js »
 * relançait une identification, qui ne pouvait rien y changer.
 *
 * Ce profil sert à expliquer une liste vide (util/ListesGardees.message). Depuis le 14/12/2026 (règle de Sébastien, « tant
 * que le compte accepte la connexion »), il dit aussi si une liste vide compte pour désactiver le compte : seule une box
 * REFUSEE par le portail compte (util/EchecsListes.apresVide) ; une box INCONNUE (cas de « pure ») garde son compte actif.
 */
object ProfilStalker {

    enum class Etat {
        /** Profil avec un numéro de box et sans refus. */
        RECONNUE,
        /** Numéro de box 0 : profil par défaut, le portail ne connaît pas cette MAC (cas du 14/12). */
        INCONNUE,
        /** status 1 avec un vrai numéro : le portail a coupé cette box. */
        REFUSEE,
        /** Ni numéro ni statut dans la réponse. */
        ILLISIBLE
    }

    /** État d'après les champs « id » et « status » du profil (texte brut, « null » compris). */
    fun etat(id: String?, status: String?): Etat {
        val i = id?.trim()?.takeUnless { it.isEmpty() || it == "null" }
        val s = status?.trim()?.takeUnless { it.isEmpty() || it == "null" }
        return when {
            i == null && s == null -> Etat.ILLISIBLE
            i != null && i.toDoubleOrNull() == 0.0 -> Etat.INCONNUE
            s != null && s.toDoubleOrNull() == 1.0 -> Etat.REFUSEE
            else -> Etat.RECONNUE
        }
    }

    /** Début du message de l'écran quand une liste revient vide ; null quand le profil n'explique rien. */
    fun raison(etat: Etat?): String? = when (etat) {
        Etat.INCONNUE -> "Le portail ne reconnaît pas cette box"
        Etat.REFUSEE -> "Le portail refuse cette box"
        else -> null
    }

    /**
     * Le portail accepte-t-il encore la connexion de cette box (14/12/2026) ? Oui tant qu'il ne la refuse pas : la
     * session a été donnée (sinon la liste aurait échoué), et une box INCONNUE ou un profil illisible ne prouvent pas un
     * refus. Profil jamais lu (null) : oui.
     */
    fun accepte(etat: Etat?): Boolean = etat != Etat.REFUSEE

    /** Écart minimal entre deux identifications complètes d'un même compte, quand une liste revient sans « js ». */
    const val RENOUVELLEMENT_MIN_MS = 5L * 60 * 1000

    /**
     * Refaire l'identification parce qu'une liste est revenue sans « js » ? Oui si la dernière ([derniere], null :
     * jamais) a plus de 5 min, ou si l'horloge a reculé. Une session expirée (« Authorization failed. ») date toujours
     * de plusieurs heures ; une identification de moins de 5 min qui donne une liste vide ne s'arrange pas en la refaisant.
     */
    fun peutRenouveler(derniere: Long?, maintenant: Long): Boolean =
        derniere == null || maintenant - derniere >= RENOUVELLEMENT_MIN_MS || maintenant < derniere
}
