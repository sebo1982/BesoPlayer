package be.sebo.besoplayer.util

import be.sebo.besoplayer.data.model.PlaylistItem
import be.sebo.besoplayer.data.model.TmdbCast
import be.sebo.besoplayer.data.model.TmdbCreateur
import be.sebo.besoplayer.data.model.TmdbCredits
import be.sebo.besoplayer.data.model.TmdbCreditsPersonne
import be.sebo.besoplayer.data.model.TmdbCrew
import be.sebo.besoplayer.data.model.TmdbItem
import be.sebo.besoplayer.data.model.TmdbPersonne
import be.sebo.besoplayer.data.model.TmdbPersonnesReponse
import be.sebo.besoplayer.data.model.TmdbRole
import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Recherche par acteur (10/12/2026) : personnes, visages, filmographie et rapprochement avec l'index des comptes.
 * Les cas reprennent la mesure du 10/12 chez TheMovieDB (« Tom Hardy » : 5 personnes, talk-shows, projets sans date).
 */
class RechercheActeurTest {

    private fun personne(id: Int, nom: String, pop: Double, photo: String? = "/p$id.jpg", dep: String = "Acting", genre: Int = 2) =
        TmdbPersonne(id = id, name = nom, gender = genre, knownForDepartment = dep, popularity = pop, profilePath = photo,
            knownFor = listOf(TmdbRole(title = "Mad Max : Fury Road"), TmdbRole(name = "Peaky Blinders")))

    private val hardy = listOf(
        personne(2524, "Tom Hardy", 9.7),
        personne(9001, "Tom Hardie", 0.1, photo = null),
        personne(9002, "Tom Hardy", 0.0, photo = null),
        personne(9003, "Thomas Hardy", 0.6, photo = "/t.jpg", dep = "Writing")
    )

    // ── Personnes ──

    @Test
    fun `homonymes inconnus sans photo ecartes, les plus connus d'abord`() {
        val p = RechercheActeur.pourOnglet("tom hardy", hardy)
        assertEquals(listOf(2524), p.map { it.id })
        val hardyLarge = RechercheActeur.pourOnglet("hardy", hardy)
        assertEquals(listOf(2524, 9003), hardyLarge.map { it.id })
        assertEquals("Scénariste", hardyLarge[1].metier)
    }

    @Test
    fun `carte en tete seulement pour une personne connue que la recherche designe clairement`() {
        val p = RechercheActeur.pourOnglet("tom hardy", hardy)
        assertEquals(2524, RechercheActeur.enTete("tom hardy", p)?.id)
        // Dernier mot en cours de frappe
        assertEquals(2524, RechercheActeur.enTete("tom har", RechercheActeur.pourOnglet("tom har", hardy))?.id)
        assertEquals(2524, RechercheActeur.enTete("hardy", RechercheActeur.pourOnglet("hardy", hardy))?.id)
        // Un seul mot trop court ou incomplet : pas de carte à chaque frappe
        assertNull(RechercheActeur.enTete("tom", RechercheActeur.pourOnglet("tom", hardy)))
        assertNull(RechercheActeur.enTete("hard", RechercheActeur.pourOnglet("hard", hardy)))
        // Un titre ne désigne personne
        assertNull(RechercheActeur.enTete("inception", RechercheActeur.pourOnglet("inception", hardy)))
    }

    @Test
    fun `noms compares sans accents ni ponctuation`() {
        assertTrue(RechercheActeur.nomCorrespond("lea seydoux", "Léa Seydoux"))
        assertTrue(RechercheActeur.nomCorrespond("o'conn", "Jack O'Connell"))
        assertFalse(RechercheActeur.nomCorrespond("tomb", "Tom Hardy"))
        assertTrue(RechercheActeur.nomEntier("nolan", "christopher nolan"))
        assertTrue(RechercheActeur.nomEntier("tarantino", "quentin tarantino"))
        assertFalse(RechercheActeur.nomEntier("nola", "christopher nolan"))
        assertFalse(RechercheActeur.nomEntier("", "christopher nolan"))
    }

