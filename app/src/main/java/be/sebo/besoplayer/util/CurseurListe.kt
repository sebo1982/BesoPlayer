package be.sebo.besoplayer.util

/**
 * Où va le curseur de la télé dans une liste de chaînes, de films ou de séries (ChannelListScreen), et quand.
 *
 * Sébastien, 06/12/2026 : « Lors d'un chargement de liste, il passe par un autre item avant de revenir sur le 1er…
 * il passe par le menu de gauche et revient sur l'item de la chaîne ». Filmé sur la Bravia le 06/12, heure de la
 * télé incrustée (memoire/outils/tv-film) :
 * - ouverture d'un dossier : « FAVORIS » (1re ligne de l'ANCIENNE liste), puis plus rien, puis « Chaînes » dans le
 *   menu de gauche, puis la 1re chaîne. Causes : la consigne « 1re ligne » partait dès l'appui sur OK, la liste
 *   environ 1 s plus tard (réseau), en 3 morceaux calculés à part et un peu décalés (lignes, dossiers, groupes) ;
 *   la consigne était appliquée à l'ancienne liste, puis la ligne qui avait le curseur disparaissait et le filet de
 *   l'écran (MainPlayerScreenTv.ramenerCurseur) passait exprès par le menu.
 * - lancement d'une chaîne : le menu et la liste étaient détruits et recréés (deux exemplaires dans le code, écran
 *   normal et écran scindé) ; la flèche de retour de l'en-tête, choisie par défaut, était ensuite retenue comme
 *   position du dossier (un OK remontait aux dossiers).
 * Ici, sans Compose : la consigne du ViewModel ([Consigne]), quand elle trouve sa liste ([pretePourConsigne]),
 * la ligne d'entrée ([cible]),
 * la flèche de retour retenue seulement après un geste ([flecheParGeste]) et le défilement évité quand la ligne
 * visée est déjà à l'écran ([entierementVisible]).
 */
object CurseurListe {

    /** Consigne posée à l'ouverture d'un dossier : la 1re ligne de la nouvelle liste. */
    const val PREMIERE_LIGNE = "first_item"

    /** Position retenue quand le curseur est sur la flèche de retour de l'en-tête. */
    const val FLECHE_RETOUR = "back_button"

    /**
     * Une consigne qui ne trouve pas sa liste au bout de ce délai est abandonnée (dossier vide, retour vers une
     * liste où le dossier n'est plus). La liste est déjà chargée quand la consigne part (PlayerViewModel) : il ne
     * reste que son calcul pour l'écran, quelques centièmes de seconde.
     */
    const val ATTENTE_MAX_MS = 2_000L

    /** Une flèche de la télécommande appuyée il y a moins que ça : c'est la personne qui a mené le curseur. */
    const val GESTE_RECENT_MS = 600L

    /** Consigne du ViewModel pour le curseur de la liste. */
    data class Consigne(
        /** [PREMIERE_LIGNE], ou l'identifiant d'une ligne. */
        val ligne: String,
        /** Ligne du dossier qu'on vient d'ouvrir : la nouvelle liste est là quand elle a quitté l'écran. */
        val dossierQuitte: String? = null,
        /** La consigne vise une liste qui n'est pas encore à l'écran (ouverture d'un dossier, retour au parent). */
        val attendListe: Boolean = false,
        /** Numéro unique : deux consignes identiques à la suite restent deux consignes. */
        val numero: Long = 0L
    )

    /**
     * La liste affichée est-elle celle que vise [consigne] ? [lignes] : identifiants des lignes affichées, dans
     * l'ordre de l'écran. Une liste vide ne l'est jamais. Consigne qui n'attend pas de liste : tout de suite.
     * - « 1re ligne » : la liste ne montre plus le dossier qu'on vient d'ouvrir (lignes et dossiers d'une liste
     *   arrivent à l'écran un peu décalés : tant que l'ancien dossier est là, c'est l'ancienne liste ou un mélange).
     * - une ligne précise (retour au dossier parent) : cette ligne est affichée.
     */
    fun pretePourConsigne(consigne: Consigne, lignes: List<String>): Boolean {
        if (lignes.isEmpty()) return false
        if (!consigne.attendListe) return true
        if (consigne.ligne != PREMIERE_LIGNE) return consigne.ligne in lignes
        return consigne.dossierQuitte == null || consigne.dossierQuitte !in lignes
    }

