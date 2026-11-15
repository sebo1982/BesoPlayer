package com.example.besoplayer.data.model

import com.google.gson.annotations.SerializedName

data class TmdbResponse(
    @SerializedName("results") val results: List<TmdbItem>
)

data class TmdbItem(
    @SerializedName("id") val id: Int,
    @SerializedName("title") val title: String? = null,
    @SerializedName("name") val name: String? = null,
    @SerializedName("poster_path") val posterPath: String? = null,
    @SerializedName("backdrop_path") val backdropPath: String? = null,
    @SerializedName("overview") val overview: String? = null,
    @SerializedName("vote_average") val voteAverage: Double? = null,
    @SerializedName("release_date") val releaseDate: String? = null,
    @SerializedName("first_air_date") val firstAirDate: String? = null,
    @SerializedName("credits") val credits: TmdbCredits? = null,
    @SerializedName("original_title") val originalTitle: String? = null,
    @SerializedName("original_name") val originalName: String? = null
) {
    fun getDisplayName(): String = title ?: name ?: "Titre inconnu"
    fun getFullPosterUrl(): String? = if (posterPath != null) "https://image.tmdb.org/t/p/w500$posterPath" else null
    fun getFullBackdropUrl(): String? = if (backdropPath != null) "https://image.tmdb.org/t/p/w780$backdropPath" else null

    fun toPlaylistItem(isSeries: Boolean = false): PlaylistItem {
        return PlaylistItem(
            id = if (isSeries) "tmdb_show_${id}" else "tmdb_movie_${id}",
            title = getDisplayName(),
            url = "tmdb://$id",
            logo = getFullPosterUrl(),
            tmdbId = id.toString(),
            plot = overview,
            rating = voteAverage?.let { "%.1f".format(java.util.Locale.US, it) },
            releaseDate = releaseDate ?: firstAirDate
        )
    }
}

data class TmdbCredits(
    @SerializedName("cast") val cast: List<TmdbCast>? = null,
    @SerializedName("crew") val crew: List<TmdbCrew>? = null
)

data class TmdbCast(
    @SerializedName("name") val name: String
)

data class TmdbCrew(
    @SerializedName("name") val name: String,
    @SerializedName("job") val job: String
)
