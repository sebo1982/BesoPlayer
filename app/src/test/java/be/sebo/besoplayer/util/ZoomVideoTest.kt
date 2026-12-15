package be.sebo.besoplayer.util

import be.sebo.besoplayer.util.ZoomVideo.Cadre
import be.sebo.besoplayer.util.ZoomVideo.Cran
import be.sebo.besoplayer.util.ZoomVideo.Etat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** Zoom au pincement sur la vidéo du téléphone (15/12/2026) : 100 à 400 %, cran à l'écran rempli, image bornée. */
class ZoomVideoTest {

    private val precision = 0.01f

    // S25 couché : 2340 x 1080 ; une vidéo 16:9 y fait 1920 x 1080 à 100 % (bandes noires à gauche et à droite)
    private val ecranL = 2340f
    private val ecranH = 1080f
    private val seize9 = Cadre(ecranL, ecranH, 1920f, 1080f)
    private val quatre3 = Cadre(ecranL, ecranH, 1440f, 1080f)
    private val cinemascope = Cadre(ecranL, ecranH, 2340f, 979f)
    private val etire = Cadre(ecranL, ecranH, ecranL, ecranH)

    @Test
    fun leCadreEstRameneA100PourcentEtLimiteALEcran() {
        // Cadre de la vidéo lu pendant un zoom à 200 % : 3840 x 2160 -> 1920 x 1080 à 100 %
        val c = ZoomVideo.cadre(ecranL, ecranH, 3840f, 2160f, 2f)
        assertNotNull(c)
        assertEquals(1920f, c!!.largeurImage, precision)
        assertEquals(1080f, c.hauteurImage, precision)
        // « Plein écran (Zoom) » : le cadre déborde de l'écran, l'image visible est l'écran
        val zoom = ZoomVideo.cadre(ecranL, ecranH, 2340f, 1316f, 1f)!!
        assertEquals(ecranH, zoom.hauteurImage, precision)
        // Vidéo pas encore affichée : l'écran entier ; écran vide : rien
        assertEquals(ecranL, ZoomVideo.cadre(ecranL, ecranH, 0f, 0f, 1f)!!.largeurImage, precision)
        assertNull(ZoomVideo.cadre(0f, 0f, 1920f, 1080f, 1f))
    }

    @Test
    fun ecranRempliSelonLeFormatDeLImage() {
        assertEquals(2340f / 1920f, ZoomVideo.echelleEcranRempli(seize9), precision)
        assertEquals(2340f / 1440f, ZoomVideo.echelleEcranRempli(quatre3), precision)
        assertEquals(1080f / 979f, ZoomVideo.echelleEcranRempli(cinemascope), precision)
        assertEquals(1f, ZoomVideo.echelleEcranRempli(etire), precision)
    }

    @Test
    fun lEchelleResteEntre100Et400Pourcent() {
        val rempli = ZoomVideo.echelleEcranRempli(seize9)
        assertEquals(1f, ZoomVideo.avecCrans(0.3f, rempli), precision)
        assertEquals(4f, ZoomVideo.avecCrans(9f, rempli), precision)
        assertEquals(2.5f, ZoomVideo.avecCrans(2.5f, rempli), precision)
    }

    @Test
    fun leCranDeLEcranRempliAttireLEchelle() {
        val rempli = ZoomVideo.echelleEcranRempli(seize9) // 121,9 %
        assertEquals(rempli, ZoomVideo.avecCrans(1.17f, rempli), 0f)
        assertEquals(rempli, ZoomVideo.avecCrans(1.27f, rempli), 0f)
        assertEquals(1.35f, ZoomVideo.avecCrans(1.35f, rempli), precision)
        assertEquals(Cran.ECRAN_REMPLI, ZoomVideo.cran(ZoomVideo.avecCrans(1.2f, rempli), rempli))
        assertNull(ZoomVideo.cran(1.35f, rempli))
    }

    @Test
    fun onRevientToujoursA100Pourcent() {
        // Même quand l'écran rempli est tout proche de 100 % (les 2 crans se partagent la distance à mi-chemin)
        var rempli = 1f
        while (rempli <= 4f) {
            assertEquals("écran rempli à $rempli", 1f, ZoomVideo.avecCrans(1f, rempli), 0f)
            assertEquals("écran rempli à $rempli", Cran.CENT, ZoomVideo.cran(ZoomVideo.avecCrans(1f, rempli), rempli))
            rempli += 0.01f
        }
        // Écran rempli à 103 % : 101 % revient à 100 %, 102 % va au cran
        assertEquals(1f, ZoomVideo.avecCrans(1.01f, 1.03f), 0f)
        assertEquals(1.03f, ZoomVideo.avecCrans(1.02f, 1.03f), 0f)
        // Image déjà au format de l'écran : un seul cran, 100 %
        assertEquals(1f, ZoomVideo.avecCrans(1.05f, 1f), 0f)
        assertNull(ZoomVideo.cran(1.2f, 1f))
    }

