package com.example.besoplayer.data.repository

import android.util.Log
import android.util.Xml
import com.example.besoplayer.data.local.EpgDao
import com.example.besoplayer.data.local.EpgSourceDao
import com.example.besoplayer.data.local.EpgChannelMappingDao
import com.example.besoplayer.data.model.EpgProgram
import com.example.besoplayer.data.model.EpgSource
import com.example.besoplayer.data.model.EpgChannelMapping
import com.example.besoplayer.util.CacheManager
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

    companion object {
        private val REGEX_ACCOUNT_PREFIX = Regex("""^\[.*?]\s*""")
        private val REGEX_COUNTRY_PREFIX = Regex("""^[a-z]{2,3}\s*[:|\\-]\s*""")
        private val REGEX_SPACES = Regex("""\s+""")
        private val REGEX_SEPARATORS = Regex("""[:\-|]""")
        private val REGEX_NON_ALPHANUM = Regex("""[^a-z0-9]""")
    }

    private fun normalizeName(name: String): String {
        var n = name.lowercase().trim()
        
        // Supprimer les préfixes de compte [NOM]
        n = REGEX_ACCOUNT_PREFIX.replace(n, "")

        // Supprimer les préfixes de pays courants (ex: "FR:", "FR |", etc.)
        n = REGEX_COUNTRY_PREFIX.replace(n, "")
        
        // Supprimer les espaces et caractères spéciaux
        n = REGEX_SPACES.replace(n, "")
        n = REGEX_SEPARATORS.replace(n, "")
        
        // Supprimer les suffixes de qualité
        val is4k = n.contains("4k") || n.contains("uhd")
        n = n.replace("fhd", "")
             .replace("hd", "")
             .replace("sd", "")
             .replace("hevc", "")
             .replace("4k", "")
             .replace("uhd", "")
             .replace("1080p", "")
             .replace("720p", "")
        
        val base = REGEX_NON_ALPHANUM.replace(n, "")
        return if (is4k) "${base}_4k" else base
    }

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
