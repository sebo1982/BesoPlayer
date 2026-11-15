package com.example.besoplayer.data.local

import androidx.room.*
import com.example.besoplayer.data.model.EpgSource
import kotlinx.coroutines.flow.Flow

@Dao
interface EpgSourceDao {
    @Query("SELECT * FROM epg_sources")
    fun getAllSources(): Flow<List<EpgSource>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSource(source: EpgSource)

    @Update
    suspend fun updateSource(source: EpgSource)

    @Delete
    suspend fun deleteSource(source: EpgSource)

    @Query("SELECT * FROM epg_sources WHERE id = :id")
    suspend fun getSourceById(id: Long): EpgSource?

    @Query("DELETE FROM epg_sources")
    suspend fun deleteAllSources()
}
