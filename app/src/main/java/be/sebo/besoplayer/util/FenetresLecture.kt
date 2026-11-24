package be.sebo.besoplayer.util

/**
 * Fenêtres « épisode suivant » et « passer l'intro » de la télé, en plein écran (24/11/2026).
 *
 * OK les accepte, Retour les masque, que le curseur soit sur elles ou non. Avant, le curseur leur était donné une
 * demi-seconde après leur apparition, sans vérification ; resté sur le fond de l'écran, OK ouvrait les menus et la
 * fenêtre ne pouvait pas être choisie (Sébastien, 24/11/2026 : « il n'a pas été possible de cliquer dessus »).
 *
 * Menus, écran scindé ou fiche affichés : les touches gardent leur rôle habituel. Les deux fenêtres à la fois
 * (vidéo très courte) : « épisode suivant » passe d'abord, comme pour le curseur.
 */
object FenetresLecture {

    enum class Touche { OK, RETOUR, AUTRE }

    enum class Geste { EPISODE_SUIVANT, MASQUER_SUIVANT, PASSER_INTRO, MASQUER_INTRO, AUCUN }

    fun geste(
        touche: Touche,
        suivantAffiche: Boolean,
        introAffichee: Boolean,
        menusAffiches: Boolean,
        ficheOuverte: Boolean
    ): Geste {
        if (touche == Touche.AUTRE || menusAffiches || ficheOuverte) return Geste.AUCUN
        return when {
            suivantAffiche -> if (touche == Touche.OK) Geste.EPISODE_SUIVANT else Geste.MASQUER_SUIVANT
            introAffichee -> if (touche == Touche.OK) Geste.PASSER_INTRO else Geste.MASQUER_INTRO
            else -> Geste.AUCUN
        }
    }

    /**
     * Une fenêtre masquée par Retour ne revient pas pour la même vidéo : la boucle de lecture la remettait sinon
     * chaque seconde. [masqueePour] : identifiant de la vidéo pour laquelle elle a été masquée.
     */
    fun peutAfficher(idVideo: String, masqueePour: String?): Boolean = masqueePour != idVideo
}
