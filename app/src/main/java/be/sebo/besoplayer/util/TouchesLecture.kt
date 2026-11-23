package be.sebo.besoplayer.util

/**
 * Touches de lecture de la télécommande de la télé (lecture, pause, stop, avance et retour rapides, suivant,
 * précédent).
 *
 * Sébastien, 22/11/2026 : « le bouton pause fait une pause d'une milliseconde et se relance ; le bouton avance
 * rapide change l'épisode comme le bouton suivant ». Chaque touche agissait DEUX fois :
 * - l'écran de la télé ne la traitait qu'au relâchement et laissait passer l'appui ; Android passait alors cet
 *   appui au service de lecture (PlaybackService), dont Media3 traite l'appui (1.9.4, MediaSessionImpl.
 *   onMediaButtonEvent / applyMediaButtonKeyEvent : lecture-pause = bascule, avance rapide = seekForward) ;
 * - la touche lecture-pause était donc basculée par le service à l'appui, puis rebasculée par l'écran au
 *   relâchement : pause, puis reprise aussitôt ;
 * - l'avance rapide avançait de 10 s par le service, puis l'écran, qui la rangeait avec « Suivant », lançait
 *   l'épisode suivant.
 *
 * Maintenant, l'écran garde aussi l'appui de toute touche qu'il traite (le service ne la voit plus) et agit une
 * seule fois, au relâchement, selon cette règle. Film, épisode ou replay : avance et retour rapides = 10 s (réglage
 * du lecteur, PlayerModule). Chaîne en direct : comportement d'avant (chaîne suivante, début ou chaîne précédente).
 */
object TouchesLecture {

    enum class Touche { LECTURE, PAUSE, LECTURE_PAUSE, STOP, PRECEDENT, RETOUR_RAPIDE, SUIVANT, AVANCE_RAPIDE }

    enum class Geste {
        /** L'écran ne fait rien : la touche suit son chemin (service de lecture, système). */
        RIEN,
        /** L'écran garde la touche sans rien en faire (fiche ouverte par-dessus une vidéo : elle s'en sert seule). */
        GARDER,
        LIRE,
        METTRE_EN_PAUSE,
        ARRETER,
        /** Début de la vidéo, ou vidéo précédente sur un double appui (comportement d'avant). */
        PRECEDENT_OU_DEBUT,
        SUIVANT,
        AVANCER,
        RECULER
    }

    /**
     * @param videoChargee une vidéo est chargée dans le lecteur de la télé
     * @param navigable film, épisode ou replay (PositionDepart.garderPosition), pas une chaîne en direct
     * @param lectureDemandee le lecteur lit ou va lire (playWhenReady), même pendant une mise en mémoire tampon
     * @param ficheOuverte une fiche ou la recherche est ouverte par-dessus : suivant et précédent y changent de
     *   fiche (MediaDetailOverlay) ; ni elles ni les avance et retour rapides ne touchent alors à la vidéo dessous
     */
    fun geste(
        touche: Touche,
        videoChargee: Boolean,
        navigable: Boolean,
        lectureDemandee: Boolean,
        ficheOuverte: Boolean = false
    ): Geste {
        val navigation = touche == Touche.PRECEDENT || touche == Touche.SUIVANT ||
            touche == Touche.AVANCE_RAPIDE || touche == Touche.RETOUR_RAPIDE
        if (navigation && videoChargee && ficheOuverte) return Geste.GARDER
        return gesteSansFiche(touche, videoChargee, navigable, lectureDemandee)
    }

    private fun gesteSansFiche(touche: Touche, videoChargee: Boolean, navigable: Boolean, lectureDemandee: Boolean): Geste = when (touche) {
        Touche.LECTURE -> Geste.LIRE
        Touche.PAUSE -> Geste.METTRE_EN_PAUSE
        Touche.LECTURE_PAUSE -> if (lectureDemandee) Geste.METTRE_EN_PAUSE else Geste.LIRE
        Touche.STOP -> Geste.ARRETER
        Touche.PRECEDENT -> if (videoChargee) Geste.PRECEDENT_OU_DEBUT else Geste.RIEN
        Touche.SUIVANT -> if (videoChargee) Geste.SUIVANT else Geste.RIEN
        Touche.AVANCE_RAPIDE -> when {
            !videoChargee -> Geste.RIEN
            navigable -> Geste.AVANCER
            else -> Geste.SUIVANT
        }
        Touche.RETOUR_RAPIDE -> when {
            !videoChargee -> Geste.RIEN
            navigable -> Geste.RECULER
            else -> Geste.PRECEDENT_OU_DEBUT
        }
    }

    /** L'écran traite-t-il cette touche ? Il doit alors garder aussi son appui, pour que le service ne la rejoue pas. */
    fun traitee(touche: Touche, videoChargee: Boolean, ficheOuverte: Boolean = false): Boolean =
        geste(touche, videoChargee, navigable = false, lectureDemandee = false, ficheOuverte = ficheOuverte) != Geste.RIEN
}
