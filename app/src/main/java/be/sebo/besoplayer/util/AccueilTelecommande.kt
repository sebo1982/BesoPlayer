package be.sebo.besoplayer.util

/**
 * Bouton maison de la télécommande du téléphone (et du widget), reçu par la télé (Sébastien, 07/12/2026 : « le
 * bouton de la télécommande du tel en forme de maison ne renvoie pas sur accueil »).
 *
 * Avant : la télé recevait « HOME » et fabriquait la touche Accueil d'Android (KEYCODE_HOME). Android ne laisse pas
 * une appli fabriquer cette touche (elle est gardée par le système) : rien ne se passait. Et l'écran d'accueil
 * d'Android ne servirait à rien ici : la télécommande du téléphone ne pilote que BesoPlayer.
 *
 * Maintenant : l'Accueil de BesoPlayer s'ouvre, fiche et recherche fermées, et ce qui joue n'est pas perdu :
 * - chaîne en direct : elle continue derrière les menus discrets de l'Accueil (comme Retour sur un direct) ;
 * - film ou épisode : il se met en pause derrière les menus, position enregistrée (comme Retour en pause,
 *   util/RetourEnPause) ; Retour à la racine ou la touche lecture le ramènent ;
 * - radio : elle continue, l'Accueil s'ouvre par-dessus ;
 * - rien ne joue : l'Accueil s'ouvre.
 */
object AccueilTelecommande {

    enum class Geste {
        /** Rien ne joue, ou pas une télé : l'Accueil seul. */
        ACCUEIL,
        /** Chaîne en direct : l'Accueil en menus discrets, la chaîne continue derrière. */
        DIRECT_DERRIERE,
        /** Film ou épisode : pause, l'Accueil par-dessus, la vidéo reste chargée derrière. */
        VIDEO_EN_PAUSE,
        /** Radio : elle continue, l'Accueil par-dessus. */
        RADIO
    }

    /**
     * @param estTele l'appareil qui reçoit est une télé
     * @param videoChargee quelque chose est lancé (chaîne, film, épisode, radio)
     * @param radio ce qui est lancé est une radio
     * @param direct ce qui est lancé est une chaîne en direct (TitresMedia.isTvChannel, qui exclut la radio)
     */
    fun decider(estTele: Boolean, videoChargee: Boolean, radio: Boolean, direct: Boolean): Geste = when {
        !estTele || !videoChargee -> Geste.ACCUEIL
        radio -> Geste.RADIO
        direct -> Geste.DIRECT_DERRIERE
        else -> Geste.VIDEO_EN_PAUSE
    }
}
