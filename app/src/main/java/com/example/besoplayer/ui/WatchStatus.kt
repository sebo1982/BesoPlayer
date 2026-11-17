package com.example.besoplayer.ui

import com.example.besoplayer.data.model.PlaybackProgress
import com.example.besoplayer.util.ProchainEpisode

enum class WatchStatus { NONE, PARTIAL, FINISHED }

fun getWatchStatus(progress: PlaybackProgress?): WatchStatus {
    if (progress == null) return WatchStatus.NONE
    // Vu à 90 % : même seuil que le prochain épisode de la fiche série (lot 4b5, 17/11/2026).
    return if (progress.positionMs >= progress.durationMs * ProchainEpisode.SEUIL_VU) WatchStatus.FINISHED
    else if (progress.positionMs > 10000) WatchStatus.PARTIAL
    else WatchStatus.NONE
}

fun getSeriesWatchStatus(episodesProgress: List<PlaybackProgress>?, seasonFilter: String? = null): WatchStatus {
    if (episodesProgress.isNullOrEmpty()) return WatchStatus.NONE
    
    // Si on a un filtre de saison, on ne garde QUE les épisodes qui mentionnent CETTE saison.
    val filteredProgress = if (seasonFilter != null && seasonFilter.isNotBlank()) {
        val sNum = seasonFilter.trim().toIntOrNull()?.toString() ?: seasonFilter.trim()
        val sPattern = "_s${sNum}_"
        episodesProgress.filter { it.mediaId.contains(sPattern, ignoreCase = true) }
    } else {
        episodesProgress
    }
    
    if (filteredProgress.isEmpty()) return WatchStatus.NONE
    
    val statuses = filteredProgress.map { getWatchStatus(it) }
    return if (statuses.all { it == WatchStatus.FINISHED }) WatchStatus.FINISHED
    else if (statuses.any { it != WatchStatus.NONE }) WatchStatus.PARTIAL
    else WatchStatus.NONE
}
