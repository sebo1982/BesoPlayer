package com.example.besoplayer.data.repository

import android.util.Log
import android.util.Xml
import com.example.besoplayer.data.local.EpgDao
import com.example.besoplayer.data.local.EpgSourceDao
import com.example.besoplayer.data.local.EpgChannelMappingDao
import com.example.besoplayer.data.model.EpgProgram
import com.example.besoplayer.data.model.EpgSource
import com.example.besoplayer.data.model.EpgChannelMapping
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.xmlpull.v1.XmlPullParser
import java.io.BufferedInputStream
import java.io.InputStream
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
    // Votre code ici
}
