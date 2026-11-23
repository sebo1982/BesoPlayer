package be.sebo.besoplayer.util

/**
 * Télé : touche retour quand un film ou un épisode est en pause.
 *
 * Sébastien, 21/11/2026 : impossible de mettre en pause puis revenir aux menus, il fallait faire stop. Sur la télé,
 * le premier retour affichait la barre de lecture et le second arrêtait la vidéo, en pause ou non.
 *
 * Maintenant, vidéo en pause (22/11/2026) :
 * - plein écran sans barre : la barre de lecture s'affiche, comme avant ;
 * - barre affichée : les menus s'ouvrent au même endroit que l'arrêt (la fiche d'où venait la vidéo, sinon l'écran
 *   d'où elle a été lancée), et la vidéo reste en pause derrière ;
 * - menus ouverts par ce chemin : le retour remonte d'un dossier, puis, à la racine d'un écran, ramène à la vidéo
 *   (barre de lecture, curseur sur le bouton lecture). La touche lecture, la télécommande du téléphone ou le bouton
 *   « Reprendre » de la fiche de cette vidéo la relancent aussitôt en plein écran (PlayerViewModel).
 *
 * Inchangé : une vidéo qui tourne (retour = barre, puis arrêt), le téléphone, et les chaînes en direct, qui passent
 * déjà en écran scindé avec les menus.
 */
object RetourEnPause {

    enum class Geste {
        /** Pas concerné : le retour suit son chemin habituel. */
        HABITUEL,
        /** Plein écran sans barre : la barre de lecture s'affiche. */
        BARRE,
        /** Barre de lecture affichée : les menus s'ouvrent, la vidéo reste en pause derrière. */
        MENUS,
        /** Menus ouverts sur la vidéo, dans un dossier : on remonte d'un dossier. */
        DOSSIER_PARENT,
        /** Menus ouverts sur la vidéo, à la racine d'un écran : retour à la vidéo en pause (barre de lecture). */
        VIDEO
    }

    /**
     * @param estTele l'appareil est une télé
     * @param videoALaDemande un film ou un épisode est chargé (pas une chaîne en direct, qui a l'écran scindé)
     * @param enPause la lecture est en pause (pas en cours, ni finie, ni en erreur)
     * @param ecranScinde la vidéo est dans le coin, avec les menus (chaînes en direct)
     * @param barreOuMenus la barre de lecture ou les menus sont affichés
     * @param menus les menus complets sont affichés (sinon seulement la barre de lecture)
     * @param menusSurLaVideo les menus ont été ouverts par ce chemin, par-dessus la vidéo en pause
     * @param dansUnDossier l'écran ouvert montre le contenu d'un dossier
     */
    fun decider(
        estTele: Boolean,
        videoALaDemande: Boolean,
        enPause: Boolean,
        ecranScinde: Boolean,
        barreOuMenus: Boolean,
        menus: Boolean,
        menusSurLaVideo: Boolean,
        dansUnDossier: Boolean
    ): Geste {
        if (!estTele || !videoALaDemande || ecranScinde) return Geste.HABITUEL
        // Menus ouverts par ce chemin : on y navigue, puis on revient à la vidéo (même si elle a repris entre-temps)
        if (menusSurLaVideo && barreOuMenus && menus) {
            return if (dansUnDossier) Geste.DOSSIER_PARENT else Geste.VIDEO
        }
        if (!enPause) return Geste.HABITUEL
        if (!barreOuMenus) return Geste.BARRE
        if (!menus) return Geste.MENUS
        return Geste.HABITUEL
    }
}
