package be.sebo.besoplayer.data.trakt

import retrofit2.Response
import retrofit2.http.*

interface TraktApiService {

    @POST("oauth/token")
    suspend fun getToken(
        @Body body: Map<String, String>
    ): Response<TraktTokenResponse>

    @POST("oauth/device/code")
    suspend fun getDeviceCode(
        @Body body: Map<String, String>
    ): Response<TraktDeviceCodeResponse>

    @POST("oauth/device/token")
    suspend fun getDeviceToken(
        @Body body: Map<String, String>
    ): Response<TraktTokenResponse>

    // Recherches : la clé de l'appli suffit (vérifié le 24/11/2026 : HTTP 200 sans accès de compte, 401 avec un
    // accès périmé). Un accès null n'est pas envoyé (Retrofit omet un en-tête null).
    @GET("search/{type}")
    suspend fun search(
        @Path("type") type: String,
        @Query("query") query: String,
        @Query("extended") extended: String = "full",
        @Header("Authorization") token: String? = null,
        @Header("trakt-api-key") clientId: String,
        @Header("trakt-api-version") apiVersion: String = "2"
    ): List<TraktSearchResponse>

    @GET("search/{id_type}/{id}")
    suspend fun searchById(
        @Path("id_type") idType: String, // trakt, imdb, tmdb, tvdb
        @Path("id") id: String,
        @Query("type") type: String, // movie, show, episode
        @Header("Authorization") token: String? = null,
        @Header("trakt-api-key") clientId: String,
        @Header("trakt-api-version") apiVersion: String = "2"
    ): List<TraktSearchResponse>

    @POST("scrobble/start")
    suspend fun startScrobble(
        @Body body: TraktScrobbleRequest,
        @Header("Authorization") token: String,
        @Header("trakt-api-key") clientId: String,
        @Header("trakt-api-version") apiVersion: String = "2"
    ): Response<Void>

    @POST("scrobble/pause")
    suspend fun pauseScrobble(
        @Body body: TraktScrobbleRequest,
        @Header("Authorization") token: String,
        @Header("trakt-api-key") clientId: String,
        @Header("trakt-api-version") apiVersion: String = "2"
    ): Response<Void>

    @POST("scrobble/stop")
    suspend fun stopScrobble(
        @Body body: TraktScrobbleRequest,
        @Header("Authorization") token: String,
        @Header("trakt-api-key") clientId: String,
        @Header("trakt-api-version") apiVersion: String = "2"
    ): Response<Void>

    // --- Historique (02/12/2026), doc officielle Sync et Shows ---

    /** Ajoute des films ou des épisodes à l'historique. Trakt ne refuse pas les doublons : vérifier avant. */
    @POST("sync/history")
    suspend fun addToHistory(
        @Body body: TraktHistoriqueDemande,
        @Header("Authorization") token: String,
        @Header("trakt-api-key") clientId: String,
        @Header("trakt-api-version") apiVersion: String = "2"
    ): Response<TraktHistoriqueReponse>

    /** Lectures d'un film dans l'historique ([id] = numéro Trakt) ; une liste vide si jamais vu. */
    @GET("sync/history/movies/{id}")
    suspend fun movieHistory(
        @Path("id") id: Int,
        @Query("limit") limit: Int = 1,
        @Header("Authorization") token: String,
        @Header("trakt-api-key") clientId: String,
        @Header("trakt-api-version") apiVersion: String = "2"
    ): Response<List<TraktHistoriqueLigne>>

    /** Épisodes vus d'une série ([id] = numéro Trakt), saisons masquées et épisodes spéciaux (saison 0) compris. */
    @GET("shows/{id}/progress/watched")
    suspend fun showWatchedProgress(
        @Path("id") id: Int,
        @Query("hidden") hidden: String = "true",
        @Query("specials") specials: String = "true",
        @Query("count_specials") countSpecials: String = "false",
        @Header("Authorization") token: String,
        @Header("trakt-api-key") clientId: String,
        @Header("trakt-api-version") apiVersion: String = "2"
    ): Response<TraktAvancementSerie>
}
