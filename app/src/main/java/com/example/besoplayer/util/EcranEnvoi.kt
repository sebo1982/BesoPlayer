package com.example.besoplayer.util

/*
 * Écran « Lecture sur votre TV » du téléphone, après un envoi BesoLink.
 *
 * Signalé par Sébastien le 22/11/2026 : à 0 h 17, le téléphone affichait encore « MobLand S02 E09 » alors que la
 * télé lisait TF1 depuis un moment. L'écran montrait toujours la vidéo du téléphone et jamais ce que la télé
 * disait lire, et il restait ouvert même quand la télé avait tout arrêté.
 *
 * Maintenant, dès que la télé a répondu après l'envoi, c'est elle qui dit ce qui est à l'écran ; si elle ne lit
 * plus rien, l'écran se ferme (sans rien envoyer à la télé). Pendant les premières secondes, la télé démarre la
 * vidéo : une réponse qui parle encore d'autre chose, ou de rien, n'est pas crue tout de suite.
 */
object EcranEnvoi {

    /** Temps laissé à la télé pour démarrer la vidéo envoyée avant de croire une réponse qui parle d'autre chose. */
    const val DEMARRAGE_TELE_MS = 10_000L

    /**
     * Ce que la télé a répondu, réduit à ce qui compte pour l'écran.
     * [element] : identifiant de ce qu'elle lit (nul si elle ne donne qu'un titre, ou rien) ;
     * [recueA] : heure de l'appareil (horloge monotone) à la réception.
     */
    data class Reponse(val element: String?, val titre: String?, val recueA: Long) {
        /** La télé lit quelque chose dès qu'elle donne une vidéo ou un titre ; ni l'un ni l'autre : elle est à l'arrêt. */
        val litQuelqueChose: Boolean get() = element != null || !titre.isNullOrBlank()
    }

    sealed class Decision {
        /**
         * Montrer ce titre. [deLaTele] : il vient de la télé (sinon c'est la vidéo envoyée) ;
         * [revoirDansMs] : revoir la décision dans ce délai (la télé est encore en train de démarrer).
         */
        data class Montrer(val titre: String?, val deLaTele: Boolean, val revoirDansMs: Long? = null) : Decision()

        /** La télé ne lit plus rien : fermer l'écran d'envoi. */
        object Fermer : Decision()
    }

    /**
     * @param elementEnvoye identifiant de la vidéo envoyée
     * @param titreEnvoye son titre, tel que le téléphone l'affiche
     * @param envoiA heure de l'envoi (même horloge que [Reponse.recueA])
     * @param reponse dernière réponse de la télé, ou nul
     */
    fun decider(elementEnvoye: String?, titreEnvoye: String?, envoiA: Long, reponse: Reponse?, maintenant: Long): Decision {
        // Pas encore de réponse depuis l'envoi : une réponse plus ancienne parle de ce que la télé lisait avant
        if (reponse == null || reponse.recueA <= envoiA) return Decision.Montrer(titreEnvoye, deLaTele = false)

        val ecoule = maintenant - envoiA
        val enDemarrage = ecoule < DEMARRAGE_TELE_MS
        // Pendant le démarrage, seule une réponse sur la vidéo envoyée compte ; sinon, on revoit à la fin du délai
        if (enDemarrage && (reponse.element == null || reponse.element != elementEnvoye)) {
            return Decision.Montrer(titreEnvoye, deLaTele = false, revoirDansMs = DEMARRAGE_TELE_MS - ecoule)
        }
        if (reponse.litQuelqueChose) return Decision.Montrer(reponse.titre ?: titreEnvoye, deLaTele = true)
        return Decision.Fermer
    }
}