    @Test
    fun `sous-titre, metier au feminin et connu pour`() {
        val actrice = RechercheActeur.personne(personne(1, "Marion Cotillard", 5.0, genre = 1))!!
        assertEquals("Actrice", actrice.metier)
        assertEquals("Actrice · connue pour Mad Max : Fury Road, Peaky Blinders", RechercheActeur.sousTitre(actrice))
        assertEquals("Réalisateur", RechercheActeur.metier("Directing", 2))
        assertEquals("https://image.tmdb.org/t/p/w185/p1.jpg", actrice.photo)
        assertNull(RechercheActeur.photo(""))
        assertEquals("TH", RechercheActeur.initiales("Tom Hardy"))
    }

    // ── Visages de la fiche ──

    @Test
    fun `visages de TheMovieDB, realisateur et createurs d'abord, sans doublon`() {
        val credits = TmdbCredits(
            cast = listOf(
                TmdbCast(name = "Tom Hardy", id = 2524, character = "Max Rockatansky", profilePath = "/h.jpg"),
                TmdbCast(name = "Charlize Theron", id = 6885, character = "Furiosa", gender = 1),
                TmdbCast(name = "George Miller", id = 20629, character = "Caméo")
            ),
            crew = listOf(
                TmdbCrew(name = "George Miller", job = "Director", id = 20629),
                TmdbCrew(name = "John Seale", job = "Director of Photography", id = 1)
            )
        )
        val v = RechercheActeur.visagesTmdb(credits, listOf(TmdbCreateur(id = 77, name = "Créateur", gender = 1)))
        assertEquals(listOf(20629, 77, 2524, 6885), v.map { it.id })
        assertEquals("Réalisateur", v[0].role)
        assertEquals("Créatrice", v[1].role)
        assertEquals("Max Rockatansky", v[2].role)
        assertEquals("https://image.tmdb.org/t/p/w185/h.jpg", v[2].photo)
        assertEquals("Actrice", v[3].metier)
        assertEquals(2, RechercheActeur.visagesTmdb(credits, null, max = 2).size)
    }

    @Test
    fun `visages du texte du serveur, N-A ecarte`() {
        val v = RechercheActeur.visagesTexte("Tom Hardy, Charlize Theron ; N/A, tom hardy", "George Miller")
        assertEquals(listOf("George Miller", "Tom Hardy", "Charlize Theron"), v.map { it.nom })
        assertEquals("Réalisation", v[0].role)
        assertTrue(v.all { it.id == null && it.photo == null })
        assertTrue(RechercheActeur.visagesTexte("N/A", "N/A").isEmpty())
        assertNull(RechercheActeur.depuisVisage(v[0]))
    }

    // ── Filmographie ──

    private fun film(id: Int, titre: String, date: String?, role: String? = "Rôle", origine: String? = null, votes: Int = 10) =
        TmdbRole(id = id, mediaType = "movie", title = titre, originalTitle = origine, releaseDate = date, character = role, voteCount = votes, posterPath = "/a$id.jpg")

    private fun serie(id: Int, nom: String, date: String?, role: String? = "Rôle", genres: List<Int> = listOf(18)) =
        TmdbRole(id = id, mediaType = "tv", name = nom, firstAirDate = date, character = role, genreIds = genres)

