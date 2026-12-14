package be.sebo.besoplayer.util

import android.content.Context
import android.os.StatFs
import android.util.Log
import java.io.*
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.ReentrantReadWriteLock
import javax.inject.Singleton
import javax.inject.Inject
import dagger.hilt.android.qualifiers.ApplicationContext
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonWriter

/**
 * CacheManager with adaptive cache, LRU eviction, and robust error handling.
 * Designed for IPTV apps with large M3U/EPG files.
 * Total cache adapts to available disk space (no fixed global limit).
 */
@Singleton
class CacheManager @Inject constructor(@ApplicationContext context: Context) {

    companion object {
        private const val TAG = "CacheManager"

        // Minimum free disk space required before writing (500 MB)
        private const val MIN_FREE_SPACE_BYTES = 500L * 1024L * 1024L

        // Margin to keep free after writing (200 MB)
        private const val FREE_SPACE_MARGIN = 200L * 1024L * 1024L

        // Max key length before hashing
        private const val MAX_KEY_LENGTH = 80

        // Cache key prefixes for type-based eviction
        private const val PREFIX_M3U = "m3u_"
        private const val PREFIX_EPG = "epg_"
        private const val PREFIX_IMG = "img_"
        private const val PREFIX_API = "api_"
    }

    private val cacheDir: File = File(context.cacheDir, "beso_cache").apply {
        if (!exists()) mkdirs()
    }

    // LRU tracking: key -> last access time
    private val accessTimes = ConcurrentHashMap<String, Long>()

    // Lock for thread-safe operations
    private val lock = ReentrantReadWriteLock()

    private val gson = com.google.gson.Gson()

    init {
        // Load existing files into access times on startup
        loadExistingFiles()
    }

    /**
     * Load existing cache files to populate access times.
     */
    private fun loadExistingFiles() {
        try {
            val files = cacheDir.listFiles()
            if (files != null) {
                for (file in files) {
                    if (file.isFile) {
                        accessTimes[file.name] = file.lastModified()
                    }
                }
            }
            Log.d(TAG, "Loaded ${accessTimes.size} existing cache entries")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to load existing cache files", e)
        }
    }

    /**
     * Sanitize a key to create a valid, safe filename.
     * Uses SHA-256 hash if key is too long or contains invalid characters.
     */
    fun sanitizeKey(key: String): String {
        val trimmed = key.trim()

        // If key is short and safe, use it directly
        if (trimmed.length <= MAX_KEY_LENGTH && trimmed.all { it.isLetterOrDigit() || it in "_-." }) {
            return trimmed
        }

        // Otherwise hash it
        return try {
            val digest = MessageDigest.getInstance("SHA-256")
            val hash = digest.digest(trimmed.toByteArray(Charsets.UTF_8))
            hash.joinToString("") { "%02x".format(it) }.take(64)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to hash key, using fallback", e)
            // Fallback: alphanumeric only, truncated
            trimmed.filter { it.isLetterOrDigit() }.take(MAX_KEY_LENGTH)
        }
    }

    /**
     * Add prefix to key based on data type.
     */
    fun keyWithPrefix(prefix: String, key: String): String {
        return prefix + sanitizeKey(key)
    }

    /**
     * Get a cached file. Returns null if not found or corrupted.
     */
    fun getFile(key: String): File? {
        val safeKey = sanitizeKey(key)
        val file = File(cacheDir, safeKey)

        lock.readLock().lock()
        val result: File? = try {
            if (file.exists() && file.isFile) {
                // Update access time for LRU (in memory only, don't touch disk timestamp which is for staleness)
                val now = System.currentTimeMillis()
                accessTimes[safeKey] = now
                Log.d(TAG, "Cache HIT: $safeKey (${formatSize(file.length())})")
                file
            } else {
                Log.d(TAG, "Cache MISS: $safeKey")
                null
            }
        } finally {
            lock.readLock().unlock()
        }
        return result
    }

    /**
     * Get a cached file as an InputStream. Optimized for large files.
     */
    fun getStream(key: String): InputStream? {
        val file = getFile(key) ?: return null
        return try {
            FileInputStream(file)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to open cache stream for key: $key", e)
            null
        }
    }

    /**
     * Write data to cache. Handles eviction and disk space checks.
     * Returns the cached File or null on failure.
     */
    fun putFile(key: String, data: ByteArray): File? {
        val safeKey = sanitizeKey(key)

        lock.writeLock().lock()
        val result: File? = try {
            // Check disk space
            if (!hasEnoughDiskSpace()) {
                Log.w(TAG, "Insufficient disk space. Attempting cleanup...")
                cleanupCache(data.size.toLong() + FREE_SPACE_MARGIN)

                if (!hasEnoughDiskSpace()) {
                    Log.e(TAG, "Still insufficient disk space after cleanup. Skipping cache write.")
                    null
                } else {
                    writeCacheFile(safeKey, data)
                }
            } else {
                writeCacheFile(safeKey, data)
            }
        } finally {
            lock.writeLock().unlock()
        }
        return result
    }

