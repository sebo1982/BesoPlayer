package be.sebo.besoplayer.util

import be.sebo.besoplayer.data.model.PlaylistItem
import be.sebo.besoplayer.data.trakt.TraktAvancementEpisode
import be.sebo.besoplayer.data.trakt.TraktAvancementSaison
import be.sebo.besoplayer.data.trakt.TraktAvancementSerie
import be.sebo.besoplayer.data.trakt.TraktEpisode
import be.sebo.besoplayer.data.trakt.TraktVuEnAttente
import be.sebo.besoplayer.data.trakt.TraktVuEpisode
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Les « vu » marqués à la main envoyés à l'historique Trakt (demande de Sébastien, 02/12/2026). */
class TraktVuTest {
    private val gson = Gson()
    private val date0 = "1970-01-01T00:00:00.000Z"

    private fun ep(s: Int, e: Int, serie: String = "Vigil", tmdb: String? = "91552", imdb: String? = null) = PlaylistItem(
        title = "Vigil S0${s}E0$e", url = "http://x/series/u/p/$s$e.mkv", id = "xtream_series_ep_3_$s$e",
        seriesTitle = serie, seasonNumber = "$s", tmdbId = tmdb, imdbId = imdb
    )
    private val film = PlaylistItem(
        title = "Inception (2010)", url = "http://x/movie/u/p/1.mkv", id = "xtream_vod_3_1", isMovie = true, tmdbId = "27205"
    )
    private fun serie(vararg eps: Pair<Int, Int>) = TraktVuEnAttente(
        TraktVu.SERIE, "Vigil", null, 91552, null, eps.map { TraktVuEpisode(it.first, it.second) }, date0, 0L
    )

    // --- Dates et numéros ---

    @Test fun dateAuFormatDeTrakt() {
        assertEquals(date0, TraktVu.dateTrakt(0))
        assertEquals("1970-01-02T01:02:03.004Z", TraktVu.dateTrakt(86_400_000L + 3_723_004L))
    }

    @Test fun numeroDEpisodeStrictSansLeUnParDefaut() {
        assertNull(TitresMedia.parseEpisodeNumberOuNull("Vigil"))
        assertEquals("1", TitresMedia.parseEpisodeNumber("Vigil")) // inchangé pour le tri et la progression
        assertEquals(TraktVuEpisode(1, 3), TraktVu.numeros(ep(1, 3)))
    }

    @Test fun saisonInconnueDevientLaSaisonUn() =
        assertEquals(TraktVuEpisode(1, 4), TraktVu.numeros(PlaylistItem(title = "Épisode 4", url = "u", id = "m3u_series_ep_x", seriesTitle = "Vigil")))

    @Test fun numerosTmdbEtImdbLisibles() {
        assertEquals(1396, TraktVu.numeroTmdb("1396.0"))
        assertNull(TraktVu.numeroTmdb("0"))
        assertNull(TraktVu.numeroTmdb(""))
        assertEquals("tt0903747", TraktVu.numeroImdb(" tt0903747 "))
        assertNull(TraktVu.numeroImdb("N/A"))
    }

    // --- Ce qu'un marquage envoie ---

    @Test fun unFilmDonneUnEnvoiFilm() {
        val r = TraktVu.envois(listOf(film), null, 0)
        assertEquals(0, r.sansNumero)
        val e = r.envois.single()
        assertEquals(TraktVu.FILM, e.type)
        assertTrue(e.titre.startsWith("Inception"))
        assertEquals(2010, e.annee)
        assertEquals(27205, e.tmdb)
        assertNull(e.episodes)
        assertEquals(date0, e.vuLe)
    }

    @Test fun lesEpisodesDUneSerieFontUnSeulEnvoiDansLOrdre() {
        val r = TraktVu.envois(listOf(ep(2, 1), ep(1, 2), ep(1, 1), ep(1, 2)), null, 0)
        val e = r.envois.single()
        assertEquals(TraktVu.SERIE, e.type)
        assertEquals(91552, e.tmdb)
        assertEquals(listOf(TraktVuEpisode(1, 1), TraktVuEpisode(1, 2), TraktVuEpisode(2, 1)), e.episodes)
    }

