package com.example.besoplayer.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "epg_channel_mappings")
data class EpgChannelMapping(
    @PrimaryKey
    val displayNameNormalized: String,
    val channelId: String
)
