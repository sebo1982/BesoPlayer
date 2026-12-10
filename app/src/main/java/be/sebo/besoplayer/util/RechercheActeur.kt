package be.sebo.besoplayer.util

import be.sebo.besoplayer.data.model.PlaylistItem
import be.sebo.besoplayer.data.model.TmdbCreateur
import be.sebo.besoplayer.data.model.TmdbCredits
import be.sebo.besoplayer.data.model.TmdbPersonne
import be.sebo.besoplayer.data.model.TmdbRole
import java.text.Normalizer
import kotlin.math.abs

/**
 * Recherche par acteur et par réalisateur (10/12/2026).
 *
 * Demande de Sébastien, 10/12/2026 09:26 : « si je voulais ajouter la recherche par acteur, comment pourrions nous la
 * mettre en place ? », puis à 12:40 « oui à tout » : visages sur la fiche, carte « Avec … » en tête de la recherche
 * générale et onglet « Acteurs », page de l'acteur avec ce que ses comptes proposent puis le reste de sa filmographie
 * en grisé, réalisateurs aussi, dictée au micro.
 *
 * Étage 1, sans changer la base : TheMovieDB donne la personne (search/person) et sa filmographie
 * (person/{id}/combined_credits) ; ses œuvres sont cherchées dans l'index de tous les comptes actifs, par leur numéro
 * TheMovieDB d'abord (Prime : 99 % de titres numérotés le 07/12), puis par leur titre français et d'origine pour les
 * comptes sans numéros, l'année vérifiée quand on la connaît.
 *
 * Mesuré le 10/12/2026 avec la clé de BesoPlayer : « Tom Hardy » = 5 personnes, la 1re populaire (9,7) et avec photo,
 * les homonymes sans photo ni popularité (0,0 à 0,1) ; sa filmographie = 63 films et 16 séries, plus 12 talk-shows où
 * il joue son propre rôle et 3 projets sans date, écartés ici. Les 2 demandes : 0,7 s.
 */
object RechercheActeur {

    private const val IMAGES = "https://image.tmdb.org/t/p/"

    /** Popularité minimale (TheMovieDB) pour la carte en tête de la recherche : écarte les homonymes inconnus. */
    const val POPULARITE_EN_TETE = 1.0

    /** En dessous, une personne sans photo n'est pas montrée (homonymes : 0,0 à 0,1 mesuré le 10/12). */
    const val POPULARITE_MIN = 0.3

    /** Visages au plus sur une fiche. */
    const val VISAGES_MAX = 16

    /** Personnes au plus dans l'onglet « Acteurs ». */
    const val PERSONNES_MAX = 20

    /** Œuvres absentes des comptes montrées en grisé, au plus. */
    const val ABSENTES_MAX = 60

    /** Titres de chaque rangée (films, séries) au plus. */
    const val DISPONIBLES_MAX = 120

    /**
     * Phrases de plusieurs mots par question à l'index plein texte. SQLite refuse un arbre de « OR » de plus de 12
     * niveaux sur les anciennes versions (Android 9 de la Bravia) : 8 reste en dessous même sans rééquilibrage.
     * Un titre d'un seul mot a sa propre question : un mot courant (« It », « Legend ») remplirait la limite de lignes
     * et cacherait les autres titres de la même question.
     */
    const val PHRASES_PAR_QUESTION = 8

    /** Une personne trouvée chez TheMovieDB. */
    data class Personne(
        val id: Int,
        val nom: String,
        val photo: String?,
        val metier: String,
        val popularite: Double,
        val connuPour: List<String>,
        val feminin: Boolean = false
    )

    /** Un visage de la fiche. [id] null = nom lu dans le texte du serveur, cherché chez TheMovieDB quand on l'ouvre. */
    data class Visage(val id: Int?, val nom: String, val role: String?, val photo: String?, val metier: String = "")

    /** Une œuvre de la filmographie : film ou série, numéro TheMovieDB, titre français et d'origine. */
    data class Oeuvre(
        val tmdbId: Int,
        val serie: Boolean,
        val titre: String,
        val titreOriginal: String?,
        val annee: Int,
        val date: String,
        val affiche: String?,
        val role: String?,
        val votes: Int
    )

    /** Un titre d'un compte qui correspond à une œuvre. */
    data class Disponible(val oeuvre: Oeuvre, val item: PlaylistItem, val compte: String?)

    /** La page de l'acteur. */
    data class Page(
        val personne: Personne,
        val chargement: Boolean = true,
        val films: List<Disponible> = emptyList(),
        val series: List<Disponible> = emptyList(),
        val absentes: List<Oeuvre> = emptyList(),
        val nbOeuvres: Int = 0,
        val erreur: String? = null
    )

