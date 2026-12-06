package be.sebo.besoplayer.data.remote

import com.google.gson.JsonElement
import com.google.gson.annotations.SerializedName
import okhttp3.ResponseBody
import retrofit2.http.GET
import retrofit2.http.Query

interface XtreamApiService {

    @GET("player_api.php")
    suspend fun authenticate(
        @Query("username") username: String,
        @Query("password") password: String
    ): JsonElement

    @GET("player_api.php")
    suspend fun getLiveCategories(
        @Query("username") username: String,
        @Query("password") password: String,
        @Query("action") action: String = "get_live_categories"
    ): JsonElement

    @GET("player_api.php")
    suspend fun getLiveStreams(
        @Query("username") username: String,
        @Query("password") password: String,
        @Query("action") action: String = "get_live_streams",
        @Query("category_id") categoryId: String? = null
    ): ResponseBody

    @GET("player_api.php")
    suspend fun getVodCategories(
        @Query("username") username: String,
        @Query("password") password: String,
        @Query("action") action: String = "get_vod_categories"
    ): JsonElement

    @GET("player_api.php")
    suspend fun getVodStreams(
        @Query("username") username: String,
        @Query("password") password: String,
        @Query("action") action: String = "get_vod_streams",
        @Query("category_id") categoryId: String? = null
    ): ResponseBody

    @GET("player_api.php")
    suspend fun getSeriesCategories(
        @Query("username") username: String,
        @Query("password") password: String,
        @Query("action") action: String = "get_series_categories"
    ): JsonElement

    @GET("player_api.php")
    suspend fun getSeries(
        @Query("username") username: String,
        @Query("password") password: String,
        @Query("action") action: String = "get_series",
        @Query("category_id") categoryId: String? = null
    ): ResponseBody

    @GET("player_api.php")
    suspend fun getSeriesInfo(
        @Query("username") username: String,
        @Query("password") password: String,
        @Query("action") action: String = "get_series_info",
        @Query("series_id") seriesId: Any
    ): JsonElement

    @GET("player_api.php")
    suspend fun getSeriesInfoFallback(
        @Query("username") username: String,
        @Query("password") password: String,
        @Query("action") action: String = "get_series_info",
        @Query("id") seriesId: Any
    ): JsonElement

    @GET("player_api.php")
    suspend fun getVodInfo(
        @Query("username") username: String,
        @Query("password") password: String,
        @Query("action") action: String = "get_vod_info",
        @Query("vod_id") vodId: Any
    ): JsonElement

    @GET("player_api.php")
    suspend fun getVodInfoFallback(
        @Query("username") username: String,
        @Query("password") password: String,
        @Query("action") action: String = "get_vod_info",
        @Query("id") vodId: Any
    ): JsonElement

    @GET("player_api.php")
    suspend fun getShortEpg(
        @Query("username") username: String,
        @Query("password") password: String,
        @Query("action") action: String = "get_short_epg",
        @Query("stream_id") streamId: Int
    ): XtreamEpgResponse

    @GET("player_api.php")
    suspend fun getSimpleDataTable(
        @Query("username") username: String,
        @Query("password") password: String,
        @Query("action") action: String = "get_simple_data_table",
        @Query("stream_id") streamId: String
    ): JsonElement
}

data class XtreamAuthResponse(val user_info: XtreamUserInfo?, val server_info: XtreamServerInfo?)
data class XtreamUserInfo(
    val username: String?,
    val password: String?,
    val message: String?,
    val auth: Int?,
    val status: String?,
    val exp_date: String?,
    @SerializedName("is_trial") val isTrial: String? = null,
    @SerializedName("active_cons") val activeCons: String? = null,
    @SerializedName("max_connections") val maxConnections: String? = null,
    @SerializedName("created_at") val createdAt: String? = null,
    @SerializedName("allowed_output_formats") val allowedOutputFormats: List<String>? = null
)
data class XtreamServerInfo(
    val url: String?,
    val port: String?,
    @SerializedName("https_port") val httpsPort: String? = null,
    @SerializedName("server_protocol") val serverProtocol: String? = null,
    val timezone: String? = null,
    val time_now: String? = null,
    val timestamp_now: Any? = null
)

data class XtreamCategory(
    @SerializedName("category_id", alternate = ["id"]) val category_id: Any?,
    @SerializedName("category_name", alternate = ["name"]) val category_name: String?,
    @SerializedName("parental_control") val parental_control: Int? = 0
)

data class XtreamLiveStream(
    val name: String?,
    @SerializedName("stream_id") val stream_id: Any?,
    val stream_icon: String?,
    val category_id: Any?,
    @SerializedName("epg_channel_id") val epg_channel_id: String?,
    @SerializedName("tv_archive") val tvArchive: Any? = null,
    @SerializedName("tv_archive_duration") val tvArchiveDuration: Any? = null,
    val url: String? = null
)

data class XtreamVodStream(
    val name: String?,
    @SerializedName("stream_id") val stream_id: Any?,
    val stream_icon: String?,
    val category_id: Any?,
    val container_extension: String?,
    @SerializedName("tmdb_id") val tmdb_id: Any? = null,
    @SerializedName("rating_5based") val rating: Any? = null,
    val url: String? = null
)

data class XtreamSeries(
    val name: String?,
    @SerializedName("series_id", alternate = ["id"]) val series_id: Any?,
    val cover: String?,
    val category_id: Any?,
    @SerializedName("tmdb_id") val tmdb_id: Any? = null,
    val url: String? = null
)

data class XtreamSeriesInfoResponse(
    val seasons: List<XtreamSeason>?,
    val episodes: JsonElement?, // Utilisation de JsonElement pour gérer Map ou List
    val info: XtreamSeriesDetails?
)

data class XtreamVodInfoResponse(
    val info: XtreamVodDetails?,
    val movie_data: XtreamVodData?
)

data class XtreamVodDetails(
    val name: String?,
    val movie_image: String?,
    val plot: String?,
    val rating: String?,
    val releasedate: String?,
    val director: String?,
    val cast: String?,
    val genre: String?
)

data class XtreamVodData(
    val stream_id: Any?,
    val container_extension: String?
)

data class XtreamSeason(
    @SerializedName("season_number", alternate = ["num"]) val season_number: Any?,
    val name: String?
)

data class XtreamEpisode(
    val id: Any? = null,
    @SerializedName("stream_id") val stream_id: Any? = null,
    @SerializedName("episode_id") val episode_id: Any? = null,
    @SerializedName("episode_num", alternate = ["num"]) val episode_num: Any?,
    val title: String?,
    @SerializedName("container_extension") val container_extension: Any?,
    val info: com.google.gson.JsonElement?
)

data class XtreamEpisodeInfo(
    @SerializedName("movie_image") val movie_image: String?,
    val duration: String?
)

data class XtreamSeriesDetails(
    val name: String?,
    val cover: String?,
    val plot: String?,
    val cast: String? = null,
    val director: String? = null,
    val genre: String? = null,
    @SerializedName("releaseDate", alternate = ["releasedate"]) val releaseDate: String? = null,
    val last_modified: String? = null,
    val rating: String? = null
)

data class XtreamEpgResponse(val epg_listings: List<XtreamEpgItem>?)
data class XtreamEpgItem(val title: String?, val start: String?, val end: String?)
