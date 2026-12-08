package be.sebo.besoplayer.util

import be.sebo.besoplayer.data.model.EpgProgram
import be.sebo.besoplayer.util.RappelsEmissions.Geste
import be.sebo.besoplayer.util.RappelsEmissions.Guide
import be.sebo.besoplayer.util.RappelsEmissions.Rappel
import be.sebo.besoplayer.util.RappelsEmissions.Touche
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/**
 * Rappels d'émissions de la recherche (08/12/2026) : carte 2 minutes avant le début, rappels propres à chaque appareil,
 * chaînes retrouvées sur tous les comptes par le chemin inverse du guide.
 */
class RappelsEmissionsTest {

    private val bruxelles = TimeZone.getTimeZone("Europe/Brussels")
    private val minute = 60_000L

    /** 8 décembre 2026 à [heure]:[min], heure de Bruxelles. */
    private fun le8(heure: Int, min: Int = 0, jours: Int = 0): Long = Calendar.getInstance(bruxelles).apply {
        clear()
        set(2026, Calendar.DECEMBER, 8, heure, min, 0)
        add(Calendar.DAY_OF_YEAR, jours)
    }.timeInMillis

    private fun emission(debut: Long, fin: Long = debut + 55 * minute, chaine: String = "TF1", titre: String = "Koh-Lanta") =
        EpgProgram(channelId = chaine, title = titre, startTime = debut, endTime = fin)

    // --- Poser et retirer ---

    @Test
    fun okPoseLeRappelPuisLeRetire() {
        val maintenant = le8(11)
        val e = emission(le8(20, 55))
        val (apresPose, pose) = RappelsEmissions.basculer(emptyList(), e, maintenant)
        assertTrue(pose)
        assertEquals(listOf(RappelsEmissions.cle(e)), apresPose.map { it.cle })
        val (apresRetrait, encorePose) = RappelsEmissions.basculer(apresPose, e, maintenant)
        assertFalse(encorePose)
        assertTrue(apresRetrait.isEmpty())
    }

    @Test
    fun laCleNeDependPasDesMajuscules() {
        assertEquals(RappelsEmissions.cle("tf1 ", 5L), RappelsEmissions.cle("TF1", 5L))
    }

    @Test
    fun lesRappelsPassesSontOubliesAuPassage() {
        val maintenant = le8(21, 30)
        val passe = RappelsEmissions.depuis(emission(le8(20, 0)))
        val (liste, _) = RappelsEmissions.basculer(listOf(passe), emission(le8(22, 0)), maintenant)
        assertEquals(listOf(le8(22, 0)), liste.map { it.debut })
    }

    @Test
    fun uneEmissionCommenceeNePeutPasRecevoirDeRappel() {
        val e = emission(le8(20, 55))
        assertTrue(RappelsEmissions.peutRappeler(e, le8(20, 54)))
        assertFalse(RappelsEmissions.peutRappeler(e, le8(20, 55)))
        assertFalse(RappelsEmissions.peutRappeler(e.copy(channelId = " "), le8(11)))
    }

    // --- Quand la carte s'affiche ---

    @Test
    fun laCarteArriveDeuxMinutesAvantLeDebut() {
        val r = RappelsEmissions.depuis(emission(le8(20, 55)))
        assertNull(RappelsEmissions.prochain(listOf(r), le8(20, 52)).aAfficher)
        assertNull(RappelsEmissions.prochain(listOf(r), le8(20, 53) - 1).aAfficher)
        assertEquals(r, RappelsEmissions.prochain(listOf(r), le8(20, 53)).aAfficher)
    }

    @Test
    fun leRappelAfficheQuitteLaListe() {
        val r = RappelsEmissions.depuis(emission(le8(20, 55)))
        val autre = RappelsEmissions.depuis(emission(le8(22, 0), chaine = "M6", titre = "Zone interdite"))
        val tri = RappelsEmissions.prochain(listOf(r, autre), le8(20, 54))
        assertEquals(r, tri.aAfficher)
        assertEquals(listOf(autre), tri.restants)
    }

    @Test
    fun deuxRappelsDusLePlusProcheDAbord() {
        val tot = RappelsEmissions.depuis(emission(le8(20, 50), chaine = "M6"))
        val tard = RappelsEmissions.depuis(emission(le8(20, 55)))
        val tri = RappelsEmissions.prochain(listOf(tard, tot), le8(20, 54))
        assertEquals(tot, tri.aAfficher)
        assertEquals(listOf(tard), tri.restants)
    }

