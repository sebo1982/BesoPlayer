package be.sebo.besoplayer.util

import be.sebo.besoplayer.data.model.EpgProgram
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.TimeZone

class NomChaineTest {

    private val bruxelles = TimeZone.getTimeZone("Europe/Brussels")

    // Lundi 23/11/2026 10:00 et 10:20:24 à Bruxelles (heure de la photo de la télé : il restait 34,6 minutes)
    private val dixHeures = 1795424400000L
    private val maintenant = dixHeures + 20 * 60_000L + 24_000L
    private val dixHeures55 = dixHeures + 55 * 60_000L

    @Test
    fun nom_et_emission_separes_comme_sur_la_tele() {
        val s = NomChaine.separer("|FR| TF1 HD [10:00 - 10:55] + 34.6 min   Les feux de l'amour")
        assertEquals("|FR| TF1 HD", s.nom)
        assertEquals(NomChaine.EmissionDuNom(600, 655, 34.6, "Les feux de l'amour"), s.emission)
        // Virgule décimale, sans minutes restantes, sans titre
        assertEquals(NomChaine.EmissionDuNom(545, 625, 12.5, "Télématin"), NomChaine.separer("|FR| FRANCE 2 SD [09:05 - 10:25] + 12,5 min Télématin").emission)
        assertEquals(NomChaine.EmissionDuNom(600, 655, null, "Météo"), NomChaine.separer("|FR| M6 [10:00 - 10:55] Météo").emission)
        assertEquals("TF1", NomChaine.sansEmission("TF1 [10:00 - 10:55] + 34.6 min"))
    }

    @Test
    fun noms_sans_emission_inchanges() {
        for (t in listOf("TF1", "[VIP] FR: Canal+ Sport", "|FR| TF1 FHD", "Film (123) 456", "Dune (2021) [MULTI]", "")) {
            assertEquals(t, NomChaine.separer(t).nom)
            assertNull(NomChaine.separer(t).emission)
        }
        // Heures impossibles, ou rien avant les heures : le nom reste entier
        assertNull(NomChaine.separer("Chaîne [25:00 - 26:00] Film").emission)
        assertEquals("[10:00 - 11:00] Journal", NomChaine.separer("[10:00 - 11:00] Journal").nom)
    }

    @Test
    fun programme_date_par_l_heure_ecrite_et_les_minutes_restantes() {
        val e = NomChaine.separer("|FR| TF1 HD [10:00 - 10:55] + 34.6 min   Les feux de l'amour").emission!!
        assertEquals(
            EpgProgram("tf1", "Les feux de l'amour", dixHeures, dixHeures55),
            NomChaine.programme(e, "tf1", maintenant, bruxelles)
        )
        // Sans minutes restantes : l'heure écrite, sur l'horloge de l'appareil
        val sansReste = NomChaine.separer("|FR| M6 [10:00 - 10:55] Météo").emission!!
        assertEquals(dixHeures55, NomChaine.programme(sansReste, "m6", maintenant, bruxelles)!!.endTime)
        // Serveur à l'heure universelle (une heure de moins) : les minutes restantes décident
        val autreFuseau = NomChaine.separer("|FR| TF1 HD [09:00 - 09:55] + 34.6 min Journal").emission!!
        val p = NomChaine.programme(autreFuseau, "tf1", maintenant, bruxelles)!!
        assertEquals(dixHeures, p.startTime)
        assertEquals(dixHeures55, p.endTime)
    }

    @Test
    fun programme_a_cheval_sur_minuit_et_cas_vides() {
        val minuit25 = dixHeures + (14 * 60 + 25) * 60_000L // mardi 24/11/2026 00:25 à Bruxelles
        val e = NomChaine.separer("Ciné [23:30 - 00:45] + 20 min Film").emission!!
        val p = NomChaine.programme(e, "cine", minuit25, bruxelles)!!
        assertEquals(dixHeures + (13 * 60 + 30) * 60_000L, p.startTime)
        assertEquals(dixHeures + (14 * 60 + 45) * 60_000L, p.endTime)
        // Sans titre d'émission ou durée nulle : pas de programme
        assertNull(NomChaine.programme(NomChaine.separer("TF1 [10:00 - 10:55] + 34.6 min").emission!!, "tf1", maintenant, bruxelles))
        assertNull(NomChaine.programme(NomChaine.EmissionDuNom(600, 600, null, "X"), "x", maintenant, bruxelles))
    }

    @Test
    fun en_cours_seulement_entre_debut_et_fin() {
        val p = EpgProgram("tf1", "Journal", dixHeures, dixHeures55)
        assertEquals(p, NomChaine.enCours(p, maintenant))
        assertEquals(p, NomChaine.enCours(p, dixHeures))
        assertNull(NomChaine.enCours(p, dixHeures55))
        assertNull(NomChaine.enCours(p, dixHeures - 1))
        assertNull(NomChaine.enCours(null, maintenant))
    }

    @Test
    fun noms_simplifies_pour_le_guide() {
        // Nouveau : « |FR| » avec une barre devant
        assertEquals("tf1", NomChaine.normaliserPourGuide("|FR| TF1 HD"))
        assertEquals("tf1", NomChaine.normaliserPourGuide("|FR| TF1 SD"))
        assertEquals("tf1", NomChaine.normaliserPourGuide("|FR|TF1"))
        assertEquals("france2", NomChaine.normaliserPourGuide("|FR| FRANCE 2 HD"))
        // Inchangé par rapport à l'ancien rapprochement
        assertEquals("tf1", NomChaine.normaliserPourGuide("TF1"))
        assertEquals("france2", NomChaine.normaliserPourGuide("France 2"))
        assertEquals("tf1fr", NomChaine.normaliserPourGuide("TF1.fr"))
        assertEquals("canalsport", NomChaine.normaliserPourGuide("[VIP] FR: Canal+ Sport"))
        assertEquals("bbcone", NomChaine.normaliserPourGuide("UK: BBC One HD"))
        assertEquals("tf1", NomChaine.normaliserPourGuide("FR| TF1 HD"))
        assertEquals("arte_4k", NomChaine.normaliserPourGuide("Arte 4K"))
    }
}
