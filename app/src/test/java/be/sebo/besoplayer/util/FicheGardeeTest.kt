package be.sebo.besoplayer.util

import be.sebo.besoplayer.data.model.PlaylistItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class FicheGardeeTest {

    private fun saison(n: Int) = PlaylistItem(title = "Saison $n", url = "folder://$n", id = "saison_$n", seasonNumber = "$n")
    private fun episodes(saison: Int, nombre: Int) =
        (1..nombre).map { PlaylistItem(title = "Épisode $it", url = "http://serveur/s${saison}e$it.mkv", id = "ep_${saison}_$it") }

    private val ancien = FicheGardee.Contenu(
        saisons = listOf(saison(2), saison(1)),
        episodes = mapOf("Saison 1" to episodes(1, 8), "Saison 2" to episodes(2, 6)),
        enChargement = false
    )

    @Test
    fun sansAncienneFicheLaReponseEstGardeeTelleQuelle() {
        val recu = FicheGardee.Contenu(emptyList(), emptyMap(), enChargement = false)
        val f = FicheGardee.fusionner(null, recu)
        assertSame(recu, f.contenu)
        assertFalse(f.gardes)
    }

    @Test
    fun reponseVideApresLEpisodeGardeSaisonsEtEpisodes() {
        // Portail qui ne reconnaît plus la session, ou erreur réseau : ni saisons ni épisodes reçus
        val recu = FicheGardee.Contenu(emptyList(), emptyMap(), enChargement = false)
        val f = FicheGardee.fusionner(ancien, recu)
        assertTrue(f.gardes)
        assertEquals(ancien.saisons, f.contenu.saisons)
        assertEquals(ancien.episodes, f.contenu.episodes)
        assertFalse(f.contenu.enChargement)
    }

    @Test
    fun saisonInventeeFauteDeReponseNeRemplacePasLesVraies() {
        // Xtream : sans saisons dans la réponse, une « Saison 1 » sans épisodes est ajoutée
        val recu = FicheGardee.Contenu(listOf(saison(1)), emptyMap(), enChargement = false)
        val f = FicheGardee.fusionner(ancien, recu)
        assertTrue(f.gardes)
        assertEquals(2, f.contenu.saisons.size)
        assertEquals(14, FicheGardee.nombreEpisodes(f.contenu.episodes))
    }

    @Test
    fun saisonsSansEpisodesRecuesGardentLesAnciensEpisodesSansRoue() {
        // Aperçu d'une série Enigma (saisons seules, épisodes « à venir ») d'une fiche déjà ouverte en entier
        val recu = FicheGardee.Contenu(listOf(saison(2), saison(1)), mapOf("Saison 1" to emptyList()), enChargement = true)
        val f = FicheGardee.fusionner(ancien, recu)
        assertTrue(f.gardes)
        assertEquals(ancien.episodes, f.contenu.episodes)
        assertFalse(f.contenu.enChargement)
    }

    @Test
    fun uneSaisonArriveeVideGardeSesEpisodes() {
        // Stalker : chaque saison est demandée à part ; la saison 2 est revenue vide
        val recu = FicheGardee.Contenu(
            saisons = listOf(saison(2), saison(1)),
            episodes = mapOf("Saison 1" to episodes(1, 8), "Saison 2" to emptyList()),
            enChargement = false
        )
        val f = FicheGardee.fusionner(ancien, recu)
        assertTrue(f.gardes)
        assertEquals(6, f.contenu.episodes["Saison 2"]?.size)
        assertEquals(8, f.contenu.episodes["Saison 1"]?.size)
    }

    @Test
    fun uneVraieMiseAJourRemplaceLAncienneFiche() {
        // Un nouvel épisode et une nouvelle saison chez le fournisseur : la réponse complète passe
        val recu = FicheGardee.Contenu(
            saisons = listOf(saison(3), saison(2), saison(1)),
            episodes = mapOf("Saison 1" to episodes(1, 8), "Saison 2" to episodes(2, 7), "Saison 3" to episodes(3, 1)),
            enChargement = false
        )
        val f = FicheGardee.fusionner(ancien, recu)
        assertFalse(f.gardes)
        assertSame(recu, f.contenu)
    }

    @Test
    fun uneSaisonAbsenteDeLaReponseNEstPasReprise() {
        // La saison 2 n'est plus proposée : ses anciens épisodes ne reviennent pas sous une saison invisible
        val recu = FicheGardee.Contenu(listOf(saison(1)), mapOf("Saison 1" to episodes(1, 8)), enChargement = false)
        val f = FicheGardee.fusionner(ancien, recu)
        assertFalse(f.gardes)
        assertEquals(setOf("Saison 1"), f.contenu.episodes.keys)
    }

    @Test
    fun saisonsAnciennesGardeesQuandRienNArrive() {
        // Saisons déjà là, épisodes pas encore reçus (Stalker), puis une réponse vide
        val saisonsSeules = FicheGardee.Contenu(listOf(saison(2), saison(1)), emptyMap(), enChargement = true)
        val recu = FicheGardee.Contenu(emptyList(), emptyMap(), enChargement = false)
        val f = FicheGardee.fusionner(saisonsSeules, recu)
        assertTrue(f.gardes)
        assertEquals(2, f.contenu.saisons.size)
        assertFalse(f.contenu.enChargement)
    }

    @Test
    fun filmSansSaisonsNiEpisodesInchange() {
        val vide = FicheGardee.Contenu(emptyList(), emptyMap(), enChargement = false)
        val f = FicheGardee.fusionner(vide, vide)
        assertFalse(f.gardes)
    }
}
