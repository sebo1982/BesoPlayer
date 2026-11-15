package com.example.besoplayer.data.model

data class PlaylistItem(
    val title: String,
    val url: String,
    val logo: String? = null,
    val group: String? = null,
    val id: String = url,
    val tvgId: String? = null,
    val isLocked: Boolean = false,
    val isRadio: Boolean = false,
    val isLive: Boolean = false,
    val isMovie: Boolean = false,
    val isSeries: Boolean = false,
    val isFolder: Boolean = false,
    val type: String? = null,
    val epgId: String? = null,
    val tmdbId: String? = null,
    val imdbId: String? = null,
    val seriesId: String? = null, // ID technique de la série (Xtream/Stalker)
    val seriesTitle: String? = null, // Nom de la série mère pour les épisodes
    val plot: String? = null,
    val rating: String? = null,
    val cast: String? = null,
    val director: String? = null,
    val releaseDate: String? = null,
    val categoryId: String? = null,
    val accountId: Long? = null,
    val catchup: String? = null,
    val catchupDays: Int? = null,
    val catchupSource: String? = null,
    val seasonNumber: String? = null
)
