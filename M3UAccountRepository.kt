package com.example.besoplayer.data.repository

import android.util.Log
import com.example.besoplayer.data.local.M3UAccountDao
import com.example.besoplayer.data.model.M3UAccount
import com.example.besoplayer.data.model.PlaylistItem
import com.example.besoplayer.util.CacheManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

@Singleton
class M3UAccountRepository @Inject constructor(
    private val accountDao: M3UAccountDao,
    private val cacheManager: CacheManager
) {
    // Votre code ici
}