    // ── Personnes ────────────────────────────────────────────────────────────────────────────────────────────────

    /** Adresse complète d'une image TheMovieDB, null sans chemin. */
    fun photo(chemin: String?, taille: String = "w185"): String? =
        chemin?.trim()?.takeIf { it.startsWith("/") }?.let { IMAGES + taille + it }

    /** Métier affiché d'après le département TheMovieDB et le genre (1 = femme). */
    fun metier(departement: String?, genre: Int?): String = when (departement) {
        "Acting" -> if (genre == 1) "Actrice" else "Acteur"
        "Directing" -> if (genre == 1) "Réalisatrice" else "Réalisateur"
        "Writing" -> "Scénariste"
        "Production" -> if (genre == 1) "Productrice" else "Producteur"
        "Creator" -> if (genre == 1) "Créatrice" else "Créateur"
        else -> ""
    }

    fun personne(p: TmdbPersonne): Personne? {
        val id = p.id ?: return null
        val nom = p.name?.trim().orEmpty()
        if (id <= 0 || nom.isEmpty()) return null
        val connuPour = p.knownFor.orEmpty()
            .mapNotNull { (it.title ?: it.name)?.trim()?.takeIf { t -> t.isNotEmpty() } }
            .distinct()
            .take(3)
        return Personne(
            id = id,
            nom = nom,
            photo = photo(p.profilePath),
            metier = metier(p.knownForDepartment, p.gender),
            popularite = p.popularity ?: 0.0,
            connuPour = connuPour,
            feminin = p.gender == 1
        )
    }

    /** La personne d'un visage de la fiche, si TheMovieDB l'a donnée (numéro connu). */
    fun depuisVisage(v: Visage): Personne? =
        v.id?.takeIf { it > 0 }?.let { Personne(it, v.nom, v.photo, v.metier, 0.0, emptyList(), v.metier.endsWith("rice")) }

    private val ACCENTS = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val SEPARATEURS = Regex("[^a-z0-9]+")

    /** Mots d'un texte : minuscules, sans accents ni ponctuation. */
    fun mots(texte: String?): List<String> {
        if (texte.isNullOrBlank()) return emptyList()
        val simple = ACCENTS.replace(Normalizer.normalize(texte, Normalizer.Form.NFD), "").lowercase()
        return simple.split(SEPARATEURS).filter { it.isNotEmpty() }
    }

    /** Chaque mot tapé commence un mot du nom (« hardy », « tom har », « nolan »). */
    fun nomCorrespond(requete: String, nom: String): Boolean {
        val tapes = mots(requete)
        if (tapes.isEmpty()) return false
        val duNom = mots(nom)
        return tapes.all { t -> duNom.any { it.startsWith(t) } }
    }

    /**
     * La recherche désigne-t-elle clairement cette personne ? Les mots tapés sont des mots entiers du nom, le dernier
     * seulement en cours de frappe ; un seul mot doit être entier et d'au moins 4 lettres (« nolan », « hardy »),
     * pour que « tom » ou « la » n'affichent pas une carte à chaque frappe.
     */
    fun nomEntier(requete: String, nom: String): Boolean {
        val tapes = mots(requete)
        if (tapes.isEmpty()) return false
        val duNom = mots(nom)
        val dernier = tapes.last()
        val debut = tapes.dropLast(1).all { it in duNom }
        val fin = if (tapes.size >= 2) duNom.any { it.startsWith(dernier) } else dernier.length >= 4 && dernier in duNom
        return debut && fin
    }

    /** Personnes de l'onglet « Acteurs » : nom qui répond, homonymes inconnus sans photo écartés, les plus connues d'abord. */
    fun pourOnglet(requete: String, brutes: List<TmdbPersonne>, max: Int = PERSONNES_MAX): List<Personne> =
        brutes.asSequence()
            .mapNotNull { personne(it) }
            .filter { nomCorrespond(requete, it.nom) }
            .filter { it.photo != null || it.popularite >= POPULARITE_MIN }
            .distinctBy { it.id }
            .sortedByDescending { it.popularite }
            .take(max)
            .toList()

    /** La carte « Avec … » en tête de la recherche : une personne connue, avec photo, que la recherche désigne clairement. */
    fun enTete(requete: String, personnes: List<Personne>): Personne? =
        personnes.firstOrNull { it.photo != null && it.popularite >= POPULARITE_EN_TETE && nomEntier(requete, it.nom) }