    @Test
    fun laCarteResteDixMinutesApresLeDebutPuisLeRappelEstOublie() {
        val r = RappelsEmissions.depuis(emission(le8(20, 55)))
        assertEquals(r, RappelsEmissions.prochain(listOf(r), le8(21, 4)).aAfficher)
        val apres = RappelsEmissions.prochain(listOf(r), le8(21, 5))
        assertNull(apres.aAfficher)
        assertTrue(apres.restants.isEmpty())
    }

    @Test
    fun uneEmissionCourteFinitLaCarteASaFin() {
        val r = RappelsEmissions.depuis(emission(le8(20, 55), fin = le8(21, 0)))
        assertEquals(le8(21, 0), RappelsEmissions.finCarte(r))
        assertTrue(RappelsEmissions.estPasse(r, le8(21, 0)))
    }

    // --- Textes ---

    @Test
    fun texteDeLaCarte() {
        val r = RappelsEmissions.depuis(emission(le8(20, 55)))
        assertEquals("Dans 2 min sur TF1", RappelsEmissions.quand(r, le8(20, 53)))
        assertEquals("Dans 1 min sur TF1", RappelsEmissions.quand(r, le8(20, 54)))
        assertEquals("Commence maintenant sur TF1", RappelsEmissions.quand(r, le8(20, 55) - 20_000L))
        assertEquals("Commence maintenant sur TF1", RappelsEmissions.quand(r, le8(20, 55) + 30_000L))
        assertEquals("Depuis 3 min sur TF1", RappelsEmissions.quand(r, le8(20, 58)))
    }

    @Test
    fun jourDeLEmission() {
        val maintenant = le8(23, 50)
        assertEquals("Aujourd'hui", RappelsEmissions.jour(le8(23, 55), maintenant, bruxelles))
        assertEquals("Demain", RappelsEmissions.jour(le8(0, 10, jours = 1), maintenant, bruxelles))
        assertTrue(RappelsEmissions.jour(le8(20, 0, jours = 2), maintenant, bruxelles).endsWith("10/12"))
    }

    @Test
    fun heuresDeLEmission() {
        assertEquals("20:55 - 21:50", RappelsEmissions.heures(le8(20, 55), le8(21, 50), bruxelles))
    }

    @Test
    fun messageQuandLeRappelEstPoseOuRetire() {
        val e = emission(le8(20, 55, jours = 1))
        assertEquals(
            "🔔 Rappel posé : « Koh-Lanta », demain à 20:55 sur TF1 ✅",
            RappelsEmissions.messageBascule(e, pose = true, maintenant = le8(11), fuseau = bruxelles)
        )
        assertEquals("Rappel retiré : « Koh-Lanta » ✅", RappelsEmissions.messageBascule(e, pose = false, maintenant = le8(11), fuseau = bruxelles))
    }

    // --- Enregistrement ---

    @Test
    fun lesRappelsSurviventAuRedemarrage() {
        val rappels = listOf(
            Rappel("TF1", "Koh-Lanta", le8(20, 55), le8(21, 50)),
            Rappel("FRANCE2", "Un titre\tavec tabulation\net retour", le8(21, 10), le8(22, 0))
        )
        val relus = RappelsEmissions.depuisTexte(RappelsEmissions.enTexte(rappels))
        assertEquals(2, relus.size)
        assertEquals(rappels[0], relus[0])
        assertEquals("Un titre avec tabulation et retour", relus[1].titre)
        assertEquals(rappels[1].cle, relus[1].cle)
    }

    @Test
    fun uneLigneAbimeeEstIgnoree() {
        val texte = "abc\tdef\tTF1\tTitre\n123\n\n${le8(20)}\t${le8(21)}\t\tSans chaîne\n${le8(20)}\t${le8(21)}\tM6\tBon"
        assertEquals(listOf("M6"), RappelsEmissions.depuisTexte(texte).map { it.chaine })
        assertTrue(RappelsEmissions.depuisTexte(null).isEmpty())
    }

    // --- Chaînes de l'émission sur tous les comptes ---

    @Test
    fun motifDesLettresDansLOrdre() {
        assertEquals("%t%f%1%", RappelsEmissions.motif("tf1"))
        assertEquals("%t%f%1%", RappelsEmissions.motif("tf1_4k"))
        assertNull(RappelsEmissions.motif("_4k"))
    }

