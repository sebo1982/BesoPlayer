package be.sebo.besoplayer.data.repository

import android.util.Log
import android.util.Xml
import be.sebo.besoplayer.data.local.EpgDao
import be.sebo.besoplayer.data.local.EpgSourceDao
import be.sebo.besoplayer.data.local.EpgChannelMappingDao
import be.sebo.besoplayer.data.model.EpgProgram
import be.sebo.besoplayer.data.model.EpgSource
import be.sebo.besoplayer.data.model.EpgChannelMapping
import be.sebo.besoplayer.util.CacheManager
import be.sebo.besoplayer.util.NomChaine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.xmlpull.v1.XmlPullParser
import java.io.*
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.zip.GZIPInputStream
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class EpgRepository @Inject constructor(
    private val epgDao: EpgDao,
    private val epgSourceDao: EpgSourceDao,
    private val mappingDao: EpgChannelMappingDao,
    private val client: OkHttpClient,
    private val cacheManager: CacheManager
) {
    private val dateFormatWithZone = SimpleDateFormat("yyyyMMddHHmmss Z", Locale.US)
    private val dateFormatSimple = SimpleDateFormat("yyyyMMddHHmmss", Locale.US)

    private val channelNameMap = java.util.concurrent.ConcurrentHashMap<String, String>()

    val allSources: Flow<List<EpgSource>> = epgSourceDao.getAllSources()

    // Préfixe de compte, de pays (« |FR| » compris depuis le 23/11/2026), espaces, qualité : util/NomChaine, testé.
    private fun normalizeName(name: String): String = NomChaine.normaliserPourGuide(name)

    suspend fun refreshAllEnabledSources(force: Boolean = false) = withContext(Dispatchers.IO) {
        loadMappingsIntoMemory()
        val sources = allSources.first()
        val programCount = try { epgDao.getProgramCount() } catch (e: Exception) { 0 }

        if (sources.isEmpty() || programCount == 0) {
            val defaultSource = EpgSource(name = "XMLTV FR", url = "https://xmltvfr.fr/xmltv/xmltv.xml.gz")
            if (sources.isEmpty()) {
                epgSourceDao.insertSource(defaultSource)
            }
            val targetSource = sources.firstOrNull() ?: defaultSource
            fetchAndParseEpg(targetSource)
        } else if (force) {
            sources.filter { it.enabled }.forEach { source ->
                fetchAndParseEpg(source)
            }
        } else {
            sources.filter { it.enabled }.forEach { source ->
                if (System.currentTimeMillis() - source.lastUpdated > 24 * 60 * 60 * 1000L) {
                    fetchAndParseEpg(source)
                }
            }
        }
    }

    private suspend fun loadMappingsIntoMemory() {
        try {
            mappingDao.getAllMappings().forEach { 
                channelNameMap[it.displayNameNormalized] = it.channelId 
            }
        } catch (e: Exception) {
            Log.e("EpgRepository", "Error loading mappings", e)
        }
    }

    suspend fun fetchAndParseEpg(source: EpgSource) = withContext(Dispatchers.IO) {
        val cacheKey = "epg_${source.url.hashCode()}"
        
        try {
            // Check cache first
            if (isRecent(cacheKey)) {
                cacheManager.getStream(cacheKey)?.use { stream ->
                    Log.d("EpgRepository", "Loading EPG from cache for: ${source.name}")
                    val finalStream = if (source.url.endsWith(".gz") || source.url.contains(".gz")) GZIPInputStream(stream) else stream
                    parseXml(finalStream)
                    return@withContext
                }
            }

            val startTime = System.currentTimeMillis()
            var attempt = 0
            while (attempt < 3) {
                try {
                    val request = Request.Builder()
                        .url(source.url)
                        .header("User-Agent", "Lavf53.32.100")
                        .build()
                    
                    client.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) throw IOException("HTTP ${response.code} for ${source.url}")
                        val body = response.body ?: throw IOException("Empty body for ${source.url}")
                        
                        // Stream directly to cache file
                        val cacheFile = cacheManager.putStream(cacheKey, body.byteStream())
                        if (cacheFile != null) {
                            Log.d("EpgRepository", "Fetched and cached EPG in ${System.currentTimeMillis() - startTime}ms")
                            
                            // Re-open from cache for parsing
                            cacheManager.getStream(cacheKey)?.use { stream ->
                                val finalStream = if (source.url.endsWith(".gz") || source.url.contains(".gz")) GZIPInputStream(stream) else stream
                                parseXml(finalStream)
                            }
                            
                            // Update last updated time in DB
                            epgSourceDao.updateSource(source.copy(lastUpdated = System.currentTimeMillis()))
                            return@withContext
                        }
                    }
                } catch (e: Exception) {
                    attempt++
                    if (attempt < 3) {
                        val delay = (attempt * 2000L)
                        Log.w("EpgRepository", "Attempt $attempt failed for ${source.url}, retrying in $delay ms")
                        kotlinx.coroutines.delay(delay)
                    } else {
                        throw e
                    }
                }
            }
        } catch (e: Exception) {
            Log.e("EpgRepository", "Error fetching/parsing EPG from ${source.url}: ${e.message}")
        }
    }

    private suspend fun parseXml(inputStream: InputStream) {
        val parser = Xml.newPullParser()
        // BufferedInputStream for better performance
        val bis = BufferedInputStream(inputStream)
        parser.setInput(bis, "UTF-8")

        var eventType = parser.eventType
        val programsBuffer = mutableListOf<EpgProgram>()
        val mappingsBuffer = mutableListOf<EpgChannelMapping>()

        var currentChannelId: String? = null
        var currentProgram: MutableEpgProgram? = null

        try {
            while (eventType != XmlPullParser.END_DOCUMENT) {
                val name = parser.name
                when (eventType) {
                    XmlPullParser.START_TAG -> {
                        when (name) {
                            "channel" -> {
                                currentChannelId = parser.getAttributeValue(null, "id")
                                if (currentChannelId != null) {
                                    val normId = normalizeName(currentChannelId)
                                    mappingsBuffer.add(EpgChannelMapping(normId, currentChannelId))
                                    channelNameMap[normId] = currentChannelId
                                }
                            }
                            "display-name" -> {
                                if (currentChannelId != null) {
                                    val displayName = try { parser.nextText() } catch (e: Exception) { "" }
                                    if (displayName.isNotBlank()) {
                                        val norm = normalizeName(displayName)
                                        mappingsBuffer.add(EpgChannelMapping(norm, currentChannelId))
                                        channelNameMap[norm] = currentChannelId
                                    }
                                }
                            }
                            "programme" -> {
                                currentProgram = MutableEpgProgram(
                                    channelId = parser.getAttributeValue(null, "channel"),
                                    startTime = parseDate(parser.getAttributeValue(null, "start")),
                                    endTime = parseDate(parser.getAttributeValue(null, "stop"))
                                )
                            }
                            "title" -> {
                                val title = try { parser.nextText() } catch (e: Exception) { null }
                                if (currentProgram != null) currentProgram.title = title
                            }
                            "desc" -> {
                                val desc = try { parser.nextText() } catch (e: Exception) { null }
                                if (currentProgram != null) currentProgram.description = desc
                            }
                        }
                    }
                    XmlPullParser.END_TAG -> {
                        if (name == "programme" && currentProgram != null) {
                            if (!currentProgram.title.isNullOrBlank() && !currentProgram.channelId.isNullOrBlank()) {
                                val program = currentProgram.toEpgProgram()
                                if (isWithinAcceptableRange(program.startTime, program.endTime)) {
                                    programsBuffer.add(program)
                                }
                            }
                            if (programsBuffer.size >= 1000) {
                                epgDao.insertPrograms(programsBuffer.toList())
                                programsBuffer.clear()
                            }
                            currentProgram = null
                        } else if (name == "channel") {
                            if (mappingsBuffer.size >= 500) {
                                mappingDao.insertMappings(mappingsBuffer.toList())
                                mappingsBuffer.clear()
                            }
                            currentChannelId = null
                        }
                    }
                }
                eventType = parser.next()
            }

            // Final flush
            if (programsBuffer.isNotEmpty()) epgDao.insertPrograms(programsBuffer)
            if (mappingsBuffer.isNotEmpty()) mappingDao.insertMappings(mappingsBuffer)

            // Cleanup: Keep 3 days past and 2 days future for TV Guide performance
            val now = System.currentTimeMillis()
            epgDao.deleteOldPrograms(now - (3 * 24 * 60 * 60 * 1000L))
            Log.d("EpgRepository", "EPG Parse successful")

        } catch (e: Exception) {
            Log.e("EpgRepository", "Fatal error during XML parse at line ${parser.lineNumber}", e)
        } finally {
            try { bis.close() } catch (_: Exception) {}
        }
    }

    private fun isWithinAcceptableRange(startTime: Long, endTime: Long): Boolean {
        val now = System.currentTimeMillis()
        // Reduced range for better performance on TV
        return startTime >= now - 3 * 24 * 60 * 60 * 1000L && endTime <= now + 48 * 60 * 60 * 1000L
    }

    private fun parseDate(dateStr: String?): Long {
        if (dateStr == null) return 0
        return try {
            if (dateStr.contains(" ")) {
                dateFormatWithZone.parse(dateStr)?.time ?: 0
            } else {
                val cleanDate = dateStr.split(" ")[0]
                dateFormatSimple.parse(cleanDate)?.time ?: 0
            }
        } catch (e: Exception) {
            0
        }
    }

    suspend fun getCurrentProgram(idOrName: String): EpgProgram? {
        if (idOrName.isBlank()) return null
        val currentTime = System.currentTimeMillis()
        val resolvedId = resolveChannelId(idOrName)

        var program = epgDao.getCurrentProgram(resolvedId, currentTime)
        if (program == null && resolvedId != idOrName) {
            program = epgDao.getCurrentProgram(idOrName, currentTime)
        }
        return program
    }

    /**
     * Émission en cours de plusieurs chaînes : une demande par paquet de 900 identifiants, au lieu d'une à deux par
     * chaîne avec getCurrentProgram (26/11/2026, util/RythmeGuide). Même règle : identifiant résolu par le nom d'abord,
     * sinon l'identifiant tel quel. Clés du résultat = identifiants demandés (sans les vides).
     */
    suspend fun getCurrentPrograms(idsOrNames: List<String>, currentTime: Long): Map<String, EpgProgram> = withContext(Dispatchers.IO) {
        val demandes = idsOrNames.filter { it.isNotBlank() }.distinct()
        if (demandes.isEmpty()) return@withContext emptyMap()
        val resolus = LinkedHashMap<String, String>(demandes.size)
        for (id in demandes) resolus[id] = resolveChannelId(id)
        val cibles = (resolus.values + resolus.keys).distinct()
        val trouvees = ArrayList<EpgProgram>()
        cibles.chunked(900).forEach { paquet -> trouvees.addAll(epgDao.getCurrentProgramsForChannels(paquet, currentTime)) }
        be.sebo.besoplayer.util.RythmeGuide.emissionsEnCours(resolus, trouvees)
    }

    suspend fun getUpcomingPrograms(idOrName: String): List<EpgProgram> {
        if (idOrName.isBlank()) return emptyList()
        val currentTime = System.currentTimeMillis()
        val resolvedId = resolveChannelId(idOrName)

        var programs = epgDao.getUpcomingPrograms(resolvedId, currentTime)
        if (programs.isEmpty() && resolvedId != idOrName) {
            programs = epgDao.getUpcomingPrograms(idOrName, currentTime)
        }
        return programs
    }

    suspend fun getProgramsSince(idOrName: String, startTime: Long): List<EpgProgram> {
        if (idOrName.isBlank()) return emptyList()
        val resolvedId = resolveChannelId(idOrName)
        var programs = epgDao.getUpcomingPrograms(resolvedId, startTime)
        if (programs.isEmpty() && resolvedId != idOrName) {
            programs = epgDao.getUpcomingPrograms(idOrName, startTime)
        }
        return programs
    }

    suspend fun getProgramsForMultipleChannels(idsOrNames: List<String>, startTime: Long): Map<String, List<EpgProgram>> = withContext(Dispatchers.IO) {
        if (idsOrNames.isEmpty()) return@withContext emptyMap()
        
        if (channelNameMap.isEmpty()) {
            loadMappingsIntoMemory()
        }

        // Résoudre tous les IDs d'un coup
        val resolvedMap = mutableMapOf<String, String>()
        for (id in idsOrNames) {
            resolvedMap[id] = resolveChannelId(id)
        }
        val allTargetIds = (resolvedMap.values + resolvedMap.keys).distinct()
        
        // Requête par paquets de 900 pour respecter les limites SQLite
        val allPrograms = mutableListOf<EpgProgram>()
        allTargetIds.chunked(900).forEach { chunk ->
            allPrograms.addAll(epgDao.getProgramsForChannels(chunk, startTime))
        }
        
        // Regrouper par ID de canal
        val groupedByDbId = allPrograms.groupBy { it.channelId }
        
        // Mapper vers les IDs/Noms d'origine demandés avec fallbacks robustes
        val result = mutableMapOf<String, List<EpgProgram>>()
        for (original in idsOrNames) {
            val resolvedId = resolvedMap[original]
            val fromResolved = if (resolvedId != null) groupedByDbId[resolvedId] else null
            val fromOriginal = groupedByDbId[original]
            val fromNormalized = groupedByDbId[normalizeName(original)]
            
            result[original] = (fromResolved ?: fromOriginal ?: fromNormalized ?: emptyList()).distinctBy { it.startTime }
        }
        result
    }

    private suspend fun resolveChannelId(idOrName: String): String {
        if (channelNameMap.isEmpty()) {
            loadMappingsIntoMemory()
        }
        val norm = normalizeName(idOrName)
        return channelNameMap[norm] ?: idOrName
    }

    suspend fun addSource(name: String, url: String) {
        val sources = allSources.first()
        if (sources.any { it.url == url.trim() }) return // Déjà existant
        epgSourceDao.insertSource(EpgSource(name = name, url = url.trim()))
    }

    suspend fun deleteSource(source: EpgSource) {
        epgSourceDao.deleteSource(source)
    }

    suspend fun updateSource(source: EpgSource) {
        epgSourceDao.updateSource(source)
    }

    suspend fun clearAllData() {
        epgDao.clearAll()
        epgSourceDao.deleteAllSources()
        mappingDao.deleteAllMappings()
        channelNameMap.clear()
    }

    /**
     * Rappels d'émissions (08/12/2026, util/RappelsEmissions) : l'identifiant du guide d'une chaîne telle que
     * [searchPrograms] l'affiche (nom simplifié en capitales, sinon identifiant du guide en capitales), et tous les
     * noms simplifiés qui y mènent. C'est le chemin inverse de [resolveChannelId] : il sert à retrouver, sur tous les
     * comptes, les chaînes qui diffusent une émission.
     */
    suspend fun nomsDuGuide(chaineAffichee: String): be.sebo.besoplayer.util.RappelsEmissions.Guide = withContext(Dispatchers.IO) {
        if (channelNameMap.isEmpty()) loadMappingsIntoMemory()
        val brut = chaineAffichee.trim()
        val id = channelNameMap[brut.lowercase()]
            ?: channelNameMap[normalizeName(brut)]
            ?: channelNameMap.values.firstOrNull { it.equals(brut, ignoreCase = true) }
            ?: brut
        val noms = HashSet<String>()
        for ((nom, cible) in channelNameMap) if (cible.equals(id, ignoreCase = true)) noms.add(nom)
        noms.add(normalizeName(brut))
        noms.add(normalizeName(id))
        be.sebo.besoplayer.util.RappelsEmissions.Guide(id, noms.filter { it.isNotBlank() }.toSet())
    }

    suspend fun searchPrograms(query: String, limit: Int = 50): List<EpgProgram> {
        return try {
            val programs = epgDao.searchEpgPrograms(query, limit = limit)
            val mappings = mappingDao.getAllMappings().associateBy { it.channelId }
            programs.map { program ->
                val mappedName = mappings[program.channelId]?.displayNameNormalized ?: program.channelId
                program.copy(channelId = mappedName.uppercase())
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private data class MutableEpgProgram(
        val channelId: String?,
        val startTime: Long,
        val endTime: Long,
        var title: String? = null,
        var description: String? = null
    ) {
        fun toEpgProgram() = EpgProgram(
            channelId = channelId ?: "",
            title = title ?: "Pas de titre",
            startTime = startTime,
            endTime = endTime,
            description = description
        )
    }

    private fun isRecent(key: String): Boolean {
        val file = cacheManager.getFile(key) ?: return false
        val oneDayMillis = 24 * 60 * 60 * 1000L
        return System.currentTimeMillis() - file.lastModified() < oneDayMillis
    }
}