    /** « Acteur · connu pour Mad Max : Fury Road, Venom ». */
    fun sousTitre(p: Personne): String {
        val connu = p.connuPour.takeIf { it.isNotEmpty() }?.let { (if (p.feminin) "connue pour " else "connu pour ") + it.joinToString(", ") }
        return listOfNotNull(p.metier.takeIf { it.isNotBlank() }, connu).joinToString(" · ")
    }

    /** Initiales d'un nom, pour un visage sans photo. */
    fun initiales(nom: String): String =
        nom.split(' ', '-').filter { it.isNotBlank() }.take(2).joinToString("") { it.first().uppercaseChar().toString() }

    // ── Visages de la fiche ──────────────────────────────────────────────────────────────────────────────────────

    /** Visages donnés par TheMovieDB : réalisateurs, créateurs d'une série, puis acteurs dans l'ordre du générique. */
    fun visagesTmdb(credits: TmdbCredits?, createurs: List<TmdbCreateur>?, max: Int = VISAGES_MAX): List<Visage> {
        val res = ArrayList<Visage>()
        val vus = HashSet<Int>()
        fun ajouter(id: Int?, nom: String?, role: String?, chemin: String?, metier: String) {
            if (res.size >= max || id == null || id <= 0) return
            val n = nom?.trim().orEmpty()
            if (n.isEmpty() || !vus.add(id)) return
            res.add(Visage(id, n, role?.trim()?.takeIf { it.isNotEmpty() }, photo(chemin), metier))
        }
        credits?.crew.orEmpty().filter { it.job == "Director" }.forEach { c ->
            val m = metier("Directing", c.gender)
            ajouter(c.id, c.name, m, c.profilePath, m)
        }
        createurs.orEmpty().forEach { c ->
            val m = metier("Creator", c.gender)
            ajouter(c.id, c.name, m, c.profilePath, m)
        }
        credits?.cast.orEmpty().forEach { c ->
            ajouter(c.id, c.name, c.character, c.profilePath, metier(c.knownForDepartment ?: "Acting", c.gender))
        }
        return res
    }

    private val SEPARATEURS_NOMS = Regex("\\s*[,;|/]\\s*")

    /** Visages tirés du texte du serveur (« Casting », « Réalisateur »), sans photo : réalisateurs d'abord. */
    fun visagesTexte(cast: String?, director: String?, max: Int = VISAGES_MAX): List<Visage> {
        val res = ArrayList<Visage>()
        val vus = HashSet<String>()
        fun ajouter(texte: String?, role: String?) {
            texte.orEmpty().split(SEPARATEURS_NOMS).forEach { brut ->
                val nom = brut.trim().trim('.', '-', ' ')
                val m = mots(nom)
                // « N/A » et autres restes : au moins un mot de 2 lettres
                if (res.size < max && nom.length in 2..60 && m.any { it.length >= 2 } && vus.add(m.joinToString(" "))) {
                    res.add(Visage(null, nom, role, null))
                }
            }
        }
        ajouter(director, "Réalisation")
        ajouter(cast, null)
        return res
    }

    // ── Filmographie ─────────────────────────────────────────────────────────────────────────────────────────────

    // Actualités, téléréalité, talk-show : la personne y est invitée, ce n'est pas un rôle
    private val GENRES_SANS_ROLE = setOf(10763, 10764, 10767)
    private val SOI_MEME = Regex("(?i)^\\s*(self|himself|herself|themselves|lui-m[eê]me|elle-m[eê]me|eux-m[eê]mes)\\b")

    /** « Self », « Himself », « Lui-même » : la personne joue son propre rôle (émission, documentaire). */
    fun estSoiMeme(personnage: String?): Boolean = personnage != null && SOI_MEME.containsMatchIn(personnage)

    fun cle(o: Oeuvre): String = cle(o.serie, o.tmdbId)
    private fun cle(serie: Boolean, id: Int): String = (if (serie) "s" else "f") + id

