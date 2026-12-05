package be.sebo.besoplayer.util

/**
 * Allure du menu du haut du téléphone (Accueil, Chaînes, Films, Séries, Radio, Paramètres).
 *
 * Sébastien, 05/12/2026, après la barre de lecture discrète : le menu couvrait encore environ un cinquième du haut
 * de l'image quand le téléphone est couché. Tenu droit, il est au-dessus de la vidéo, sans la couvrir : il ne change
 * pas. La télé a son propre menu, non concerné.
 */
object MenuHaut {

    enum class Style {
        /** Téléphone tenu droit : comme avant (icône, nom dessous, point sous l'onglet actif). */
        NORMAL,

        /** Téléphone couché sur les listes : icône et nom côte à côte, environ deux fois moins haut, fond gardé. */
        COMPACT,

        /** Téléphone couché sur la vidéo : compact, et un dégradé qui s'efface vers le bas au lieu d'une bande. */
        DISCRET
    }

    /**
     * [couche] : téléphone à l'horizontale ; [listesVisibles] : une liste ou un écran du menu est ouvert ;
     * [enLecture] : quelque chose joue derrière le menu (une chaîne, un film, un épisode, une radio).
     */
    fun style(couche: Boolean, listesVisibles: Boolean, enLecture: Boolean): Style = when {
        !couche -> Style.NORMAL
        !listesVisibles && enLecture -> Style.DISCRET
        else -> Style.COMPACT
    }
}