    @Test fun deuxSeriesDeuxEnvois() =
        assertEquals(2, TraktVu.envois(listOf(ep(1, 1), ep(1, 1, serie = "Dark", tmdb = "70523")), null, 0).envois.size)

    @Test fun unEpisodeSansNumeroEstLaisseDeCote() {
        val pilote = PlaylistItem(title = "Le pilote", url = "u", id = "enigma_series_ep_5_x", seriesTitle = "Vigil", seasonNumber = "1", tmdbId = "91552")
        val r = TraktVu.envois(listOf(pilote, ep(1, 2)), null, 0)
        assertEquals(1, r.sansNumero)
        assertEquals(listOf(TraktVuEpisode(1, 2)), r.envois.single().episodes)
    }

    @Test fun unTitreNiFilmNiEpisodeEstCompteSansEnvoi() {
        val chaine = PlaylistItem(title = "TF1 HD", url = "http://x/live/u/p/1.ts", id = "xtream_live_3_1")
        val r = TraktVu.envois(listOf(chaine, ep(1, 1)), null, 0)
        assertEquals(1, r.autres)
        assertEquals(0, r.sansNumero)
        assertEquals(1, r.envois.size)
    }

    @Test fun leResumeDuJournalDitTout() {
        val pilote = PlaylistItem(title = "Le pilote", url = "u", id = "enigma_series_ep_5_x", seriesTitle = "Vigil", seasonNumber = "1", tmdbId = "91552")
        val chaine = PlaylistItem(title = "TF1 HD", url = "http://x/live/u/p/1.ts", id = "xtream_live_3_1")
        val r = TraktVu.envois(listOf(film, ep(1, 1), ep(1, 2), pilote, chaine), null, 0)
        assertEquals(
            "Trakt : « vu » reçu : 1 film(s), 1 série(s) (2 épisode(s)), 1 sans numéro, 1 ni film ni épisode",
            TraktVu.resume(r)
        )
        assertEquals(
            "Trakt : « vu » reçu : 0 film(s), 0 série(s) (0 épisode(s)), 0 sans numéro, 0 ni film ni épisode",
            TraktVu.resume(TraktVu.envois(emptyList(), null, 0))
        )
    }

    @Test fun serieSansTmdbReconnueParSonNomEtSonAnnee() {
        val e = TraktVu.envois(listOf(ep(1, 1, serie = "Vigil (2021)", tmdb = null)), null, 0).envois.single()
        assertNull(e.tmdb)
        assertEquals(2021, e.annee)
        assertTrue(e.titre.startsWith("Vigil"))
    }

    @Test fun leNumeroImdbDUnEpisodeNEstPasPris() =
        assertNull(TraktVu.envois(listOf(ep(1, 1, imdb = "tt1234567")), null, 0).envois.single().imdb)

    @Test fun leNomGardeSonArticleEtPerdSaLangue() {
        // Cas réel du S25 le 05/12/2026 : « La casa de papel (FR) - S01E07 », sans numéro TheMovieDB
        val e = PlaylistItem(
            title = "La casa de papel (FR) - S01E07", url = "http://x/series/u/p/7.mkv", id = "xtream_series_ep_4_7",
            seriesTitle = "La casa de papel (FR)", seasonNumber = "1"
        )
        val envoi = TraktVu.envois(listOf(e), null, 0).envois.single()
        assertEquals("La casa de papel", envoi.titre)
        assertNull(envoi.annee)
        assertNull(envoi.tmdb)
        assertEquals(listOf(TraktVuEpisode(1, 7)), envoi.episodes)
        assertEquals("Inception" to 2010, TraktVu.nomPourTrakt("|FR| Inception (2010)"))
    }

    @Test fun leNomDeLaFichePasseAvantCeluiDeLEpisode() =
        assertEquals("Dark", TraktVu.envois(listOf(ep(1, 1, serie = "")), "Dark", 0).envois.single().titre)

    // --- Ce que Trakt a déjà ---

