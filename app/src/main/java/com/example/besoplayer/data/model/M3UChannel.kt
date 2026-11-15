package com.example.besoplayer.data.model

enum class ContentType {
    LIVE, MOVIE, SERIES
}

data class Channel(
    val id: String = "",
    val title: String,
    val url: String,
    val logo: String? = null,
    val group: String? = null,
    val contentType: ContentType = ContentType.LIVE,
    val isFavorite: Boolean = false
)