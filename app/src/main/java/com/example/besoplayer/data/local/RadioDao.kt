package com.example.besoplayer.data.local

import androidx.room.*
import com.example.besoplayer.data.model.RadioItem
import kotlinx.coroutines.flow.Flow

@Dao
interface RadioDao {
    @Query("SELECT * FROM radios ORDER BY id ASC")
    fun getAllRadios(): Flow<List<RadioItem>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRadio(radio: RadioItem)

    @Delete
    suspend fun deleteRadio(radio: RadioItem)

    @Query("DELETE FROM radios WHERE `group` = :groupName")
    suspend fun deleteRadiosByGroup(groupName: String)

    @Query("DELETE FROM radios")
    suspend fun deleteAllRadios()
}