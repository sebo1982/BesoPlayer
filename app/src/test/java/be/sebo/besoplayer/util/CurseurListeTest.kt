package be.sebo.besoplayer.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 06/12/2026 : détours du curseur de la télé à l'ouverture d'un dossier et au lancement d'une chaîne
 * (voir CurseurListe). Exemple filmé : OK sur « FR | France HD » dans la liste des chaînes.
 */
class CurseurListeTest {

    private val racine = listOf("folder_favs", "folder_hist", "folder_fr_hd", "folder_fr_sd")
    private val franceHd = listOf("tf1_hd", "telefilms", "france2_hd")

    // ── pretePourConsigne ─────────────────────────────────────────────────────────────────────────

    private val ouverture = CurseurListe.Consigne(CurseurListe.PREMIERE_LIGNE, dossierQuitte = "folder_fr_hd", attendListe = true, numero = 1)
    private val retour = CurseurListe.Consigne("folder_fr_hd", attendListe = true, numero = 2)

    @Test
    fun ancienneListeEncoreAffichee_pasPrete() {
        // Le cas filmé : la consigne arrive, l'écran montre encore les dossiers (« FAVORIS » en 1re ligne)
        assertFalse(CurseurListe.pretePourConsigne(ouverture, racine))
    }

    @Test
    fun nouvellesLignesMaisAnciensDossiers_pasPrete() {
        // Les morceaux arrivent décalés : les chaînes du dossier, mais encore les dossiers de la racine
        assertFalse(CurseurListe.pretePourConsigne(ouverture, racine + franceHd))
    }

    @Test
    fun nouvelleListeComplete_prete() {
        assertTrue(CurseurListe.pretePourConsigne(ouverture, franceHd))
    }

    @Test
    fun listeVide_jamaisPrete() {
        assertFalse(CurseurListe.pretePourConsigne(ouverture, emptyList()))
        assertFalse(CurseurListe.pretePourConsigne(retour, emptyList()))
        assertFalse(CurseurListe.pretePourConsigne(CurseurListe.Consigne("tf1_hd"), emptyList()))
    }

    @Test
    fun retourAuParent_attendQueLeDossierSoitAffiche() {
        // Retour : la consigne est le dossier d'où l'on vient ; la liste du dossier est encore affichée
        assertFalse(CurseurListe.pretePourConsigne(retour, franceHd))
        assertTrue(CurseurListe.pretePourConsigne(retour, racine))
    }

    @Test
    fun consigneSansAttente_preteTouteDeSuite() {
        // Fiche refermée : la liste ne change pas, la consigne s'applique (ou passe à la ligne suivante) aussitôt
        assertTrue(CurseurListe.pretePourConsigne(CurseurListe.Consigne("absente"), franceHd))
    }

    // ── cible ─────────────────────────────────────────────────────────────────────────────────────

    private val existe: (String) -> Boolean = { it in franceHd || it in racine }

    @Test
    fun premiereLigne_gagneSurLaPositionRetenueEtLaChaineEnCours() {
        assertEquals("tf1_hd", CurseurListe.cible(CurseurListe.PREMIERE_LIGNE, "france2_hd", "telefilms", "tf1_hd", existe))
    }

    @Test
    fun consignePrecise_puisRetenue_puisEnCours_puisPremiere() {
        assertEquals("folder_fr_hd", CurseurListe.cible("folder_fr_hd", "telefilms", "tf1_hd", "folder_favs", existe))
        assertEquals("telefilms", CurseurListe.cible(null, "telefilms", "tf1_hd", "folder_favs", existe))
        assertEquals("tf1_hd", CurseurListe.cible(null, null, "tf1_hd", "folder_favs", existe))
        assertEquals("folder_favs", CurseurListe.cible(null, null, null, "folder_favs", existe))
    }

    @Test
    fun ligneDisparue_passeALaSuivante() {
        assertEquals("tf1_hd", CurseurListe.cible("absente", "absente2", "tf1_hd", "folder_favs", existe))
    }

    @Test
    fun flecheDeRetour_jamaisLigneDEntree() {
        // Le cas filmé : après le lancement de TF1 HD, « back_button » était retenu et un OK remontait aux dossiers
        assertEquals("tf1_hd", CurseurListe.cible(null, CurseurListe.FLECHE_RETOUR, "tf1_hd", "folder_favs", existe))
        assertEquals("tf1_hd", CurseurListe.cible(CurseurListe.FLECHE_RETOUR, null, "tf1_hd", "folder_favs", existe))
    }