    /**
     * Write data to cache from an InputStream. Optimized for memory.
     */
    fun putStream(key: String, inputStream: InputStream): File? {
        val safeKey = sanitizeKey(key)
        val file = File(cacheDir, safeKey)
        
        lock.writeLock().lock()
        return try {
            FileOutputStream(file).use { output ->
                inputStream.copyTo(output)
            }
            val now = System.currentTimeMillis()
            accessTimes[safeKey] = now
            file.setLastModified(now)
            Log.d(TAG, "Cache STREAM WRITE: $safeKey (${formatSize(file.length())})")
            file
        } catch (e: Exception) {
            Log.e(TAG, "Failed to write stream to cache: $safeKey", e)
            file.delete()
            null
        } finally {
            lock.writeLock().unlock()
        }
    }

    /**
     * Helper to write file to cache (called within lock).
     */
    private fun writeCacheFile(safeKey: String, data: ByteArray): File? {
        return try {
            val file = File(cacheDir, safeKey)
            file.writeBytes(data)

            // Update access time
            val now = System.currentTimeMillis()
            accessTimes[safeKey] = now
            file.setLastModified(now)

            Log.d(TAG, "Cache WRITE: $safeKey (${formatSize(data.size.toLong())})")
            Log.d(TAG, "Cache usage: ${formatSize(getCurrentCacheSize())}, Free disk: ${formatSize(getFreeDiskSpace())}")

            file
        } catch (e: IOException) {
            Log.e(TAG, "Failed to write cache file: $safeKey", e)
            // Clean up partial write
            try {
                File(cacheDir, safeKey).delete()
            } catch (_: Exception) { }
            null
        } catch (e: Exception) {
            Log.e(TAG, "Unexpected error writing cache: $safeKey", e)
            null
        }
    }

    /**
     * Write string data to cache.
     */
    fun putString(key: String, data: String): File? {
        return putFile(key, data.toByteArray(Charsets.UTF_8))
    }

    /**
     * Read string data from cache.
     */
    fun getString(key: String): String? {
        return try {
            getFile(key)?.readText(Charsets.UTF_8)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to read cached string: $key", e)
            null
        }
    }

