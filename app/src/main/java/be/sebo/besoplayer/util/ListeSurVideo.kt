package be.sebo.besoplayer.util

import be.sebo.besoplayer.viewmodel.Screen

/**
 * Listes du téléphone (Chaînes, Films, Séries, Radios, Favoris), puis l'Accueil et le Guide, ouverts par-dessus une vidéo qui joue
 * (Sébastien, 05/12/2026 : « si je clique sur un menu (chaîne par exemple), pendant qu'une vidéo est lue, le menu
 * des chaînes est opaque (noir) et ne disparaît pas au bout de 10 sec », puis « peux tu le rendre aussi discret »).
 *
 * - Discrète : la colonne de la liste laisse voir la vidéo (noir 75 % à gauche, 55 % à droite, au lieu de 95 %),
 *   avec un fondu sur son bord droit, et l'écran autour n'est plus assombri (voile 0 au lieu de 30 %).
 * - Effacement : 10 s sans geste (le délai de la barre, BarreLecture.DELAI_MASQUAGE_MS), la liste et le menu
 *   s'effacent et la vidéo revient en entier. Jamais pendant une saisie, une fenêtre ouverte (options, confirmation,
 *   contrôle parental…), une fiche ou la recherche générale, ni en pause.
 *
 * Seulement une VIDÉO sur le téléphone même : ni radio (on y parcourt ses radios sur un fond noir), ni envoi à un
 * Chromecast. La télé a ses propres règles, plus bas (menu de gauche et ses écrans, 05/12/2026 18:21).
 */
object ListeSurVideo {

    /** Fond de la colonne, discret : plus sombre à gauche, où commencent les noms, plus clair vers la vidéo. */
    const val ALPHA_GAUCHE = 0.75f
    const val ALPHA_DROITE = 0.55f

    /** Fond de la colonne, comme avant (télé, et téléphone sans vidéo derrière). */
    const val ALPHA_NORMAL = 0.95f

    /** Fondu sur le bord droit de la colonne discrète, vers la vidéo (en dp). */
    const val FONDU_DP = 24

    /**
     * Guide des programmes discret (Sébastien, 05/12/2026 16:06 : l'Accueil et le Guide aussi) : fond noir 80 % à
     * gauche, sous les noms des chaînes, 65 % vers la droite, au lieu du noir plein. Plus sombre que la liste : la grille
     * est pleine de petits textes (heures, émissions passées en gris).
     */
    const val GUIDE_GAUCHE = 0.80f
    const val GUIDE_DROITE = 0.65f

    /**
     * Cartes de l'Accueil (chaînes récentes, dossiers épinglés) par-dessus une vidéo : noir 55 % au lieu de blanc 10 %.
     * Vu sur le S25 le 05/12/2026 16:19 : sur une image claire et chargée, leurs lignes grises devenaient illisibles.
     */
    const val CARTE_ACCUEIL = 0.55f

    private val ECRANS_DE_LISTE = setOf(Screen.CHANNELS, Screen.MOVIES, Screen.SERIES, Screen.RADIO, Screen.FAVORITES)

    /** Écrans discrets par-dessus une vidéo : les listes, puis l'Accueil et le Guide (05/12/2026 16:06). */
    private val ECRANS_DISCRETS = ECRANS_DE_LISTE + setOf(Screen.HOME, Screen.EPG_GUIDE)

    /** Les écrans dessinés par la liste (ChannelListScreen). */
    fun ecranDeListe(ecran: Screen): Boolean = ecran in ECRANS_DE_LISTE

    /** Une vidéo joue sur le téléphone même : une chaîne ou un titre lancé, ni radio, ni envoyé à un Chromecast. */
    fun videoSurLeTelephone(chaineLancee: Boolean, radio: Boolean, chromecast: Boolean): Boolean =
        chaineLancee && !radio && !chromecast

    /** L'écran se fait discret (et s'efface après 10 s) : téléphone, liste, Accueil ou Guide, vidéo derrière. */
    fun discrete(estTele: Boolean, ecran: Screen, video: Boolean): Boolean =
        !estTele && video && ecran in ECRANS_DISCRETS

    /**
     * Voile posé sur tout l'écran derrière les menus : presque rien sans liste ; rien sous une liste ou un Guide discrets,
     * qui ont leur propre fond ; l'Accueil, qui n'a pas de fond à lui (ses textes sont posés sur la vidéo), garde ses 30 %.
     */
    fun voile(listeVisible: Boolean, discrete: Boolean, ecran: Screen): Float = when {
        !listeVisible -> 0.05f
        discrete && ecran != Screen.HOME -> 0f
        else -> 0.3f
    }

    /**
     * La liste discrète s'efface-t-elle maintenant ? Il faut qu'elle soit discrète, que la vidéo avance vraiment
     * (pas en pause), qu'aucune saisie ni aucune fenêtre ne soit ouverte, et 10 s sans geste.
     */
    fun aCacher(
        discrete: Boolean,
        videoQuiAvance: Boolean,
        saisie: Boolean,
        fenetreOuverte: Boolean,
        depuisDernierGesteMs: Long
    ): Boolean = discrete && videoQuiAvance && !saisie && !fenetreOuverte &&
        depuisDernierGesteMs >= BarreLecture.DELAI_MASQUAGE_MS

