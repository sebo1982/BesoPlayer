package com.example.besoplayer.data.model

import androidx.room.Entity

@Entity(
    tableName = "playback_progress",
    primaryKeys = ["profileId", "mediaId"]
)
data class PlaybackProgress(
    val profileId: String = "default",
    val mediaId: String,
    val positionMs: Long,
    val durationMs: Long,
    val lastUpdated: Long = System.currentTimeMillis(),
    val seriesTitle: String? = null,
    val tmdbId: String? = null
)
