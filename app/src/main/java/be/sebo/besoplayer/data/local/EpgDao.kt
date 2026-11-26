package be.sebo.besoplayer.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import be.sebo.besoplayer.data.model.EpgProgram
import kotlinx.coroutines.flow.Flow

@Dao
interface EpgDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPrograms(programs: List<EpgProgram>)

    @Query("SELECT * FROM epg_programs WHERE channelId = :channelId AND :currentTime >= startTime AND :currentTime < endTime LIMIT 1")
    suspend fun getCurrentProgram(channelId: String, currentTime: Long): EpgProgram?

    // Émission en cours de plusieurs chaînes en une demande (26/11/2026, EpgRepository.getCurrentPrograms) : au plus
    // 900 identifiants par appel (limite de SQLite) ; le choix entre deux émissions qui se chevauchent est fait à part.
    @Query("SELECT * FROM epg_programs WHERE channelId IN (:channelIds) AND :currentTime >= startTime AND :currentTime < endTime")
    suspend fun getCurrentProgramsForChannels(channelIds: List<String>, currentTime: Long): List<EpgProgram>

    @Query("SELECT * FROM epg_programs WHERE channelId = :channelId AND :currentTime >= startTime AND :currentTime < endTime LIMIT 1")
    fun observeCurrentProgram(channelId: String, currentTime: Long): Flow<EpgProgram?>

    @Query("SELECT * FROM epg_programs WHERE channelId = :channelId AND endTime > :startTime ORDER BY startTime ASC")
    suspend fun getUpcomingPrograms(channelId: String, startTime: Long): List<EpgProgram>

    @Query("SELECT * FROM epg_programs WHERE channelId IN (:channelIds) AND endTime > :startTime ORDER BY startTime ASC")
    suspend fun getProgramsForChannels(channelIds: List<String>, startTime: Long): List<EpgProgram>

    @Query("DELETE FROM epg_programs WHERE endTime < :time")
    suspend fun deleteOldPrograms(time: Long)

    @Query("SELECT COUNT(*) FROM epg_programs")
    suspend fun getProgramCount(): Int

    @Query("""
        SELECT * FROM epg_programs
        WHERE (title LIKE '%' || :query || '%' OR description LIKE '%' || :query || '%')
        AND endTime >= :now
        ORDER BY startTime ASC
        LIMIT :limit
    """)
    suspend fun searchEpgPrograms(query: String, now: Long = System.currentTimeMillis(), limit: Int = 50): List<EpgProgram>

    @Query("DELETE FROM epg_programs")
    suspend fun clearAll()
}