    /**
     * Delete a specific cached entry.
     */
    fun remove(key: String): Boolean {
        val safeKey = sanitizeKey(key)
        lock.writeLock().lock()
        val result: Boolean = try {
            accessTimes.remove(safeKey)
            val file = File(cacheDir, safeKey)
            if (file.exists()) {
                file.delete()
            } else {
                false
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to remove cache entry: $safeKey", e)
            false
        } finally {
            lock.writeLock().unlock()
        }
        return result
    }

    /**
     * Met la copie [depuis] à la place de [vers], d'un seul coup (renommage), avec la date de maintenant. Lot
     * listes-gardees (14/12/2026) : une réponse s'écrit à côté de la copie gardée, et ne la remplace qu'une fois lue et
     * jugée bonne (util/ListesGardees). Rend faux si [depuis] n'existe pas ou ne peut pas être renommée.
     */
    fun remplacer(depuis: String, vers: String): Boolean {
        val source = File(cacheDir, sanitizeKey(depuis))
        val cleCible = sanitizeKey(vers)
        val cible = File(cacheDir, cleCible)
        lock.writeLock().lock()
        return try {
            if (!source.isFile) return false
            if (!source.renameTo(cible)) {
                cible.delete()
                if (!source.renameTo(cible)) return false
            }
            val now = System.currentTimeMillis()
            cible.setLastModified(now)
            accessTimes.remove(sanitizeKey(depuis))
            accessTimes[cleCible] = now
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to replace cache entry: $cleCible", e)
            false
        } finally {
            lock.writeLock().unlock()
        }
    }

    /**
     * Clear all cache.
     */
    fun clear() {
        lock.writeLock().lock()
        try {
            accessTimes.clear()
            val files = cacheDir.listFiles()
            if (files != null) {
                for (file in files) {
                    try {
                        file.delete()
                    } catch (e: Exception) {
                        Log.w(TAG, "Failed to delete cache file: ${file.name}", e)
                    }
                }
            }
            Log.d(TAG, "Cache CLEARED")
        } finally {
            lock.writeLock().unlock()
        }
    }

    /**
     * Alias for clear() to maintain compatibility with older code.
     */
    fun clearAll() {
        clear()
    }

    /**
     * Save any data as JSON in cache.
     */
    fun <T> saveCache(key: String, data: T) {
        try {
            // For large data, it's better to use saveCacheStream
            val json = gson.toJson(data)
            putString(key, json)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to serialize data for key: $key", e)
        }
    }

    /**
     * Save any data as JSON in cache using streaming. Recommended for large objects.
     */
    fun <T> saveCacheStream(key: String, data: T) {
        if (data == null) return
        val safeKey = sanitizeKey(key)
        val file = File(cacheDir, safeKey)

        lock.writeLock().lock()
        try {
            FileOutputStream(file).use { fos ->
                BufferedWriter(OutputStreamWriter(fos, Charsets.UTF_8)).use { writer ->
                    gson.toJson(data, writer)
                }
            }
            val now = System.currentTimeMillis()
            accessTimes[safeKey] = now
            file.setLastModified(now)
            Log.d(TAG, "Cache JSON STREAM WRITE: $safeKey (${formatSize(file.length())})")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to serialize JSON stream for key: $key", e)
            file.delete()
        } finally {
            lock.writeLock().unlock()
        }
    }

    /**
     * Load JSON data from cache and deserialize.
     */
    fun <T> loadCache(key: String, typeToken: com.google.gson.reflect.TypeToken<T>): T? {
        val json = getString(key) ?: return null
        return try {
            gson.fromJson(json, typeToken.type)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to parse cache for key: $key", e)
            null
        }
    }

    /**
     * Load JSON data from cache using streaming.
     */
    fun <T> loadCacheStream(key: String, typeToken: com.google.gson.reflect.TypeToken<T>): T? {
        val file = getFile(key) ?: return null
        lock.readLock().lock()
        return try {
            FileInputStream(file).use { fis ->
                BufferedReader(InputStreamReader(fis, Charsets.UTF_8)).use { reader ->
                    val jsonReader = JsonReader(reader)
                    gson.fromJson<T>(jsonReader, typeToken.type)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to parse JSON cache stream for key: $key", e)
            null
        } finally {
            lock.readLock().unlock()
        }
    }

    /**
     * Get current cache size in bytes.
     */
    fun getCurrentCacheSize(): Long {
        return try {
            val files = cacheDir.listFiles()
            var total = 0L
            if (files != null) {
                for (file in files) {
                    if (file.isFile) {
                        total += file.length()
                    }
                }
            }
            total
        } catch (e: Exception) {
            Log.e(TAG, "Failed to calculate cache size", e)
            0L
        }
    }

    /**
     * Get cache statistics for debugging.
     */
    fun getStats(): CacheStats {
        lock.readLock().lock()
        val result: CacheStats = try {
            val files = cacheDir.listFiles() ?: emptyArray()
            var totalSize = 0L
            for (file in files) {
                if (file.isFile) {
                    totalSize += file.length()
                }
            }
            CacheStats(
                totalSize = totalSize,
                fileCount = files.count { it.isFile },
                freeDiskSpace = getFreeDiskSpace()
            )
        } finally {
            lock.readLock().unlock()
        }
        return result
    }

    // ==================== PRIVATE METHODS ====================

    /**
     * Check if there's enough free disk space.
     */
    private fun hasEnoughDiskSpace(): Boolean {
        return getFreeDiskSpace() >= MIN_FREE_SPACE_BYTES
    }

    /**
     * Get available disk space on the cache partition.
     */
    private fun getFreeDiskSpace(): Long {
        return try {
            val stat = StatFs(cacheDir.path)
            stat.availableBlocksLong * stat.blockSizeLong
        } catch (e: Exception) {
            Log.e(TAG, "Failed to get disk space", e)
            Long.MAX_VALUE // Assume enough space if we can't check
        }
    }

    /**
     * Cleanup cache by removing oldest entries until enough space is freed.
     */
    private fun cleanupCache(requiredSpace: Long) {
        val currentSize = getCurrentCacheSize()
        val targetFree = requiredSpace + FREE_SPACE_MARGIN

        Log.d(TAG, "Cache cleanup needed. Current size: ${formatSize(currentSize)}, Need to free: ${formatSize(targetFree)}")

        // Sort entries by last access time (oldest first)
        val sortedEntries = accessTimes.entries
            .sortedBy { it.value }
            .map { it.key }

        var freedSpace = 0L

        for (key in sortedEntries) {
            if (freedSpace >= targetFree) {
                break
            }

            try {
                val file = File(cacheDir, key)
                if (file.exists() && file.isFile) {
                    val fileSize = file.length()
                    file.delete()
                    accessTimes.remove(key)
                    freedSpace += fileSize
                    Log.d(TAG, "Evicted: $key (${formatSize(fileSize)})")
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to evict cache entry: $key", e)
            }
        }

        Log.d(TAG, "Cache cleanup complete. Freed: ${formatSize(freedSpace)}, New size: ${formatSize(getCurrentCacheSize())}")
    }

    /**
     * Format bytes to human-readable string.
     */
    private fun formatSize(bytes: Long): String {
        return when {
            bytes >= 1024 * 1024 * 1024 -> "%.2f GB".format(bytes / (1024.0 * 1024.0 * 1024.0))
            bytes >= 1024 * 1024 -> "%.2f MB".format(bytes / (1024.0 * 1024.0))
            bytes >= 1024 -> "%.2f KB".format(bytes / 1024.0)
            else -> "$bytes B"
        }
    }

    /**
     * Data class for cache statistics.
     */
    data class CacheStats(
        val totalSize: Long,
        val fileCount: Int,
        val freeDiskSpace: Long
    ) {
        val isHealthy: Boolean = freeDiskSpace > MIN_FREE_SPACE_BYTES
    }
}
