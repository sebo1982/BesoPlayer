package com.example.besoplayer.util

/**
 * Durée de vie des messages d'état des écrans (carte en bas à droite, ligne sous le titre des listes).
 *
 * Jusqu'au 21/11/2026 :
 * - un message « en cours » (qui finit par « ... » : « Connexion au serveur... », « Sauvegarde en cours... »)
 *   n'avait aucune durée : il restait jusqu'à ce qu'un autre message le remplace SUR LE MÊME ÉCRAN ;
 * - or chaque message va sur l'écran affiché au moment où il part : la suite (« ✅ 12 dossiers chargés. »)
 *   tombait souvent sur un autre écran, et le message « en cours » restait pour toujours sur le premier.
 *
 * Règles : un message final reste [DUREE_FINAL_MS] (règle d'avant) ; un message « en cours » reste au plus
 * [DUREE_EN_COURS_MS], et disparaît dès que le message suivant part, quel que soit l'écran. Un vrai travail
 * long reste montré par la carte des travaux en cours (TravauxEnCours), qui suit sa fin réelle.
 */
object MessagesEcrans {

    /** Message final (✅, ❌, ou sans « ... ») : la règle d'avant. */
    const val DUREE_FINAL_MS = 3_500L

    /** Message « en cours » qui n'aurait pas été remplacé avant. */
    const val DUREE_EN_COURS_MS = 15_000L

    /** Fin ou erreur d'une indexation des listes. */
    const val DUREE_INDEXATION_MS = 10_000L

    /** Erreur de lecture (carte rouge) : environ 3 s en plein écran avant le retour au menu, puis 7 s sur le menu. */
    const val DUREE_ERREUR_LECTURE_MS = 10_000L

    fun estEnCours(message: String): Boolean =
        message.trimEnd().endsWith("...") && !message.contains("✅") && !message.contains("❌")

    fun duree(message: String): Long = if (estEnCours(message)) DUREE_EN_COURS_MS else DUREE_FINAL_MS

    data class Resultat<E>(val statuts: Map<E, String>, val enCoursEmis: Map<E, String>)

    /**
     * Pose [message], parti depuis [ecran]. [enCoursEmis] : les messages « en cours » déjà partis, par écran.
     * Ceux des autres écrans sont retirés s'ils y sont encore (le message qui part est leur suite, ou une autre
     * action de la personne) ; un message posé autrement entre-temps (indexation) n'est pas touché.
     */
    fun <E> apresMessage(
        statuts: Map<E, String>,
        enCoursEmis: Map<E, String>,
        ecran: E,
        message: String
    ): Resultat<E> {
        val nouveaux = statuts.toMutableMap()
        for ((autre, texte) in enCoursEmis) {
            if (autre != ecran && nouveaux[autre] == texte) nouveaux.remove(autre)
        }
        nouveaux[ecran] = message
        val enCours = if (estEnCours(message)) mapOf(ecran to message) else emptyMap()
        return Resultat(nouveaux, enCours)
    }

    /** Retire le message de [ecran] seulement s'il est encore [message] (il n'a pas été remplacé entre-temps). */
    fun <E> retirerSiInchange(statuts: Map<E, String>, ecran: E, message: String): Map<E, String> =
        if (statuts[ecran] == message) statuts - ecran else statuts
}
