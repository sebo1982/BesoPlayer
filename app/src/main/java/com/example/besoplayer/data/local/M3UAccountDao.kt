package com.example.besoplayer.data.local

import androidx.room.*
import com.example.besoplayer.data.model.M3UAccount
import kotlinx.coroutines.flow.Flow

@Dao
interface M3UAccountDao {

    @Query("SELECT * FROM m3u_accounts ORDER BY createdAt DESC")
    fun getAllAccounts(): Flow<List<M3UAccount>>

    @Query("SELECT * FROM m3u_accounts WHERE isActive = 1")
    fun getActiveAccounts(): Flow<List<M3UAccount>>

    @Query("UPDATE m3u_accounts SET isActive = :active WHERE id = :id")
    suspend fun setAccountActive(id: Long, active: Boolean)

    @Query("SELECT * FROM m3u_accounts WHERE id = :id")
    suspend fun getAccountById(id: Long): M3UAccount?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAccount(account: M3UAccount): Long

    @Update
    suspend fun updateAccount(account: M3UAccount)

    @Delete
    suspend fun deleteAccount(account: M3UAccount)

    @Query("UPDATE m3u_accounts SET isActive = 0")
    suspend fun deactivateAllAccounts()

    @Query("UPDATE m3u_accounts SET isActive = 1 WHERE id = :id")
    suspend fun setActiveAccount(id: Long)

    @Query("SELECT COUNT(*) FROM m3u_accounts")
    suspend fun getAccountCount(): Int

    @Query("DELETE FROM m3u_accounts")
    suspend fun deleteAllAccounts()
}