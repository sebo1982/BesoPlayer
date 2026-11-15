package com.example.besoplayer.data.model

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "epg_programs",
    primaryKeys = ["channelId", "startTime"]
)
data class EpgProgram(
    val channelId: String, // tvg-id from M3U or portal
    val title: String,
    val startTime: Long, // timestamp in ms
    val endTime: Long,   // timestamp in ms
    val description: String? = null
)
