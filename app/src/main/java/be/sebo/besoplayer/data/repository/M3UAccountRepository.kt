package be.sebo.besoplayer.data.repository

import android.util.Log
import be.sebo.besoplayer.data.local.M3UAccountDao
import be.sebo.besoplayer.data.model.M3UAccount
import be.sebo.besoplayer.data.model.PlaylistItem
import be.sebo.besoplayer.util.CacheManager
import be.sebo.besoplayer.data.parser.M3UParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.*
import javax.inject.Inject
import javax.inject.Singleton
import com.google.gson.reflect.TypeToken
import okhttp3.OkHttpClient
import okhttp3.Request

@Singleton
class M3UAccountRepository @Inject constructor(
    private val accountDao: M3UAccountDao,
    private val cacheManager: CacheManager,
    private val client: OkHttpClient
) {
    val allAccounts: Flow<List<M3UAccount>> = accountDao.getAllAccounts()
    val activeAccounts: Flow<List<M3UAccount>> = accountDao.getActiveAccounts()

    suspend fun addAccount(
        name: String,
        url: String,
        username: String? = null,
        password: String? = null,
        macAddress: String? = null,
        expiryDate: String? = null,
        isActive: Boolean = true,
        stalkerSn: String? = null,
        stalkerDeviceId: String? = null,
        stalkerDeviceId2: String? = null,
        stalkerStbType: String? = null,
        stalkerLink: String? = null,
        stalkerUserAgent: String? = null
    ) {
        val account = M3UAccount(
            name = name,
            url = url,
            username = username,
            password = password,
            macAddress = macAddress,
            expiryDate = expiryDate,
            isActive = isActive,
            stalkerSn = stalkerSn,
            stalkerDeviceId = stalkerDeviceId,
            stalkerDeviceId2 = stalkerDeviceId2,
            stalkerStbType = stalkerStbType,
            stalkerLink = stalkerLink,
            stalkerUserAgent = stalkerUserAgent
        )
        withContext(Dispatchers.IO) {
            accountDao.insertAccount(account)
        }
    }

    suspend fun deleteAccount(account: M3UAccount) {
        withContext(Dispatchers.IO) {
            accountDao.deleteAccount(account)
        }
    }

    suspend fun getAccountById(id: Long): M3UAccount? {
        return withContext(Dispatchers.IO) {
            accountDao.getAccountById(id)
        }
    }

    suspend fun updateAccount(account: M3UAccount) {
        withContext(Dispatchers.IO) {
            accountDao.updateAccount(account)
        }
    }

    suspend fun toggleAccountActive(id: Long, active: Boolean) {
        withContext(Dispatchers.IO) {
            accountDao.setAccountActive(id, active)
        }
    }

    suspend fun clearAllData() {
        withContext(Dispatchers.IO) {
            accountDao.deleteAllAccounts()
            cacheManager.clear()
        }
    }

    suspend fun loadPlaylist(url: String): Result<Pair<List<PlaylistItem>, Boolean>> {
        return withContext(Dispatchers.IO) {
            val cacheKey = "m3u_${url.hashCode()}"
            
            // 1. Check cache first
            val cachedData = try {
                cacheManager.loadCacheStream(cacheKey, object : TypeToken<List<PlaylistItem>>() {})
            } catch (e: Exception) { null }

            if (cachedData != null && isRecent(cacheKey)) {
                Log.d("M3UAccountRepository", "Loaded playlist from cache")
                return@withContext Result.success(Pair(cachedData, true))
            }

            // 2. Fetch from network
            try {
                val startTime = System.currentTimeMillis()
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", "Lavf53.32.100")
                    .header("Accept", "*/*")
                    .build()
                
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        if (response.code == 404) Log.e("M3UAccountRepository", "404 for $url")
                        throw IOException("HTTP ${response.code}")
                    }
                    val body = response.body ?: throw IOException("Empty body")
                    
                    val encoding = response.header("Content-Encoding")
                    val inputStream = if (encoding != null && encoding.contains("gzip", ignoreCase = true)) {
                        java.util.zip.GZIPInputStream(body.byteStream())
                    } else {
                        body.byteStream()
                    }
                    
                    // Streaming parse
                    val playlistItems = M3UParser.parse(inputStream.bufferedReader().lineSequence())
                    
                    // Save to cache using streaming
                    cacheManager.saveCacheStream(cacheKey, playlistItems)
                    
                    Log.d("M3UAccountRepository", "Loaded playlist from network in ${System.currentTimeMillis() - startTime}ms")
                    Result.success(Pair(playlistItems, false))
                }
            } catch (e: Exception) {
                Log.e("M3UAccountRepository", "Failed to load playlist from $url", e)
                if (cachedData != null) {
                    Log.d("M3UAccountRepository", "Returning expired cached data due to network error")
                    Result.success(Pair(cachedData, true))
                } else {
                    Result.failure(e)
                }
            }
        }
    }

    private fun isRecent(key: String): Boolean {
        val file = cacheManager.getFile(key) ?: return false
        val staleMillis = 24 * 60 * 60 * 1000L // 24 hours
        return System.currentTimeMillis() - file.lastModified() < staleMillis
    }
}
