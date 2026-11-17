package com.example.besoplayer.ui

import com.example.besoplayer.data.model.PlaybackProgress
import org.junit.Assert.assertEquals
import org.junit.Test

/** Repère "vu" des listes : 90 %, même seuil que le prochain épisode (lot 4b5, 17/11/2026). */
class WatchStatusTest {
    private fun pr(pos: Long, duree: Long = 100_000L) = PlaybackProgress(mediaId = "m", positionMs = pos, durationMs = duree)

    @Test fun vuANonante() = assertEquals(WatchStatus.FINISHED, getWatchStatus(pr(90_000)))

    @Test fun enCoursJusteAvantNonante() = assertEquals(WatchStatus.PARTIAL, getWatchStatus(pr(89_999)))

    @Test fun moinsDeDixSecondesPasCommence() = assertEquals(WatchStatus.NONE, getWatchStatus(pr(5_000)))

    @Test fun sansProgression() = assertEquals(WatchStatus.NONE, getWatchStatus(null))
}
