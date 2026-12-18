package be.sebo.besoplayer.util

import be.sebo.besoplayer.data.model.M3UAccount
import be.sebo.besoplayer.util.MemoireSections.Arrivee
import be.sebo.besoplayer.util.MemoireSections.Fusion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * La liste d'une section ne se perd plus en revenant d'une vidéo ou d'une autre section (sebo1982, 25/11/2026).
 */
class MemoireSectionsTest {

    // ── Nettoyage de mémoire demandé par Android ────────────────────────────────────────────────────────────────

    @Test
    fun simplePassageEnArrierePlanNeVidePlusRien() {
        // Envoyé à chaque écran verrouillé ou changement d'appli : c'était lui qui vidait la liste ouverte
        assertFalse(MemoireSections.viderSurNiveau(MemoireSections.NIVEAU_INTERFACE_CACHEE))
    }

    @Test
    fun vraiManqueDeMemoireVideToujoursLesGrandesMemoires() {
        assertTrue(MemoireSections.viderSurNiveau(MemoireSections.NIVEAU_EN_COURS_CRITIQUE))
        assertTrue(MemoireSections.viderSurNiveau(MemoireSections.NIVEAU_ARRIERE_PLAN))
        assertTrue(MemoireSections.viderSurNiveau(60)) // TRIM_MEMORY_MODERATE
        assertTrue(MemoireSections.viderSurNiveau(80)) // TRIM_MEMORY_COMPLETE
    }

    @Test
    fun alertesLegeresNeVidentRien() {
        assertFalse(MemoireSections.viderSurNiveau(5))  // TRIM_MEMORY_RUNNING_MODERATE
        assertFalse(MemoireSections.viderSurNiveau(10)) // TRIM_MEMORY_RUNNING_LOW
    }

    // ── Avis « mémoire basse » (onLowMemory), 17/12/2026 ────────────────────────────────────────────────────────

    private val mo = 1_048_576L

    @Test
    fun faussesAlertesDeLEmulateurIgnorees() {
        // Émulateur du portable le 17/12 : 4,7 Go libres sur 6, seuil 221 Mo, avis toutes les 10 minutes
        assertFalse(MemoireSections.viderSurAlerte(memoireBasse = false, disponibleOctets = 4_663L * mo, seuilOctets = 216L * mo))
    }

    @Test
    fun vraieMemoireBasseVideToujours() {
        assertTrue(MemoireSections.viderSurAlerte(memoireBasse = true, disponibleOctets = 4_663L * mo, seuilOctets = 216L * mo))
        // Télé de 2 Go presque pleine : sous 3 fois le seuil
        assertTrue(MemoireSections.viderSurAlerte(memoireBasse = false, disponibleOctets = 300L * mo, seuilOctets = 150L * mo))
    }

    @Test
    fun seuilInconnuVideCommeAvant() {
        assertTrue(MemoireSections.viderSurAlerte(memoireBasse = false, disponibleOctets = 4_000L * mo, seuilOctets = 0L))
    }

    @Test
    fun margeDeTroisFoisLeSeuil() {
        assertTrue(MemoireSections.viderSurAlerte(false, 3L * 200L * mo - 1L, 200L * mo))
        assertFalse(MemoireSections.viderSurAlerte(false, 3L * 200L * mo, 200L * mo))
    }

    // ── Arrivée dans une section ────────────────────────────────────────────────────────────────────────────────

    @Test
    fun sectionDejaVueRevientTelleQuelleMemeAvecPlusieursComptes() {
        // Avant : Chaînes (dans une catégorie) -> Films -> Chaînes ramenait la liste des sources, catégorie perdue
        assertEquals(Arrivee.RESTAURER, MemoireSections.arrivee(dejaVisitee = true, plusieursComptes = true, ecranDeContenu = true))
        assertEquals(Arrivee.RESTAURER, MemoireSections.arrivee(dejaVisitee = true, plusieursComptes = false, ecranDeContenu = true))
    }

    @Test
    fun premiereVisiteAvecPlusieursComptesMontreLesSources() {
        assertEquals(Arrivee.RACINE_DES_COMPTES, MemoireSections.arrivee(dejaVisitee = false, plusieursComptes = true, ecranDeContenu = true))
    }

    @Test
    fun premiereVisiteSansPlusieursComptesResteOrdinaire() {
        assertEquals(Arrivee.ORDINAIRE, MemoireSections.arrivee(dejaVisitee = false, plusieursComptes = false, ecranDeContenu = true))
        assertEquals(Arrivee.ORDINAIRE, MemoireSections.arrivee(dejaVisitee = false, plusieursComptes = true, ecranDeContenu = false))
    }

