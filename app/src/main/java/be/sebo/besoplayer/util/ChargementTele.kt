package be.sebo.besoplayer.util

import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.upstream.DefaultAllocator

/**
 * Réserve du lecteur sur la télé (13/12/2026, lot reserve-vod ; règles et raisons dans util/ReserveLecture).
 *
 * Bâti sur le réglage officiel de Media3 1.9.4 (DefaultLoadControl), réglé pour les films et épisodes : 2 min visées,
 * remplies en continu (minimum = maximum), départ 1,5 s, reprise 10 s après un arrêt, plafond en octets.
 * Pour une chaîne en direct, deux règles de plus redonnent exactement le comportement d'avant (5 s / 15 s, reprise
 * 3 s). Le plafond en octets, le départ et ce que Media3 décide lui-même restent ceux du réglage officiel.
 * Médias locaux (fichiers) : réglages d'avant (5 s / 15 s, 1,5 s, 3 s), par les valeurs « lecture locale ».
 * Tout se passe sur le fil de lecture de Media3, avec un seul lecteur : fenêtre et période réutilisées sans verrou.
 */
@UnstableApi
class ChargementTele(
    plafondOctets: Int,
    private val tasLibre: () -> Long = {
        val r = Runtime.getRuntime()
        r.maxMemory() - (r.totalMemory() - r.freeMemory())
    },
    private val horloge: () -> Long = { SystemClock.elapsedRealtime() }
) : DefaultLoadControl(
    DefaultAllocator(/* trimOnReset = */ true, C.DEFAULT_BUFFER_SEGMENT_SIZE),
    /* minBufferMs = */ ReserveLecture.VOD_MAX_MS,
    /* minBufferForLocalPlaybackMs = */ ReserveLecture.DIRECT_MIN_MS,
    /* maxBufferMs = */ ReserveLecture.VOD_MAX_MS,
    /* maxBufferForLocalPlaybackMs = */ ReserveLecture.DIRECT_MAX_MS,
    /* bufferForPlaybackMs = */ ReserveLecture.DEPART_MS,
    /* bufferForPlaybackForLocalPlaybackMs = */ ReserveLecture.DEPART_MS,
    /* bufferForPlaybackAfterRebufferMs = */ ReserveLecture.VOD_REPRISE_MS,
    /* bufferForPlaybackAfterRebufferForLocalPlaybackMs = */ ReserveLecture.DIRECT_REPRISE_MS,
    /* targetBufferBytes = */ plafondOctets,
    /* prioritizeTimeOverSizeThresholds = */ false, // le plafond en octets passe avant la durée (mémoire de la télé)
    /* prioritizeTimeOverSizeThresholdsForLocalPlayback = */ false,
    /* backBufferDurationMs = */ 0, // pas de réserve arrière sur la télé (comme avant)
    /* retainBackBufferFromKeyframe = */ false
) {

    private val fenetre = Timeline.Window()
    private val periode = Timeline.Period()
    /** Élan du direct (règle 5 s / 15 s). */
    private var directCharge = false

    override fun onPrepared(playerId: PlayerId) {
        super.onPrepared(playerId)
        directCharge = false
    }

    override fun shouldContinueLoading(parameters: LoadControl.Parameters): Boolean {
        // Toujours demander au réglage officiel : il tient le plafond en octets et son propre état
        val base = super.shouldContinueLoading(parameters)
        val reserveUs = parameters.bufferedDurationUs
        BoiteNoire.noterReserve(reserveUs / 1_000)
        if (!estVod(parameters)) {
            directCharge = ReserveLecture.chargerDirect(directCharge, reserveUs, parameters.playbackSpeed)
            return base && directCharge
        }
        if (!base) return false
        if (reserveUs < ReserveLecture.DIRECT_MAX_US) return true
        return ReserveLecture.vodPeutAllerAuDela(reserveUs, tasLibre(), ReserveLecture.freine(horloge()))
    }

    override fun shouldStartPlayback(parameters: LoadControl.Parameters): Boolean {
        // Départ, saut dans la vidéo, film ou épisode : réglage officiel (1,5 s ; 10 s après un arrêt)
        if (!parameters.rebuffering || estVod(parameters)) return super.shouldStartPlayback(parameters)
        // Direct après un arrêt : 3 s comme avant (ou ce que le réglage officiel accepte déjà, plafond compris)
        val reserveLectureUs =
            Util.getPlayoutDurationForMediaDuration(parameters.bufferedDurationUs, parameters.playbackSpeed)
        val decalage = parameters.targetLiveOffsetUs.takeIf { it != C.TIME_UNSET }
        return ReserveLecture.repriseDirectAtteinte(reserveLectureUs, decalage) || super.shouldStartPlayback(parameters)
    }

    private fun estVod(parameters: LoadControl.Parameters): Boolean {
        val chronologie = parameters.timeline
        if (chronologie.isEmpty) return false
        val index = chronologie.getIndexOfPeriod(parameters.mediaPeriodId.periodUid)
        if (index == C.INDEX_UNSET) return false
        chronologie.getPeriod(index, periode)
        chronologie.getWindow(periode.windowIndex, fenetre)
        val vod = ReserveLecture.estVod(fenetre.durationUs, fenetre.isLive(), fenetre.isPlaceholder)
        // Durée de la vidéo, pour dire en secondes l'avance de la réserve sur le stockage (util/ReserveDisque)
        if (vod) ReserveDisqueRegles.dureeCouranteMs = fenetre.durationUs / 1_000
        return vod
    }
}
