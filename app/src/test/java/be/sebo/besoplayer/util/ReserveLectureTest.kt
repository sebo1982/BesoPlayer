package be.sebo.besoplayer.util

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Règles de la réserve de la télé (13/12/2026, lot reserve-vod). */
class ReserveLectureTest {

    private val mo = 1024L * 1024

    @After
    fun nettoyer() = ReserveLecture.leverFrein()

    @Test
    fun plafondUnQuartDuTasEntreDeuxBornes() {
        assertEquals((128 * mo).toInt(), ReserveLecture.plafondOctets(512 * mo)) // Bravia (largeHeap)
        assertEquals((48 * mo).toInt(), ReserveLecture.plafondOctets(192 * mo))  // tas ordinaire d'une box de 2 Go
        assertEquals((32 * mo).toInt(), ReserveLecture.plafondOctets(64 * mo))   // jamais sous 32 Mo
        assertEquals((128 * mo).toInt(), ReserveLecture.plafondOctets(2048 * mo)) // jamais au-dessus de 128 Mo
    }

    @Test
    fun filmEpisodeOuReplaySeulementADureeConnue() {
        val inconnue = Long.MIN_VALUE + 1 // C.TIME_UNSET
        assertTrue(ReserveLecture.estVod(45 * 60_000_000L, direct = false, provisoire = false))
        assertFalse(ReserveLecture.estVod(inconnue, direct = false, provisoire = false)) // flux TS sans fin
        assertFalse(ReserveLecture.estVod(45 * 60_000_000L, direct = true, provisoire = false))
        assertFalse(ReserveLecture.estVod(45 * 60_000_000L, direct = false, provisoire = true))
        assertFalse(ReserveLecture.estVod(0L, direct = false, provisoire = false))
    }

    @Test
    fun directChargeSous5sEtSArreteA15s() {
        assertTrue(ReserveLecture.chargerDirect(false, 4_900_000L, 1f))
        assertTrue(ReserveLecture.chargerDirect(true, 10_000_000L, 1f))   // garde son élan
        assertFalse(ReserveLecture.chargerDirect(false, 10_000_000L, 1f)) // attend de repasser sous 5 s
        assertFalse(ReserveLecture.chargerDirect(true, 15_000_000L, 1f))
        assertFalse(ReserveLecture.chargerDirect(false, 5_000_000L, 1f))
        // Lecture accélérée x2 : le minimum passe à 10 s de média
        assertTrue(ReserveLecture.chargerDirect(false, 9_000_000L, 2f))
    }

    @Test
    fun filmAuDelaDe15sSeulementSiLaMemoireLePermet() {
        assertTrue(ReserveLecture.vodPeutAllerAuDela(10_000_000L, 0L, freine = true)) // sous 15 s : toujours
        assertTrue(ReserveLecture.vodPeutAllerAuDela(60_000_000L, 100 * mo, freine = false))
        assertFalse(ReserveLecture.vodPeutAllerAuDela(60_000_000L, 40 * mo, freine = false))
        assertFalse(ReserveLecture.vodPeutAllerAuDela(60_000_000L, 100 * mo, freine = true))
        assertTrue(ReserveLecture.vodPeutAllerAuDela(60_000_000L, 48 * mo, freine = false))
    }

    @Test
    fun repriseDuDirectA3s() {
        assertFalse(ReserveLecture.repriseDirectAtteinte(2_900_000L, null))
        assertTrue(ReserveLecture.repriseDirectAtteinte(3_000_000L, null))
        // Décalage visé de 4 s sur le direct : la moitié, 2 s, suffit (règle de Media3)
        assertTrue(ReserveLecture.repriseDirectAtteinte(2_100_000L, 4_000_000L))
        assertTrue(ReserveLecture.repriseDirectAtteinte(0L, 0L))
    }

    @Test
    fun freinDeCinqMinutesSurMemoireBasse() {
        assertTrue(ReserveLecture.doitFreiner(10))
        assertTrue(ReserveLecture.doitFreiner(15))
        assertFalse(ReserveLecture.doitFreiner(5))
        assertFalse(ReserveLecture.doitFreiner(20)) // simple passage en arrière-plan
        assertFalse(ReserveLecture.doitFreiner(40))
        assertFalse(ReserveLecture.freine(1_000L))
        ReserveLecture.freiner(1_000L)
        assertTrue(ReserveLecture.freine(1_000L + ReserveLecture.FREIN_MS - 1))
        assertFalse(ReserveLecture.freine(1_000L + ReserveLecture.FREIN_MS))
    }

    @Test
    fun reglagesAcceptesParMedia3() {
        // DefaultLoadControl refuse un minimum plus petit que le départ ou la reprise, ou un maximum plus petit que le minimum
        assertTrue(ReserveLecture.VOD_MAX_MS >= ReserveLecture.VOD_REPRISE_MS)
        assertTrue(ReserveLecture.VOD_REPRISE_MS >= ReserveLecture.DEPART_MS)
        assertTrue(ReserveLecture.DIRECT_MIN_MS >= ReserveLecture.DIRECT_REPRISE_MS)
        assertTrue(ReserveLecture.DIRECT_MAX_MS >= ReserveLecture.DIRECT_MIN_MS)
    }
}
