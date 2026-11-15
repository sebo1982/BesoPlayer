package com.example.besoplayer.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "radios")
data class RadioItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val url: String,
    val logo: String? = null,
    val group: String = "Mes Radios"
) {
    fun toPlaylistItem(): PlaylistItem = PlaylistItem(
        id = "radio_$id",
        title = name,
        url = url,
        logo = logo,
        group = group
    )
}