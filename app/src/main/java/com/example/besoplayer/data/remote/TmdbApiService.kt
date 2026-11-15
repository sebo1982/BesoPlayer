package com.example.besoplayer.data.remote

import com.example.besoplayer.data.model.TmdbResponse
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
    ): com.example.besoplayer.data.model.TmdbItem

    @GET("tv/{tv_id}")
    suspend fun getTvDetails(
        @retrofit2.http.Path("tv_id") tvId: String,
        @Query("api_key") apiKey: String,
        @Query("language") language: String = "fr-FR",
        @Query("append_to_response") appendToResponse: String = "credits"
    ): com.example.besoplayer.data.model.TmdbItem
}

data class TmdbFindResponse(
    @SerializedName("movie_results") val movieResults: List<com.example.besoplayer.data.model.TmdbItem>,
    @SerializedName("tv_results") val tvResults: List<com.example.besoplayer.data.model.TmdbItem>
)
