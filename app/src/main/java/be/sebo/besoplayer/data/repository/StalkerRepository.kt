package be.sebo.besoplayer.data.repository

import android.util.Log
import be.sebo.besoplayer.data.model.PlaylistItem
import be.sebo.besoplayer.util.CacheManager
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

@Singleton
class StalkerRepository @Inject constructor(
    private val dnsManager: be.sebo.besoplayer.data.network.DnsManager,
    private val cacheManager: CacheManager
) {

    private val _networkEvents = MutableSharedFlow<NetworkEvent>(extraBufferCapacity = 10)
    val networkEvents = _networkEvents.asSharedFlow()

    data class NetworkEvent(val url: String, val code: Int, val method: String = "GET")

    companion object {
        private const val TAG = "StalkerRepository"
        private const val DEFAULT_UA = "Mozilla/5.0 (QtEmbedded; U; Linux; C) AppleWebKit/533.3 (KHTML, like Gecko) MAG200 stbapp ver: 2 rev: 250 Safari/533.3"
    }

    private val cookieStore = mutableMapOf<String, List<Cookie>>()
    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .dns(dnsManager)
        .cookieJar(object : CookieJar {
            override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) { cookieStore[url.host] = cookies }
            override fun loadForRequest(url: HttpUrl): List<Cookie> { return cookieStore[url.host] ?: emptyList() }
        })
        .build()

    private var sessionToken: String = ""
    private var portalPath: String = "/portal.php"
    private var currentMac: String = ""
    private var lastBaseUrl: String = ""
    private var deviceModel: String = "MAG250"
    private var expirationDate: String = ""
    private val authMutex = Mutex()

    // Identité facultative de la box par compte (sn, device_id, device_id2, stb_type), clé = portail propre + MAC.
    // Vide = seule la MAC est envoyée (comportement d'avant). Voir util/StalkerIdentite.
    private val identites = java.util.concurrent.ConcurrentHashMap<String, be.sebo.besoplayer.util.StalkerIdentite.Identite>()
    private var currentSn: String = ""
    private var currentDeviceId: String = ""
    private var currentDeviceId2: String = ""
    private var currentStbType: String = ""

    private fun cleIdentite(baseUrl: String, mac: String): String {
        val base = baseUrl.trim().removeSuffix("/").removeSuffix("/c")
        return "$base|${formatMacAddress(mac)}"
    }

    /** Déclare l'identité d'une box pour un compte Stalker. Appelé avant d'utiliser le compte (test, activation). */
    fun enregistrerIdentite(baseUrl: String, mac: String, sn: String?, deviceId: String?, deviceId2: String?, stbType: String?) {
        if (mac.isBlank()) return
        identites[cleIdentite(baseUrl, mac)] = be.sebo.besoplayer.util.StalkerIdentite.Identite(
            be.sebo.besoplayer.util.StalkerIdentite.propre(sn),
            be.sebo.besoplayer.util.StalkerIdentite.propre(deviceId),
            be.sebo.besoplayer.util.StalkerIdentite.propre(deviceId2),
            be.sebo.besoplayer.util.StalkerIdentite.propre(stbType)
        )
    }

    private fun chargerIdentite(baseUrl: String, mac: String) {
        val id = identites[cleIdentite(baseUrl, mac)]
        currentSn = id?.sn ?: ""
        currentDeviceId = id?.deviceId ?: ""
        currentDeviceId2 = id?.deviceId2 ?: ""
        currentStbType = id?.stbType ?: ""
    }

    private fun getCacheKey(baseUrl: String, mac: String, type: String, extra: String = "") = "stalker_${(baseUrl + mac + type + extra).hashCode()}"

    private fun isRecent(key: String, hours: Int = 24): Boolean {
        val file = cacheManager.getFile(key) ?: return false
        val millis = hours * 60 * 60 * 1000L
        return System.currentTimeMillis() - file.lastModified() < millis
    }

    fun getExpirationDate(): String = expirationDate

    fun clearCache() {
        cacheManager.clear()
        sessionToken = ""
    }

    private fun resetSession(baseUrl: String, mac: String) {
        if (lastBaseUrl != baseUrl || currentMac != mac) {
            sessionToken = ""; portalPath = "/portal.php"; currentMac = mac; lastBaseUrl = baseUrl
            cookieStore.clear()
            try {
                val url = baseUrl.toHttpUrl()
                val encodedMac = URLEncoder.encode(mac, "UTF-8")
                cookieStore[url.host] = listOf(
                    Cookie.Builder().name("mac").value(encodedMac).domain(url.host).path("/").build(),
                    Cookie.Builder().name("stb_lang").value("en").domain(url.host).path("/").build(),
                    Cookie.Builder().name("timezone").value("Europe/Paris").domain(url.host).path("/").build()
                )
            } catch (e: Exception) {
                be.sebo.besoplayer.util.CrashJournal.note("Compte Stalker (adresse du portail)", e)
            }
        }
    }

    private suspend fun ensureAuthenticated(baseUrl: String, mac: String): Result<Unit> = authMutex.withLock {
        resetSession(baseUrl, mac)
        chargerIdentite(baseUrl, mac)

        // 1. Si on a déjà un token valide en mémoire, on continue
        if (sessionToken.isNotBlank()) return Result.success(Unit)

        // 2. Tenter de restaurer la session depuis le cache (valide 12h pour le token)
        val authCacheKey = getCacheKey(baseUrl, mac, "auth_session")
        if (isRecent(authCacheKey, hours = 12)) {
            try {
                val cachedAuth = cacheManager.loadCache(authCacheKey, object : TypeToken<Map<String, String>>() {})
                if (cachedAuth != null) {
                    sessionToken = cachedAuth["token"] ?: ""
                    deviceModel = cachedAuth["model"] ?: "MAG250"
                    expirationDate = cachedAuth["expiry"] ?: ""
                    if (sessionToken.isNotBlank()) return Result.success(Unit)
                }
            } catch (e: Exception) { Log.w(TAG, "Failed to load auth cache") }
        }

        // 3. Sinon, effectuer le handshake réel
        return withContext(Dispatchers.IO) {
            try {
                val cleanBaseUrl = baseUrl.trim().removeSuffix("/").removeSuffix("/c")
                fetchRaw("$cleanBaseUrl/c/version.js", mac)
                
                val handshakeUrl = "$cleanBaseUrl$portalPath?type=stb&action=handshake&token=&prehash=0&JsHttpRequest=1-xml"
                val handshake = fetchGet(handshakeUrl, mac)
                val token = handshake.optJSONObject("js")?.optString("token") ?: handshake.optString("token")
                
                if (token.isNullOrBlank()) return@withContext Result.failure(Exception("Handshake failed: No token"))
                sessionToken = token
                
                val verString = "ImageDescription: 0.2.18-r23-250; ImageDate: Thu Sep 13 11:31:16 EEST 2018; PORTAL version: 5.3.1; API Version: JS API version: 343"
                val identiteParams = be.sebo.besoplayer.util.StalkerIdentite.parametresProfil(currentSn, currentDeviceId, currentDeviceId2, currentStbType)
                val profileUrl = "$cleanBaseUrl$portalPath?type=stb&action=get_profile&hd=1&ver=${URLEncoder.encode(verString, "UTF-8")}$identiteParams&JsHttpRequest=1-xml"
                val profile = fetchGet(profileUrl, mac, sessionToken)
                val modeleDefaut = be.sebo.besoplayer.util.StalkerIdentite.modele(currentStbType)
                deviceModel = profile.optJSONObject("js")?.optString("stb_type", modeleDefaut) ?: modeleDefaut
                
                val accountUrl = "$cleanBaseUrl$portalPath?type=account_info&action=get_main_info&JsHttpRequest=1-xml"
                val account = fetchGet(accountUrl, mac, sessionToken)
                val jsAccount = account.optJSONObject("js")
                expirationDate = jsAccount?.optString("phone")?.ifBlank { jsAccount.optString("expire_at", "") } ?: ""

                // Sauvegarder la session en cache
                val authData = mapOf("token" to sessionToken, "model" to deviceModel, "expiry" to expirationDate)
                cacheManager.saveCache(authCacheKey, authData)

                Result.success(Unit)
            } catch (e: Exception) {
                Log.e(TAG, "Authentication failed", e)
                Result.failure(e)
            }
        }
    }

    suspend fun testConnection(baseUrl: String, mac: String): Result<String> = withContext(Dispatchers.IO) {
        if (mac.isBlank()) return@withContext Result.failure(IllegalStateException("Adresse MAC manquante pour ce compte Stalker"))
        try {
            val cleanMac = formatMacAddress(mac)
            val cleanUrl = baseUrl.trim().removeSuffix("/").removeSuffix("/c")
            lastBaseUrl = ""; resetSession(cleanUrl, cleanMac)
            val auth = ensureAuthenticated(cleanUrl, cleanMac)
            if (auth.isFailure) return@withContext Result.failure(auth.exceptionOrNull()!!)
            Result.success("Connecté: $deviceModel (Exp: $expirationDate)")
        } catch (e: Exception) { Result.failure(e) }
    }

    private suspend fun fetchRaw(url: String, mac: String, token: String? = null): String = withContext(Dispatchers.IO) {
        val request = buildStalkerRequest(url, mac, token)
        client.newCall(request).execute().use { response ->
            _networkEvents.tryEmit(NetworkEvent(url, response.code))
            if (!response.isSuccessful) throw Exception("HTTP ${response.code} for $url")
            response.body?.string() ?: ""
        }
    }

    private suspend fun fetchGet(url: String, mac: String, token: String? = null): JSONObject = withContext(Dispatchers.IO) {
        val body = fetchRaw(url, mac, token)
        try {
            val firstBrace = body.indexOf('{'); val lastBrace = body.lastIndexOf('}')
            val cleanBody = if (firstBrace != -1 && lastBrace != -1) body.substring(firstBrace, lastBrace + 1) else body
            if (cleanBody.startsWith("{")) JSONObject(cleanBody) else JSONObject()
        } catch (e: Exception) { JSONObject() }
    }

    suspend fun getFolders(baseUrl: String, mac: String, type: String, pin: String? = null): Result<List<PlaylistItem>> = withContext(Dispatchers.IO) {
        if (mac.isBlank()) return@withContext Result.failure(IllegalStateException("Adresse MAC manquante pour ce compte Stalker"))
        val cacheKey = getCacheKey(baseUrl, mac, "folders_$type", pin ?: "")
        try {
            if (isRecent(cacheKey)) {
                cacheManager.loadCacheStream(cacheKey, object : TypeToken<List<PlaylistItem>>() {})?.let {
                    return@withContext Result.success(it)
                }
            }

            val cleanUrl = baseUrl.trim().removeSuffix("/").removeSuffix("/c")
            ensureAuthenticated(cleanUrl, mac)
            val action = if (type == "live" || type == "itv") "get_genres" else "get_categories"
            val typeParam = if (type == "live") "itv" else type
            var url = "$cleanUrl$portalPath?type=$typeParam&action=$action&JsHttpRequest=1-xml"
            if (!pin.isNullOrBlank()) url += "&pass=$pin"
            val json = fetchGet(url, mac, sessionToken)
            val data = extractJsonArray(json)
            val folders = mutableListOf<PlaylistItem>()
            for (i in 0 until data.length()) {
                val cat = data.getJSONObject(i)
                val id = (cat.opt("id") ?: cat.opt("number") ?: "").toString()
                if (id.isBlank()) continue
                val title = cat.optString("title").ifBlank { cat.optString("name", "Dossier") }
                val isAdult = title.uppercase().contains("ADULT") || title.uppercase().contains("XXX") || cat.optString("censored") == "1"
                folders.add(PlaylistItem(id = "folder_${type}_cat_$id", title = title, url = "folder://$id", group = type.uppercase(), isLocked = isAdult, categoryId = id))
            }
            cacheManager.saveCacheStream(cacheKey, folders)
            Result.success(folders)
        } catch (e: Exception) { Result.failure(e) }
    }

    suspend fun getItemsForFolder(baseUrl: String, mac: String, type: String, catId: String, pin: String? = null, categoryName: String? = null, parentFolder: PlaylistItem? = null): Result<List<PlaylistItem>> = withContext(Dispatchers.IO) {
        if (mac.isBlank()) return@withContext Result.failure(IllegalStateException("Adresse MAC manquante pour ce compte Stalker"))
        val cacheKey = getCacheKey(baseUrl, mac, "items_${type}_$catId", pin ?: "")
        try {
            if (isRecent(cacheKey)) {
                cacheManager.loadCacheStream(cacheKey, object : TypeToken<List<PlaylistItem>>() {})?.let {
                    return@withContext Result.success(it)
                }
            }

            val cleanUrl = baseUrl.trim().removeSuffix("/").removeSuffix("/c")
            ensureAuthenticated(cleanUrl, mac)
            val list = java.util.Collections.synchronizedList(mutableListOf<PlaylistItem>())
            val passParam = if (!pin.isNullOrBlank()) "&pass=$pin" else ""

            if (type == "live" || type == "itv") {
                val realCatId = catId.removePrefix("cat_").substringBefore(".0")
                val firstUrl = "$cleanUrl$portalPath?type=itv&action=get_ordered_list&genre=$realCatId&force_ch_link_check=1&fav=0&sortby=number&hd=0&p=1&from_ch_id=0$passParam&JsHttpRequest=1-xml"
                val firstRes = fetchGet(firstUrl, mac, sessionToken)
                val firstData = extractJsonArray(firstRes)
                val pageResults = mutableMapOf<Int, List<PlaylistItem>>()
                val firstPageItems = mutableListOf<PlaylistItem>()
                for (i in 0 until firstData.length()) firstPageItems.add(parseLiveChannel(firstData.getJSONObject(i), cleanUrl, mac, categoryName ?: "Live"))
                pageResults[1] = firstPageItems
                val js = firstRes.optJSONObject("js") ?: firstRes
                val totalItems = js.optInt("total_items", 0)
                val totalPages = (totalItems + 13) / 14
                if (totalPages > 1) {
                    val semaphore = Semaphore(3)
                    coroutineScope {
                        (2..totalPages.coerceAtMost(100)).map { p ->
                            async {
                                semaphore.withPermit {
                                    val url = "$cleanUrl$portalPath?type=itv&action=get_ordered_list&genre=$realCatId&force_ch_link_check=1&fav=0&sortby=number&hd=0&p=$p&from_ch_id=0$passParam&JsHttpRequest=1-xml"
                                    val res = fetchGet(url, mac, sessionToken)
                                    val data = extractJsonArray(res)
                                    val items = mutableListOf<PlaylistItem>()
                                    for (i in 0 until data.length()) items.add(parseLiveChannel(data.getJSONObject(i), cleanUrl, mac, categoryName ?: "Live"))
                                    p to items
                                }
                            }
                        }.forEach { val (p, items) = it.await(); pageResults[p] = items }
                    }
                }
                for (p in 1..totalPages.coerceAtMost(100)) pageResults[p]?.let { list.addAll(it) }
            } else if (type == "series") {
                when {
                    catId.startsWith("cat_") -> {
                        val realCatId = catId.removePrefix("cat_")
                        val firstUrl = "$cleanUrl$portalPath?type=series&action=get_ordered_list&category=$realCatId&p=1$passParam&JsHttpRequest=1-xml"
                        val firstRes = fetchGet(firstUrl, mac, sessionToken)
                        val firstData = extractJsonArray(firstRes)
                        for (i in 0 until firstData.length()) list.add(parseSeriesFolder(firstData.getJSONObject(i), realCatId))
                        val js = firstRes.optJSONObject("js") ?: firstRes
                        val totalPages = (js.optInt("total_items", 0) + 13) / 14
                        if (totalPages > 1) {
                            val semaphore = Semaphore(3)
                            coroutineScope {
                                (2..totalPages.coerceAtMost(100)).map { p ->
                                    async {
                                        semaphore.withPermit {
                                            val url = "$cleanUrl$portalPath?type=series&action=get_ordered_list&category=$realCatId&p=$p$passParam&JsHttpRequest=1-xml"
                                            val res = fetchGet(url, mac, sessionToken)
                                            val data = extractJsonArray(res)
                                            for (i in 0 until data.length()) list.add(parseSeriesFolder(data.getJSONObject(i), realCatId))
                                        }
                                    }
                                }
                            }.forEach { it.await() }
                        }
                    }
                    catId.startsWith("info_") -> {
                        val lastUnderscore = catId.lastIndexOf("_")
                        val fullSeriesId = catId.substring(5, lastUnderscore)
                        val categoryId = catId.substring(lastUnderscore + 1)
                        val url = "$cleanUrl$portalPath?type=series&action=get_ordered_list&movie_id=$fullSeriesId:$fullSeriesId&category=$categoryId&JsHttpRequest=1-xml"
                        val res = fetchGet(url, mac, sessionToken)
                        val data = extractJsonArray(res)
                        for (i in 0 until data.length()) {
                            val obj = data.getJSONObject(i)
                            if (obj.has("season_number") || obj.has("episode_number")) {
                                val sNumRaw = obj.optString("season_number")
                                val sNum = if (sNumRaw.isNotBlank() && sNumRaw.all { it.isDigit() } && sNumRaw.length <= 2) sNumRaw else null
                                val groupName = if (sNum != null) "Saison $sNum" else "Épisodes"
                                val item = parseSeriesItem(obj, cleanUrl, mac, groupName).copy(
                                    seriesTitle = parentFolder?.seriesTitle,
                                    seasonNumber = sNum
                                )
                                list.add(item)
                            } else {
                                val sId = obj.optString("id")
                                val safeId = sId.replace(":", "_")
                                val sName = obj.optString("name")
                                // Extraire le numéro de saison du nom (ex: "Saison 3" -> "3")
                                // On est très strict sur le numéro de saison (max 2 chiffres)
                                val sNumFromTitle = Regex("(?i)saison\\s*(\\d{1,2})|season\\s*(\\d{1,2})").find(sName)?.groupValues?.drop(1)?.firstOrNull { it?.isNotBlank() == true } ?: (i + 1).toString()
                                
                                list.add(PlaylistItem(
                                    id = "folder_series_episodes_${safeId}_index_${i}_$categoryId", 
                                    title = if (sName.isNotBlank()) sName else "Saison ${i+1}", 
                                    url = "folder://$sId", 
                                    group = "Saisons", 
                                    seriesTitle = parentFolder?.seriesTitle,
                                    seasonNumber = sNumFromTitle
                                ))
                            }
                        }
                    }
                    catId.startsWith("episodes_") -> {
                        val lastUnderscore = catId.lastIndexOf("_")
                        val idWithIndex = catId.substring(9, lastUnderscore)
                        val idPair = if (idWithIndex.contains("_index_")) idWithIndex.substringBefore("_index_").replace("_", ":") else idWithIndex.replace("_", ":")
                        val targetIndex = if (idWithIndex.contains("_index_")) idWithIndex.substringAfter("_index_").toIntOrNull() ?: -1 else -1
                        val movieParam = idPair.replace(":", "%3A")
                        val url = "$cleanUrl$portalPath?type=series&action=get_ordered_list&movie_id=$movieParam&category=$idPair&genre=*&season_id=0&episode_id=0&force_ch_link_check=&from_ch_id=0&fav=0&sortby=added&hd=0&not_ended=0&p=1&JsHttpRequest=1-xml"
                        val res = fetchGet(url, mac, sessionToken)
                        val dataArray = extractJsonArray(res)
                        var targetSeason: JSONObject? = null
                        for (j in 0 until dataArray.length()) {
                            val obj = dataArray.getJSONObject(j)
                            if (obj.optString("id") == idPair || (targetIndex != -1 && j == targetIndex)) {
                                targetSeason = obj; break
                            }
                        }
                        targetSeason?.let { season ->
                            val episodesArray = season.optJSONArray("series") ?: JSONArray()
                            val cmdBase64 = season.optString("cmd", "")

                            for (i in 0 until episodesArray.length()) {
                                val epId = episodesArray.optString(i)
                                list.add(PlaylistItem(
                                    id = "series_ep_${idPair.replace(":", "_")}_$epId", 
                                    title = "Épisode $epId", 
                                    url = "stalker://$cleanUrl|$mac|$cmdBase64|$epId|series", 
                                    logo = season.optString("screenshot_uri", season.optString("cover")), 
                                    group = parentFolder?.title ?: "Épisodes", 
                                    seriesTitle = parentFolder?.seriesTitle,
                                    seasonNumber = parentFolder?.seasonNumber
                                ))
                            }
                        }
                    }
                }
            } else {
                val realCatId = catId.removePrefix("cat_").substringBefore(".0")
                val firstRes = fetchGet("$cleanUrl$portalPath?type=$type&action=get_ordered_list&category=$realCatId&p=1$passParam&JsHttpRequest=1-xml", mac, sessionToken)
                val firstData = extractJsonArray(firstRes)
                for (i in 0 until firstData.length()) list.add(parseVodItem(firstData.getJSONObject(i), cleanUrl, mac, categoryName ?: ""))
                val js = firstRes.optJSONObject("js") ?: firstRes
                val totalPages = (js.optInt("total_items", 0) + 13) / 14
                if (totalPages > 1) {
                    val semaphore = Semaphore(3)
                    (2..totalPages.coerceAtMost(100)).map { p ->
                        async {
                            semaphore.withPermit {
                                val url = "$cleanUrl$portalPath?type=$type&action=get_ordered_list&category=$realCatId&p=$p$passParam&JsHttpRequest=1-xml"
                                val res = fetchGet(url, mac, sessionToken)
                                val data = extractJsonArray(res)
                                for (i in 0 until data.length()) list.add(parseVodItem(data.getJSONObject(i), cleanUrl, mac, categoryName ?: ""))
                            }
                        }
                    }.forEach { it.await() }
                }
            }
            val finalList = list.toList()
            cacheManager.saveCacheStream(cacheKey, finalList)
            Result.success(finalList)
        } catch (e: Exception) { Result.failure(e) }
    }

    private fun parseSeriesFolder(obj: JSONObject, categoryId: String): PlaylistItem {
        val rawId = obj.optString("id").substringBefore(":")
        val name = obj.optString("name")
        return PlaylistItem(id = "folder_series_info_${rawId}_$categoryId", title = name, url = "folder://$rawId", logo = obj.optString("screenshot_uri", obj.optString("cover")), group = "Séries", seriesId = "info_${rawId}_$categoryId", seriesTitle = name, plot = obj.optString("description"), categoryId = categoryId)
    }

    suspend fun getLivePlaylist(portalUrl: String, mac: String, pin: String? = null): Result<List<PlaylistItem>> = withContext(Dispatchers.IO) {
        if (mac.isBlank()) return@withContext Result.failure(IllegalStateException("Adresse MAC manquante pour ce compte Stalker"))
        val cacheKey = getCacheKey(portalUrl, mac, "live_playlist", pin ?: "")
        try {
            if (isRecent(cacheKey)) {
                cacheManager.loadCacheStream(cacheKey, object : TypeToken<List<PlaylistItem>>() {})?.let {
                    return@withContext Result.success(it)
                }
            }

            val cleanUrl = portalUrl.trim().removeSuffix("/").removeSuffix("/c")
            ensureAuthenticated(cleanUrl, mac)
            val passParam = if (!pin.isNullOrBlank()) "&pass=$pin" else ""
            val genresJson = fetchGet("$cleanUrl$portalPath?type=itv&action=get_genres&JsHttpRequest=1-xml$passParam", mac, sessionToken)
            val genresData = extractJsonArray(genresJson)
            val genresMap = mutableMapOf<String, String>()
            for (i in 0 until genresData.length()) { val g = genresData.getJSONObject(i); genresMap[g.optString("id")] = g.optString("title") }
            val channelsJson = fetchGet("$cleanUrl$portalPath?type=itv&action=get_all_channels&JsHttpRequest=1-xml$passParam", mac, sessionToken)
            val channelsData = extractJsonArray(channelsJson)
            val allItems = mutableListOf<PlaylistItem>()
            for (i in 0 until channelsData.length()) { val json = channelsData.getJSONObject(i); val genreId = json.optString("tv_genre_id"); allItems.add(parseLiveChannel(json, cleanUrl, mac, genresMap[genreId] ?: "Live")) }
            cacheManager.saveCacheStream(cacheKey, allItems)
            Result.success(allItems)
        } catch (e: Exception) { Result.failure(e) }
    }

    private fun extractJsonArray(json: JSONObject): JSONArray = json.optJSONArray("js") ?: json.optJSONArray("data") ?: json.optJSONObject("js")?.optJSONArray("data") ?: JSONArray()

    // Replay (lot 4b3, 17/11/2026) : le portail ne rejoue une émission que par son numéro dans son propre guide
    // ("auto /media/<numéro>.mpg"). Son guide se lit par jour (AAAA-MM-JJ) et par pages : le jour, la veille, le lendemain.
    private suspend fun emissionArchiveStalker(cleanUrl: String, mac: String, chId: String, debutSec: Long, finSec: Long): be.sebo.besoplayer.util.Rattrapage.EmissionServeur? {
        val jour = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("Europe/Paris") }
        for (decalage in listOf(0L, -86400L, 86400L)) {
            val date = jour.format(java.util.Date((debutSec + decalage) * 1000))
            val emissions = mutableListOf<be.sebo.besoplayer.util.Rattrapage.EmissionServeur>()
            var page = 1
            var pages = 1
            while (page <= pages && page <= 20) {
                val url = "$cleanUrl$portalPath?type=epg&action=get_simple_data_table&ch_id=${URLEncoder.encode(chId, "UTF-8")}&date=$date&p=$page&JsHttpRequest=1-xml"
                val res = fetchGet(url, mac, sessionToken)
                val js = res.optJSONObject("js") ?: res
                val data = js.optJSONArray("data") ?: break
                if (data.length() == 0) break
                for (i in 0 until data.length()) {
                    val o = data.optJSONObject(i) ?: continue
                    val debut = o.optString("start_timestamp").trim().toLongOrNull() ?: continue
                    val fin = o.optString("stop_timestamp").trim().toLongOrNull() ?: continue
                    val marque = o.opt("mark_archive")?.toString()?.trim()?.takeIf { it.isNotEmpty() && it != "null" }
                    emissions.add(be.sebo.besoplayer.util.Rattrapage.EmissionServeur(o.optString("id").trim(), debut, fin, null, marque?.let { it == "1" }))
                }
                val parPage = js.optInt("max_page_items", data.length()).coerceAtLeast(1)
                pages = (js.optInt("total_items", 0) + parPage - 1) / parPage
                if (emissions.isNotEmpty() && emissions.maxOf { it.debutSec } >= finSec) break
                page++
            }
            be.sebo.besoplayer.util.Rattrapage.emissionCorrespondante(emissions.filter { it.id.isNotEmpty() }, debutSec * 1000, finSec * 1000, 0.0)?.let { return it }
        }
        return null
    }

    suspend fun createStreamLink(baseUrl: String, mac: String, cmd: String, rawId: String, contentType: String = "itv", archiveTime: Long? = null, archiveDuration: Long? = null): Result<String> = withContext(Dispatchers.IO) {
        if (mac.isBlank()) return@withContext Result.failure(IllegalStateException("Adresse MAC manquante pour ce compte Stalker"))
        try {
            val cleanUrl = baseUrl.trim().removeSuffix("/").removeSuffix("/c")
            ensureAuthenticated(cleanUrl, mac)

            // Replay : numéro de l'émission dans le guide du portail (lot 4b3). Avant : "/media/<début>_<chaîne>.mpg", refusé par les portails.
            val archiveCmd = if (contentType == "archive" && archiveTime != null) {
                val emission = emissionArchiveStalker(cleanUrl, mac, rawId, archiveTime, archiveTime + (archiveDuration ?: 3600L))
                    ?: return@withContext Result.failure(Exception("Émission introuvable dans le guide du portail : replay impossible"))
                if (emission.archive == false) return@withContext Result.failure(Exception("Le portail n'a pas d'enregistrement de cette émission"))
                "auto /media/${emission.id}.mpg"
            } else {
                null
            }
            val finalCmd = archiveCmd ?: cmd

            val type = when (contentType) {
                "vod" -> "vod"
                "series" -> "vod"
                "archive" -> "tv_archive"
                else -> "itv"
            }
            var url = "$cleanUrl$portalPath?type=$type&action=create_link&cmd=${URLEncoder.encode(finalCmd, "UTF-8")}&forced_storage=undefined&disable_ad=0&JsHttpRequest=1-xml"
            if (contentType == "archive" && archiveTime != null) {
                url += "&start_time=$archiveTime&end_time=${archiveTime + (archiveDuration ?: 3600)}"
            }
            val res = fetchGet(url, mac, sessionToken)
            val js = res.optJSONObject("js") ?: res
            var streamUrl = js.optString("cmd", "").ifBlank { js.optString("url", "") }
            if (streamUrl.contains("http")) streamUrl = streamUrl.substringAfter("http").let { "http$it" }.substringBefore(" ").trim()
            if (streamUrl.isBlank() || (streamUrl.lowercase().let { it.endsWith(".png") || it.endsWith(".jpg") })) {
                if (archiveCmd == null && cmd.startsWith("http")) streamUrl = cmd.substringBefore(" ").trim() else return@withContext Result.failure(Exception(if (archiveCmd != null) "Le portail n'a pas donné d'adresse de replay" + js.optString("error").let { if (it.isBlank()) "" else " ($it)" } else "Flux introuvable"))
            }
            Result.success(streamUrl.replace("\\/", "/").trim())
        } catch (e: Exception) { Result.failure(e) }
    }

    private fun parseLiveChannel(json: JSONObject, baseUrl: String, mac: String, genreName: String): PlaylistItem {
        val rawId = (json.opt("id") ?: json.opt("ch_id") ?: json.opt("number") ?: "").toString().trim()
        val title = json.optString("name")
        val cmd = json.optString("cmd", "").replace("\\/", "/")
        val url = if (cmd.contains("http") && cmd.contains("play_token")) cmd.substringAfter("http").let { "http$it" }.substringBefore(" ").trim() else "stalker://$baseUrl|$mac|$cmd|$rawId|live"
        val isAdult = genreName.uppercase().contains("ADULT") || genreName.uppercase().contains("XXX") || title.uppercase().contains("ADULT") || json.optString("censored") == "1"
        return PlaylistItem(
            id = "stalker_live_$rawId", 
            title = title, 
            url = url, 
            logo = json.optString("logo"), 
            group = genreName, 
            tvgId = json.optString("xmltv_id"), 
            isLive = true, 
            isLocked = isAdult, 
            categoryId = json.optString("tv_genre_id"),
            catchup = if (json.optString("tv_archive") == "1") "default" else null,
            catchupDays = json.optInt("tv_archive_duration", 0).let { if (it > 0) it else null }
        )
    }

    private fun parseVodItem(json: JSONObject, baseUrl: String, mac: String, catName: String): PlaylistItem {
        val rawId = (json.opt("id") ?: json.opt("movie_id") ?: "").toString().trim()
        val title = json.optString("name")
        val cmd = json.optString("cmd", "").ifBlank { json.optString("url", "") }
        val isAdult = catName.uppercase().contains("ADULT") || title.uppercase().contains("XXX") || json.optString("censored") == "1"
        return PlaylistItem(id = "stalker_vod_$rawId", title = title, url = "stalker://$baseUrl|$mac|$cmd|$rawId|vod", logo = json.optString("screenshot_uri", json.optString("cover")), group = catName, isMovie = true, isLocked = isAdult, plot = json.optString("description"), rating = json.optString("rating_imdb"), cast = json.optString("actors"), director = json.optString("director"), releaseDate = json.optString("year"), categoryId = json.optString("category_id"))
    }

    private fun parseSeriesItem(json: JSONObject, baseUrl: String, mac: String, catName: String): PlaylistItem {
        val rawId = (json.opt("id") ?: json.opt("series_id") ?: json.opt("episode_id") ?: "").toString().trim()
        val title = json.optString("name")
        val cmd = json.optString("cmd", "").ifBlank { json.optString("url", "") }
        val epNum = json.optString("episode_number", "1")
        val finalTitle = if (title.isBlank()) "Épisode $epNum" else if (title.contains(epNum)) title else "$epNum. $title"
        val isAdult = catName.uppercase().contains("ADULT") || title.uppercase().contains("XXX")
        return PlaylistItem(id = "stalker_series_$rawId", title = finalTitle, url = "stalker://$baseUrl|$mac|$cmd|$rawId|series", logo = json.optString("screenshot_uri", json.optString("cover")), group = catName, isSeries = true, isLocked = isAdult, plot = json.optString("description"), categoryId = json.optString("category_id"))
    }

    private fun buildStalkerRequest(url: String, mac: String, token: String? = null): Request {
        // User-Agent et X-User-Agent calés sur le stb_type du compte (MAG250 par défaut), au lieu d'une chaîne figée.
        val userAgent = be.sebo.besoplayer.util.StalkerIdentite.userAgent(currentStbType)
        val xUserAgent = be.sebo.besoplayer.util.StalkerIdentite.xUserAgent(currentStbType)
        val builder = Request.Builder().url(url).header("User-Agent", userAgent).header("Referer", "${url.toHttpUrl().scheme}://${url.toHttpUrl().host}/c/index.html").header("Accept", "*/*").header("Accept-Language", "en-US,en;q=0.5").header("X-User-Agent", xUserAgent).header("Pragma", "no-cache").header("Connection", "Close")
        if (mac.isNotBlank()) builder.header("X-MAC", mac.uppercase()).header("Cookie", "mac=${URLEncoder.encode(mac.uppercase(), "UTF-8")}; stb_lang=en; timezone=Europe/Paris")
        if (!token.isNullOrBlank()) builder.header("Authorization", "Bearer $token")
        return builder.build()
    }

    private fun formatMacAddress(mac: String): String = mac.uppercase().replace(":", "").replace("-", "").let { if (it.length == 12) it.chunked(2).joinToString(":") else mac.uppercase().trim() }
}
