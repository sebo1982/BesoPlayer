package be.sebo.besoplayer.util

/**
 * Télécommande du téléphone (24/11/2026, demande de Sébastien) : à son ouverture, la première question d'état qui
 * joint une télé peut ouvrir l'appairage (avant : seulement à la première touche). Une seule proposition par
 * ouverture et par télé : appairage fait, refusé ou annulé, on n'insiste plus ; télé injoignable (éteinte, ancienne
 * adresse), la question suivante réessaie. Tant que la question d'ouverture n'a pas fini (appairage à l'écran,
 * jusqu'à 2 min de saisie), aucune autre question ne part. Une instance par ouverture de l'écran.
 */
class OuvertureTelecommande {

    enum class Question {
        /** Question d'ouverture : peut ouvrir l'appairage. */
        OUVERTURE,

        /** Question ordinaire, sans appairage (toutes les 15 s). */
        ORDINAIRE,

        /** Rien pour l'instant : la question d'ouverture n'a pas encore fini. */
        AUCUNE
    }

    private var hoteVerifie: String? = null
    private var enCours: String? = null

    /** Quelle question poser maintenant à la télé à cette adresse. OUVERTURE la note comme en cours. */
    @Synchronized
    fun prochaine(hote: String): Question = when {
        enCours != null -> Question.AUCUNE
        hote == hoteVerifie -> Question.ORDINAIRE
        else -> {
            enCours = hote
            Question.OUVERTURE
        }
    }

    /** Fin de la question d'ouverture : [jointe] vrai si la télé a répondu (appairée ou non, refus compris). */
    @Synchronized
    fun terminer(hote: String, jointe: Boolean) {
        if (enCours == hote) enCours = null
        if (jointe) hoteVerifie = hote
    }

    /** Bouton « Actualiser » : la prochaine question peut de nouveau proposer l'appairage. */
    @Synchronized
    fun reprendre() {
        hoteVerifie = null
    }
}
