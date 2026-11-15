package com.example.besoplayer.data.local

import androidx.room.*
import com.example.besoplayer.data.model.EpgChannelMapping

@Dao
interface EpgChannelMappingDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMappings(mappings: List<EpgChannelMapping>)

    @Query("SELECT * FROM epg_channel_mappings WHERE displayNameNormalized = :name")
    suspend fun getMapping(name: String): EpgChannelMapping?

    @Query("SELECT * FROM epg_channel_mappings")
    suspend fun getAllMappings(): List<EpgChannelMapping>

    @Query("DELETE FROM epg_channel_mappings")
    suspend fun deleteAllMappings()
}
