package be.sebo.besoplayer.data.remote

import be.sebo.besoplayer.data.model.TmdbResponse
import com.google.gson.annotations.SerializedName
import retrofit2.http.GET
import retrofit2.http.Query

interface TmdbApiService {
    @GET("trending/movie/week")
    suspend fun getTrendingMovies(
        @Query("api_key") apiKey: String,
        @Query("language") language: String = "fr-FR"
    ): TmdbResponse

    @GET("trending/tv/week")
    suspend fun getTrendingSeries(
        @Query("api_key") apiKey: String,
        @Query("language") language: String = "fr-FR"
    ): TmdbResponse

    @GET("search/multi")
    suspend fun searchMulti(
        @Query("api_key") apiKey: String,
        @Query("query") query: String,
        @Query("language") language: String = "fr-FR"
    ): TmdbResponse

    // Recherche ciblée d'un film, avec son année si on la connaît (vidéos du téléphone)
    @GET("search/movie")
    suspend fun searchMovie(
        @Query("api_key") apiKey: String,
        @Query("query") query: String,
        @Query("year") year: Int? = null,
        @Query("language") language: String = "fr-FR",
        @Query("include_adult") includeAdult: Boolean = false
    ): TmdbResponse

    // Recherche ciblée d'une série, avec l'année de première diffusion si on la connaît
    @GET("search/tv")
    suspend fun searchTv(
        @Query("api_key") apiKey: String,
        @Query("query") query: String,
        @Query("first_air_date_year") firstAirDateYear: Int? = null,
        @Query("language") language: String = "fr-FR",
        @Query("include_adult") includeAdult: Boolean = false
    ): TmdbResponse

    @GET("find/{external_id}")
    suspend fun findByExternalId(
        @retrofit2.http.Path("external_id") externalId: String,
        @Query("api_key") apiKey: String,
        @Query("external_source") externalSource: String = "imdb_id",
        @Query("language") language: String = "fr-FR"
    ): TmdbFindResponse

    @GET("movie/{movie_id}")
    suspend fun getMovieDetails(
        @retrofit2.http.Path("movie_id") movieId: String,
        @Query("api_key") apiKey: String,
        @Query("language") language: String = "fr-FR",
        @Query("append_to_response") appendToResponse: String = "credits"
    ): be.sebo.besoplayer.data.model.TmdbItem

    @GET("tv/{tv_id}")
    suspend fun getTvDetails(
        @retrofit2.http.Path("tv_id") tvId: String,
        @Query("api_key") apiKey: String,
        @Query("language") language: String = "fr-FR",
        @Query("append_to_response") appendToResponse: String = "credits"
    ): be.sebo.besoplayer.data.model.TmdbItem

    // Recherche par acteur (10/12/2026, util/RechercheActeur) : les personnes d'un nom, puis la filmographie de l'une
    @GET("search/person")
    suspend fun searchPerson(
        @Query("api_key") apiKey: String,
        @Query("query") query: String,
        @Query("language") language: String = "fr-FR",
        @Query("include_adult") includeAdult: Boolean = false
    ): be.sebo.besoplayer.data.model.TmdbPersonnesReponse

    @GET("person/{person_id}/combined_credits")
    suspend fun getPersonCredits(
        @retrofit2.http.Path("person_id") personId: Int,
        @Query("api_key") apiKey: String,
        @Query("language") language: String = "fr-FR"
    ): be.sebo.besoplayer.data.model.TmdbCreditsPersonne
}

data class TmdbFindResponse(
    @SerializedName("movie_results") val movieResults: List<be.sebo.besoplayer.data.model.TmdbItem>,
    @SerializedName("tv_results") val tvResults: List<be.sebo.besoplayer.data.model.TmdbItem>
)
