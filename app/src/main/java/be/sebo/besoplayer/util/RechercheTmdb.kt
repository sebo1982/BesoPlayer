package be.sebo.besoplayer.util

/**
 * Prépare un titre pour une recherche chez TheMovieDB (23/11/2026).
 *
 * Mesuré ce jour-là avec la clé de BesoPlayer : « |FR| The Revenant » donne 0 résultat, « The Revenant » en donne 23 ;
 * « Flush (2025) » ne donne rien en recherche générale, mais la recherche des films « Flush » avec l'année 2025 trouve
 * le bon film. D'où : étiquettes de langue retirées, année sortie du texte pour être passée à part.
 *
 * Ne sert QU'À la recherche : TitresMedia.cleanTitle reste inchangé, car il fabrique les identifiants de progression.
 */
object RechercheTmdb {

    data class Requete(val texte: String, val annee: Int?)

    // « |FR| », « |IT| », « |MULTI| », « | 4K | » : étiquettes du fournisseur, n'importe où dans le titre
    private val REGEX_ETIQUETTE = Regex("\\|\\s*[A-Za-z0-9+]{1,8}\\s*\\|")
    // « FR| Titre » en tête : code de langue en capitales suivi d'une barre seulement
    // (un deux-points couperait « Dune: Part Two » ou « Alien: Romulus »)
    private val REGEX_ETIQUETTE_DEBUT = Regex("^\\s*[A-Z]{2,3}\\s*\\|\\s*")
    private val REGEX_ANNEE = Regex("\\(\\s*((?:19|20)\\d{2})\\s*\\)")
    private val REGEX_ESPACES = Regex("\\s+")

    fun requete(titre: String?): Requete {
        if (titre.isNullOrBlank()) return Requete("", null)
        var t = REGEX_ETIQUETTE.replace(titre, " ")
        t = REGEX_ETIQUETTE_DEBUT.replace(t, "")
        val m = REGEX_ANNEE.find(t)
        val annee = m?.groupValues?.get(1)?.toIntOrNull()
        if (m != null) t = t.removeRange(m.range)
        t = REGEX_ESPACES.replace(t, " ").trim().trim('-', ':', '|', ',', ' ')
        return Requete(t, annee)
    }
}
