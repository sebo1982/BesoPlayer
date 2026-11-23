package be.sebo.besoplayer.data.repository

import android.util.Log
import be.sebo.besoplayer.data.remote.*
import be.sebo.besoplayer.util.CacheManager
import com.google.gson.*
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.*
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.io.*
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class EnigmaRepository @Inject constructor(
    private val dnsManager: be.sebo.besoplayer.data.network.DnsManager,
    private val cacheManager: CacheManager
) {
    private val gson = GsonBuilder().setLenient().create()
    
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .dns(dnsManager)
        .addInterceptor { chain ->
            val request = chain.request().newBuilder()
                .header("User-Agent", "Enigma2")
                .header("Accept", "application/xml,application/json,*/*")
                .build()
            chain.proceed(request)
        }
        .build()

    private val service: EnigmaApiService by lazy {
        Retrofit.Builder()
            .baseUrl("http://localhost/") // Pas utilisé car @Url est fourni
            .client(client)
            .addConverterFactory(GsonConverterFactory.create(gson))
            .build()
            .create(EnigmaApiService::class.java)
    }

    private fun getCacheKey(url: String, user: String, type: String): String {
        return "enigma_${(url + user + type).hashCode()}"
    }

    private suspend fun <T> fetchData(
        cacheKey: String,
        fetchFunction: suspend () -> JsonElement,
        typeToken: TypeToken<T>
    ): Result<T> = withContext(Dispatchers.IO) {
        try {
            val json = fetchFunction()
            val parsed = gson.fromJson<T>(json, typeToken.type)
            Result.success(parsed)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun getLiveCategories(apiUrl: String, user: String, pass: String): Result<List<XtreamCategory>> {
        return withContext(Dispatchers.IO) {
            try {
                val responseBody = service.getLiveCategories(apiUrl, user, pass)
                val bodyString = responseBody.string()
                
                if (bodyString.trim().startsWith("<?xml") || bodyString.trim().startsWith("<items")) {
                    val categories = parseXmlCategories(bodyString)
                    Result.success(categories)
                } else {
                    val jsonElement = gson.fromJson(bodyString, JsonElement::class.java)
                    val categories = parseCategories(jsonElement)
                    Result.success(categories)
                }
            } catch (e: Exception) { Result.failure(e) }
        }
    }

    suspend fun getVodCategories(apiUrl: String, user: String, pass: String): Result<List<XtreamCategory>> {
        return withContext(Dispatchers.IO) {
            try {
                val responseBody = service.getVodCategories(apiUrl, user, pass)
                val bodyString = responseBody.string()
                if (bodyString.trim().startsWith("<?xml") || bodyString.trim().startsWith("<items")) {
                    Result.success(parseXmlCategories(bodyString))
                } else {
                    val jsonElement = gson.fromJson(bodyString, JsonElement::class.java)
                    Result.success(parseCategories(jsonElement))
                }
            } catch (e: Exception) { Result.failure(e) }
        }
    }

    suspend fun getSeriesCategories(apiUrl: String, user: String, pass: String): Result<List<XtreamCategory>> {
        return withContext(Dispatchers.IO) {
            try {
                val responseBody = service.getSeriesCategories(apiUrl, user, pass)
                val bodyString = responseBody.string()
                if (bodyString.trim().startsWith("<?xml") || bodyString.trim().startsWith("<items")) {
                    Result.success(parseXmlCategories(bodyString))
                } else {
                    val jsonElement = gson.fromJson(bodyString, JsonElement::class.java)
                    Result.success(parseCategories(jsonElement))
                }
            } catch (e: Exception) { Result.failure(e) }
        }
    }

    private fun parseXmlCategories(xml: String): List<XtreamCategory> {
        val categories = mutableListOf<XtreamCategory>()
        try {
            val factory = org.xmlpull.v1.XmlPullParserFactory.newInstance()
            val parser = factory.newPullParser()
            parser.setInput(StringReader(xml))

            var eventType = parser.eventType
            var currentId = ""
            var currentTitle = ""
            var currentTag = ""

            var inChannel = false

            while (eventType != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                when (eventType) {
                    org.xmlpull.v1.XmlPullParser.START_TAG -> {
                        currentTag = parser.name
                        if (currentTag == "channel") inChannel = true
                    }
                    org.xmlpull.v1.XmlPullParser.TEXT -> {
                        val text = parser.text.trim()
                        if (text.isNotEmpty() && inChannel) {
                            when (currentTag) {
                                "category_id" -> currentId = text
                                "title" -> currentTitle = text
                            }
                        }
                    }
                    org.xmlpull.v1.XmlPullParser.END_TAG -> {
                        if (parser.name == "channel") {
                            if (currentId.isNotBlank() && currentTitle.isNotBlank()) {
                                categories.add(XtreamCategory(category_id = currentId, category_name = decodeBase64(currentTitle)))
                            }
                            currentId = ""
                            currentTitle = ""
                            inChannel = false
                        }
                        currentTag = ""
                    }
                }
                eventType = parser.next()
            }
        } catch (e: Exception) {
            Log.e("EnigmaRepository", "Error parsing XML categories", e)
        }
        return categories
    }

    private fun decodeBase64(input: String): String {
        if (input.isBlank()) return ""
        return try {
            val data = android.util.Base64.decode(input, android.util.Base64.DEFAULT)
            String(data, Charsets.UTF_8)
        } catch (e: Exception) {
            input
        }
    }

    private fun parseCategories(json: JsonElement?): List<XtreamCategory> {
        if (json == null || json.isJsonNull) return emptyList()
        return try {
            when {
                json.isJsonArray -> gson.fromJson(json, object : TypeToken<List<XtreamCategory>>() {}.type)
                json.isJsonObject -> {
                    val obj = json.asJsonObject
                    obj.entrySet().mapNotNull { entry ->
                        try {
                            val cat = gson.fromJson(entry.value, XtreamCategory::class.java)
                            val id = if (cat.category_id == null) entry.key else cat.category_id.toString()
                            if (cat.category_name != null) cat.copy(category_id = id) else null
                        } catch (e: Exception) { null }
                    }
                }
                else -> emptyList()
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    suspend fun getLiveStreams(apiUrl: String, user: String, pass: String, catId: String? = null): Result<List<XtreamLiveStream>> = withContext(Dispatchers.IO) {
        try {
            val responseBody = service.getLiveStreams(apiUrl, user, pass, catId = catId)
            val bodyString = responseBody.string()
            
            if (bodyString.trim().startsWith("<?xml") || bodyString.trim().startsWith("<items")) {
                Result.success(parseXmlStreams(bodyString))
            } else {
                val list = gson.fromJson<List<XtreamLiveStream>>(bodyString, object : TypeToken<List<XtreamLiveStream>>() {}.type)
                Result.success(list)
            }
        } catch (e: Exception) { Result.failure(e) }
    }

    suspend fun getVodStreams(apiUrl: String, user: String, pass: String, catId: String? = null): Result<List<XtreamVodStream>> = withContext(Dispatchers.IO) {
        try {
            val responseBody = service.getVodStreams(apiUrl, user, pass, catId = catId)
            val bodyString = responseBody.string()
            if (bodyString.trim().startsWith("<?xml") || bodyString.trim().startsWith("<items")) {
                Result.success(parseXmlVodStreams(bodyString))
            } else {
                val list = gson.fromJson<List<XtreamVodStream>>(bodyString, object : TypeToken<List<XtreamVodStream>>() {}.type)
                Result.success(list)
            }
        } catch (e: Exception) { Result.failure(e) }
    }

    suspend fun getSeries(apiUrl: String, user: String, pass: String, catId: String? = null): Result<List<XtreamSeries>> = withContext(Dispatchers.IO) {
        try {
            val responseBody = service.getSeries(apiUrl, user, pass, catId = catId)
            val bodyString = responseBody.string()
            if (bodyString.trim().startsWith("<?xml") || bodyString.trim().startsWith("<items")) {
                Result.success(parseXmlSeries(bodyString))
            } else {
                val list = gson.fromJson<List<XtreamSeries>>(bodyString, object : TypeToken<List<XtreamSeries>>() {}.type)
                Result.success(list)
            }
        } catch (e: Exception) { Result.failure(e) }
    }

    private fun parseXmlStreams(xml: String): List<XtreamLiveStream> {
        val streams = mutableListOf<XtreamLiveStream>()
        try {
            val factory = org.xmlpull.v1.XmlPullParserFactory.newInstance()
            val parser = factory.newPullParser()
            parser.setInput(StringReader(xml))

            var eventType = parser.eventType
            var currentTag = ""
            var title = ""
            var streamId = ""
            var icon = ""
            var catId = ""
            var playlistUrl = ""

            while (eventType != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                when (eventType) {
                    org.xmlpull.v1.XmlPullParser.START_TAG -> currentTag = parser.name
                    org.xmlpull.v1.XmlPullParser.TEXT -> {
                        val text = parser.text.trim()
                        if (text.isNotEmpty()) {
                            when (currentTag) {
                                "title" -> title = text
                                "stream_id" -> streamId = text
                                "desc_image" -> icon = text
                                "category_id" -> catId = text
                                "playlist_url", "stream_url" -> playlistUrl = text
                            }
                        }
                    }
                    org.xmlpull.v1.XmlPullParser.END_TAG -> {
                        if (parser.name == "channel") {
                            // Extraction robuste de l'ID depuis l'URL si stream_id est vide
                            if (streamId.isBlank() && playlistUrl.isNotBlank()) {
                                streamId = extractIdFromUrl(playlistUrl)
                            }
                            
                            streams.add(XtreamLiveStream(
                                name = decodeBase64(title),
                                stream_id = if (streamId.isBlank()) title.hashCode().toString() else streamId,
                                stream_icon = icon,
                                category_id = catId,
                                epg_channel_id = null,
                                url = if (playlistUrl.isNotBlank()) playlistUrl else null
                            ))
                            title = ""; streamId = ""; icon = ""; catId = ""; playlistUrl = ""
                        }
                        currentTag = ""
                    }
                }
                eventType = parser.next()
            }
        } catch (e: Exception) {
            Log.e("EnigmaRepository", "Error parsing XML streams", e)
        }
        return streams
    }

    private fun parseXmlVodStreams(xml: String): List<XtreamVodStream> {
        val streams = mutableListOf<XtreamVodStream>()
        try {
            val factory = org.xmlpull.v1.XmlPullParserFactory.newInstance()
            val parser = factory.newPullParser()
            parser.setInput(StringReader(xml))
            var eventType = parser.eventType
            var currentTag = ""
            var title = ""; var streamId = ""; var icon = ""; var catId = ""; var ext = ""; var playlistUrl = ""; var description = ""

            while (eventType != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                when (eventType) {
                    org.xmlpull.v1.XmlPullParser.START_TAG -> currentTag = parser.name
                    org.xmlpull.v1.XmlPullParser.TEXT -> {
                        val text = parser.text.trim()
                        if (text.isNotEmpty()) {
                            when (currentTag) {
                                "title" -> title = text
                                "stream_id" -> streamId = text
                                "desc_image" -> icon = text
                                "category_id" -> catId = text
                                "container_extension" -> ext = text
                                "playlist_url", "stream_url" -> playlistUrl = text
                                "description" -> description = text
                            }
                        }
                    }
                    org.xmlpull.v1.XmlPullParser.END_TAG -> {
                        if (parser.name == "channel") {
                            if (streamId.isBlank() && playlistUrl.isNotBlank()) {
                                streamId = extractIdFromUrl(playlistUrl)
                            }
                            if (streamId.isBlank()) {
                                streamId = be.sebo.besoplayer.util.Identifiants.deSecours(playlistUrl.ifBlank { "$catId|$title" })
                            }
                            streams.add(XtreamVodStream(
                                name = decodeBase64(title),
                                stream_id = streamId,
                                stream_icon = icon,
                                category_id = catId,
                                container_extension = ext,
                                // Seul le numéro TheMovieDB est gardé de la description (23/11/2026) : la fiche en tire
                                // résumé, acteurs et réalisateur ; garder le résumé de 70 000 films pèserait trop sur la télé.
                                tmdb_id = if (description.isNotEmpty()) be.sebo.besoplayer.util.FicheEnigma.numeroTmdb(decodeBase64(description)) else null,
                                url = if (playlistUrl.isNotBlank()) playlistUrl else null
                            ))
                            title = ""; streamId = ""; icon = ""; catId = ""; ext = ""; playlistUrl = ""; description = ""
                        }
                        currentTag = ""
                    }
                }
                eventType = parser.next()
            }
        } catch (e: Exception) {
            Log.e("EnigmaRepository", "Error parsing XML VOD streams", e)
            be.sebo.besoplayer.util.CrashJournal.note("Liste Enigma (films)", e, "${streams.size} films lus avant l'erreur")
        }
        return streams
    }

    private fun parseXmlSeries(xml: String): List<XtreamSeries> {
        val series = mutableListOf<XtreamSeries>()
        try {
            val factory = org.xmlpull.v1.XmlPullParserFactory.newInstance()
            val parser = factory.newPullParser()
            parser.setInput(StringReader(xml))
            var eventType = parser.eventType
            var currentTag = ""
            var title = ""; var sId = ""; var icon = ""; var catId = ""; var playlistUrl = ""

            while (eventType != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                when (eventType) {
                    org.xmlpull.v1.XmlPullParser.START_TAG -> currentTag = parser.name
                    org.xmlpull.v1.XmlPullParser.TEXT -> {
                        val text = parser.text.trim()
                        if (text.isNotEmpty()) {
                            when (currentTag) {
                                "title" -> title = text
                                "series_id", "id" -> sId = text
                                "desc_image", "cover" -> icon = text
                                "category_id" -> catId = text
                                "playlist_url", "stream_url" -> playlistUrl = text
                            }
                        }
                    }
                    org.xmlpull.v1.XmlPullParser.END_TAG -> {
                        if (parser.name == "channel" || parser.name == "series") {
                            if (sId.isBlank() && playlistUrl.isNotBlank()) {
                                sId = extractIdFromUrl(playlistUrl, be.sebo.besoplayer.util.Identifiants.CLES_SERIE)
                            }
                            if (sId.isBlank()) {
                                sId = be.sebo.besoplayer.util.Identifiants.deSecours(playlistUrl.ifBlank { "$catId|$title" })
                            }
                            series.add(XtreamSeries(
                                name = decodeBase64(title),
                                series_id = sId,
                                cover = icon,
                                category_id = catId,
                                url = if (playlistUrl.isNotBlank()) playlistUrl else null
                            ))
                            title = ""; sId = ""; icon = ""; catId = ""; playlistUrl = ""
                        }
                        currentTag = ""
                    }
                }
                eventType = parser.next()
            }
        } catch (e: Exception) {
            Log.e("EnigmaRepository", "Error parsing XML series", e)
            be.sebo.besoplayer.util.CrashJournal.note("Liste Enigma (séries)", e, "${series.size} séries lues avant l'erreur")
        }
        return series
    }

    // Numéro lu dans l'adresse : paramètres d'abord (series_id, stream_id…), puis …/553596.ts.
    // Avant le 19/11/2026, une adresse …/enigma2.php?…&series_id=N donnait « enigma2 » pour toutes les séries.
    private fun extractIdFromUrl(url: String, cles: List<String> = be.sebo.besoplayer.util.Identifiants.CLES_FLUX): String {
        return try {
            be.sebo.besoplayer.util.Identifiants.depuisAdresse(url, cles)
        } catch (e: Exception) {
            ""
        }
    }

    // NB (23/11/2026) : « get_series_info » n'existe pas dans enigma2.php (c'est une demande de player_api.php) ;
    // les saisons et les épisodes passent par lireDossier (get_seasons, puis get_series_streams).
    suspend fun getSeriesInfo(apiUrl: String, user: String, pass: String, seriesId: String): Result<XtreamSeriesInfoResponse> = withContext(Dispatchers.IO) {
        try {
            val json = service.getSeriesInfo(apiUrl, user, pass, seriesId = seriesId)
            val info = gson.fromJson(json, XtreamSeriesInfoResponse::class.java)
            Result.success(info)
        } catch (e: Exception) { Result.failure(e) }
    }

    /** Un élément d'une liste Enigma tel que le serveur le donne, titre et description décodés (23/11/2026). */
    data class CanalEnigma(
        val titre: String,
        val description: String,
        val image: String?,
        val adresseDossier: String?, // <playlist_url> : la liste suivante (saisons d'une série, épisodes d'une saison)
        val adresseFlux: String?     // <stream_url> : la vidéo elle-même
    )

    /**
     * Lit une liste du serveur par son adresse complète : celle qu'il donne lui-même (<playlist_url>) ou une adresse
     * du même modèle (FicheEnigma.adresse). Sert aux saisons d'une série et aux épisodes d'une saison (23/11/2026).
     * L'adresse contient les identifiants : elle ne va jamais au journal.
     */
    suspend fun lireDossier(adresse: String): Result<List<CanalEnigma>> = withContext(Dispatchers.IO) {
        try {
            val requete = Request.Builder().url(adresse).build()
            client.newCall(requete).execute().use { reponse ->
                if (reponse.isSuccessful) Result.success(parseXmlCanaux(reponse.body?.string().orEmpty()))
                else Result.failure(IOException("Serveur Enigma : HTTP ${reponse.code}"))
            }
        } catch (e: Exception) { Result.failure(e) }
    }

    private fun parseXmlCanaux(xml: String): List<CanalEnigma> {
        val canaux = mutableListOf<CanalEnigma>()
        if (xml.isBlank()) return canaux
        try {
            val parser = org.xmlpull.v1.XmlPullParserFactory.newInstance().newPullParser()
            parser.setInput(StringReader(xml))
            var eventType = parser.eventType
            var currentTag = ""
            var dansCanal = false
            var titre = ""; var description = ""; var image = ""; var dossier = ""; var flux = ""
            while (eventType != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                when (eventType) {
                    org.xmlpull.v1.XmlPullParser.START_TAG -> {
                        currentTag = parser.name
                        if (currentTag == "channel") dansCanal = true
                    }
                    org.xmlpull.v1.XmlPullParser.TEXT -> {
                        val text = parser.text.trim()
                        if (text.isNotEmpty() && dansCanal) {
                            when (currentTag) {
                                "title" -> titre = text
                                "description" -> description = text
                                "desc_image" -> image = text
                                "playlist_url" -> dossier = text
                                "stream_url" -> flux = text
                            }
                        }
                    }
                    org.xmlpull.v1.XmlPullParser.END_TAG -> {
                        if (parser.name == "channel") {
                            canaux.add(CanalEnigma(
                                titre = decodeBase64(titre).trim(),
                                description = decodeBase64(description).trim(),
                                image = image.ifBlank { null },
                                adresseDossier = dossier.ifBlank { null },
                                adresseFlux = flux.ifBlank { null }
                            ))
                            titre = ""; description = ""; image = ""; dossier = ""; flux = ""
                            dansCanal = false
                        }
                        currentTag = ""
                    }
                }
                eventType = parser.next()
            }
        } catch (e: Exception) {
            Log.e("EnigmaRepository", "Error parsing XML folder", e)
            be.sebo.besoplayer.util.CrashJournal.note("Liste Enigma (saisons ou épisodes)", e, "${canaux.size} éléments lus avant l'erreur")
        }
        return canaux
    }
}
