package be.sebo.besoplayer.util

/**
 * Réglage chiffré à la télécommande (07/12/2026, Sébastien : « je ne sais plus descendre lorsque je suis dans
 * menu > options > lecture > nombre d'épisodes à enchaîner… il reste bloqué sur la ligne pour modifier ce nombre »).
 *
 * Cause : le curseur glissant de Material 3 (Slider, version 1.4.0, slideOnKeyEvents) prend les QUATRE flèches :
 * haut augmente, bas diminue, gauche diminue, droite augmente. Sur la télé, on ne pouvait plus quitter la ligne,
 * et chaque appui sur bas changeait le nombre. Même piège pour la minuterie d'extinction des réglages.
 *
 * Règle pour la télé : gauche et droite changent la valeur, d'un pas, sans sortir des bornes ; elles restent prises
 * aux bornes (une flèche gauche tenue ne fait pas sauter le curseur dans le menu) ; haut et bas ne sont jamais pris :
 * le curseur passe à la ligne voisine, comme partout ailleurs.
 */
object ReglageNombre {

    enum class Fleche { GAUCHE, DROITE, HAUT, BAS }

    /**
     * Valeur après un appui sur [fleche], ou null quand la flèche n'est pas pour le réglage (le curseur se déplace).
     * Une valeur hors du pas (ex. 7 minutes avec un pas de 5) se recale sur le pas voisin dans le sens de la flèche.
     */
    fun apresFleche(fleche: Fleche, valeur: Int, min: Int, max: Int, pas: Int = 1): Int? {
        require(pas > 0) { "pas doit être positif" }
        require(min <= max) { "min doit être inférieur ou égal à max" }
        val v = valeur.coerceIn(min, max)
        return when (fleche) {
            Fleche.GAUCHE -> (Math.floorDiv(v - min - 1, pas) * pas + min).coerceIn(min, max)
            Fleche.DROITE -> ((Math.floorDiv(v - min, pas) + 1) * pas + min).coerceIn(min, max)
            Fleche.HAUT, Fleche.BAS -> null
        }
    }

    /** Peut-on encore diminuer (flèche gauche visible) ? */
    fun peutDiminuer(valeur: Int, min: Int): Boolean = valeur > min

    /** Peut-on encore augmenter (flèche droite visible) ? */
    fun peutAugmenter(valeur: Int, max: Int): Boolean = valeur < max
}
