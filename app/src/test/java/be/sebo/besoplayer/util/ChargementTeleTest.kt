package be.sebo.besoplayer.util

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.SinglePeriodTimeline
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Le vrai réglage du lecteur de la télé (13/12/2026, lot reserve-vod), avec le DefaultLoadControl de Media3 1.9.4
 * en dessous : un film de 45 min et une chaîne en direct, comme le lecteur les voit.
 */
@OptIn(UnstableApi::class)
class ChargementTeleTest {

    private val joueur = PlayerId.UNSET
    private var tasLibre = 400L * 1024 * 1024
    private var maintenant = 1_000_000L

    /** Film : durée connue, pas un direct (MP4 ou MKV lu par Media3). */
    private val film: Timeline = SinglePeriodTimeline(45 * 60_000_000L, true, false, false, null, MediaItem.EMPTY)
    /** Chaîne : flux TS sans fin, que Media3 marque comme direct. */
    private val direct: Timeline = SinglePeriodTimeline(C.TIME_UNSET, false, false, true, null, MediaItem.EMPTY)

    private fun chargement(plafond: Int = ReserveLecture.OCTETS_MAX) =
        ChargementTele(plafond, tasLibre = { tasLibre }, horloge = { maintenant }).also { it.onPrepared(joueur) }

    private fun params(t: Timeline, reserveS: Double, enRecharge: Boolean = false) = LoadControl.Parameters(
        joueur, t, MediaSource.MediaPeriodId(t.getUidOfPeriod(0)), 0L, (reserveS * 1_000_000).toLong(),
        1f, true, enRecharge, C.TIME_UNSET, C.TIME_UNSET
    )

    @After
    fun nettoyer() = ReserveLecture.leverFrein()

    @Test
    fun filmChargeJusquaDeuxMinutesEnContinu() {
        val c = chargement()
        assertTrue(c.shouldContinueLoading(params(film, 14.0)))
        assertTrue(c.shouldContinueLoading(params(film, 15.0)))  // avant : arrêt à 15 s
        assertTrue(c.shouldContinueLoading(params(film, 60.0)))
        assertTrue(c.shouldContinueLoading(params(film, 119.9)))
        assertFalse(c.shouldContinueLoading(params(film, 120.0)))
        // Repart dès qu'elle repasse sous 2 min (avant : attendait d'être redescendue à 5 s)
        assertTrue(c.shouldContinueLoading(params(film, 119.0)))
    }

    @Test
    fun directExactementCommeAvant() {
        val c = chargement()
        assertTrue(c.shouldContinueLoading(params(direct, 2.0)))
        assertTrue(c.shouldContinueLoading(params(direct, 14.9)))
        assertFalse(c.shouldContinueLoading(params(direct, 15.0)))
        assertFalse(c.shouldContinueLoading(params(direct, 10.0)))
        assertFalse(c.shouldContinueLoading(params(direct, 5.0)))
        assertTrue(c.shouldContinueLoading(params(direct, 4.9)))
        assertTrue(c.shouldContinueLoading(params(direct, 10.0)))
    }

    @Test
    fun departEtRepriseApresUnArret() {
        val c = chargement()
        // Film : 1,5 s au départ et après un saut, 10 s après un arrêt
        assertFalse(c.shouldStartPlayback(params(film, 1.4)))
        assertTrue(c.shouldStartPlayback(params(film, 1.5)))
        assertFalse(c.shouldStartPlayback(params(film, 9.9, enRecharge = true)))
        assertTrue(c.shouldStartPlayback(params(film, 10.0, enRecharge = true)))
        // Direct : 1,5 s au départ, 3 s après un arrêt (comme avant)
        assertTrue(c.shouldStartPlayback(params(direct, 1.5)))
        assertFalse(c.shouldStartPlayback(params(direct, 2.9, enRecharge = true)))
        assertTrue(c.shouldStartPlayback(params(direct, 3.0, enRecharge = true)))
    }

    @Test
    fun memoireRameneLeFilmA15s() {
        val c = chargement()
        tasLibre = 40L * 1024 * 1024
        assertTrue(c.shouldContinueLoading(params(film, 14.0)))
        assertFalse(c.shouldContinueLoading(params(film, 15.0)))
        tasLibre = 400L * 1024 * 1024
        assertTrue(c.shouldContinueLoading(params(film, 15.0)))
        // Android signale un manque de mémoire : 5 min à 15 s au plus
        ReserveLecture.freiner(maintenant)
        assertFalse(c.shouldContinueLoading(params(film, 30.0)))
        assertTrue(c.shouldContinueLoading(params(film, 10.0)))
        maintenant += ReserveLecture.FREIN_MS
        assertTrue(c.shouldContinueLoading(params(film, 30.0)))
    }

    @Test
    fun plafondEnOctetsRespecte() {
        val c = chargement(plafond = 4 * C.DEFAULT_BUFFER_SEGMENT_SIZE)
        val allocateur = c.getAllocator(joueur)
        repeat(4) { allocateur.allocate() }
        assertFalse(c.shouldContinueLoading(params(film, 30.0)))
        assertFalse(c.shouldContinueLoading(params(direct, 2.0)))
        // Plafond atteint : Media3 laisse repartir même sous le seuil, pour ne pas rester bloqué
        assertTrue(c.shouldStartPlayback(params(film, 1.0, enRecharge = true)))
    }
}