    @Test
    fun seulsLesNomsLesPlusCourtsSontCherches() {
        assertEquals(listOf("tf1"), RappelsEmissions.nomsAChercher(listOf("tf1fr", "tf1", "tf1_4k")))
        assertEquals(setOf("m6", "w9"), RappelsEmissions.nomsAChercher(listOf("w9", "m6", "m6be")).toSet())
        assertEquals(2, RappelsEmissions.nomsAChercher(listOf("w9", "m6", "m6be")).size)
    }

    @Test
    fun sousSuite() {
        assertTrue(RappelsEmissions.estSousSuite("tf1", "tf1fr"))
        assertTrue(RappelsEmissions.estSousSuite("f2", "france2"))
        assertFalse(RappelsEmissions.estSousSuite("tf1", "ft1"))
    }

    private val guideTf1 = Guide(id = "TF1.fr", noms = setOf("tf1", "tf1fr"))

    @Test
    fun uneChaineDUnCompteEstReconnueParSonNom() {
        assertTrue(RappelsEmissions.correspond("[Prime] |FR| TF1 HD", null, guideTf1))
        assertTrue(RappelsEmissions.correspond("FR: TF1 FHD", "", guideTf1))
    }

    @Test
    fun uneChaineEnigmaEstReconnueMalgreLEmissionColleeASonNom() {
        assertTrue(RappelsEmissions.correspond("|FR| TF1 HD [10:00 - 10:55] + 34.6 min   Les feux de l'amour", null, guideTf1))
    }

    @Test
    fun uneChaineEstReconnueParSonIdentifiantDeGuide() {
        assertTrue(RappelsEmissions.correspond("Chaîne 1", "tf1.fr", guideTf1))
        assertTrue(RappelsEmissions.correspond("Chaîne 1", "TF1.FR", Guide("TF1.FR", emptySet())))
    }

    @Test
    fun uneAutreChaineNestPasReconnue() {
        assertFalse(RappelsEmissions.correspond("|FR| TF1 Séries Films HD", null, guideTf1))
        assertFalse(RappelsEmissions.correspond("|FR| TMC", "TMC.fr", guideTf1))
        assertFalse(RappelsEmissions.correspond("|FR| TF1 4K", null, guideTf1))
    }

    @Test
    fun ligneDuChoix() {
        assertEquals("|FR| TF1 HD · Prime", RappelsEmissions.libelle("[Prime] |FR| TF1 HD", "Prime"))
        assertEquals("|FR| TF1 HD · Enigma", RappelsEmissions.libelle("|FR| TF1 HD [10:00 - 10:55] + 34.6 min Journal", "Enigma"))
        assertEquals("TF1", RappelsEmissions.libelle("TF1", null))
    }

    @Test
    fun ordreDesChainesProposees() {
        data class C(val compte: Int, val nom: String)
        val rangees = RappelsEmissions.ranger(
            listOf(C(1, "TF1 HD"), C(0, "TF1 HD Backup"), C(0, "TF1 HD"), C(9, "TF1")),
            { it.compte }, { it.nom }
        )
        assertEquals(listOf(C(0, "TF1 HD"), C(0, "TF1 HD Backup"), C(1, "TF1 HD"), C(9, "TF1")), rangees)
    }

    // --- Télécommande ---

    @Test
    fun okVaALEmissionEtRetourFermeLaCarte() {
        assertEquals(Geste.Y_ALLER, RappelsEmissions.geste(Touche.OK, carteAffichee = true, saisie = false, fenetreOuverte = false))
        assertEquals(Geste.FERMER, RappelsEmissions.geste(Touche.RETOUR, carteAffichee = true, saisie = false, fenetreOuverte = false))
        assertEquals(Geste.AUCUN, RappelsEmissions.geste(Touche.AUTRE, carteAffichee = true, saisie = false, fenetreOuverte = false))
    }

    @Test
    fun lesTouchesGardentLeurRoleSansCarteOuPendantUneSaisie() {
        assertEquals(Geste.AUCUN, RappelsEmissions.geste(Touche.OK, carteAffichee = false, saisie = false, fenetreOuverte = false))
        assertEquals(Geste.AUCUN, RappelsEmissions.geste(Touche.OK, carteAffichee = true, saisie = true, fenetreOuverte = false))
        assertEquals(Geste.AUCUN, RappelsEmissions.geste(Touche.RETOUR, carteAffichee = true, saisie = false, fenetreOuverte = true))
    }
}
