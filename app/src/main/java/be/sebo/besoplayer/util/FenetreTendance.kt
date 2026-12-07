package be.sebo.besoplayer.util

import java.util.Locale

/**
 * Bulle des tendances de l'accueil de la télé.
 *  - 07/12/2026 13:31 (Sébastien, « oui » aux 3 choix proposés) : une fenêtre flottante avec le titre, l'année, la note,
 *    le résumé et « Sur Prime » si c'est le cas, seulement pour les films et séries tendances de la semaine ;
 *  - 07/12/2026 14:15 (Sébastien : « tu pourras enlever l'image et coller le résumé comme une bulle de BD ») : plus
 *    d'image ; la fenêtre devient une bulle de BD collée à l'affiche, sa pointe tournée vers elle. Elle reste au-dessus
 *    de la rangée, pour ne cacher ni la carte ni ses voisines, et s'étend vers le milieu de l'écran.
 * Elle s'ouvre après un vrai arrêt du curseur ([DELAI_MS]) et se ferme dès qu'il bouge : une bulle à chaque flèche
 * serait fatigante.
 */
object FenetreTendance {

    /** Arrêt du curseur sur une carte avant d'ouvrir la bulle. */
    const val DELAI_MS = 600L

    /**
     * Agrandissement de la carte sous le curseur (TvMediaPosterItem : scale 1,15 autour de son centre). Sa place notée
     * par la mise en page est celle d'avant l'agrandissement : la pointe doit toucher le bord VISIBLE de l'affiche.
     */
    const val ECHELLE_CARTE = 1.15f

    /** Marge intérieure de la carte autour de l'affiche (TvMediaPosterItem : padding 4 dp), en dp. */
    const val MARGE_CARTE_DP = 4f

    /** Proportion de l'affiche des cartes : largeur / hauteur (TvMediaPosterItem : aspectRatio 2:3). */
    const val PROPORTION_AFFICHE = 2f / 3f

    /** Bords d'un rectangle, en pixels. */
    data class Bords(val gauche: Int, val haut: Int, val droite: Int, val bas: Int)

    /**
     * Bords VISIBLES de l'affiche d'une carte, à partir de la place de la carte entière notée par la mise en page
     * ([gauche]-[droite], [haut]-[bas], avant l'agrandissement). L'affiche commence à [marge] des bords de la carte, a
     * la [proportion] largeur / hauteur, et le tout est agrandi de [echelle] autour du centre de la carte (titre compris).
     *
     * 07/12/2026 22:29 (« la pointe de la bulle ») : la bulle visait le haut de la carte entière ; la marge de 4 dp
     * agrandie (4,6 dp) plus l'écart de 2 dp laissaient la pointe 7 dp au-dessus de l'affiche, comme vu sur la photo de
     * 14:22 (« Trinity »).
     */
    fun afficheVisible(
        gauche: Float,
        haut: Float,
        droite: Float,
        bas: Float,
        marge: Float,
        proportion: Float = PROPORTION_AFFICHE,
        echelle: Float = ECHELLE_CARTE
    ): Bords {
        val cx = (gauche + droite) / 2f
        val cy = (haut + bas) / 2f
        val largeurAffiche = (droite - gauche - 2f * marge).coerceAtLeast(0f)
        val hauteurAffiche = if (proportion > 0f) largeurAffiche / proportion else 0f
        fun x(v: Float) = Math.round(cx + (v - cx) * echelle)
        fun y(v: Float) = Math.round(cy + (v - cy) * echelle)
        return Bords(
            gauche = x(gauche + marge),
            haut = y(haut + marge),
            droite = x(droite - marge),
            bas = y((haut + marge + hauteurAffiche).coerceAtMost(bas))
        )
    }

    /**
     * Coin haut gauche de la bulle (pointe comprise), en pixels dans la zone de l'accueil ; [pointeX] = abscisse du bout
     * de la pointe, depuis le bord gauche de la bulle ; [pointeEnBas] = pointe sous la bulle (bulle au-dessus de la
     * carte), sinon au-dessus (bulle sous la carte).
     */
    data class Place(val x: Int, val y: Int, val pointeX: Int, val pointeEnBas: Boolean)

    /**
     * Position de la bulle ([largeur] x [hauteur], pointe comprise) dans la zone de l'accueil ([largeurZone] x
     * [hauteurZone]), pour une carte visible de [carteGauche]-[carteDroite] et [carteHaut]-[carteBas].
     *  - Horizontalement : la bulle part du bord de la carte et s'étend vers le milieu de l'écran (carte à gauche du
     *    milieu = bulle qui part de son bord gauche vers la droite, et inversement), sans sortir de la zone ([marge]).
     *  - La pointe vise le milieu de la carte, sans entrer dans les coins arrondis ([bordPointe] de chaque bord).
     *  - Verticalement : au-dessus de la carte, la pointe à [ecart] de son bord ; sinon juste en dessous, pointe en
     *    haut ; sinon tout en haut de la zone, pointe en bas.
     */
    fun placer(
        largeurZone: Int,
        hauteurZone: Int,
        carteGauche: Int,
        carteDroite: Int,
        carteHaut: Int,
        carteBas: Int,
        largeur: Int,
        hauteur: Int,
        marge: Int,
        ecart: Int,
        bordPointe: Int
    ): Place {
        val milieuCarte = (carteGauche + carteDroite) / 2
        val xVoulu = if (milieuCarte < largeurZone / 2) carteGauche else carteDroite - largeur
        val xMax = largeurZone - largeur - marge
        val x = if (xMax < marge) maxOf(0, (largeurZone - largeur) / 2) else xVoulu.coerceIn(marge, xMax)
        val pointeX = if (largeur <= 2 * bordPointe) largeur / 2 else (milieuCarte - x).coerceIn(bordPointe, largeur - bordPointe)
        val dessus = carteHaut - ecart - hauteur
        val dessous = carteBas + ecart
        return when {
            dessus >= 0 -> Place(x, dessus, pointeX, pointeEnBas = true)
            dessous + hauteur <= hauteurZone -> Place(x, dessous, pointeX, pointeEnBas = false)
            else -> Place(x, 0, pointeX, pointeEnBas = true)
        }
    }

    /** « 2026 · ★ 7,8 » : l'année et la note, seulement ce qui est connu (note 0 = pas de note). */
    fun infos(date: String?, note: Double?): String {
        val annee = date?.trim()?.take(4)?.takeIf { it.length == 4 && it.all(Char::isDigit) }
        val etoiles = note?.takeIf { it > 0.0 }?.let { "★ " + String.format(Locale.FRANCE, "%.1f", it) }
        return listOfNotNull(annee, etoiles).joinToString(" · ")
    }

    /**
     * « Sur Prime », « Sur Prime et Test », « Sur Prime, Test +2 ». Vide quand aucun compte n'est trouvé : la plupart des
     * comptes ne notent pas les numéros TheMovieDB, donc on n'écrit jamais « absent ».
     */
    fun comptes(noms: List<String>): String {
        val n = noms.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        return when (n.size) {
            0 -> ""
            1 -> "Sur ${n[0]}"
            2 -> "Sur ${n[0]} et ${n[1]}"
            else -> "Sur ${n[0]}, ${n[1]} +${n.size - 2}"
        }
    }
}
