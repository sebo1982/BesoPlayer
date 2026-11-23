package be.sebo.besoplayer.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Fiches des comptes Enigma (23/11/2026) : formes réelles du serveur de Sébastien, identifiants remplacés.
 */
class FicheEnigmaTest {

    private val descriptionFilm = """
        YOUTUBE_TRAILER: EtES85Bj9BI
        GENRE: Western, Drame, Aventure
        PLOT: Dans une Amérique profondément sauvage, le trappeur Hugh Glass est sévèrement blessé.
        CAST: Leonardo DiCaprio, Tom Hardy, Domhnall Gleeson
        RATING: 7.5
        DIRECTOR: Steve Golin
        RELEASEDATE: 25 December 2015
        TMDB_ID: 281957
        DURATION_SECS: 9381
        DURATION: 02:36:21
        BITRATE: 2280
    """.trimIndent()

    @Test
    fun `numero TheMovieDB lu dans la description d'un film`() {
        assertEquals("281957", FicheEnigma.numeroTmdb(descriptionFilm))
    }

    @Test
    fun `numero TheMovieDB absent, vide ou nul`() {
        assertNull(FicheEnigma.numeroTmdb(null))
        assertNull(FicheEnigma.numeroTmdb(""))
        assertNull(FicheEnigma.numeroTmdb("PLOT: un film sans numéro"))
        assertNull(FicheEnigma.numeroTmdb("TMDB_ID: 0"))
        assertNull(FicheEnigma.numeroTmdb("TMDB_ID: "))
        assertNull(FicheEnigma.numeroTmdb("TMDB_ID:"))
    }

    @Test
    fun `description lue ligne par ligne, avec une suite de resume sans cle`() {
        val d = FicheEnigma.lireDescription("PLOT: Début du résumé\nsuite du résumé, avec : un deux-points\nRATING: 6.1")
        assertEquals("Début du résumé suite du résumé, avec : un deux-points", d["PLOT"])
        assertEquals("6.1", d["RATING"])
        val f = FicheEnigma.lireDescription(descriptionFilm)
        assertEquals("Western, Drame, Aventure", f["GENRE"])
        assertEquals("Steve Golin", f["DIRECTOR"])
        assertTrue(FicheEnigma.lireDescription(null).isEmpty())
    }

    @Test
    fun `numero de saison lu dans l'adresse du serveur, sinon dans le titre`() {
        val adresse = "http://serveur:80/enigma2.php?username=U&password=P&type=get_series_streams&series_id=1&season=2"
        assertEquals("2", FicheEnigma.numeroSaison("Season 2", adresse))
        assertEquals("2", FicheEnigma.numeroSaison("titre sans nombre", adresse))
        assertEquals("3", FicheEnigma.numeroSaison("Season 3", null))
        assertEquals("1", FicheEnigma.numeroSaison("Season 01", "http://serveur/enigma2.php?type=get_series_streams"))
        assertEquals("0", FicheEnigma.numeroSaison("Season 0", null))
        assertNull(FicheEnigma.numeroSaison("Spéciaux", null))
    }

    @Test
    fun `numero d'un episode lu dans son adresse de lecture`() {
        assertEquals("4397", FicheEnigma.numeroFlux("http://serveur:80/series/U/P/4397.mkv"))
        assertEquals("5729", FicheEnigma.numeroFlux("http://serveur:80/movie/U/P/5729.mkv?token=x"))
        assertNull(FicheEnigma.numeroFlux("http://serveur:80/series/U/P/episode.mkv"))
        assertNull(FicheEnigma.numeroFlux(null))
    }

    @Test
    fun `adresse des saisons et des episodes, sur le modele du serveur`() {
        val compte = "http://serveur:80/enigma2.php"
        assertEquals(
            "http://serveur:80/enigma2.php?username=seb&password=a%26b+c&type=get_seasons&series_id=12",
            FicheEnigma.adresse(compte, "seb", "a&b c", "get_seasons", "series_id" to "12")
        )
        assertEquals(
            "http://serveur:80/enigma2.php?username=seb&password=p&type=get_series_streams&series_id=12&season=3",
            FicheEnigma.adresse("$compte?ancien=1", "seb", "p", "get_series_streams", "series_id" to "12", "season" to "3")
        )
    }

    @Test
    fun `parametre d'une adresse, sans tenir compte de la casse`() {
        val a = "http://s/enigma2.php?username=U&Series_ID=7&season="
        assertEquals("7", FicheEnigma.parametre(a, "series_id"))
        assertNull(FicheEnigma.parametre(a, "season"))
        assertNull(FicheEnigma.parametre("http://s/enigma2.php", "season"))
    }

    @Test
    fun `titre de saison en francais`() {
        assertEquals("Saison 4", FicheEnigma.titreSaison("4"))
    }
}
