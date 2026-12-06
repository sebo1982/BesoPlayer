package be.sebo.besoplayer.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Au réveil de la télé, la chaîne regardée à la mise en veille repart seule (06/12/2026) : la Bravia arrête le
 * lecteur à la veille, et BesoPlayer revenait au premier plan avec une chaîne à l'arrêt.
 */
class RepriseReveilTest {

    private val tf1 = "live_tf1"
    private val m6 = "live_m6"

    @Test
    fun directQuiJoueALaVeilleRepartAuReveil() {
        val r = RepriseReveil()
        assertEquals(tf1, r.veille(directEnCours = tf1, videoAffichee = tf1, maintenantMs = 1_000))
        r.reveil(maintenantMs = 3_600_000)
        assertEquals(tf1, r.aRelancer(videoAffichee = tf1, lecteurJoue = false, maintenantMs = 3_609_000))
    }

    @Test
    fun directArreteJusteAvantLaVeilleRepart() {
        // L'arrêt de la télé peut arriver avant l'annonce de l'écran éteint
        val r = RepriseReveil()
        r.directInterrompu(tf1, maintenantMs = 10_000)
        assertEquals(tf1, r.veille(directEnCours = null, videoAffichee = tf1, maintenantMs = 12_000))
        r.reveil(maintenantMs = 50_000)
        assertEquals(tf1, r.aRelancer(videoAffichee = tf1, lecteurJoue = false, maintenantMs = 59_000))
    }

    @Test
    fun directArreteBienAvantLaVeilleNeRepartPas() {
        // Pause ou arrêt voulus, puis veille bien plus tard : ce n'est pas « regardé à la veille »
        val r = RepriseReveil()
        r.directInterrompu(tf1, maintenantMs = 10_000)
        assertNull(r.veille(directEnCours = null, videoAffichee = tf1, maintenantMs = 10_000 + RepriseReveil.ARRET_AVANT_VEILLE_MAX_MS + 1))
        r.reveil(maintenantMs = 100_000)
        assertNull(r.aRelancer(videoAffichee = tf1, lecteurJoue = false, maintenantMs = 101_000))
    }

    @Test
    fun arretDUneAutreChaineNeComptePas() {
        // TF1 coupée par un changement de chaîne vers M6, M6 encore en chargement à la veille : M6 n'est pas TF1
        val r = RepriseReveil()
        r.directInterrompu(tf1, maintenantMs = 10_000)
        assertNull(r.veille(directEnCours = null, videoAffichee = m6, maintenantMs = 11_000))
    }

    @Test
    fun veilleSansDirectNeRelanceRien() {
        val r = RepriseReveil()
        assertNull(r.veille(directEnCours = null, videoAffichee = null, maintenantMs = 1_000))
        r.reveil(maintenantMs = 2_000)
        assertNull(r.aRelancer(videoAffichee = null, lecteurJoue = false, maintenantMs = 3_000))
    }

    @Test
    fun rienAvantLeReveilEtLaRepriseAttend() {
        // Appli encore visible pendant que l'écran s'éteint : on attend le réveil sans rien consommer
        val r = RepriseReveil()
        r.veille(directEnCours = tf1, videoAffichee = tf1, maintenantMs = 1_000)
        assertNull(r.aRelancer(videoAffichee = tf1, lecteurJoue = false, maintenantMs = 2_000))
        assertEquals(tf1, r.retenu)
        r.reveil(maintenantMs = 5_000)
        assertEquals(tf1, r.aRelancer(videoAffichee = tf1, lecteurJoue = false, maintenantMs = 6_000))
    }

    @Test
    fun auDelaDeLaFenetreOnOublie() {
        val r = RepriseReveil()
        r.veille(directEnCours = tf1, videoAffichee = tf1, maintenantMs = 1_000)
        r.reveil(maintenantMs = 10_000)
        assertNull(r.aRelancer(videoAffichee = tf1, lecteurJoue = false, maintenantMs = 10_000 + RepriseReveil.FENETRE_REVEIL_MS + 1))
        assertNull(r.retenu)
    }

    @Test
    fun autreVideoLanceeEntreTempsNeRepartPas() {
        val r = RepriseReveil()
        r.veille(directEnCours = tf1, videoAffichee = tf1, maintenantMs = 1_000)
        r.reveil(maintenantMs = 10_000)
        assertNull(r.aRelancer(videoAffichee = m6, lecteurJoue = false, maintenantMs = 11_000))
    }

    @Test
    fun lecteurQuiJoueDejaNeRepartPas() {
        val r = RepriseReveil()
        r.veille(directEnCours = tf1, videoAffichee = tf1, maintenantMs = 1_000)
        r.reveil(maintenantMs = 10_000)
        assertNull(r.aRelancer(videoAffichee = tf1, lecteurJoue = true, maintenantMs = 11_000))
    }

    @Test
    fun uneSeuleRelanceParReveil() {
        val r = RepriseReveil()
        r.veille(directEnCours = tf1, videoAffichee = tf1, maintenantMs = 1_000)
        r.reveil(maintenantMs = 10_000)
        assertEquals(tf1, r.aRelancer(videoAffichee = tf1, lecteurJoue = false, maintenantMs = 11_000))
        // Retour suivant dans l'appli (après une autre appli) : plus rien
        assertNull(r.aRelancer(videoAffichee = tf1, lecteurJoue = false, maintenantMs = 12_000))
    }

    @Test
    fun nouvelleVeilleRemplaceLaPrecedente() {
        val r = RepriseReveil()
        r.veille(directEnCours = tf1, videoAffichee = tf1, maintenantMs = 1_000)
        r.reveil(maintenantMs = 2_000)
        // Rallumée puis remise en veille sans revenir dans l'appli, rien ne joue : plus rien à reprendre
        assertNull(r.veille(directEnCours = null, videoAffichee = tf1, maintenantMs = 60_000))
        r.reveil(maintenantMs = 70_000)
        assertNull(r.aRelancer(videoAffichee = tf1, lecteurJoue = false, maintenantMs = 71_000))
    }

    @Test
    fun reglageEteintOublieLeDirectRetenu() {
        // Réglage éteint entre la veille et le retour dans l'appli : rien ne repart
        val r = RepriseReveil()
        r.veille(directEnCours = tf1, videoAffichee = tf1, maintenantMs = 1_000)
        r.reveil(maintenantMs = 10_000)
        r.oublier()
        assertNull(r.retenu)
        assertNull(r.aRelancer(videoAffichee = tf1, lecteurJoue = false, maintenantMs = 11_000))
    }

    @Test
    fun apresOublierLaVeilleSuivanteRetientDeNouveau() {
        // Réglage rallumé : la veille suivante retient de nouveau la chaîne qui joue
        val r = RepriseReveil()
        r.veille(directEnCours = tf1, videoAffichee = tf1, maintenantMs = 1_000)
        r.oublier()
        assertEquals(m6, r.veille(directEnCours = m6, videoAffichee = m6, maintenantMs = 60_000))
        r.reveil(maintenantMs = 70_000)
        assertEquals(m6, r.aRelancer(videoAffichee = m6, lecteurJoue = false, maintenantMs = 71_000))
    }
}
