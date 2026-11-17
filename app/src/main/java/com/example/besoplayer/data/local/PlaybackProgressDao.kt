package com.example.besoplayer.data.local

import androidx.room.*
import com.example.besoplayer.data.model.PlaybackProgress
import kotlinx.coroutines.flow.Flow

@Dao
interface PlaybackProgressDao {
    @Query("SELECT * FROM playback_progress WHERE profileId = :profileId AND mediaId = :mediaId")
    suspend fun getProgressForProfile(profileId: String, mediaId: String): PlaybackProgress?

    @Query("SELECT * FROM playback_progress WHERE mediaId = :mediaId")
    suspend fun getProgress(mediaId: String): PlaybackProgress?

    @Query("SELECT * FROM playback_progress WHERE profileId = :profileId")
    fun getAllProgressForProfile(profileId: String): Flow<List<PlaybackProgress>>

    @Query("SELECT * FROM playback_progress")
    fun getAllProgress(): Flow<List<PlaybackProgress>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveProgress(progress: PlaybackProgress)

    @Query("DELETE FROM playback_progress WHERE profileId = :profileId AND mediaId = :mediaId")
    suspend fun deleteProgressForProfile(profileId: String, mediaId: String)

    @Query("DELETE FROM playback_progress WHERE mediaId = :mediaId")
    suspend fun deleteProgress(mediaId: String)

    @Query("DELETE FROM playback_progress WHERE profileId = :profileId")
    suspend fun deleteAllProgressForProfile(profileId: String)

    @Query("DELETE FROM playback_progress")
    suspend fun deleteAllProgress()
}