    // ── Télé : le menu de gauche et ses écrans par-dessus une vidéo ─────────────────────────────────────────────────
    // Sébastien, 05/12/2026 16:06 : « sur la tv, la barre de navigation peut subir la même chose aussi », puis à 18:21
    // « 2 » : le menu de gauche (Accueil, Chaînes, Films…) avec ses listes. Avant : chaîne en direct = écran scindé, menu
    // sur fond noir plein et vidéo en petit en haut à droite ; film ou épisode en pause = voile noir 80 % sur tout
    // l'écran, liste noire à 95 % par-dessus (presque opaque).
    // Maintenant (MainPlayerScreenTv) : la vidéo reste en plein écran derrière, le menu et l'écran ouvert laissent la
    // voir, et, sur une chaîne en direct qui joue, ils s'effacent après 10 s sans touche (la chaîne passe en plein
    // écran, Retour les rouvre). Film ou épisode en pause : même fond discret, jamais effacé (règle du téléphone).

    /** Menu de gauche (les icônes) : noir 85 % au bord de l'écran, 78 % contre la liste, qui continue à 78 %. */
    const val TELE_MENU_BORD = 0.85f
    const val TELE_MENU_LISTE = 0.78f

    /** Liste ou Accueil, chaîne en direct : 78 % sous les noms, 58 % au bord droit, puis un fondu vers la vidéo. */
    const val TELE_DIRECT_DROITE = 0.58f

    /** Part de la largeur (liste + barre de défilement) où commence le fondu vers la vidéo, chaîne en direct. */
    const val TELE_FONDU_DEBUT = 0.95f

    /**
     * Film ou épisode en pause, menus sur tout l'écran : 78 % à gauche, 70 % au bout de la liste, 65 % tout à droite,
     * sous l'aperçu (affiche, résumé). Pas plus clair : le résumé et ses lignes grises doivent rester lisibles sur
     * une image claire figée.
     */
    const val TELE_PAUSE_FIN_LISTE = 0.70f
    const val TELE_PAUSE_DROITE = 0.65f

    /** Position (part de la largeur) de la fin de la liste en plein écran : 16 + 380 + 16 dp sur environ 860 dp. */
    const val TELE_PAUSE_POSITION_LISTE = 0.48f

    /** Réglages, comptes, télécommande : des formulaires, fond presque plein, jamais effacés. */
    const val TELE_FORMULAIRE = 0.92f

    /** Qui pose le fond de l'écran ouvert, à droite du menu de gauche, quand une vidéo est derrière (télé). */
    enum class FondTele {
        /** L'écran principal pose un dégradé (listes, Accueil) ; la liste n'a plus de fond à elle. */
        DEGRADE,
        /** Le Guide pose le sien (EpgGuideScreen, surVideo), plus sombre : sa grille est pleine de petits textes. */
        GUIDE,
        /** Réglages, comptes : fond presque plein (TELE_FORMULAIRE). */
        FORMULAIRE
    }

    /** Une vidéo derrière les menus de la télé : une chaîne ou un titre chargé, pas une radio (rien à voir). */
    fun videoDerriereTele(chaineLancee: Boolean, radio: Boolean): Boolean = chaineLancee && !radio

    /** Les menus de la télé sont discrets sur cet écran : listes, Accueil, Guide, avec une vidéo derrière. */
    fun discreteTele(ecran: Screen, video: Boolean): Boolean = video && ecran in ECRANS_DISCRETS

    /** Le fond de l'écran ouvert à droite du menu de gauche, vidéo derrière. */
    fun fondTele(ecran: Screen): FondTele = when {
        ecran == Screen.EPG_GUIDE -> FondTele.GUIDE
        ecran in ECRANS_DISCRETS -> FondTele.DEGRADE
        else -> FondTele.FORMULAIRE
    }

    /**
     * Les menus de la télé peuvent-ils s'effacer d'eux-mêmes ? Seulement sur une chaîne en direct (écran scindé :
     * la vidéo joue derrière) et sur un écran discret. Un film ou un épisode n'a les menus que s'il est en pause : ils
     * restent. Le reste (vidéo qui avance, saisie, fenêtre, 10 s) est la règle commune, [aCacher].
     */
    fun effacableTele(ecranScinde: Boolean, ecran: Screen, video: Boolean): Boolean =
        ecranScinde && discreteTele(ecran, video)

    /**
     * Points du dégradé posé sous la liste ou l'Accueil de la télé, de gauche à droite : (position, opacité du noir).
     * Chaîne en direct (écran scindé, 400 dp) : il finit transparent, la vidéo continue sans coupure. En pause (plein
     * écran) : il reste sombre jusqu'au bout, sous l'aperçu.
     */
    fun degradeTele(ecranScinde: Boolean): List<Pair<Float, Float>> =
        if (ecranScinde) listOf(0f to TELE_MENU_LISTE, TELE_FONDU_DEBUT to TELE_DIRECT_DROITE, 1f to 0f)
        else listOf(0f to TELE_MENU_LISTE, TELE_PAUSE_POSITION_LISTE to TELE_PAUSE_FIN_LISTE, 1f to TELE_PAUSE_DROITE)
}
