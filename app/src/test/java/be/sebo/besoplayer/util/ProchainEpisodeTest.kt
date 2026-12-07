package be.sebo.besoplayer.util

import be.sebo.besoplayer.data.model.PlaybackProgress
import be.sebo.besoplayer.data.model.PlaylistItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProchainEpisodeTest {
    private fun ep(s: Int, e: Int) = PlaylistItem(title = "Serie S0${s}E0$e", seasonNumber = "$s", id = "ep_${s}_$e", url = "http://x/$s/$e")
    private fun pr(pos: Long, quand: Long, duree: Long = 100_000L) =
        PlaybackProgress(mediaId = "m", positionMs = pos, durationMs = duree, lastUpdated = quand)

    private val e11 = ep(1, 1)
    private val e12 = ep(1, 2)
    private val e13 = ep(1, 3)
    private val e21 = ep(2, 1)
    private val e22 = ep(2, 2)
    private val liste = listOf(e11, e12, e13, e21, e22)

    private fun choisir(vararg p: Pair<PlaylistItem, PlaybackProgress>): PlaylistItem? {
        val m = p.toMap()
        return ProchainEpisode.choisir(liste) { m[it] }
    }

    @Test fun rienDeCommenceDonneLePremier() = assertEquals(e11, choisir())

    @Test fun episodeEnCoursRepris() = assertEquals(e12, choisir(e11 to pr(95_000, 1), e12 to pr(30_000, 2)))

    @Test fun apresUnEpisodeVuANonanteOnPasseAuSuivant() = assertEquals(e13, choisir(e11 to pr(95_000, 1), e12 to pr(90_000, 2)))

    @Test fun leSuivantPasseALaSaisonSuivante() = assertEquals(e21, choisir(e13 to pr(99_000, 5)))

    @Test fun unAncienEpisodeEntameNeRetientPas() = assertEquals(e22, choisir(e11 to pr(40_000, 1), e21 to pr(97_000, 9)))

    @Test fun unEpisodeEntameRecemmentPasseAvant() = assertEquals(e12, choisir(e12 to pr(40_000, 9), e21 to pr(97_000, 1)))

    @Test fun serieFinieOnRepartDuDebut() = assertEquals(e11, choisir(e22 to pr(98_000, 3)))

    @Test fun moinsDeDixSecondesNeComptePasCommeCommence() = assertEquals(e12, choisir(e11 to pr(96_000, 1), e21 to pr(5_000, 9)))

    @Test fun dureeInconnueCompteCommeEnCours() = assertEquals(e12, choisir(e12 to pr(50_000, 2, duree = 0)))

    @Test fun egaliteDHeureLePlusLoinGagne() = assertEquals(e13, choisir(e11 to pr(96_000, 5), e12 to pr(96_000, 5)))

    @Test fun listeVide() = assertNull(ProchainEpisode.choisir(emptyList()) { null })

    @Test
    fun saisonsRemisesDansLOrdre() {
        val s1 = PlaylistItem(title = "Saison 1", seasonNumber = "1", id = "s_1", url = "folder://1")
        val s2 = PlaylistItem(title = "Saison 2", seasonNumber = "2", id = "s_2", url = "folder://2")
        val episodes = mapOf("Saison 2" to listOf(e21, e22), "Saison 1" to listOf(e11, e12))
        assertEquals(listOf(e11, e12, e21, e22), ProchainEpisode.dansLOrdre(listOf(s2, s1), episodes))
    }

    @Test
    fun saisonsStalkerAvecLeMemeNumeroDansLOrdre() {
        // Comptes Stalker avant le 07/12/2026 : chaque saison portait le numéro de la catégorie (ici 7)
        val saisons = listOf(10, 2, 1).map { PlaylistItem(title = "Season $it", seasonNumber = "7", id = "s_$it", url = "folder://$it") }
        val a = ep(1, 1); val b = ep(2, 1); val c = PlaylistItem(title = "Serie S10E01", seasonNumber = "10", id = "ep_10_1", url = "http://x/10/1")
        val episodes = mapOf("Season 10" to listOf(c), "Season 2" to listOf(b), "Season 1" to listOf(a))
        assertEquals(listOf(a, b, c), ProchainEpisode.dansLOrdre(saisons, episodes))
    }

    @Test
    fun libelles() {
        assertEquals("REPRENDRE S1:É2", ProchainEpisode.libelle(e12, pr(30_000, 1)))
        assertEquals("VISIONNER S2:É1", ProchainEpisode.libelle(e21, null))
        assertEquals("REVOIR S1:É1", ProchainEpisode.libelle(e11, pr(99_000, 1)))
        val sansNumero = PlaylistItem(title = "Pilote", id = "x", url = "u")
        assertEquals("VISIONNER LE PROCHAIN ÉPISODE", ProchainEpisode.libelle(sansNumero, null))
    }

    // Le cas vu sur la télé le 07/12/2026 (série Stalker « Les Emmerdeurs ») : l'épisode porte le numéro de sa
    // catégorie (110), la saison s'appelle « Season 1 ». Le bouton disait « VISIONNER S110:É1 ».
    private val epStalker = PlaylistItem(title = "Episode 1", seasonNumber = "110", id = "stalker_ep_1", url = "http://s/1")
    private val saisonStalker = PlaylistItem(title = "Season 1", seasonNumber = "1", id = "folder_series_9_110", url = "folder://110")

    @Test
    fun boutonStalkerAvecLeNumeroDeLaSaison() {
        val episodes = mapOf("Season 1" to listOf(epStalker))
        val saison = ProchainEpisode.saisonDe(epStalker, listOf(saisonStalker), episodes)
        assertEquals(saisonStalker, saison)
        assertEquals("VISIONNER S1:É1", ProchainEpisode.libelle(epStalker, null, saison))
        assertEquals("REPRENDRE S1:É1", ProchainEpisode.libelle(epStalker, pr(30_000, 1), saison))
        // L'épisode lui-même n'est pas touché : son numéro sert à la progression
        assertEquals("110", epStalker.seasonNumber)
    }

    @Test
    fun nomDeLaSaisonAvantSonNumero() {
        // Saison Stalker d'avant le 07/12/2026, avec le numéro de catégorie : le nom fait foi
        val saison = PlaylistItem(title = "Season 3", seasonNumber = "7", id = "s", url = "u")
        assertEquals("S3:É1", ProchainEpisode.repere(epStalker, saison))
        // Nom sans numéro : le numéro de la saison
        val sansNom = PlaylistItem(title = "Le commencement", seasonNumber = "2", id = "s2", url = "u2")
        assertEquals("S2:É1", ProchainEpisode.repere(epStalker, sansNom))
    }

    @Test
    fun xtreamInchangeAvecOuSansSaison() {
        val s2 = PlaylistItem(title = "Season 2", seasonNumber = "2", id = "s_2", url = "folder://2")
        val episodes = mapOf("Season 2" to listOf(e21, e22))
        assertEquals("VISIONNER S2:É1", ProchainEpisode.libelle(e21, null, ProchainEpisode.saisonDe(e21, listOf(s2), episodes)))
        assertEquals("VISIONNER S2:É1", ProchainEpisode.libelle(e21, null))
    }

    @Test
    fun saisonIntrouvableGardeLeNumeroDeLEpisode() {
        val s1 = PlaylistItem(title = "Saison 1", seasonNumber = "1", id = "s_1", url = "folder://1")
        assertNull(ProchainEpisode.saisonDe(e21, listOf(s1), mapOf("Saison 1" to listOf(e11))))
        assertEquals("VISIONNER S2:É1", ProchainEpisode.libelle(e21, null, null))
    }

    @Test
    fun saisonRetrouveeParLAdresse() {
        // Épisode venu d'ailleurs (téléphone, historique) avec un autre identifiant mais la même adresse
        val copie = e12.copy(id = "autre")
        val s1 = PlaylistItem(title = "Saison 1", seasonNumber = "1", id = "s_1", url = "folder://1")
        assertEquals(s1, ProchainEpisode.saisonDe(copie, listOf(s1), mapOf("Saison 1" to listOf(e11, e12))))
    }
}