    @Test
    fun `apparitions dans son propre role, talk-shows et projets sans date ecartes`() {
        val o = RechercheActeur.oeuvres(
            cast = listOf(
                film(76341, "Mad Max : Fury Road", "2015-05-13", origine = "Mad Max: Fury Road"),
                film(335983, "Venom", "2018-10-03"),
                film(1, "Documentaire", "2019-01-01", role = "Self"),
                film(2, "Archives", "2010-01-01", role = "Himself (archive footage)"),
                film(3, "Projet", null),
                film(4, "Projet vide", ""),
                serie(60574, "Peaky Blinders", "2013-09-12"),
                serie(5, "The Tonight Show", "2014-02-17", role = "Guest", genres = listOf(10767)),
                serie(6, "Le JT", "2014-02-17", role = "Invité", genres = listOf(10763))
            ),
            crew = listOf(
                film(7, "Court métrage", "2008-01-01", role = null).copy(job = "Director"),
                serie(8, "Taboo", "2017-01-07", role = null).copy(job = "Creator"),
                film(9, "Produit", "2020-01-01", role = null).copy(job = "Producer")
            )
        )
        assertEquals(listOf("Venom", "Taboo", "Mad Max : Fury Road", "Peaky Blinders", "Court métrage"), o.map { it.titre })
        assertEquals("Création", o[1].role)
        assertEquals("Réalisation", o[4].role)
        assertEquals("Mad Max: Fury Road", o[2].titreOriginal)
        assertEquals(2015, o[2].annee)
        assertTrue(o[3].serie)
        assertEquals("https://image.tmdb.org/t/p/w342/a335983.jpg", o[0].affiche)
    }

    @Test
    fun `une oeuvre jouee et realisee une seule fois, role du personnage garde`() {
        val o = RechercheActeur.oeuvres(
            cast = listOf(film(10, "Gran Torino", "2008-12-12", role = "Walt Kowalski")),
            crew = listOf(film(10, "Gran Torino", "2008-12-12", role = null).copy(job = "Director"))
        )
        assertEquals(1, o.size)
        assertEquals("Walt Kowalski", o[0].role)
        // Un même numéro en film et en série : deux œuvres différentes
        val deux = RechercheActeur.oeuvres(listOf(film(603, "Matrix", "1999-03-31"), serie(603, "Autre", "2001-01-01")), null)
        assertEquals(2, deux.size)
    }

    // ── Rapprochement avec l'index ──

    private val oeuvres = RechercheActeur.oeuvres(
        cast = listOf(
            film(76341, "Mad Max : Fury Road", "2015-05-13", origine = "Mad Max: Fury Road"),
            film(335983, "Venom", "2018-10-03"),
            film(11, "Legend", "2015-09-09"),
            serie(60574, "Peaky Blinders", "2013-09-12")
        ),
        crew = null
    )
    private val index = RechercheActeur.indexDesTitres(oeuvres)

    private fun titre(t: String, numero: String? = null, date: String? = null, nomSerie: String? = null) =
        PlaylistItem(title = t, url = "http://x/$t", tmdbId = numero, releaseDate = date, seriesTitle = nomSerie)

    @Test
    fun `titre de l'index rapproche malgre compte, etiquettes et ponctuation`() {
        assertEquals("mad max fury road", RechercheActeur.titreComparable("[Prime] |FR| Mad Max : Fury Road (2015)").texte)
        assertEquals(2015, RechercheActeur.titreComparable("[Prime] |FR| Mad Max : Fury Road (2015)").annee)
        assertEquals(76341, RechercheActeur.oeuvreDuTitre(titre("[Prime] |FR| Mad Max : Fury Road (2015)"), false, index)?.tmdbId)
        assertEquals(76341, RechercheActeur.oeuvreDuTitre(titre("FR| Mad Max: Fury Road"), false, index)?.tmdbId)
        assertEquals(60574, RechercheActeur.oeuvreDuTitre(titre("[Vod] Peaky Blinders (FR)"), true, index)?.tmdbId)
        // Nom de la série gardé à part (titre de liste différent)
        assertEquals(60574, RechercheActeur.oeuvreDuTitre(titre("S01 complète", nomSerie = "Peaky Blinders"), true, index)?.tmdbId)
    }

