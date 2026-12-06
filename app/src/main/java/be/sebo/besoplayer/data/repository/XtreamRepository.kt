package be.sebo.besoplayer.data.repository

import android.util.Log
import be.sebo.besoplayer.data.model.*
import be.sebo.besoplayer.data.remote.*
import be.sebo.besoplayer.util.CacheManager
import com.google.gson.*
import com.google.gson.reflect.TypeToken
import com.google.gson.stream.JsonReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.*
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.io.*
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

@Singleton
class XtreamRepository @Inject constructor(
    private val dnsManager: be.sebo.besoplayer.data.network.DnsManager,
    private val cacheManager: CacheManager
) {

    private val _networkEvents = MutableSharedFlow<NetworkEvent>(extraBufferCapacity = 10)
    val networkEvents = _networkEvents.asSharedFlow()

    data class NetworkEvent(val url: String, val code: Int, val method: String = "GET")

    private val gson = GsonBuilder().setLenient().create()
    private val cookieStore = mutableMapOf<String, List<Cookie>>()

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .dns(dnsManager)
        .retryOnConnectionFailure(true)
        .addInterceptor { chain ->
            val originalRequest = chain.request()
            val host = originalRequest.url.host
            val scheme = originalRequest.url.scheme
            val referer = "$scheme://$host/"
            
            val request = originalRequest.newBuilder()
                .header("User-Agent", "Dalvik/2.1.0 (Linux; U; Android 14; 22101320G Build/UKQ1.231003.002)")
                .header("Connection", "close")
                .header("Referer", referer)
                .header("Accept-Language", "en-US,en;q=0.5")
                .build()
            
            val response = chain.proceed(request)
            _networkEvents.tryEmit(NetworkEvent(originalRequest.url.toString(), response.code, originalRequest.method))
            response
        }
        .cookieJar(object : CookieJar {
            override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
                cookieStore[url.host] = cookies
            }
            override fun loadForRequest(url: HttpUrl): List<Cookie> {
                return cookieStore[url.host] ?: emptyList()
            }
        })
        .build()

    private val serviceCache = mutableMapOf<String, XtreamApiService>()

    private fun getCacheKey(baseUrl: String, user: String, pass: String): String {
        return "xtream_${baseUrl.hashCode()}_${user.hashCode()}_${pass.hashCode()}"
    }

    fun clearCache() {
        serviceCache.clear()
        cacheManager.clear()
    }

    private fun createService(baseUrl: String): XtreamApiService {
        val cleanBaseUrl = if (baseUrl.endsWith("/")) baseUrl else "$baseUrl/"
        serviceCache[cleanBaseUrl]?.let { return it }

        val newService = Retrofit.Builder()
            .baseUrl(cleanBaseUrl)
            .client(client)
            .addConverterFactory(GsonConverterFactory.create(gson))
            .build()
            .create(XtreamApiService::class.java)

        serviceCache[cleanBaseUrl] = newService
        return newService
    }

    /**
     * Optimized fetch for LARGE lists using streaming.
     */
    private suspend fun <T> fetchLargeData(
        key: String,
        fetchFunction: suspend () -> ResponseBody,
        typeToken: TypeToken<T>
    ): Result<T> = withContext(Dispatchers.IO) {
        val cacheKey = "api_$key"
        
        // 1. Try cache
        try {
            if (isRecent(cacheKey)) {
                val cached = cacheManager.loadCacheStream(cacheKey, typeToken)
                if (cached != null) return@withContext Result.success(cached)
            }
        } catch (e: Exception) {
            Log.w("XtreamRepository", "Cache read failed for $cacheKey: ${e.message}")
        }

        // 2. Fetch from network
        var attempt = 0
        while (attempt < 3) {
            try {
                val responseBody = fetchFunction()
                
                // Stream response directly to cache file
                cacheManager.putStream(cacheKey, responseBody.byteStream())
                
                // Parse from cache file (already streamed)
                val parsed = cacheManager.loadCacheStream(cacheKey, typeToken)
                return@withContext if (parsed != null) {
                    Result.success(parsed)
                } else {
                    Result.failure(Exception("Parsing failed for $cacheKey"))
                }
            } catch (e: Exception) {
                attempt++
                if (attempt < 3) {
                    val delay = attempt * 2000L
                    kotlinx.coroutines.delay(delay)
                } else {
                    return@withContext Result.failure(e)
                }
            }
        }
        Result.failure(Exception("Failed after 3 attempts"))
    }

    /**
     * Fetch for SMALL data using JsonElement.
     */
    private suspend fun <T> fetchSmallData(
        key: String,
        fetchFunction: suspend () -> JsonElement,
        parseFunction: (JsonElement) -> T?
    ): Result<T> = withContext(Dispatchers.IO) {
        val cacheKey = "api_$key"
        
        val cached = cacheManager.loadCache(cacheKey, object : TypeToken<JsonElement>() {})
        if (cached != null && isRecent(cacheKey)) {
            val parsed = parseFunction(cached)
            if (parsed != null) return@withContext Result.success(parsed)
        }

        var attempt = 0
        while (attempt < 3) {
            try {
                val json = fetchFunction()
                cacheManager.saveCache(cacheKey, json)
                val parsed = parseFunction(json) ?: return@withContext Result.failure(Exception("Parsing failed"))
                return@withContext Result.success(parsed)
            } catch (e: Exception) {
                attempt++
                if (attempt < 3) {
                    kotlinx.coroutines.delay(attempt * 1000L)
                } else {
                    return@withContext Result.failure(e)
                }
            }
        }
        Result.failure(Exception("Failed after 3 attempts"))
    }

    private fun isRecent(key: String): Boolean {
        val file = cacheManager.getFile(key) ?: return false
        val oneDayMillis = 24 * 60 * 60 * 1000L
        return System.currentTimeMillis() - file.lastModified() < oneDayMillis
    }

    suspend fun authenticate(baseUrl: String, username: String, password: String): Result<XtreamAuthResponse> {
        return fetchSmallData(getCacheKey(baseUrl, username, password), {
            createService(baseUrl).authenticate(username, password)
        }) { json ->
            if (json.isJsonObject) {
                val response = gson.fromJson(json, XtreamAuthResponse::class.java)
                if (response.user_info?.auth == 1) response else null
            } else null
        }
    }

    /**
     * Infos complètes du compte Xtream (bloc user_info de player_api.php) : statut, expiration,
     * connexions max et en cours, essai, formats. C'est l'appel "account info" d'Xtream.
     */
    suspend fun getAccountInfo(baseUrl: String, username: String, password: String): Result<XtreamAuthResponse> {
        return fetchSmallData(getCacheKey(baseUrl, username, password) + "_acct", {
            createService(baseUrl).authenticate(username, password)
        }) { json ->
            if (json.isJsonObject) gson.fromJson(json, XtreamAuthResponse::class.java) else null
        }
    }

    suspend fun getLiveCategories(baseUrl: String, username: String, password: String): Result<List<XtreamCategory>> {
        return fetchSmallData(getCacheKey(baseUrl, username, password) + "_live_cats", {
            createService(baseUrl).getLiveCategories(username, password)
        }) { json ->
            parseXtreamCategories(json)
        }
    }

    suspend fun getLiveStreams(baseUrl: String, username: String, password: String, categoryId: Any? = null): Result<List<XtreamLiveStream>> {
        val catId = categoryId?.toString()
        val key = getCacheKey(baseUrl, username, password) + "_live_streams_" + (catId ?: "all")
        return fetchLargeData(key, {
            createService(baseUrl).getLiveStreams(username, password, categoryId = catId)
        }, object : TypeToken<List<XtreamLiveStream>>() {})
    }

    suspend fun getVodCategories(baseUrl: String, username: String, password: String): Result<List<XtreamCategory>> {
        return fetchSmallData(getCacheKey(baseUrl, username, password) + "_vod_cats", {
            createService(baseUrl).getVodCategories(username, password)
        }) { json ->
            parseXtreamCategories(json)
        }
    }

    suspend fun getVodStreams(baseUrl: String, username: String, password: String, catId: Any? = null): Result<List<XtreamVodStream>> {
        val categoryId = catId?.toString()
        val key = getCacheKey(baseUrl, username, password) + "_vod_streams_" + (categoryId ?: "all")
        return fetchLargeData(key, {
            createService(baseUrl).getVodStreams(username, password, categoryId = categoryId)
        }, object : TypeToken<List<XtreamVodStream>>() {})
    }

    suspend fun getSeriesCategories(baseUrl: String, username: String, password: String): Result<List<XtreamCategory>> {
        return fetchSmallData(getCacheKey(baseUrl, username, password) + "_series_cats", {
            createService(baseUrl).getSeriesCategories(username, password)
        }) { json ->
            parseXtreamCategories(json)
        }
    }

    private fun parseXtreamCategories(json: JsonElement): List<XtreamCategory>? {
        return try {
            when {
                json.isJsonArray -> {
                    gson.fromJson(json, object : TypeToken<List<XtreamCategory>>() {}.type)
                }
                json.isJsonObject -> {
                    val obj = json.asJsonObject
                    // Cas 1: L'objet contient un champ "categories", "data", "genre" ou "categories_list"
                    val nested = obj.get("categories") ?: obj.get("data") ?: obj.get("genre") ?: obj.get("categories_list")
                    if (nested != null && nested.isJsonArray) {
                        gson.fromJson(nested, object : TypeToken<List<XtreamCategory>>() {}.type)
                    } else if (nested != null && nested.isJsonObject) {
                        // Récursion pour un dictionnaire imbriqué
                        val nestedObj = nested.asJsonObject
                        nestedObj.entrySet().mapNotNull { entry ->
                            try {
                                val cat = gson.fromJson(entry.value, XtreamCategory::class.java)
                                val id = if (cat.category_id == null) entry.key else cat.category_id.toString()
                                if (cat.category_name != null) cat.copy(category_id = id) else null
                            } catch (e: Exception) { null }
                        }
                    } else {
                        // Cas 2: L'objet est un dictionnaire direct ID -> Catégorie
                        obj.entrySet().mapNotNull { entry ->
                            try {
                                val cat = gson.fromJson(entry.value, XtreamCategory::class.java)
                                // Éliminer les objets techniques du serveur (ex: "status":true)
                                if (cat != null && (cat.category_name != null || cat.category_id != null)) {
                                    val id = if (cat.category_id == null) entry.key else cat.category_id.toString()
                                    cat.copy(category_id = id, category_name = cat.category_name ?: "Dossier $id")
                                } else null
                            } catch (e: Exception) { null }
                        }
                    }
                }
                else -> null
            }
        } catch (e: Exception) {
            Log.e("XtreamRepository", "Error parsing categories", e)
            null
        }
    }

    suspend fun getSeries(baseUrl: String, username: String, password: String, catId: Any? = null): Result<List<XtreamSeries>> {
        val categoryId = catId?.toString()
        val key = getCacheKey(baseUrl, username, password) + "_series_" + (categoryId ?: "all")
        return fetchLargeData(key, {
            createService(baseUrl).getSeries(username, password, categoryId = categoryId)
        }, object : TypeToken<List<XtreamSeries>>() {})
    }

    suspend fun getSeriesInfo(baseUrl: String, username: String, password: String, seriesId: Any): Result<XtreamSeriesInfoResponse> = withContext(Dispatchers.IO) {
        val cleanId = seriesId.toString().trim()
        try { 
            val service = createService(baseUrl)
            var json = service.getSeriesInfo(username, password, seriesId = cleanId)
            
            if (json.isJsonArray && json.asJsonArray.size() == 0) {
                json = service.getSeriesInfoFallback(username, password, seriesId = cleanId)
            }

            if ((json.isJsonArray && json.asJsonArray.size() == 0) && cleanId.contains("_")) {
                val lastPart = cleanId.substringAfterLast("_")
                json = service.getSeriesInfo(username, password, seriesId = lastPart)
                if (json.isJsonArray && json.asJsonArray.size() == 0) {
                    json = service.getSeriesInfoFallback(username, password, seriesId = lastPart)
                }
            }

            val result = parseXtreamSeriesInfo(json)
            if (result != null) return@withContext Result.success(result)
            
            Result.failure(Exception("Série non trouvée (ID $cleanId)"))
        } catch (e: Exception) { Result.failure(e) }
    }

    private fun parseXtreamSeriesInfo(json: JsonElement): XtreamSeriesInfoResponse? {
        return try {
            if (json.isJsonObject) {
                val obj = json.asJsonObject
                if (obj.has("info") && obj.get("info").isJsonArray) {
                    obj.remove("info")
                }
                gson.fromJson(obj, XtreamSeriesInfoResponse::class.java)
            } else if (json.isJsonArray) {
                val array = json.asJsonArray
                if (array.size() > 0 && array.get(0).isJsonObject) {
                    parseXtreamSeriesInfo(array.get(0))
                } else null
            } else null
        } catch (e: Exception) {
            null
        }
    }

    suspend fun getVodInfo(baseUrl: String, username: String, password: String, vodId: Any): Result<XtreamVodInfoResponse> = withContext(Dispatchers.IO) {
        val cleanId = vodId.toString().trim()
        try { 
            val service = createService(baseUrl)
            var json = service.getVodInfo(username, password, vodId = cleanId)
            
            if (json.isJsonArray && json.asJsonArray.size() == 0) {
                json = service.getVodInfoFallback(username, password, vodId = cleanId)
            }

            if ((json.isJsonArray && json.asJsonArray.size() == 0) && cleanId.contains("_")) {
                val lastPart = cleanId.substringAfterLast("_")
                json = service.getVodInfo(username, password, vodId = lastPart)
                if (json.isJsonArray && json.asJsonArray.size() == 0) {
                    json = service.getVodInfoFallback(username, password, vodId = lastPart)
                }
            }

            val result = parseXtreamVodInfo(json)
            if (result != null) return@withContext Result.success(result)
            
            Result.failure(Exception("Film non trouvé (ID $cleanId)"))
        } catch (e: Exception) { Result.failure(e) }
    }

    private fun parseXtreamVodInfo(json: JsonElement): XtreamVodInfoResponse? {
        return try {
            if (json.isJsonObject) {
                val obj = json.asJsonObject
                if (obj.has("info") && obj.get("info").isJsonArray) {
                    obj.remove("info")
                }
                gson.fromJson(obj, XtreamVodInfoResponse::class.java)
            } else if (json.isJsonArray) {
                val array = json.asJsonArray
                if (array.size() > 0 && array.get(0).isJsonObject) {
                    parseXtreamVodInfo(array.get(0))
                } else null
            } else null
        } catch (e: Exception) {
            null
        }
    }

    fun buildLiveStreamUrl(baseUrl: String, username: String, password: String, streamId: Int): String {
        return "${baseUrl.removeSuffix("/")}/live/$username/$password/$streamId.ts"
    }

    fun buildVodStreamUrl(baseUrl: String, username: String, password: String, streamId: Int, extension: String = "mp4"): String {
        return "${baseUrl.removeSuffix("/")}/movie/$username/$password/$streamId.$extension"
    }

    fun buildSeriesStreamUrl(baseUrl: String, username: String, password: String, streamId: String, extension: String = "mp4"): String {
        val ext = if (extension.startsWith(".")) extension.removePrefix(".") else extension
        return "${baseUrl.removeSuffix("/")}/series/$username/$password/$streamId.$ext"
    }

    fun buildM3uUrl(baseUrl: String, username: String, password: String): String {
        return "${baseUrl.removeSuffix("/")}/get.php?username=$username&password=$password"
    }

    /** Émissions du guide du serveur pour une chaîne (get_simple_data_table), heures exactes : sert à caler le replay (lot 4b3). */
    suspend fun getEmissionsChaine(baseUrl: String, username: String, password: String, streamId: String): List<be.sebo.besoplayer.util.Rattrapage.EmissionServeur> = withContext(Dispatchers.IO) {
        val json = createService(baseUrl).getSimpleDataTable(username, password, streamId = streamId)
        val liste = if (json.isJsonObject) json.asJsonObject.get("epg_listings") else json
        if (liste == null || !liste.isJsonArray) return@withContext emptyList()
        liste.asJsonArray.mapNotNull { element ->
            val o = if (element.isJsonObject) element.asJsonObject else return@mapNotNull null
            val debut = champTexte(o, "start_timestamp")?.toLongOrNull() ?: return@mapNotNull null
            val fin = (champTexte(o, "stop_timestamp") ?: champTexte(o, "end_timestamp"))?.toLongOrNull() ?: return@mapNotNull null
            be.sebo.besoplayer.util.Rattrapage.EmissionServeur(
                id = champTexte(o, "id").orEmpty(),
                debutSec = debut,
                finSec = fin,
                debutLocal = champTexte(o, "start"),
                archive = champTexte(o, "has_archive")?.let { it == "1" }
            )
        }
    }

    private fun champTexte(o: JsonObject, cle: String): String? {
        val v = o.get(cle) ?: return null
        return if (v.isJsonPrimitive) v.asString.trim().takeIf { it.isNotEmpty() } else null
    }
}