    @Test
    fun listeVide_aucuneCible() {
        assertNull(CurseurListe.cible(null, null, null, null) { false })
    }

    // ── flecheParGeste ────────────────────────────────────────────────────────────────────────────

    @Test
    fun flecheApresUnAppui_retenue() {
        assertTrue(CurseurListe.flecheParGeste(maintenant = 10_100L, derniereFleche = 10_000L))
        assertTrue(CurseurListe.flecheParGeste(maintenant = 10_000L + CurseurListe.GESTE_RECENT_MS, derniereFleche = 10_000L))
    }

    @Test
    fun flecheSansAppuiRecent_pasRetenue() {
        assertFalse(CurseurListe.flecheParGeste(maintenant = 10_000L, derniereFleche = 0L))
        assertFalse(CurseurListe.flecheParGeste(maintenant = 12_000L, derniereFleche = 10_000L))
        // Horloges incohérentes (appui « dans le futur ») : pas un geste
        assertFalse(CurseurListe.flecheParGeste(maintenant = 9_000L, derniereFleche = 10_000L))
    }

    // ── entierementVisible ────────────────────────────────────────────────────────────────────────

    @Test
    fun ligneEntiereAlEcran_pasDeDefilement() {
        val lignes = listOf(Triple(4, 0, 60), Triple(5, 61, 60), Triple(6, 122, 60))
        assertTrue(CurseurListe.entierementVisible(5, lignes, debutVue = 0, finVue = 160))
    }

    @Test
    fun ligneCoupeeOuAbsente_defilement() {
        val lignes = listOf(Triple(4, -10, 60), Triple(5, 51, 60), Triple(6, 112, 60))
        assertFalse(CurseurListe.entierementVisible(4, lignes, debutVue = 0, finVue = 160)) // coupée en haut
        assertFalse(CurseurListe.entierementVisible(6, lignes, debutVue = 0, finVue = 160)) // coupée en bas
        assertFalse(CurseurListe.entierementVisible(9, lignes, debutVue = 0, finVue = 160)) // pas dessinée
    }

    // ── decalagePivot (06/12/2026 22:47 : Retour depuis M6 HD en plein écran) ─────────────────────────

    @Test
    fun saut_poseLaLigneAuTiersDeLaListe() {
        // Liste de 600 px : la ligne arrive 180 px sous le haut, là où la télé l'aurait fait glisser ensuite
        assertEquals(-180, CurseurListe.decalagePivot(600))
        assertEquals(-197, CurseurListe.decalagePivot(657)) // 197,1 arrondi
    }

    @Test
    fun listePasEncoreMesuree_aucunDecalage() {
        assertEquals(0, CurseurListe.decalagePivot(0))
        assertEquals(0, CurseurListe.decalagePivot(-5))
    }

    // ── titreEnTete (06/12/2026 22:47 : titre d'un dossier affiché ~1 s avant ses chaînes) ────────────

    @Test
    fun ouvertureDUnDossier_titreAttendSaListe() {
        // OK sur « FR | France HD » : tant que l'écran montre les dossiers, l'en-tête garde « Chaînes »
        assertEquals("Chaînes", CurseurListe.titreEnTete("FR | France HD", "Chaînes", ouverture, racine))
        assertEquals("Chaînes", CurseurListe.titreEnTete("FR | France HD", "Chaînes", ouverture, racine + franceHd))
        // Les chaînes du dossier sont là : le titre change avec elles
        assertEquals("FR | France HD", CurseurListe.titreEnTete("FR | France HD", "Chaînes", ouverture, franceHd))
    }

    @Test
    fun retourAuParent_titreAttendQueLeDossierRevienne() {
        assertEquals("FR | France HD", CurseurListe.titreEnTete("Chaînes", "FR | France HD", retour, franceHd))
        assertEquals("Chaînes", CurseurListe.titreEnTete("Chaînes", "FR | France HD", retour, racine))
    }

    @Test
    fun sansConsigneQuiAttend_titreToutDeSuite() {
        // Autre section, fiche refermée, consigne abandonnée après 2 s : rien ne retient le titre
        assertEquals("Films", CurseurListe.titreEnTete("Films", "Chaînes", null, racine))
        assertEquals("Films", CurseurListe.titreEnTete("Films", "Chaînes", CurseurListe.Consigne("tf1_hd"), racine))
        // Dossier vide : la liste n'arrive jamais, mais la consigne est abandonnée (le titre suit alors)
        assertEquals("Chaînes", CurseurListe.titreEnTete("Vide", "Chaînes", ouverture, emptyList()))
    }
}