    /**
     * Œuvres d'une filmographie TheMovieDB : rôles (sans les apparitions dans son propre rôle), réalisations et
     * créations de séries ; sans les projets sans date ; une œuvre une fois ; les plus récentes d'abord.
     */
    fun oeuvres(cast: List<TmdbRole>?, crew: List<TmdbRole>?): List<Oeuvre> {
        val res = LinkedHashMap<String, Oeuvre>()
        fun ajouter(r: TmdbRole, role: String?) {
            val id = r.id ?: return
            if (id <= 0) return
            val serie = when (r.mediaType) {
                "tv" -> true
                "movie" -> false
                else -> return
            }
            if (serie && r.genreIds.orEmpty().any { it in GENRES_SANS_ROLE }) return
            val date = (if (serie) r.firstAirDate else r.releaseDate)?.trim().orEmpty()
            val annee = date.take(4).toIntOrNull() ?: return
            val titre = (if (serie) r.name else r.title)?.trim().orEmpty()
            if (titre.isEmpty()) return
            val origine = (if (serie) r.originalName else r.originalTitle)?.trim()?.takeIf { it.isNotEmpty() && it != titre }
            val leRole = role?.trim()?.takeIf { it.isNotEmpty() }
            val c = cle(serie, id)
            val deja = res[c]
            if (deja != null) {
                if (deja.role == null && leRole != null) res[c] = deja.copy(role = leRole)
                return
            }
            res[c] = Oeuvre(id, serie, titre, origine, annee, date, photo(r.posterPath, "w342"), leRole, r.voteCount ?: 0)
        }
        cast.orEmpty().forEach { if (!estSoiMeme(it.character)) ajouter(it, it.character) }
        crew.orEmpty().forEach {
            when (it.job) {
                "Director" -> ajouter(it, "Réalisation")
                "Creator" -> ajouter(it, "Création")
            }
        }
        return res.values.sortedWith(compareByDescending<Oeuvre> { it.date }.thenByDescending { it.votes })
    }

    // ── Rapprochement avec l'index des comptes ───────────────────────────────────────────────────────────────────

    private val COMPTE_DEVANT = Regex("^\\s*\\[[^\\]]{1,40}]\\s*")
    // « |FR-4K| », « | 4K | » : toute étiquette entre barres (RechercheTmdb ne retire que lettres et chiffres)
    private val ETIQUETTE_LARGE = Regex("\\|[^|]{1,12}\\|")
    // Suffixes de langue et de qualité collés au titre par certains fournisseurs, vus le 10/12/2026 dans l'émulateur :
    // « [tvspro] MobLand (2025)_fr », « …-MULTI », « …_vost », « [king] MobLand (MULTI) FHD ». Retirés en fin de titre
    // seulement, et jamais s'il ne reste rien (« FR » seul reste « FR »).
    private val SUFFIXES = setOf(
        "fr", "vf", "vff", "vfq", "vfi", "vost", "vostfr", "vo", "multi", "eng", "truefrench", "french", "subfrench",
        "fhd", "uhd", "hd", "sd", "4k", "hdr", "1080p", "720p", "2160p", "x264", "x265", "h264", "h265", "hevc"
    )

    /** Titre de l'index prêt à comparer : sans « [compte] », étiquettes ni suffixes de langue et de qualité, réduit, année à part. */
    fun titreComparable(titre: String?): RechercheTmdb.Requete {
        val sansCompte = ETIQUETTE_LARGE.replace(COMPTE_DEVANT.replace(titre.orEmpty(), ""), " ")
        val r = RechercheTmdb.requete(sansCompte)
        val mots = RechercheTmdb.normaliser(r.texte).split(' ').filter { it.isNotEmpty() }.toMutableList()
        while (mots.size > 1 && mots.last() in SUFFIXES) mots.removeAt(mots.size - 1)
        return RechercheTmdb.Requete(mots.joinToString(" "), r.annee)
    }

    /** Nom interne d'une œuvre de TheMovieDB, le même que celui des tendances (TmdbItem.toPlaylistItem). */
    fun idTmdb(o: Oeuvre): String = (if (o.serie) "tmdb_show_" else "tmdb_movie_") + o.tmdbId

    /**
     * Une œuvre absente des comptes comme élément de fiche, exactement comme une tendance : sa fiche donne le résumé,
     * les visages et « Rechercher dans mon catalogue ».
     */
    fun elementTmdb(o: Oeuvre): PlaylistItem = PlaylistItem(
        id = idTmdb(o),
        title = o.titre,
        url = "tmdb://${o.tmdbId}",
        logo = o.affiche,
        tmdbId = o.tmdbId.toString(),
        releaseDate = o.date
    )

    /** Œuvres rangées par titre réduit (français et d'origine). */
    fun indexDesTitres(oeuvres: List<Oeuvre>): Map<String, List<Oeuvre>> {
        val m = HashMap<String, MutableList<Oeuvre>>()
        for (o in oeuvres) {
            for (t in listOfNotNull(o.titre, o.titreOriginal)) {
                val n = RechercheTmdb.normaliser(t)
                if (n.isEmpty()) continue
                val liste = m.getOrPut(n) { ArrayList() }
                if (o !in liste) liste.add(o)
            }
        }
        return m
    }

