package be.sebo.besoplayer.util

import be.sebo.besoplayer.data.model.TmdbItem
import java.text.Normalizer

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
    // « (FR) », « [VF] », « (VOSTFR) », « (MULTI) » : langue ou version entre parenthèses ou crochets (05/12/2026).
    // Mesuré ce jour-là : « La casa de papel (FR) » donne 0 série chez TheMovieDB, « La casa de papel » la bonne.
    // Liste fermée : « Hit (1) » ou « Halloween (H20) » gardent leurs parenthèses.
    private val REGEX_LANGUE_ENTRE = Regex(
        "(?i)[(\\[]\\s*(FR|FRA|FRE|FRENCH|TRUEFRENCH|VF|VFF|VFQ|VFI|VO|VOST|VOSTFR|SUBFRENCH|MULTI|EN|ENG|NL|DE|IT|ES|PT|BE|QC)\\s*[)\\]]"
    )
    private val REGEX_ANNEE = Regex("\\(\\s*((?:19|20)\\d{2})\\s*\\)")
    private val REGEX_ESPACES = Regex("\\s+")

    fun requete(titre: String?): Requete {
        if (titre.isNullOrBlank()) return Requete("", null)
        var t = REGEX_ETIQUETTE.replace(titre, " ")
        t = REGEX_ETIQUETTE_DEBUT.replace(t, "")
        t = REGEX_LANGUE_ENTRE.replace(t, " ")
        val m = REGEX_ANNEE.find(t)
        val annee = m?.groupValues?.get(1)?.toIntOrNull()
        if (m != null) t = t.removeRange(m.range)
        t = REGEX_ESPACES.replace(t, " ").trim().trim('-', ':', '|', ',', ' ')
        return Requete(t, annee)
    }

    // Article en tête, ignoré pour comparer deux noms : TitresMedia.cleanTitle retire tout mot de 2 ou 3 lettres en tête
    // (« La casa de papel » y devient « casa de papel »), et les fournisseurs écrivent parfois le titre sans article.
    private val ARTICLES = setOf(
        "the", "a", "an", "le", "la", "les", "l", "un", "une", "des", "el", "los", "las", "il", "lo", "gli",
        "der", "die", "das", "de", "het", "een"
    )
    private val REGEX_ACCENTS = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val REGEX_SEPARATEURS = Regex("[^a-z0-9]+")

    /** Nom réduit pour comparer : minuscules, sans accents ni ponctuation, sans article en tête. */
    fun normaliser(nom: String?): String {
        if (nom.isNullOrBlank()) return ""
        val simple = REGEX_ACCENTS.replace(Normalizer.normalize(nom, Normalizer.Form.NFD), "").lowercase()
        val mots = simple.split(REGEX_SEPARATEURS).filter { it.isNotEmpty() }
        return (if (mots.size > 1 && mots.first() in ARTICLES) mots.drop(1) else mots).joinToString(" ")
    }

    private fun anneeDe(item: TmdbItem, serie: Boolean): Int? =
        (if (serie) item.firstAirDate else item.releaseDate)?.take(4)?.toIntOrNull()

    /**
     * Numéro TheMovieDB du résultat dont un nom (affiché ou original) est EXACTEMENT [texte], à l'article, aux accents
     * et à la ponctuation près ; avec [annee], seulement à un an près. Null si aucun ne correspond : jamais un titre
     * approchant, un « vu » envoyé à Trakt sur la mauvaise œuvre serait pire que rien (05/12/2026).
     */
    fun choisir(resultats: List<TmdbItem>, texte: String, annee: Int?, serie: Boolean): Int? {
        val cible = normaliser(texte)
        if (cible.isEmpty()) return null
        val egaux = resultats.filter { r ->
            r.id > 0 && listOf(r.title, r.name, r.originalTitle, r.originalName).any { normaliser(it) == cible }
        }
        if (annee == null) return egaux.firstOrNull()?.id
        return egaux.firstOrNull { r -> anneeDe(r, serie)?.let { kotlin.math.abs(it - annee) <= 1 } == true }?.id
    }
}