    @Test
    fun `suffixes de langue et de qualite des fournisseurs ignores`() {
        // Vus le 10/12/2026 dans l'émulateur (comptes tvspro, king et Prime)
        val mob = RechercheActeur.oeuvres(listOf(serie(247718, "MobLand", "2025-03-30")), null)
        val idx = RechercheActeur.indexDesTitres(mob)
        for (t in listOf("[tvspro] MobLand (2025)_fr", "[tvspro] MobLand (2025)-MULTI", "[tvspro] MobLand (2025)_vost",
                "[tvspro] MobLand (2025)_eng", "[king] MobLand (MULTI) FHD", "[Prime] |FR-4K| MobLand (2025)", "[Prime] |VOSTFR| MobLand (2025)")) {
            assertEquals(t, 247718, RechercheActeur.oeuvreDuTitre(titre(t), true, idx)?.tmdbId)
        }
        assertEquals("mobland", RechercheActeur.titreComparable("[king] MobLand (MULTI) FHD").texte)
        // Un titre fait d'un seul de ces mots reste tel quel ; un mot au milieu n'est pas touché
        assertEquals("fr", RechercheActeur.titreComparable("FR").texte)
        assertEquals("hd 4k la serie", RechercheActeur.titreComparable("HD 4K la série").texte)
        // Le titre de langue étrangère (|PT| Terra da Máfia - MobLand) n'est pas MobLand
        assertNull(RechercheActeur.oeuvreDuTitre(titre("[Prime] |PT| Terra da Máfia - MobLand (2025)"), true, idx))
    }

    @Test
    fun `oeuvre absente ouverte comme une tendance`() {
        val e = RechercheActeur.elementTmdb(oeuvres.first { it.tmdbId == 60574 })
        assertEquals("tmdb_show_60574", e.id)
        assertEquals("tmdb://60574", e.url)
        assertEquals("60574", e.tmdbId)
        assertTrue(TitresMedia.isSeriesItem(e))
        val f = RechercheActeur.elementTmdb(oeuvres.first { it.tmdbId == 335983 })
        assertEquals("tmdb_movie_335983", f.id)
        assertTrue(TitresMedia.isMovieItem(f))
    }

    @Test
    fun `annee, nature et numero verifies`() {
        // Autre film du même nom (« Legend » de 1985)
        assertNull(RechercheActeur.oeuvreDuTitre(titre("Legend (1985)"), false, index))
        assertNull(RechercheActeur.oeuvreDuTitre(titre("Legend", date = "1985-12-13"), false, index))
        assertEquals(11, RechercheActeur.oeuvreDuTitre(titre("Legend (2016)"), false, index)?.tmdbId)
        assertEquals(11, RechercheActeur.oeuvreDuTitre(titre("Legend"), false, index)?.tmdbId)
        // Un film ne répond pas à une série du même nom
        assertNull(RechercheActeur.oeuvreDuTitre(titre("Peaky Blinders"), false, index))
        // Un autre numéro TheMovieDB = une autre œuvre du même nom
        assertNull(RechercheActeur.oeuvreDuTitre(titre("Venom", numero = "580489"), false, index))
        assertEquals(335983, RechercheActeur.oeuvreDuTitre(titre("Venom", numero = "335983.0"), false, index)?.tmdbId)
        assertNull(RechercheActeur.oeuvreDuTitre(titre("Venom : Let There Be Carnage"), false, index))
    }

    @Test
    fun `questions plein texte sans ponctuation, mots seuls a part, paquets limites`() {
        val q = RechercheActeur.questionsFts(oeuvres, parQuestion = 2)
        assertTrue(q.contains("\"Venom\""))
        assertTrue(q.contains("\"Legend\""))
        assertTrue(q.contains("\"Mad Max Fury Road\" OR \"Peaky Blinders\""))
        assertTrue(q.none { it.contains(":") })
        // « Mad Max : Fury Road » et « Mad Max: Fury Road » donnent la même phrase : une seule fois
        assertEquals(1, q.count { it.contains("Mad Max Fury Road") })
        val beaucoup = RechercheActeur.oeuvres((1..30).map { film(it, "Film numero $it", "2000-01-01") }, null)
        assertTrue(RechercheActeur.questionsFts(beaucoup).all { it.split(" OR ").size <= RechercheActeur.PHRASES_PAR_QUESTION })
        assertEquals("L Arnaque", RechercheActeur.phraseFts("L'Arnaque"))
        assertEquals("Fast Furious 7", RechercheActeur.phraseFts("Fast & Furious 7"))
    }

