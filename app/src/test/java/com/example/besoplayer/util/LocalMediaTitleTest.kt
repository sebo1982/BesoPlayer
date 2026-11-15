package com.example.besoplayer.util

import com.example.besoplayer.data.model.TmdbItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalMediaTitleTest {

    // --- Lecture du nom de fichier ---

    @Test
    fun filmAvecAnneeEtMentionsTechniques() {
        val p = LocalMediaTitle.parse("Eden.2025.Multi.Vf2.WEBRIP-Wawacity.irish.mp4")
        assertEquals("Eden", p.title)
        assertEquals(2025, p.year)
        assertFalse(p.isPersonalVideo)
        assertTrue(p.canSearchOnline)
        assertEquals("Eden (2025)", p.displayTitle())
    }

    @Test
    fun titreDejaNettoyeParLAppli() {
        // L'appli recopie le titre affiché dans l'historique : il doit se relire à l'identique
        assertEquals("Eden (2025)", LocalMediaTitle.parse("Eden (2025)").displayTitle())
        val ancien = LocalMediaTitle.parse("Eden 2025 Vf2 Wawacity irish mp4")
        assertEquals("Eden", ancien.title)
        assertEquals(2025, ancien.year)
    }

    @Test
    fun titreQuiContientUneAnnee() {
        val p = LocalMediaTitle.parse("Blade.Runner.2049.2017.MULTi.1080p.BluRay.x264.mkv")
        assertEquals("Blade Runner 2049", p.title)
        assertEquals(2017, p.year)
    }

    @Test
    fun titreQuiEstUneAnnee() {
        val p = LocalMediaTitle.parse("1917.2019.TRUEFRENCH.1080p.mkv")
        assertEquals("1917", p.title)
        assertEquals(2019, p.year)
    }

    @Test
    fun traitDUnionGardeParenthesesEtCrochetsRetires() {
        val p = LocalMediaTitle.parse("Le Comte de Monte-Cristo (2024) [1080p].mkv")
        assertEquals("Le Comte de Monte-Cristo", p.title)
        assertEquals(2024, p.year)
    }

    @Test
    fun motsCourantsGardesDansLeTitre() {
        val p = LocalMediaTitle.parse("The.French.Dispatch.2021.1080p.WEB.mkv")
        assertEquals("The French Dispatch", p.title)
        assertEquals(2021, p.year)
    }

    @Test
    fun nomDeSiteRetire() {
        val p = LocalMediaTitle.parse("www.exemple.com - Dune.Part.Two.2024.1080p.mkv")
        assertEquals("Dune Part Two", p.title)
        assertEquals(2024, p.year)
    }

    @Test
    fun episodeDeSerie() {
        val p = LocalMediaTitle.parse("The.Office.US.S02E05.1080p.WEB.h264.mkv")
        assertEquals("The Office US", p.title)
        assertEquals(2, p.season)
        assertEquals(5, p.episode)
        assertTrue(p.isEpisode)
        assertTrue(p.canSearchOnline)
        assertEquals("The Office US S02 E05", p.displayTitle())
        // Relu après avoir été recopié dans l'historique
        assertEquals("The Office US S02 E05", LocalMediaTitle.parse(p.displayTitle()).displayTitle())
    }

    @Test
    fun episodeAvecAnneeDeLaSerie() {
        val p = LocalMediaTitle.parse("Doctor.Who.2005.2x03.mkv")
        assertEquals("Doctor Who", p.title)
        assertEquals(2005, p.year)
        assertEquals(2, p.season)
        assertEquals(3, p.episode)
    }

    // --- Anonymat : ce qui ne part jamais vers TMDB ---

    @Test
    fun videosPersonnellesJamaisEnvoyees() {
        listOf(
            "VID_20240512_183000.mp4",
            "PXL_20231224_191502123.mp4",
            "20240512_183000.mp4",
            "Screen_Recording_20240101-101010_YouTube.mp4",
            "WhatsApp Video 2024-01-01 at 10.00.00.mp4",
            "video_2024-03-02_21-15-07.mp4"
        ).forEach { nom ->
            val p = LocalMediaTitle.parse(nom)
            assertTrue(nom, p.isPersonalVideo)
            assertFalse(nom, p.canSearchOnline)
        }
        // Relue après avoir été recopiée dans l'historique, elle reste personnelle
        assertFalse(LocalMediaTitle.parse(LocalMediaTitle.parse("VID_20240512_183000.mp4").displayTitle()).canSearchOnline)
    }

    @Test
    fun nomSansRepereDeFilmJamaisEnvoye() {
        val p = LocalMediaTitle.parse("Vidéo de mariage.mp4")
        assertEquals("Vidéo de mariage", p.title)
        assertFalse(p.canSearchOnline)
    }

    // --- Choix du bon résultat TMDB ---

    private fun film(id: Int, titre: String, date: String?, original: String? = null) =
        TmdbItem(id = id, title = titre, originalTitle = original, releaseDate = date, posterPath = "/affiche.jpg")

    @Test
    fun choisitLeBonFilmGraceALAnnee() {
        val p = LocalMediaTitle.parse("Eden.2025.Multi.Vf2.WEBRIP.mp4")
        val resultats = listOf(film(1, "Eden", "2014-11-19"), film(2, "Eden", "2024-09-07"))
        assertEquals(2, LocalMediaTitle.pickBest(p, resultats)?.id)
    }

    @Test
    fun refuseUnTitreSeulementRessemblant() {
        val p = LocalMediaTitle.parse("Eden.2025.Multi.Vf2.WEBRIP.mp4")
        val resultats = listOf(film(3, "Eden Lake", "2025-01-01"), film(4, "Garden of Eden", "2025-05-01"))
        assertNull(LocalMediaTitle.pickBest(p, resultats))
    }

    @Test
    fun accepteLeTitreOriginal() {
        val p = LocalMediaTitle.parse("The.Godfather.1972.1080p.mkv")
        val r = film(5, "Le Parrain", "1972-03-14", original = "The Godfather")
        assertEquals(5, LocalMediaTitle.pickBest(p, listOf(r))?.id)
    }

    @Test
    fun accentsEtTraitsDUnionIgnores() {
        val p = LocalMediaTitle.parse("Le.Comte.de.Monte.Cristo.2024.FRENCH.1080p.mkv")
        assertEquals("Le Comte de Monte Cristo", p.title)
        val r = film(6, "Le Comte de Monte-Cristo", "2024-06-28")
        assertEquals(6, LocalMediaTitle.pickBest(p, listOf(r))?.id)
    }

    @Test
    fun sansAnneeIlFautLeTitreExact() {
        val p = LocalMediaTitle.parse("Inception.MULTi.1080p.BluRay.mkv")
        assertEquals("Inception", p.title)
        assertNull(p.year)
        assertTrue(p.canSearchOnline)
        val resultats = listOf(film(8, "Inception: The Cobol Job", "2010-12-07"), film(7, "Inception", "2010-07-15"))
        assertEquals(7, LocalMediaTitle.pickBest(p, resultats)?.id)
    }
}