    // ── Vue « toutes les sources » ──────────────────────────────────────────────────────────────────────────────

    @Test
    fun auDemarrageAvecPlusieursComptesLaVueDesSourcesSAllume() {
        assertEquals(Fusion.ACTIVER, MemoireSections.fusionApresComptes(nombreAvant = null, nombreApres = 2))
    }

    @Test
    fun miseAJourDUnCompteNeChangePlusLaVue() {
        // Date d'indexation enregistrée pendant une vidéo : même nombre de comptes, la vue ne bouge plus
        assertEquals(Fusion.GARDER, MemoireSections.fusionApresComptes(nombreAvant = 2, nombreApres = 2))
    }

    @Test
    fun compteActiveOuDesactiveRemetLaVueDesSources() {
        assertEquals(Fusion.ACTIVER, MemoireSections.fusionApresComptes(nombreAvant = 2, nombreApres = 3))
        assertEquals(Fusion.ACTIVER, MemoireSections.fusionApresComptes(nombreAvant = 1, nombreApres = 2))
        assertEquals(Fusion.DESACTIVER, MemoireSections.fusionApresComptes(nombreAvant = 2, nombreApres = 1))
        assertEquals(Fusion.DESACTIVER, MemoireSections.fusionApresComptes(nombreAvant = null, nombreApres = 0))
    }

    // ── Dates d'indexation ──────────────────────────────────────────────────────────────────────────────────────

    private val compte = M3UAccount(id = 7, name = "Prime", url = "http://exemple.invalid/get.php", username = "u", password = "p",
        lastIndexedLive = 1_000L, lastIndexedVod = 1_000L, lastIndexedSeries = 1_000L)

    @Test
    fun chaqueTypeNeChangeQueSaDate() {
        val apres = MemoireSections.avecIndexation(compte, "vod", 5_000L)
        assertEquals(1_000L, apres.lastIndexedLive)
        assertEquals(5_000L, apres.lastIndexedVod)
        assertEquals(1_000L, apres.lastIndexedSeries)
        assertEquals(compte, MemoireSections.avecIndexation(compte, "inconnu", 5_000L))
    }

    @Test
    fun deuxIndexationsSuccessivesGardentLesDeuxDatesQuandOnRelitLeCompte() {
        // Ce que fait maintenant updateAccountIndexTime : chaque date part du compte tel qu'il est en base
        val baseApresChaines = MemoireSections.avecIndexation(compte, "live", 4_000L)
        val baseApresFilms = MemoireSections.avecIndexation(baseApresChaines, "vod", 5_000L)
        assertEquals(4_000L, baseApresFilms.lastIndexedLive)
        assertEquals(5_000L, baseApresFilms.lastIndexedVod)
    }

    @Test
    fun partirDeLaCopieAncienneEffacaitLaDateDesChaines() {
        // Le défaut du journal du 25/11 (Prime et king retéléchargés toutes les 15 min) : les films partaient de la
        // copie du compte d'AVANT l'indexation des chaînes et remettaient l'ancienne date des chaînes en base
        val ecritureChaines = MemoireSections.avecIndexation(compte, "live", 4_000L)
        val ecritureFilmsDepuisCopieAncienne = MemoireSections.avecIndexation(compte, "vod", 5_000L)
        assertEquals(4_000L, ecritureChaines.lastIndexedLive)
        assertEquals(1_000L, ecritureFilmsDepuisCopieAncienne.lastIndexedLive)
    }

    // ── Rechargement d'une liste M3U ────────────────────────────────────────────────────────────────────────────

    @Test
    fun listeDuCompteAfficheRemplaceLAffichage() {
        assertTrue(MemoireSections.remplacerListeAffichee(compteRecharge = 3, compteAffiche = 3, compteParDossiers = false))
    }

    @Test
    fun listeDUnAutreCompteNeRemplacePlusLAffichage() {
        assertFalse(MemoireSections.remplacerListeAffichee(compteRecharge = 3, compteAffiche = 7, compteParDossiers = false))
        assertFalse(MemoireSections.remplacerListeAffichee(compteRecharge = 3, compteAffiche = null, compteParDossiers = false))
    }

    @Test
    fun compteParDossiersGardeSesCategories() {
        // Enigma par enigma2.php : ses catégories sont affichées, pas sa liste M3U complète
        assertFalse(MemoireSections.remplacerListeAffichee(compteRecharge = 3, compteAffiche = 3, compteParDossiers = true))
    }

    @Test
    fun adresseOuverteSansCompteSAfficheCommeAvant() {
        assertTrue(MemoireSections.remplacerListeAffichee(compteRecharge = null, compteAffiche = 7, compteParDossiers = false))
    }
}