    /**
     * Ligne où entre le curseur : la consigne (« 1re ligne », ou une ligne précise si elle existe), sinon la ligne
     * retenue pour ce dossier, sinon la chaîne qui joue, sinon la 1re ligne. La flèche de retour n'est jamais une
     * ligne d'entrée : elle se rejoint d'un appui vers le haut.
     */
    fun cible(
        consigne: String?,
        retenue: String?,
        enCours: String?,
        premiere: String?,
        existe: (String) -> Boolean
    ): String? = when {
        consigne == PREMIERE_LIGNE -> premiere
        consigne != null && consigne != FLECHE_RETOUR && existe(consigne) -> consigne
        retenue != null && retenue != FLECHE_RETOUR && existe(retenue) -> retenue
        enCours != null && existe(enCours) -> enCours
        else -> premiere
    }

    /**
     * La flèche de retour vient de prendre le curseur : vrai si une flèche de la télécommande a été appuyée juste
     * avant ([derniereFleche], même horloge que [maintenant] ; 0 = jamais), donc si la personne y est allée elle-même.
     * Faux quand Compose l'a choisie seul (élément en haut à gauche de l'écran) : on ne la retient pas.
     */
    fun flecheParGeste(maintenant: Long, derniereFleche: Long): Boolean =
        derniereFleche > 0L && maintenant >= derniereFleche && maintenant - derniereFleche <= GESTE_RECENT_MS

    /**
     * La ligne [index] est-elle entièrement à l'écran ? [lignes] : (index, début, taille) des lignes dessinées, la
     * liste montrant de [debutVue] à [finVue]. Si oui, inutile de faire défiler la liste pour y poser le curseur
     * (avant, la liste remontait la ligne en haut de l'écran à chaque chaîne lancée).
     */
    fun entierementVisible(index: Int, lignes: List<Triple<Int, Int, Int>>, debutVue: Int, finVue: Int): Boolean {
        val l = lignes.firstOrNull { it.first == index } ?: return false
        return l.second >= debutVue && l.second + l.third <= finVue
    }

    // ── Retour d'un plein écran et titre de l'en-tête (Sébastien, 06/12/2026 22:47 : « j'appuie sur retour, il
    // repasse d'abord par le premier item avant de se rendre sur le nom de la chaîne »). Filmé sur M6 HD : le menu
    // revenait avec la liste recréée en haut (TF1 HD, 1re ligne) pendant 0,37 s, puis la liste sautait pour mettre
    // M6 HD tout en haut, puis glissait encore pour l'amener au tiers de l'écran, et le curseur arrivait 0,75 s après
    // le menu. La position de la liste est maintenant gardée pendant le plein écran (MainPlayerScreenTv), et un saut
    // vers une ligne la pose directement à sa place finale.

    /**
     * Sur une télé, Compose amène la ligne qui prend le curseur au tiers de la liste (foundation 1.12.1,
     * BringIntoViewSpec.android.kt, PivotBringIntoViewSpec : parentFraction 0,3, childFraction 0, sur tout appareil
     * FEATURE_LEANBACK). Un saut vers une ligne doit la poser là, sinon elle glisse encore sous les yeux.
     */
    const val PIVOT_TELE = 0.3f

    /**
     * Décalage à donner à LazyListState.scrollToItem pour que la ligne arrive au tiers d'une liste haute de
     * [tailleVue] pixels (négatif : la ligne descend sous le haut de la liste). 0 si la liste n'est pas encore mesurée.
     * Au début ou à la fin de la liste, Compose borne de lui-même.
     */
    fun decalagePivot(tailleVue: Int): Int =
        if (tailleVue <= 0) 0 else -Math.round(tailleVue * PIVOT_TELE)

    /**
     * Titre à montrer dans l'en-tête. Avant, le titre d'un dossier s'affichait environ 1 s avant ses lignes (il
     * changeait tout de suite, la liste passait par un calcul à part, en 3 morceaux) : l'en-tête annonçait
     * « FR | France HD » au-dessus de l'ancienne liste, avec son ancien nombre de lignes. Tant que la consigne du
     * curseur attend sa liste (ouverture d'un dossier, retour au dossier parent), l'en-tête garde [titreMontre] ;
     * dès que la liste est là ([pretePourConsigne]), il passe à [titreDemande], en même temps qu'elle et que le curseur.
     * La consigne est abandonnée au bout de [ATTENTE_MAX_MS] : le titre ne reste jamais bloqué.
     */
    fun titreEnTete(titreDemande: String, titreMontre: String, consigne: Consigne?, lignes: List<String>): String =
        if (listeEnAttente(consigne, lignes)) titreMontre else titreDemande

    /**
     * La consigne attend une liste qui n'est pas encore à l'écran : l'en-tête (titre et nombre de lignes) garde ce
     * qu'il montrait, pour changer en même temps que la liste.
     */
    fun listeEnAttente(consigne: Consigne?, lignes: List<String>): Boolean =
        consigne != null && consigne.attendListe && !pretePourConsigne(consigne, lignes)
}