    // ── La page ──

    @Test
    fun `page triee du plus recent au plus ancien, puis par compte, absentes en grise`() {
        val p = RechercheActeur.personne(personne(2524, "Tom Hardy", 9.7))!!
        val madMaxPrime = titre("[Prime] Mad Max").copy(id = "a", accountId = 2)
        val madMaxAutre = titre("Mad Max").copy(id = "b", accountId = 1)
        val venom = titre("Venom").copy(id = "c", accountId = 2)
        val peaky = titre("Peaky").copy(id = "d", accountId = 1)
        val trouves = listOf(
            oeuvres.first { it.tmdbId == 76341 } to madMaxPrime,
            oeuvres.first { it.tmdbId == 76341 } to madMaxAutre,
            oeuvres.first { it.tmdbId == 335983 } to venom,
            oeuvres.first { it.tmdbId == 335983 } to venom,
            oeuvres.first { it.tmdbId == 60574 } to peaky
        )
        val page = RechercheActeur.page(p, oeuvres, trouves, { if (it == 1L) "Stalker" else "Prime" }, { (it ?: 99L).toInt() })
        assertFalse(page.chargement)
        assertEquals(listOf("c", "b", "a"), page.films.map { it.item.id })
        assertEquals("Stalker", page.films[1].compte)
        assertEquals(listOf("d"), page.series.map { it.item.id })
        assertEquals(listOf("Legend"), page.absentes.map { it.titre })
        assertEquals(4, page.nbOeuvres)
        assertEquals("2 films et 1 série dans vos comptes", RechercheActeur.resume(page))
        assertEquals("Rien dans vos comptes pour l'instant", RechercheActeur.resume(RechercheActeur.page(p, oeuvres, emptyList(), { null }, { 0 })))
        assertEquals("Recherche dans vos comptes…", RechercheActeur.resume(RechercheActeur.Page(p)))
    }

    // ── Réponses de TheMovieDB lues par Gson (noms des champs) ──

    @Test
    fun `reponses de TheMovieDB lues avec leurs vrais noms de champs`() {
        val gson = Gson()
        val personnes = gson.fromJson(
            """{"results":[{"id":2524,"name":"Tom Hardy","gender":2,"known_for_department":"Acting","popularity":9.7,
               "profile_path":"/h.jpg","known_for":[{"media_type":"movie","title":"Mad Max : Fury Road","id":76341}]}]}""",
            TmdbPersonnesReponse::class.java
        )
        val p = RechercheActeur.personne(personnes.results!!.first())
        assertNotNull(p)
        assertEquals("Acteur · connu pour Mad Max : Fury Road", RechercheActeur.sousTitre(p!!))

        val credits = gson.fromJson(
            """{"cast":[{"id":60574,"media_type":"tv","name":"Peaky Blinders","original_name":"Peaky Blinders",
               "first_air_date":"2013-09-12","character":"Alfie Solomons","genre_ids":[80,18],"vote_count":10,"episode_count":15}],
               "crew":[{"id":8,"media_type":"tv","name":"Taboo","first_air_date":"2017-01-07","job":"Creator"}]}""",
            TmdbCreditsPersonne::class.java
        )
        val o = RechercheActeur.oeuvres(credits.cast, credits.crew)
        assertEquals(listOf("Taboo", "Peaky Blinders"), o.map { it.titre })
        assertEquals("Alfie Solomons", o[1].role)

        val fiche = gson.fromJson(
            """{"id":1399,"name":"Game of Thrones","created_by":[{"id":9813,"name":"David Benioff","profile_path":"/d.jpg"}],
               "credits":{"cast":[{"id":22970,"name":"Peter Dinklage","character":"Tyrion","profile_path":"/p.jpg"}]}}""",
            TmdbItem::class.java
        )
        val v = RechercheActeur.visagesTmdb(fiche.credits, fiche.createdBy)
        assertEquals(listOf("David Benioff", "Peter Dinklage"), v.map { it.nom })
        assertEquals("Tyrion", v[1].role)
    }
}