    @Test fun lesEpisodesDejaVusSurTraktNeRepartentPas() {
        val vus = TraktVu.dejaVus(TraktAvancementSerie(listOf(
            TraktAvancementSaison(1, listOf(TraktAvancementEpisode(1, true), TraktAvancementEpisode(2, false))),
            TraktAvancementSaison(2, null)
        )))
        assertEquals(setOf(TraktVuEpisode(1, 1)), vus)
        assertEquals(listOf(TraktVuEpisode(1, 2), TraktVuEpisode(2, 1)), TraktVu.aEnvoyer(serie(1 to 1, 1 to 2, 2 to 1), vus)?.episodes)
    }

    @Test fun rienARenvoyerQuandToutEstDejaVu() =
        assertNull(TraktVu.aEnvoyer(serie(1 to 1), setOf(TraktVuEpisode(1, 1))))

    // --- Le texte exact envoyé à Trakt (doc officielle, Sync > Add to History) ---

    @Test fun demandePourUneSerie() = assertEquals(
        """{"shows":[{"ids":{"trakt":4242},"seasons":[{"number":1,"episodes":[{"number":1,"watched_at":"$date0"},{"number":2,"watched_at":"$date0"}]},{"number":2,"episodes":[{"number":1,"watched_at":"$date0"}]}]}]}""",
        gson.toJson(TraktVu.demande(serie(2 to 1, 1 to 2, 1 to 1), 4242))
    )

    @Test fun demandePourUnFilm() = assertEquals(
        """{"movies":[{"ids":{"trakt":16662},"watched_at":"$date0"}]}""",
        gson.toJson(TraktVu.demande(TraktVu.envois(listOf(film), null, 0).envois.single(), 16662))
    )

    @Test fun lEpisodeDuSuiviDeLecturePartSansNumerosDeSerie() =
        assertEquals("""{"season":1,"number":2}""", gson.toJson(TraktEpisode(season = 1, number = 2)))

    // --- File d'attente ---

    @Test fun sensDesReponsesDeTrakt() {
        assertEquals(TraktVu.Issue.A_REESSAYER, TraktVu.issue(null))
        assertEquals(TraktVu.Issue.REUSSI, TraktVu.issue(201))
        listOf(401, 408, 429, 500, 503).forEach { assertEquals("$it", TraktVu.Issue.A_REESSAYER, TraktVu.issue(it)) }
        listOf(400, 404, 420, 422).forEach { assertEquals("$it", TraktVu.Issue.ABANDON, TraktVu.issue(it)) }
    }

    @Test fun unEnvoiEnAttenteGardeSaChance10Fois30Jours() {
        val e = serie(1 to 1)
        assertTrue(TraktVu.garder(e, TraktVu.GARDE_MS - 1))
        assertFalse(TraktVu.garder(e, TraktVu.GARDE_MS))
        assertFalse(TraktVu.garder(e.copy(essais = TraktVu.ESSAIS_MAX), 0))
    }

    @Test fun laFileEstBorneeEtGardeLesPlusRecents() {
        val file = (1..105).map { serie(1 to it) }
        val fusion = TraktVu.fusionner(file.take(100), file.drop(100))
        assertEquals(TraktVu.FILE_MAX, fusion.size)
        assertEquals(TraktVuEpisode(1, 105), fusion.last().episodes?.single())
        assertEquals(TraktVuEpisode(1, 6), fusion.first().episodes?.single())
    }

    @Test fun laFileSurvitALEcritureGson() {
        val type = object : TypeToken<List<TraktVuEnAttente>>() {}.type
        val file = listOf(serie(1 to 1, 2 to 3), TraktVu.envois(listOf(film), null, 0).envois.single().copy(essais = 2))
        assertEquals(file, gson.fromJson<List<TraktVuEnAttente>>(gson.toJson(file, type), type))
    }

    // --- Messages ---

    @Test fun messagesALEcran() {
        assertEquals("Trakt : 3 épisodes de « Vigil » ajoutés à l'historique ✅ (2 déjà présents)", TraktVu.messageAjout(serie(1 to 1), 3, 2, 0))
        assertEquals("Trakt : 1 épisode de « Vigil » ajouté à l'historique ✅ (1 inconnu de Trakt)", TraktVu.messageAjout(serie(1 to 1), 1, 0, 1))
        assertEquals("Trakt : 2 épisodes sans numéro lisible, non envoyés", TraktVu.messageSansNumero(2))
    }
}
