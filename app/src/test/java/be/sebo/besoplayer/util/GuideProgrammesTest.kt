package be.sebo.besoplayer.util

import be.sebo.besoplayer.data.model.EpgProgram
import be.sebo.besoplayer.data.model.PlaylistItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class GuideProgrammesTest {

    private fun chaine(id: String, groupe: String? = null, compte: Long? = null, tvg: String? = null, titre: String = id) =
        PlaylistItem(title = titre, url = "http://tv.example/$id", group = groupe, id = id, tvgId = tvg, accountId = compte)

    private fun ids(l: List<PlaylistItem>) = l.map { it.id }

    @Test
    fun instantane_dossier_ou_liste_sans_dossiers_ni_radios_ni_doublons() {
        val dossier = listOf(chaine("a"), chaine("folder_x"), chaine("radio_y"), chaine("a"), chaine("b"))
        val liste = listOf(chaine("c"))
        assertEquals(listOf("a", "b"), ids(GuideProgrammes.elementsPourInstantane(true, dossier, liste)))
        assertEquals(listOf("c"), ids(GuideProgrammes.elementsPourInstantane(false, dossier, liste)))
        val beaucoup = (1..2500).map { chaine("c$it") }
        assertEquals(2000, GuideProgrammes.elementsPourInstantane(false, emptyList(), beaucoup).size)
    }

    @Test
    fun base_selon_le_dossier_ouvert() {
        val dossier = listOf(chaine("a", "Sport"), chaine("b", "Sport HD"), chaine("c", "Films"))
        val liste = listOf(chaine("d", "sport"), chaine("e", "Infos"))
        // Dossier ouvert avec des chaînes : celles de son groupe (nom égal ou contenu, sans casse)
        assertEquals(listOf("a", "b"), ids(GuideProgrammes.elementsDeBase(true, dossier, "sport", liste)))
        // Aucune chaîne du groupe : tout le dossier
        assertEquals(listOf("a", "b", "c"), ids(GuideProgrammes.elementsDeBase(true, dossier, "Cinéma", liste)))
        // Sans titre : tout le dossier
        assertEquals(listOf("a", "b", "c"), ids(GuideProgrammes.elementsDeBase(true, dossier, null, liste)))
        // Dossier encore vide : la liste filtrée sur le groupe
        assertEquals(listOf("d"), ids(GuideProgrammes.elementsDeBase(true, emptyList(), "Sport", liste)))
        // Hors dossier : la liste active
        assertEquals(listOf("d", "e"), ids(GuideProgrammes.elementsDeBase(false, dossier, "Sport", liste)))
    }

    @Test
    fun chaines_a_verifier_lecture_en_premier_puis_compte_actif_puis_directs() {
        val base = listOf(chaine("a", compte = 1L), chaine("b", compte = 2L), chaine("c"), chaine("d", compte = 0L))
        val directs = listOf(chaine("e", compte = 2L), chaine("a", compte = 1L), chaine("radio_f"))
        val enLecture = chaine("z", compte = 2L)
        assertEquals(listOf("z", "a", "c", "d", "e"), ids(GuideProgrammes.elementsAVerifier(base, directs, 1L, enLecture)))
        // Sans compte actif : toute la base
        assertEquals(listOf("a", "b", "c", "d", "e"), ids(GuideProgrammes.elementsAVerifier(base, directs, null, null)))
        // Aucune chaîne du compte : repli sur toute la base
        assertEquals(listOf("b", "e"), ids(GuideProgrammes.elementsAVerifier(listOf(chaine("b", compte = 2L)), directs.take(1), 9L, null)))
        // Base vide : les directs servent de base
        assertEquals(listOf("e", "a"), ids(GuideProgrammes.elementsAVerifier(emptyList(), directs, null, null)))
        val beaucoup = (1..1500).map { chaine("c$it") }
        assertEquals(1000, GuideProgrammes.elementsAVerifier(beaucoup, emptyList(), null, null).size)
    }

    @Test
    fun debut_de_fenetre_trois_jours_avant_a_minuit() {
        // Lundi 16/11/2026 10:00 à Bruxelles -> vendredi 13/11/2026 00:00 à Bruxelles = jeudi 12/11/2026 23:00 UTC
        assertEquals(
            1794524400000L,
            GuideProgrammes.debutFenetre(1794819600000L, TimeZone.getTimeZone("Europe/Brussels"))
        )
    }

    @Test
    fun programmes_par_cle_puis_nom_puis_nom_simplifie() {
        val p1 = EpgProgram("tf1.fr", "Journal", 1L, 2L)
        val p2 = EpgProgram("France 2", "Météo", 3L, 4L)
        val p3 = EpgProgram("x", "Film", 5L, 6L)
        val simplifie = TitresMedia.normalizeNameForEpg("ARTE HD")
        val donnees = mapOf("tf1.fr" to listOf(p1), "France 2" to listOf(p2), simplifie to listOf(p3))
        assertEquals("tf1.fr", GuideProgrammes.cleCanal(chaine("1", tvg = "tf1.fr", titre = "TF1")))
        assertEquals("TF1", GuideProgrammes.cleCanal(chaine("1", titre = "TF1")))
        assertEquals(listOf(p1), GuideProgrammes.programmesPour(chaine("1", tvg = "tf1.fr", titre = "TF1"), donnees))
        assertEquals(listOf(p2), GuideProgrammes.programmesPour(chaine("2", tvg = "inconnu", titre = "France 2"), donnees))
        assertEquals(listOf(p3), GuideProgrammes.programmesPour(chaine("3", titre = "ARTE HD"), donnees))
        assertTrue(GuideProgrammes.programmesPour(chaine("4", titre = "Rien"), donnees).isEmpty())
    }

    @Test
    fun cle_sans_l_emission_du_serveur_enigma_ni_identifiant_vide() {
        // Nom d'une chaîne Enigma enregistré avant le 23/11/2026 (favori, historique) : l'émission est retirée
        assertEquals("|FR| TF1 HD", GuideProgrammes.cleCanal(chaine("1", titre = "|FR| TF1 HD [10:00 - 10:55] + 34.6 min   Les feux de l'amour")))
        // Identifiant de guide vide : le nom prend le relais
        assertEquals("France 2", GuideProgrammes.cleCanal(chaine("2", tvg = "", titre = "France 2")))
        assertEquals("France 2", GuideProgrammes.cleCanal(chaine("2", tvg = "  ", titre = "France 2")))
        val p = EpgProgram("tf1.fr", "Journal", 1L, 2L)
        val donnees = mapOf("|FR| TF1 HD" to listOf(p))
        assertEquals(listOf(p), GuideProgrammes.programmesPour(chaine("3", titre = "|FR| TF1 HD [10:00 - 10:55] + 3 min Journal"), donnees))
    }
}
