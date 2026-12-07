package be.sebo.besoplayer.util

/**
 * Glissement de la liste de la fiche sur la télé quand le curseur est en haut de la fiche (synopsis, « Plus
 * d'infos », Visionner, favori) : demande de Sébastien, 07/12/2026, « que le synopsis reste visible lorsque
 * j'arrive sur la fiche et disparaisse lorsque je descends ». Sans cette règle, la télé place l'élément choisi
 * au tiers de la liste, et le synopsis partait dès l'arrivée.
 * Tout en pixels. Appelé à chaque image du glissement : aucun état, seulement la position actuelle.
 */
object GlissementFiche {
    /**
     * Distance à faire glisser (positive = vers le bas de la liste) pour voir l'élément en entier en restant
     * au plus près du haut de la liste. Un élément plus grand que la liste est aligné par son haut.
     * @param offset haut de l'élément, mesuré depuis le haut visible de la liste
     * @param size hauteur de l'élément
     * @param containerSize hauteur visible de la liste
     * @param glisse combien la liste a déjà glissé depuis son tout premier élément
     */
    fun auPlusPresDuHaut(offset: Float, size: Float, containerSize: Float, glisse: Float): Float {
        val debut = (offset + glisse).coerceAtLeast(0f)
        val cible = (debut + size - containerSize).coerceIn(0f, debut)
        return cible - glisse
    }
}