    /**
     * L'œuvre d'un titre de l'index, trouvé par son nom : même nom réduit (titre ou nom de la série), même nature
     * (film ou série), à un an près quand les deux années sont connues. Un titre qui porte un AUTRE numéro TheMovieDB
     * est une autre œuvre du même nom (un remake) : refusé.
     */
    fun oeuvreDuTitre(item: PlaylistItem, serie: Boolean, index: Map<String, List<Oeuvre>>): Oeuvre? {
        val numero = item.tmdbId?.trim()?.removeSuffix(".0")?.toIntOrNull()?.takeIf { it > 0 }
        val anneeListe = item.releaseDate?.trim()?.take(4)?.toIntOrNull()
        for (t in listOf(item.title, item.seriesTitle)) {
            val c = titreComparable(t)
            if (c.texte.isEmpty()) continue
            val candidates = index[c.texte].orEmpty().filter { it.serie == serie && (numero == null || numero == it.tmdbId) }
            val annee = c.annee ?: anneeListe
            candidates.firstOrNull { annee == null || abs(it.annee - annee) <= 1 }?.let { return it }
        }
        return null
    }

    private val NON_MOT = Regex("[^\\p{L}\\p{N}]+")

    /** Phrase plein texte d'un titre : lettres et chiffres seulement (les guillemets et la ponctuation casseraient la question). */
    fun phraseFts(titre: String): String = NON_MOT.replace(titre, " ").trim()

    /** Questions à l'index plein texte : un titre d'un mot seul, les autres par paquets de [parQuestion] reliés par OR. */
    fun questionsFts(oeuvres: List<Oeuvre>, parQuestion: Int = PHRASES_PAR_QUESTION): List<String> {
        val phrases = oeuvres.asSequence()
            .flatMap { sequenceOf(it.titre, it.titreOriginal) }
            .filterNotNull()
            .map { phraseFts(it) }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase() }
            .toList()
        val (unMot, plusieurs) = phrases.partition { !it.contains(' ') }
        return unMot.map { "\"$it\"" } + plusieurs.chunked(parQuestion).map { p -> p.joinToString(" OR ") { "\"$it\"" } }
    }

    // ── La page ──────────────────────────────────────────────────────────────────────────────────────────────────

    /**
     * La page d'une personne : ses films et ses séries présents dans les comptes (un titre par compte, les plus récents
     * d'abord, puis dans l'ordre des comptes), puis les œuvres absentes, en grisé.
     */
    fun page(
        personne: Personne,
        oeuvres: List<Oeuvre>,
        trouves: List<Pair<Oeuvre, PlaylistItem>>,
        nomCompte: (Long?) -> String?,
        rangCompte: (Long?) -> Int
    ): Page {
        val dispo = trouves.distinctBy { it.second.id }
            .map { (o, item) -> Disponible(o, item, nomCompte(item.accountId)) }
            .sortedWith(
                compareByDescending<Disponible> { it.oeuvre.date }
                    .thenBy { rangCompte(it.item.accountId) }
                    .thenBy { it.item.title }
            )
        val presentes = trouves.map { cle(it.first) }.toSet()
        return Page(
            personne = personne,
            chargement = false,
            films = dispo.filter { !it.oeuvre.serie }.take(DISPONIBLES_MAX),
            series = dispo.filter { it.oeuvre.serie }.take(DISPONIBLES_MAX),
            absentes = oeuvres.filter { cle(it) !in presentes }.take(ABSENTES_MAX),
            nbOeuvres = oeuvres.size
        )
    }

    private fun nombre(n: Int, un: String, plusieurs: String) = if (n <= 1) "$n $un" else "$n $plusieurs"

    /** « 12 films et 3 séries dans vos comptes » (œuvres, pas titres : un film présent sur 2 comptes compte une fois). */
    fun resume(page: Page): String {
        if (page.chargement) return "Recherche dans vos comptes…"
        page.erreur?.let { return it }
        val films = page.films.map { cle(it.oeuvre) }.distinct().size
        val series = page.series.map { cle(it.oeuvre) }.distinct().size
        return when {
            films == 0 && series == 0 -> "Rien dans vos comptes pour l'instant"
            series == 0 -> nombre(films, "film", "films") + " dans vos comptes"
            films == 0 -> nombre(series, "série", "séries") + " dans vos comptes"
            else -> nombre(films, "film", "films") + " et " + nombre(series, "série", "séries") + " dans vos comptes"
        }
    }
}
