package be.sebo.besoplayer.util

/**
 * Télé : quand la touche Retour referme la recherche d'une liste (Chaînes, Films, Séries, Radio).
 *
 * Sébastien, 08/12/2026 08:43 : « Accueil -> séries tendances de la semaine -> MobLand -> recherche dans séries ->
 * clic sur un dossier proposé -> affiche -> retour -> dossier série sans recherche (j'aimerais retourner sur le
 * résultat de la recherche) ».
 *
 * Cause : la liste reste dessinée sous la fiche (et sous la recherche globale), et sa règle de Retour, déclarée après
 * celle de l'écran principal, passait avant elle : le Retour refermait et vidait la recherche cachée au lieu de fermer
 * la fiche. Maintenant, une fiche ou la recherche globale ouverte par-dessus garde le Retour : elle se ferme d'abord,
 * et la liste revient avec ses résultats. Un Retour de plus, recherche à l'écran, la referme comme avant.
 *
 * Le téléphone n'a pas cette règle (vérifié le 08/12 dans l'émulateur : la recherche revient après la fiche).
 * Fonction pure, testée dans RetourRechercheTest.
 */
object RetourRecherche {

    /**
     * Vrai si le Retour doit refermer la recherche de la liste.
     * @param rechercheOuverte la zone de recherche de la liste est ouverte
     * @param ficheOuverte la fiche d'un film ou d'une série est dessinée par-dessus la liste
     * @param rechercheGlobaleOuverte la recherche globale est dessinée par-dessus la liste
     */
    fun fermeLaRecherche(
        estTele: Boolean,
        rechercheOuverte: Boolean,
        ficheOuverte: Boolean,
        rechercheGlobaleOuverte: Boolean
    ): Boolean = estTele && rechercheOuverte && !ficheOuverte && !rechercheGlobaleOuverte
}
