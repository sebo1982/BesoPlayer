package be.sebo.besoplayer.util

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Zoom au pincement sur la vidéo du téléphone (sebo1982, 15/12/2026 14:06 : « quand on est en mode mobile, lorsqu'on
 * regarde une vidéo, pourrait-on pincer l'écran pour zoomer ou dézoomer l'image ? » ; 14:21 : « oui vas-y » à la
 * proposition : zoom libre de 100 à 400 %, image déplacée avec les 2 mêmes doigts, un cran quand l'image remplit juste
 * l'écran, repère « Zoom 150 % » pendant le geste, retour à 100 % à chaque nouvelle chaîne ou vidéo, rien de changé
 * à 1 doigt). Rien sur la télé : son écran de lecture est MainPlayerScreenTv.
 *
 * L'image passe par une SurfaceView, qu'Android n'agrandit pas comme une photo (graphicsLayer, setScaleX) : c'est la
 * vue du lecteur elle-même qui est mesurée « échelle × écran » et placée en (decalageX, decalageY), son coin haut
 * gauche, valeurs négatives ou nulles. Même surface, même décodeur : la lecture reste aussi fluide qu'avant.
 *
 * « Écran » = la zone de la vidéo ; « image » = l'image à 100 %, centrée dans l'écran (le cadre de la vidéo de
 * PlayerView, limité à l'écran : en « Plein écran (Zoom) », il en déborde déjà). Les formats d'image du menu restent
 * la base : le zoom s'ajoute par-dessus. Tout ici est du calcul pur, éprouvé par ZoomVideoTest ; le geste lui-même
 * est dans ui/components/PincementVideo.
 */
object ZoomVideo {

    const val ECHELLE_MIN = 1f
    const val ECHELLE_MAX = 4f

    /** Le pincement commence au 2e doigt posé ; à 1 doigt, les gestes d'avant (chaîne, volume, luminosité, menu). */
    const val DOIGTS = 2

    /** Les crans (100 % et l'écran rempli) attirent l'échelle à 6 % près. */
    const val ZONE_CRAN = 0.06f

    /** Le repère « Zoom 150 % » reste 1 s après le geste. */
    const val REPERE_APRES_MS = 1_000L

    /** En dessous de cet écart, l'image est déjà au format de l'écran : un seul cran, 100 %. */
    private const val CRANS_CONFONDUS = 0.005f

    enum class Cran { CENT, ECRAN_REMPLI }

    /** Échelle et position de la vue du lecteur, en pixels de l'écran. */
    data class Etat(val echelle: Float = ECHELLE_MIN, val decalageX: Float = 0f, val decalageY: Float = 0f) {
        val zoome: Boolean get() = echelle > ECHELLE_MIN
    }

    val NEUTRE = Etat()

    /** L'écran et l'image à 100 %, en pixels. */
    data class Cadre(val largeurEcran: Float, val hauteurEcran: Float, val largeurImage: Float, val hauteurImage: Float)

    /** Sous-titres ramenés à leur place de 100 % : échelle et translation de leur vue, pivot au coin haut gauche. */
    data class SousTitres(val echelle: Float, val translationX: Float, val translationY: Float)

    /**
     * Le cadre lu au début d'un geste. Le cadre de la vidéo mesure « échelle × sa taille à 100 % » : il est ramené à
     * 100 %, puis limité à l'écran. Taille inconnue (vidéo pas encore affichée) = l'écran entier. Écran vide = null.
     */
    fun cadre(largeurEcran: Float, hauteurEcran: Float, largeurCadreVideo: Float, hauteurCadreVideo: Float, echelle: Float): Cadre? {
        if (largeurEcran <= 0f || hauteurEcran <= 0f) return null
        val e = echelle.coerceAtLeast(ECHELLE_MIN)
        val largeur = if (largeurCadreVideo > 0f) min(largeurCadreVideo / e, largeurEcran) else largeurEcran
        val hauteur = if (hauteurCadreVideo > 0f) min(hauteurCadreVideo / e, hauteurEcran) else hauteurEcran
        return Cadre(largeurEcran, hauteurEcran, largeur, hauteur)
    }

    /** Échelle où l'image remplit juste l'écran (plus aucune bande noire), entre 100 et 400 %. */
    fun echelleEcranRempli(cadre: Cadre): Float {
        if (cadre.largeurImage <= 0f || cadre.hauteurImage <= 0f) return ECHELLE_MIN
        return max(cadre.largeurEcran / cadre.largeurImage, cadre.hauteurEcran / cadre.hauteurImage)
            .coerceIn(ECHELLE_MIN, ECHELLE_MAX)
    }

    /**
     * Échelle affichée pour l'échelle du geste : bornée à 100-400 %, attirée par le cran le plus proche (100 % ou
     * l'écran rempli). Quand les deux crans sont proches, la frontière passe à mi-chemin : on revient toujours à 100 %.
     */
    fun avecCrans(brute: Float, ecranRempli: Float): Float {
        val e = brute.coerceIn(ECHELLE_MIN, ECHELLE_MAX)
        val rempli = ecranRempli.coerceIn(ECHELLE_MIN, ECHELLE_MAX)
        val versCent = if (e <= ECHELLE_MIN * (1f + ZONE_CRAN)) ECHELLE_MIN else e
        if (rempli - ECHELLE_MIN <= CRANS_CONFONDUS) return versCent
        return if (e < (ECHELLE_MIN + rempli) / 2f) versCent
        else if (abs(e / rempli - 1f) <= ZONE_CRAN) rempli
        else e
    }

    /** Le cran où l'on est (pour le petit retour tactile quand on y entre), sinon null. */
    fun cran(echelle: Float, ecranRempli: Float): Cran? = when {
        echelle <= ECHELLE_MIN -> Cran.CENT
        ecranRempli - ECHELLE_MIN > CRANS_CONFONDUS &&
            abs(echelle - ecranRempli.coerceIn(ECHELLE_MIN, ECHELLE_MAX)) < 0.0001f -> Cran.ECRAN_REMPLI
        else -> null
    }

    /**
     * Un pas du pincement : l'échelle devient [echelle] ; le point de l'image qui était sous le centre des doigts au
     * pas précédent ([avantX], [avantY]) passe sous leur nouveau centre ([apresX], [apresY]). L'image grossit donc
     * autour des doigts et suit leur déplacement. Puis la position est bornée (borner).
     */
    fun pincer(etat: Etat, echelle: Float, avantX: Float, avantY: Float, apresX: Float, apresY: Float, cadre: Cadre): Etat {
        val rapport = echelle / etat.echelle.coerceAtLeast(ECHELLE_MIN)
        return borner(
            Etat(echelle, apresX - (avantX - etat.decalageX) * rapport, apresY - (avantY - etat.decalageY) * rapport),
            cadre
        )
    }

    /**
     * Position permise, axe par axe : une image plus petite que l'écran reste centrée ; une image plus grande le
     * couvre toujours (jamais une bande noire d'un côté pendant que l'autre bord sort de l'écran). La vue du lecteur
     * couvre donc toujours l'écran.
     */
    fun borner(etat: Etat, cadre: Cadre): Etat {
        val e = etat.echelle.coerceIn(ECHELLE_MIN, ECHELLE_MAX)
        return Etat(
            e,
            bornerAxe(etat.decalageX, e, cadre.largeurEcran, cadre.largeurImage),
            bornerAxe(etat.decalageY, e, cadre.hauteurEcran, cadre.hauteurImage)
        )
    }

    private fun bornerAxe(decalage: Float, echelle: Float, ecran: Float, image: Float): Float {
        val img = if (image > 0f) min(image, ecran) else ecran
        val bande = (ecran - img) / 2f
        if (echelle * img <= ecran) return ecran * (1f - echelle) / 2f
        return decalage.coerceIn(ecran - echelle * (bande + img), -echelle * bande)
    }

    /** Même échelle, image recentrée : après un changement de taille de l'écran (rotation), toujours permis. */
    fun recentrer(etat: Etat, largeurEcran: Float, hauteurEcran: Float): Etat =
        Etat(etat.echelle, largeurEcran * (1f - etat.echelle) / 2f, hauteurEcran * (1f - etat.echelle) / 2f)

    /** Taille de la vue du lecteur sur un axe, en pixels entiers. */
    fun taille(etat: Etat, ecran: Int): Int = (ecran * etat.echelle).roundToInt()

    /**
     * Les sous-titres sont dans le cadre de la vidéo (exo_content_frame de Media3) : agrandis avec elle, ils
     * sortiraient de l'écran par le bas. Ils sont ramenés à leur place et à leur taille de 100 %.
     * [origineX], [origineY] : coin de leur vue dans la vue du lecteur agrandie (« échelle × » son coin à 100 %).
     */
    fun sousTitres(etat: Etat, origineX: Float, origineY: Float): SousTitres {
        val e = etat.echelle.coerceAtLeast(ECHELLE_MIN)
        return SousTitres(1f / e, origineX / e - etat.decalageX - origineX, origineY / e - etat.decalageY - origineY)
    }

    fun pourcent(echelle: Float): Int = (echelle * 100f).roundToInt()

    /** « Zoom 150 % » ; « Zoom 122 % · écran rempli » sur le cran. Espace insécable avant « % ». */
    fun repere(echelle: Float, ecranRempli: Float): String {
        val texte = "Zoom ${pourcent(echelle)} %"
        return if (cran(echelle, ecranRempli) == Cran.ECRAN_REMPLI) "$texte · écran rempli" else texte
    }
}
