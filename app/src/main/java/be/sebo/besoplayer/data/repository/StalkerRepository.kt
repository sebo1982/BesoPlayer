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

    // Lot listes-gardees (14/12/2026) : réponses vides et « Actualiser » par copie gardée (util/ListesGardees), instant de
    // la dernière identification complète et état de la box donné par le profil (util/ProfilStalker), par compte
    // (clé = portail propre + MAC, comme l'identité).
    private val registre = be.sebo.besoplayer.util.ListesGardees.Registre()
    private val identifieLe = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val etatsBox = java.util.concurrent.ConcurrentHashMap<String, be.sebo.besoplayer.util.ProfilStalker.Etat>()

    // Identité facultative de la box par compte (sn, device_id, device_id2, stb_type), clé = portail propre + MAC.
    // Vide = seule la MAC est envoyée (comportement d'avant). Voir util/StalkerIdentite.
    private val identites = java.util.concurrent.ConcurrentHashMap<String, be.sebo.besoplayer.util.StalkerIdentite.Identite>()
    private var currentSn: String = ""
    private var currentDeviceId: String = ""
    private var currentDeviceId2: String = ""
    private var currentStbType: String = ""
    // 21/12/2026 : connexion annoncée (« Link: Ethernet ») et agent personnalisé du compte, et l'empreinte de l'identité
    // avec laquelle le jeton en mémoire a été obtenu (StalkerIdentite.Identite.empreinte).
    private var currentLien: String = ""
    private var currentAgent: String = ""
    private var sessionEmpreinte: String = ""

    private fun cleIdentite(baseUrl: String, mac: String): String {
        val base = baseUrl.trim().removeSuffix("/").removeSuffix("/c")
        return "$base|${formatMacAddress(mac)}"
    }

    /** Déclare l'identité d'une box pour un compte Stalker. Appelé avant d'utiliser le compte (test, activation). */
    fun enregistrerIdentite(
        baseUrl: String,
        mac: String,
        sn: String?,
        deviceId: String?,
        deviceId2: String?,
        stbType: String?,
        lien: String? = null,
        agent: String? = null
    ) {
        if (mac.isBlank()) return
        identites[cleIdentite(baseUrl, mac)] = be.sebo.besoplayer.util.StalkerIdentite.Identite(
            be.sebo.besoplayer.util.StalkerIdentite.propre(sn),
            be.sebo.besoplayer.util.StalkerIdentite.propre(deviceId),
            be.sebo.besoplayer.util.StalkerIdentite.propre(deviceId2),
            be.sebo.besoplayer.util.StalkerIdentite.propre(stbType),
            be.sebo.besoplayer.util.StalkerIdentite.lienEnregistre(lien),
            be.sebo.besoplayer.util.StalkerIdentite.agentPropre(agent)
        )
    }

    /** Déclare l'identité de la box d'un compte Stalker enregistré (toutes ses options, 21/12/2026). */
    fun enregistrerCompte(compte: be.sebo.besoplayer.data.model.M3UAccount) = enregistrerIdentite(
        compte.url, compte.macAddress.orEmpty(), compte.stalkerSn, compte.stalkerDeviceId, compte.stalkerDeviceId2,
        compte.stalkerStbType, compte.stalkerLink, compte.stalkerUserAgent
    )

    private fun chargerIdentite(baseUrl: String, mac: String) {
        val id = identites[cleIdentite(baseUrl, mac)]
        currentSn = id?.sn ?: ""
        currentDeviceId = id?.deviceId ?: ""
        currentDeviceId2 = id?.deviceId2 ?: ""
        currentStbType = id?.stbType ?: ""
        currentLien = id?.lien ?: ""
        currentAgent = id?.agent ?: ""
    }

    /** Empreinte de l'identité chargée (tout ce que la box annonce), pour ne pas garder une session d'une autre identité. */
    private fun empreinteCourante(): String = be.sebo.besoplayer.util.StalkerIdentite.Identite(
        currentSn, currentDeviceId, currentDeviceId2, currentStbType, currentLien, currentAgent
    ).empreinte()

    private fun getCacheKey(baseUrl: String, mac: String, type: String, extra: String = "") = "stalker_${(baseUrl + mac + type + extra).hashCode()}"

    private fun isRecent(key: String, hours: Int = 24): Boolean {
        val file = cacheManager.getFile(key) ?: return false
        val millis = hours * 60 * 60 * 1000L
        return System.currentTimeMillis() - file.lastModified() < millis
    }

    fun getExpirationDate(): String = expirationDate

    // Date de fin d'abonnement PAR COMPTE (portail propre + MAC, comme l'identité), avec l'instant où le portail l'a
    // donnée (07/12/2026). « expirationDate » ci-dessus est une seule case pour tous les comptes Stalker : une mise à
    // jour en arrière-plan d'un compte pourrait y lire la date d'un autre. Sert à mettre un compte en erreur dès son
    // 1er refus quand son abonnement est fini (util/EchecsListes, util/FinAbonnement).
    private val finsAbonnement = java.util.concurrent.ConcurrentHashMap<String, Pair<String, Long>>()

    /** Date de fin donnée par le portail de ce compte, et l'instant de sa lecture ; null si jamais lue ou vide. */
    fun finAbonnement(baseUrl: String, mac: String): Pair<String, Long>? =
        if (mac.isBlank()) null else finsAbonnement[cleIdentite(baseUrl, mac)]

    private fun noterFinAbonnement(baseUrl: String, mac: String, date: String, lu: Long) {
        val cle = cleIdentite(baseUrl, mac)
        if (date.isBlank()) finsAbonnement.remove(cle) else finsAbonnement[cle] = date to lu
    }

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
        val empreinte = empreinteCourante()

        // 21/12/2026 : un jeton obtenu avec une autre identité (modèle, connexion, agent, sn…) ne sert plus : le portail
        // doit recevoir la nouvelle au get_profile.
        if (sessionToken.isNotBlank() && sessionEmpreinte != empreinte) {
            Log.w(TAG, "Identité de la box changée : nouvelle identification")
            sessionToken = ""
        }

        // 1. Si on a déjà un token valide en mémoire, on continue
        if (sessionToken.isNotBlank()) return Result.success(Unit)

        // 2. Tenter de restaurer la session depuis le cache (valide 12h pour le token)
        val authCacheKey = getCacheKey(baseUrl, mac, "auth_session")
        if (isRecent(authCacheKey, hours = 12)) {
            try {
                val cachedAuth = cacheManager.loadCache(authCacheKey, object : TypeToken<Map<String, String>>() {})
                // Session enregistrée avec une autre identité (21/12/2026) : ignorée. Sans empreinte (enregistrée avant
                // la 1.2.3) : gardée comme avant ; un changement d'options du compte l'efface (oublierSession).
                val autreIdentite = cachedAuth?.get("ident")?.let { it != empreinte } == true
                if (autreIdentite) Log.w(TAG, "Session gardée d'une autre identité de box : ignorée")
                if (cachedAuth != null && !autreIdentite) {
                    sessionEmpreinte = empreinte
                    sessionToken = cachedAuth["token"] ?: ""
                    deviceModel = cachedAuth["model"] ?: "MAG250"
                    expirationDate = cachedAuth["expiry"] ?: ""
                    cachedAuth["box"]?.let { nom -> be.sebo.besoplayer.util.ProfilStalker.Etat.entries.firstOrNull { it.name == nom } }
                        ?.let { etatsBox[cleIdentite(baseUrl, mac)] = it }
                    if (sessionToken.isNotBlank()) {
                        // Lue par le portail quand cette session a été enregistrée (moins de 12 h)
                        val lu = cacheManager.getFile(authCacheKey)?.lastModified() ?: System.currentTimeMillis()
                        noterFinAbonnement(baseUrl, mac, expirationDate, lu)
                        identifieLe.merge(cleIdentite(baseUrl, mac), lu) { a, b -> maxOf(a, b) }
                        return Result.success(Unit)
                    }
                }
            } catch (e: Exception) { Log.w(TAG, "Failed to load auth cache") }
        }

        // 3. Sinon, effectuer le handshake réel
        return withContext(Dispatchers.IO) {
            try {
                // Noté dès l'essai : une identification qui échoue compte aussi (util/ProfilStalker.peutRenouveler)
                identifieLe[cleIdentite(baseUrl, mac)] = System.currentTimeMillis()
                val cleanBaseUrl = baseUrl.trim().removeSuffix("/").removeSuffix("/c")
                fetchRaw("$cleanBaseUrl/c/version.js", mac)
                
                val handshakeUrl = "$cleanBaseUrl$portalPath?type=stb&action=handshake&token=&prehash=0&JsHttpRequest=1-xml"
                val handshake = fetchGet(handshakeUrl, mac)
                val token = handshake.optJSONObject("js")?.optString("token") ?: handshake.optString("token")
                
                if (token.isNullOrBlank()) return@withContext Result.failure(Exception("Handshake failed: No token"))
                sessionToken = token
                sessionEmpreinte = empreinte

                val verString = "ImageDescription: 0.2.18-r23-250; ImageDate: Thu Sep 13 11:31:16 EEST 2018; PORTAL version: 5.3.1; API Version: JS API version: 343"
                val identiteParams = be.sebo.besoplayer.util.StalkerIdentite.parametresProfil(currentSn, currentDeviceId, currentDeviceId2, currentStbType)
                val profileUrl = "$cleanBaseUrl$portalPath?type=stb&action=get_profile&hd=1&ver=${URLEncoder.encode(verString, "UTF-8")}$identiteParams&JsHttpRequest=1-xml"
                val profile = fetchGet(profileUrl, mac, sessionToken)
                val modeleDefaut = be.sebo.besoplayer.util.StalkerIdentite.modele(currentStbType)
                deviceModel = profile.optJSONObject("js")?.optString("stb_type", modeleDefaut) ?: modeleDefaut
                // Ce que le portail dit de la box (14/12/2026) : sert seulement à expliquer une liste vide
                val jsProfil = profile.optJSONObject("js")
                val etatBox = be.sebo.besoplayer.util.ProfilStalker.etat(jsProfil?.opt("id")?.toString(), jsProfil?.opt("status")?.toString())
                etatsBox[cleIdentite(baseUrl, mac)] = etatBox
                if (be.sebo.besoplayer.util.ProfilStalker.raison(etatBox) != null) Log.w(TAG, "Profil du portail : box ${etatBox.name}")
                
                val accountUrl = "$cleanBaseUrl$portalPath?type=account_info&action=get_main_info&JsHttpRequest=1-xml"
                val account = fetchGet(accountUrl, mac, sessionToken)
                val jsAccount = account.optJSONObject("js")
                expirationDate = jsAccount?.optString("phone")?.ifBlank { jsAccount.optString("expire_at", "") } ?: ""
                noterFinAbonnement(baseUrl, mac, expirationDate, System.currentTimeMillis())

                // Sauvegarder la session en cache
                val authData = mapOf("token" to sessionToken, "model" to deviceModel, "expiry" to expirationDate, "box" to etatBox.name, "ident" to empreinte)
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
            // Sous le verrou (14/12/2026) : avant, la session était remise à zéro pendant que d'autres demandes partaient
            authMutex.withLock { lastBaseUrl = ""; resetSession(cleanUrl, cleanMac) }
            val auth = ensureAuthenticated(cleanUrl, cleanMac)
            if (auth.isFailure) return@withContext Result.failure(auth.exceptionOrNull()!!)
            Result.success("Connecté: $deviceModel (Exp: $expirationDate)")
        } catch (e: Exception) { Result.failure(e) }
    }

    /**
     * Ce que le dernier profil du portail dit de la box de ce compte, pour expliquer une liste vide
     * (« Le portail ne reconnaît pas cette box ») ; null quand il n'explique rien. Voir util/ProfilStalker.
     */
    fun raisonBox(baseUrl: String, mac: String): String? =
        if (mac.isBlank()) null else be.sebo.besoplayer.util.ProfilStalker.raison(etatsBox[cleIdentite(baseUrl, mac)])

    /** État de la box d'après le dernier profil lu (util/ProfilStalker), null si jamais lu (14/12/2026). */
    fun etatBox(baseUrl: String, mac: String): be.sebo.besoplayer.util.ProfilStalker.Etat? =
        if (mac.isBlank()) null else etatsBox[cleIdentite(baseUrl, mac)]

    /**
     * « Actualiser » sur le compte (14/12/2026) : ses copies gardées ne servent plus sans redemander au portail, et sa
     * session est oubliée (nouvelle identification à la prochaine demande). Rien n'est effacé : une réponse vide laisse
     * les anciennes listes (util/ListesGardees). Avant, « Actualiser » ne touchait ni aux copies ni à la session.
     */
    suspend fun actualiser(baseUrl: String, mac: String) {
        if (mac.isBlank()) return
        val cle = cleIdentite(baseUrl, mac)
        registre.actualiser(cle, System.currentTimeMillis())
        val cleanUrl = baseUrl.trim().removeSuffix("/").removeSuffix("/c")
        authMutex.withLock {
            if (cleIdentite(lastBaseUrl, currentMac) == cle) sessionToken = ""
            cacheManager.remove(getCacheKey(cleanUrl, mac, "auth_session"))
            identifieLe.remove(cle)
        }
    }

    /**
     * Options de la box d'un compte changées, ou compte ajouté (21/12/2026) : sa session est oubliée, en mémoire et
     * gardée, pour que la prochaine demande refasse l'identification avec le nouveau modèle, la nouvelle connexion et le
     * nouvel agent. Les listes ne sont pas touchées. Les 2 formes de la MAC servent de clé selon l'appel (test : MAC mise
     * en forme ; listes : MAC du compte).
     */
    suspend fun oublierSession(baseUrl: String, mac: String) {
        if (mac.isBlank()) return
        val cle = cleIdentite(baseUrl, mac)
        val cleanUrl = baseUrl.trim().removeSuffix("/").removeSuffix("/c")
        authMutex.withLock {
            if (cleIdentite(lastBaseUrl, currentMac) == cle) sessionToken = ""
            cacheManager.remove(getCacheKey(cleanUrl, mac, "auth_session"))
            cacheManager.remove(getCacheKey(cleanUrl, formatMacAddress(mac), "auth_session"))
            identifieLe.remove(cle)
        }
    }

    /** Une liste du portail, avec la règle des listes gardées (util/ListesGardees) sur la copie [cacheKey]. */
    private suspend fun lireListe(
        cacheKey: String,
        baseUrl: String,
        mac: String,
        garderAncienne: Boolean,
        telecharger: suspend () -> List<PlaylistItem>
    ): be.sebo.besoplayer.util.ListesGardees.Lecture<PlaylistItem> = be.sebo.besoplayer.util.ListesGardees.lire(
        copie = cacheKey,
        compte = cleIdentite(baseUrl, mac),
        registre = registre,
        garderAncienne = garderAncienne,
        dateCopie = { cacheManager.getFile(cacheKey)?.lastModified() },
        lireCopie = { cacheManager.loadCacheStream(cacheKey, object : TypeToken<List<PlaylistItem>>() {}) },
        telecharger = telecharger,
        enregistrer = { cacheManager.saveCacheStream(cacheKey, it) }
    )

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

    /**
     * Dossiers d'un type (live, vod, series). Règle des listes gardées (util/ListesGardees, 14/12/2026) : une réponse
     * vide ne remplace jamais des dossiers déjà reçus ; [garderAncienne] faux (index de recherche) rend alors une liste
     * vide sans toucher à la copie. [siGardee] reçoit la date de l'ancienne copie quand c'est elle qui est rendue.
     * Depuis le même jour : identification vérifiée (avant, une identification ratée laissait partir la demande sans
     * session, et sa réponse vide était gardée 24 h) et session renouvelée quand le portail ne la reconnaît plus.
     */
    suspend fun getFolders(
        baseUrl: String,
        mac: String,
        type: String,
        pin: String? = null,
        garderAncienne: Boolean = true,
        siGardee: ((Long, Exception?) -> Unit)? = null
    ): Result<List<PlaylistItem>> = withContext(Dispatchers.IO) {
        if (mac.isBlank()) return@withContext Result.failure(IllegalStateException("Adresse MAC manquante pour ce compte Stalker"))
        val cacheKey = getCacheKey(baseUrl, mac, "folders_$type", pin ?: "")
        try {
            val lecture = lireListe(cacheKey, baseUrl, mac, garderAncienne) {
                val cleanUrl = baseUrl.trim().removeSuffix("/").removeSuffix("/c")
                ensureAuthenticated(cleanUrl, mac).getOrThrow()
                val action = if (type == "live" || type == "itv") "get_genres" else "get_categories"
                val typeParam = if (type == "live") "itv" else type
                var url = "$cleanUrl$portalPath?type=$typeParam&action=$action&JsHttpRequest=1-xml"
                if (!pin.isNullOrBlank()) url += "&pass=$pin"
                val json = lireReponseListe(cleanUrl, mac, url)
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
                folders
            }
            lecture.gardeeDu?.let { siGardee?.invoke(it, lecture.erreur) }
            lecture.erreur?.let { Log.w(TAG, "Dossiers $type : ancienne copie gardée après une erreur (${it.javaClass.simpleName})") }
            Result.success(lecture.liste)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Result.failure(e)
        }
    }

    /**
     * Contenu d'un dossier (ou toute la liste d'un type, catId « all » / « cat_0 »), avec la même règle des listes
     * gardées que [getFolders].
     */
    suspend fun getItemsForFolder(
        baseUrl: String,
        mac: String,
        type: String,
        catId: String,
        pin: String? = null,
        categoryName: String? = null,
        parentFolder: PlaylistItem? = null,
        garderAncienne: Boolean = true,
        siGardee: ((Long, Exception?) -> Unit)? = null
    ): Result<List<PlaylistItem>> = withContext(Dispatchers.IO) {
        if (mac.isBlank()) return@withContext Result.failure(IllegalStateException("Adresse MAC manquante pour ce compte Stalker"))
        // « items2 » (07/12/2026) : les listes gardées avant étaient coupées à 100 pages (util/PagesStalker) ; ce nouveau
        // nom les écarte une fois, sans attendre qu'elles aient 24 h.
        val cacheKey = getCacheKey(baseUrl, mac, "items2_${type}_$catId", pin ?: "")
        try {
          val lecture = lireListe(cacheKey, baseUrl, mac, garderAncienne) {
            val cleanUrl = baseUrl.trim().removeSuffix("/").removeSuffix("/c")
            ensureAuthenticated(cleanUrl, mac).getOrThrow()
            val list = java.util.Collections.synchronizedList(mutableListOf<PlaylistItem>())
            val passParam = if (!pin.isNullOrBlank()) "&pass=$pin" else ""

            if (type == "live" || type == "itv") {
                val realCatId = catId.removePrefix("cat_").substringBefore(".0")
                fun urlPage(p: Int) = "$cleanUrl$portalPath?type=itv&action=get_ordered_list&genre=$realCatId&force_ch_link_check=1&fav=0&sortby=number&hd=0&p=$p&from_ch_id=0$passParam&JsHttpRequest=1-xml"
                list.addAll(lireToutesLesPages(cleanUrl, mac, ::urlPage) { obj -> parseLiveChannel(obj, cleanUrl, mac, categoryName ?: "Live") })
            } else if (type == "series") {
                when {
                    catId.startsWith("cat_") -> {
                        val realCatId = catId.removePrefix("cat_")
                        fun urlPage(p: Int) = "$cleanUrl$portalPath?type=series&action=get_ordered_list&category=$realCatId&p=$p$passParam&JsHttpRequest=1-xml"
                        list.addAll(lireToutesLesPages(cleanUrl, mac, ::urlPage) { obj -> parseSeriesFolder(obj, realCatId) })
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
                fun urlPage(p: Int) = "$cleanUrl$portalPath?type=$type&action=get_ordered_list&category=$realCatId&p=$p$passParam&JsHttpRequest=1-xml"
                list.addAll(lireToutesLesPages(cleanUrl, mac, ::urlPage) { obj -> parseVodItem(obj, cleanUrl, mac, categoryName ?: "") })
            }
            list.toList()
          }
            lecture.gardeeDu?.let { siGardee?.invoke(it, lecture.erreur) }
            lecture.erreur?.let { Log.w(TAG, "Dossier $type : ancienne copie gardée après une erreur (${it.javaClass.simpleName})") }
            Result.success(lecture.liste)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Result.failure(e)
        }
    }

    /**
     * Toutes les pages d'une liste du portail (util/PagesStalker, 07/12/2026) : la 1re dit combien de titres et de pages
     * il y a, les suivantes sont lues 3 à la fois, chacune avec ses nouveaux essais. Une liste où il manque plus de
     * 20 % des titres annoncés est refusée (exception) : l'ancienne reste. Un titre reçu deux fois (pages décalées
     * par un ajout chez le portail pendant la lecture) n'est gardé qu'une fois.
     */
    private suspend fun lireToutesLesPages(
        cleanUrl: String,
        mac: String,
        urlPage: (Int) -> String,
        lire: (JSONObject) -> PlaylistItem
    ): List<PlaylistItem> {
        fun titres(res: JSONObject): List<PlaylistItem> {
            val data = extractJsonArray(res)
            return (0 until data.length()).map { lire(data.getJSONObject(it)) }
        }
        val premiere = lireReponseListe(cleanUrl, mac, urlPage(1))
        val premiers = titres(premiere)
        val js = premiere.optJSONObject("js") ?: premiere
        val total = js.optInt("total_items", 0)
        val regle = be.sebo.besoplayer.util.PagesStalker
        val parPage = regle.parPage(js.optInt("max_page_items", 0), premiers.size)
        val pages = regle.nombrePages(total, parPage)
        val suivants = regle.pagesSuivantes(pages) { p -> titres(lireReponseListe(cleanUrl, mac, urlPage(p))) }
        val tout = premiers + suivants
        if (!regle.complete(tout.size, total)) throw java.io.IOException(regle.messageIncomplete(tout.size, total))
        if (total > regle.TITRES_MAX) Log.w(TAG, "Liste coupée au plafond : ${regle.TITRES_MAX} titres sur $total")
        if (pages > 100) Log.w(TAG, "Liste lue en entier : $pages pages de $parPage, ${tout.size} titres")
        return tout.distinctBy { it.id to it.url }
    }

    /**
     * Réponse d'une page de liste. Sans « js » ni « data », le portail ne reconnaît plus la session (sa réponse est
     * alors un simple « Authorization failed. ») : nouvelle connexion au portail, une fois, puis la page est redemandée.
     * Depuis le 14/12/2026 : pas de nouvelle connexion si la dernière a moins de 5 min (util/ProfilStalker) ; la
     * réponse est alors rendue telle quelle (liste vide). Ce jour-là, un portail qui ne reconnaissait plus la box
     * répondait vide à tout, et chaque liste relançait une identification complète : 3 en 40 s, pour rien.
     */
    private suspend fun lireReponseListe(cleanUrl: String, mac: String, url: String): JSONObject {
        val jeton = sessionToken
        val res = fetchGet(url, mac, jeton)
        if (res.has("js") || res.has("data")) return res
        if (!renouvelerSession(cleanUrl, mac, jeton)) return res
        return fetchGet(url, mac, sessionToken)
    }

    /**
     * Oublie la session [ancien] (en mémoire et sur le disque), une seule fois même si plusieurs pages la voient expirer,
     * puis se reconnecte. Rend faux, sans rien faire, quand la dernière identification de ce compte a moins de 5 min ;
     * vrai quand une autre page l'a déjà renouvelée (la page est alors redemandée avec la nouvelle).
     */
    private suspend fun renouvelerSession(cleanUrl: String, mac: String, ancien: String): Boolean {
        val cle = cleIdentite(cleanUrl, mac)
        val renouveler = authMutex.withLock {
            when {
                sessionToken != ancien -> true
                !be.sebo.besoplayer.util.ProfilStalker.peutRenouveler(identifieLe[cle], System.currentTimeMillis()) -> false
                else -> {
                    sessionToken = ""
                    cacheManager.remove(getCacheKey(cleanUrl, mac, "auth_session"))
                    true
                }
            }
        }
        if (renouveler) ensureAuthenticated(cleanUrl, mac)
        return renouveler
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
        // User-Agent et X-User-Agent calés sur le stb_type du compte (MAG250 par défaut), au lieu d'une chaîne figée ;
        // depuis le 21/12/2026, avec la connexion choisie (« Link: Ethernet ») et l'agent personnalisé s'il est rempli.
        val userAgent = be.sebo.besoplayer.util.StalkerIdentite.userAgent(currentStbType, currentAgent)
        val xUserAgent = be.sebo.besoplayer.util.StalkerIdentite.xUserAgent(currentStbType, currentLien)
        val builder = Request.Builder().url(url).header("User-Agent", userAgent).header("Referer", "${url.toHttpUrl().scheme}://${url.toHttpUrl().host}/c/index.html").header("Accept", "*/*").header("Accept-Language", "en-US,en;q=0.5").header("X-User-Agent", xUserAgent).header("Pragma", "no-cache").header("Connection", "Close")
        if (mac.isNotBlank()) builder.header("X-MAC", mac.uppercase()).header("Cookie", "mac=${URLEncoder.encode(mac.uppercase(), "UTF-8")}; stb_lang=en; timezone=Europe/Paris")
        if (!token.isNullOrBlank()) builder.header("Authorization", "Bearer $token")
        return builder.build()
    }

    private fun formatMacAddress(mac: String): String = mac.uppercase().replace(":", "").replace("-", "").let { if (it.length == 12) it.chunked(2).joinToString(":") else mac.uppercase().trim() }
}
