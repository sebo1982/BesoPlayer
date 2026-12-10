package be.sebo.besoplayer.data.model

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
    @SerializedName("original_name") val originalName: String? = null,
    // Créateurs d'une série (fiche tv/{id}) : leurs visages sur la fiche (10/12/2026, util/RechercheActeur)
    @SerializedName("created_by") val createdBy: List<TmdbCreateur>? = null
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

// Numéro, photo et rôle gardés depuis le 10/12/2026 (util/RechercheActeur) : les visages de la fiche ouvrent la page de
// l'acteur. Avant, seul le nom était lu, joint en texte.
data class TmdbCast(
    @SerializedName("name") val name: String,
    @SerializedName("id") val id: Int? = null,
    @SerializedName("character") val character: String? = null,
    @SerializedName("profile_path") val profilePath: String? = null,
    @SerializedName("known_for_department") val knownForDepartment: String? = null,
    @SerializedName("gender") val gender: Int? = null
)

data class TmdbCrew(
    @SerializedName("name") val name: String,
    @SerializedName("job") val job: String,
    @SerializedName("id") val id: Int? = null,
    @SerializedName("profile_path") val profilePath: String? = null,
    @SerializedName("gender") val gender: Int? = null
)

data class TmdbCreateur(
    @SerializedName("id") val id: Int? = null,
    @SerializedName("name") val name: String? = null,
    @SerializedName("profile_path") val profilePath: String? = null,
    @SerializedName("gender") val gender: Int? = null
)

// ── Recherche par acteur (10/12/2026, util/RechercheActeur) ─────────────────────────────────────────────────────────

/** Réponse de search/person. */
data class TmdbPersonnesReponse(
    @SerializedName("results") val results: List<TmdbPersonne>? = null
)

/** Une personne : genre 1 = femme, 2 = homme ; known_for = ses œuvres les plus connues. */
data class TmdbPersonne(
    @SerializedName("id") val id: Int? = null,
    @SerializedName("name") val name: String? = null,
    @SerializedName("gender") val gender: Int? = null,
    @SerializedName("known_for_department") val knownForDepartment: String? = null,
    @SerializedName("popularity") val popularity: Double? = null,
    @SerializedName("profile_path") val profilePath: String? = null,
    @SerializedName("known_for") val knownFor: List<TmdbRole>? = null
)

/** Réponse de person/{id}/combined_credits : rôles (cast) et postes techniques (crew), films et séries mêlés. */
data class TmdbCreditsPersonne(
    @SerializedName("cast") val cast: List<TmdbRole>? = null,
    @SerializedName("crew") val crew: List<TmdbRole>? = null
)

/** Une ligne de filmographie : media_type « movie » (title, release_date) ou « tv » (name, first_air_date). */
data class TmdbRole(
    @SerializedName("id") val id: Int? = null,
    @SerializedName("media_type") val mediaType: String? = null,
    @SerializedName("title") val title: String? = null,
    @SerializedName("name") val name: String? = null,
    @SerializedName("original_title") val originalTitle: String? = null,
    @SerializedName("original_name") val originalName: String? = null,
    @SerializedName("release_date") val releaseDate: String? = null,
    @SerializedName("first_air_date") val firstAirDate: String? = null,
    @SerializedName("character") val character: String? = null,
    @SerializedName("job") val job: String? = null,
    @SerializedName("poster_path") val posterPath: String? = null,
    @SerializedName("genre_ids") val genreIds: List<Int>? = null,
    @SerializedName("vote_count") val voteCount: Int? = null,
    @SerializedName("episode_count") val episodeCount: Int? = null
)