    @Test
    fun a100PourcentLImageNeBougePas() {
        for (cadre in listOf(seize9, quatre3, cinemascope, etire)) {
            val e = ZoomVideo.borner(Etat(1f, -300f, 250f), cadre)
            assertEquals(0f, e.decalageX, precision)
            assertEquals(0f, e.decalageY, precision)
        }
    }

    @Test
    fun lImageGrossitAutourDesDoigts() {
        // Pincement à 200 % autour d'un point de l'image : ce point reste sous les doigts
        val doigtsX = 1500f
        val doigtsY = 600f
        val e = ZoomVideo.pincer(ZoomVideo.NEUTRE, 2f, doigtsX, doigtsY, doigtsX, doigtsY, seize9)
        assertEquals(2f, e.echelle, 0f)
        assertEquals(doigtsX, e.decalageX + doigtsX * 2f, precision)
        assertEquals(doigtsY, e.decalageY + doigtsY * 2f, precision)
    }

    @Test
    fun lImageSuitLesDoigts() {
        val depart = ZoomVideo.borner(Etat(3f, -2340f, -1080f), seize9)
        val e = ZoomVideo.pincer(depart, 3f, 1000f, 500f, 1100f, 450f, seize9)
        assertEquals(depart.decalageX + 100f, e.decalageX, precision)
        assertEquals(depart.decalageY - 50f, e.decalageY, precision)
    }

    @Test
    fun jamaisDeBandeNoireDUnCoteQuandLAutreBordSort() {
        val hasard = Random(20261215)
        repeat(5_000) {
            val cadre = listOf(seize9, quatre3, cinemascope, etire)[hasard.nextInt(4)]
            val e = ZoomVideo.borner(
                Etat(1f + hasard.nextFloat() * 3f, hasard.nextFloat() * 20_000f - 15_000f, hasard.nextFloat() * 10_000f - 7_000f),
                cadre
            )
            verifierAxe(e.decalageX, e.echelle, cadre.largeurEcran, cadre.largeurImage)
            verifierAxe(e.decalageY, e.echelle, cadre.hauteurEcran, cadre.hauteurImage)
        }
    }

    private fun verifierAxe(decalage: Float, echelle: Float, ecran: Float, image: Float) {
        val debut = decalage + echelle * (ecran - image) / 2f
        val fin = debut + echelle * image
        if (echelle * image <= ecran) {
            // Plus petite que l'écran : centrée
            assertEquals(ecran / 2f, (debut + fin) / 2f, 0.5f)
        } else {
            // Plus grande : elle couvre l'écran
            assertTrue("début $debut", debut <= 0.5f)
            assertTrue("fin $fin", fin >= ecran - 0.5f)
        }
        // La vue du lecteur couvre toujours l'écran
        assertTrue(decalage <= 0.5f)
        assertTrue(decalage + echelle * ecran >= ecran - 0.5f)
    }

    @Test
    fun recentrerEstToujoursPermis() {
        for (cadre in listOf(seize9, quatre3, cinemascope, etire)) {
            for (echelle in listOf(1f, 1.2f, 1.6f, 2f, 3.3f, 4f)) {
                val e = ZoomVideo.recentrer(Etat(echelle, -50f, -70f), cadre.largeurEcran, cadre.hauteurEcran)
                assertEquals(e, ZoomVideo.borner(e, cadre))
            }
        }
    }

    @Test
    fun lesSousTitresRestentALeurPlaceDe100Pourcent() {
        // Sous-titres dans le cadre de la vidéo 16:9 : coin à (210, 0) à 100 %, (420, 0) dans la vue agrandie à 200 %
        val e = ZoomVideo.borner(Etat(2f, -1500f, -700f), seize9)
        val t = ZoomVideo.sousTitres(e, 420f, 0f)
        assertEquals(0.5f, t.echelle, 0f)
        // Coin affiché = place de la vue agrandie + coin dans la vue + translation = coin à 100 %
        assertEquals(210f, e.decalageX + 420f + t.translationX, precision)
        assertEquals(0f, e.decalageY + 0f + t.translationY, precision)
        // Sans zoom : rien ne change
        val neutre = ZoomVideo.sousTitres(ZoomVideo.NEUTRE, 210f, 0f)
        assertEquals(1f, neutre.echelle, 0f)
        assertEquals(0f, neutre.translationX, 0f)
        assertEquals(0f, neutre.translationY, 0f)
    }

    @Test
    fun repereAfficheLePourcentage() {
        val rempli = ZoomVideo.echelleEcranRempli(seize9)
        assertEquals("Zoom 150 %", ZoomVideo.repere(1.5f, rempli))
        assertEquals("Zoom 100 %", ZoomVideo.repere(1f, rempli))
        assertEquals("Zoom 122 % · écran rempli", ZoomVideo.repere(rempli, rempli))
    }

    @Test
    fun taillesEntieresDeLaVueAgrandie() {
        assertEquals(2925, ZoomVideo.taille(Etat(1.25f), 2340))
        assertEquals(1080, ZoomVideo.taille(ZoomVideo.NEUTRE, 1080))
    }
}
