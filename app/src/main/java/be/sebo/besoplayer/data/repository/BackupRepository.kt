package be.sebo.besoplayer.data.repository

import android.content.Context
import android.util.Log
import be.sebo.besoplayer.data.local.PlaybackProgressDao
import be.sebo.besoplayer.data.model.BackupData
import be.sebo.besoplayer.data.model.DnsBackup
import be.sebo.besoplayer.data.model.PlaylistItem
import be.sebo.besoplayer.data.model.PlaybackProgress
import be.sebo.besoplayer.data.model.RadioItem
import be.sebo.besoplayer.data.model.TraktBackup
import be.sebo.besoplayer.data.model.TmdbBackup
import be.sebo.besoplayer.data.network.DnsSettingsManager
import be.sebo.besoplayer.data.trakt.TraktAuthManager
import be.sebo.besoplayer.data.tmdb.TmdbSettingsManager
import com.google.gson.Gson
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class BackupRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val accountRepository: M3UAccountRepository,
    private val epgRepository: EpgRepository,
    private val dnsSettings: DnsSettingsManager,
    private val traktAuth: TraktAuthManager,
    private val tmdbSettings: TmdbSettingsManager,
    private val radioRepository: RadioRepository,
    private val progressDao: PlaybackProgressDao,
    private val settings: be.sebo.besoplayer.data.preferences.SettingsDataStore
) {
    private val gson = Gson()

    suspend fun createBackupJson(
        selectedAccountIds: Set<Long>,
        includeEpg: Boolean,
        includeFavorites: Boolean,
        includeDns: Boolean,
        includeTrakt: Boolean,
        includeTmdb: Boolean = true,
        includeRadios: Boolean = true,
        includeProgress: Boolean = true,
        includeHistory: Boolean = true
    ): String = withContext(Dispatchers.IO) {
        val accounts = accountRepository.allAccounts.first().filter { selectedAccountIds.contains(it.id) }
        val backup = BackupData(
            accounts = if (accounts.isNotEmpty()) accounts else null,
            epgSources = if (includeEpg) epgRepository.allSources.first() else null,
            favorites = if (includeFavorites) loadFavorites() else null,
            dnsSettings = if (includeDns) DnsBackup(
                selectedProvider = dnsSettings.selectedProvider.first(),
                customProviders = dnsSettings.customProviders.first(),
                hiddenProviders = dnsSettings.hiddenProviders.first()
            ) else null,
            traktAuth = if (includeTrakt) TraktBackup(
                accessToken = traktAuth.accessToken.first(),
                refreshToken = traktAuth.refreshToken.first(),
                // Clé personnelle seulement : la clé intégrée à BesoPlayer ne va jamais dans un fichier.
                clientId = traktAuth.customClientId.first(),
                clientSecret = traktAuth.customClientSecret.first()
            ) else null,
            tmdbSettings = if (includeTmdb) TmdbBackup(
                // Clé personnelle seulement : la clé intégrée à BesoPlayer ne va jamais dans un fichier.
                apiKey = tmdbSettings.customApiKey.first()
            ) else null,
            radios = if (includeRadios) radioRepository.allRadios.first() else null,
            playbackProgress = if (includeProgress) progressDao.getAllProgress().first() else null,
            history = if (includeHistory) loadHistory() else null,
            // Profils et réglages qui suivent la personne (22/11/2026) : sans eux, la progression des
            // profils autres que le principal devenait invisible après une restauration.
            profiles = settings.userProfiles.first(),
            reglages = settings.reglagesPortables()
        )
        gson.toJson(backup)
    }

    suspend fun createSingleAccountBackupJson(account: be.sebo.besoplayer.data.model.M3UAccount): String = withContext(Dispatchers.IO) {
        val backup = BackupData(
            accounts = listOf(account)
        )
        gson.toJson(backup)
    }

    suspend fun importBackup(json: String): Result<ImportResult> = withContext(Dispatchers.IO) {
        try {
            val backup = gson.fromJson(json, BackupData::class.java) ?: return@withContext Result.failure(Exception("Format invalide"))

            val currentAccounts = accountRepository.allAccounts.first()
            val currentFavs = loadFavorites()

            var accAdded = 0
            backup.accounts?.forEach { bAcc ->
                val exists = currentAccounts.any { 
                    it.name == bAcc.name && 
                    it.url == bAcc.url && 
                    it.username == bAcc.username && 
                    it.password == bAcc.password && 
                    it.macAddress == bAcc.macAddress 
                }
                if (!exists) {
                    accountRepository.addAccount(
                        name = bAcc.name, 
                        url = bAcc.url, 
                        username = bAcc.username, 
                        password = bAcc.password, 
                        macAddress = bAcc.macAddress, 
                        expiryDate = bAcc.expiryDate,
                        isActive = false // Les comptes synchronisés/importés sont inactifs par défaut pour éviter la saturation
                    )
                    accAdded++
                }
            }

            var epgAdded = 0
            backup.epgSources?.forEach { bEpg ->
                val currentList = epgRepository.allSources.first()
                val exists = currentList.any { it.url == bEpg.url.trim() }
                if (!exists) {
                    epgRepository.addSource(bEpg.name, bEpg.url)
                    epgAdded++
                }
            }

            var favAdded = 0
            backup.favorites?.let { bFavs ->
                val currentFavs = loadFavorites().toMutableList()
                bFavs.forEach { f -> 
                    if (currentFavs.none { it.id == f.id }) {
                        currentFavs.add(f)
                        favAdded++
                    }
                }
                saveFavorites(currentFavs)
            }

            backup.dnsSettings?.let { dns ->
                dnsSettings.setSelectedProvider(dns.selectedProvider)
                dns.customProviders.forEach { dnsSettings.addCustomProvider(it) }
            }

            backup.traktAuth?.let { trakt ->
                if (!trakt.clientId.isNullOrBlank() && !trakt.clientSecret.isNullOrBlank()) {
                    traktAuth.saveClientCredentials(trakt.clientId, trakt.clientSecret)
                }
                if (trakt.accessToken != null && trakt.refreshToken != null) {
                    traktAuth.saveTokens(trakt.accessToken, trakt.refreshToken)
                }
            }

            backup.tmdbSettings?.let { tmdb ->
                tmdb.apiKey?.let { tmdbSettings.saveApiKey(it) }
            }

            var radiosAdded = 0
            backup.radios?.forEach { bRadio ->
                val currentRadios = radioRepository.allRadios.first()
                if (currentRadios.none { it.url == bRadio.url }) {
                    radioRepository.addRadio(bRadio.name, bRadio.url, bRadio.logo, bRadio.group)
                    radiosAdded++
                }
            }

            backup.playbackProgress?.forEach { progress ->
                progressDao.saveProgress(progress)
            }

            backup.history?.let { bHistory ->
                val currentHistory = loadHistory().toMutableList()
                bHistory.forEach { h ->
                    if (currentHistory.none { it.id == h.id }) {
                        currentHistory.add(h)
                    }
                }
                saveHistory(currentHistory)
            }

            // Profils et réglages (22/11/2026) : complètent l'appareil sans rien y remplacer.
            val profilsAjoutes = settings.completerDepuisSauvegarde(backup.profiles, backup.reglages)
            if (profilsAjoutes > 0) Log.w("BackupRepository", "Profils ajoutés depuis la sauvegarde : $profilsAjoutes")

            Result.success(ImportResult(accAdded, epgAdded, favAdded, radiosAdded))
        } catch (e: Exception) {
            Log.e("BackupRepository", "Import error", e)
            Result.failure(e)
        }
    }

    private fun loadFavorites(): List<PlaylistItem> {
        val prefs = context.getSharedPreferences("besoplayer_favorites", Context.MODE_PRIVATE)
        val json = prefs.getString("favorite_items_json", null) ?: return emptyList()
        return try {
            gson.fromJson(json, Array<PlaylistItem>::class.java).toList()
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun saveFavorites(favs: List<PlaylistItem>) {
        val json = gson.toJson(favs)
        context.getSharedPreferences("besoplayer_favorites", Context.MODE_PRIVATE)
            .edit()
            .putString("favorite_items_json", json)
            .apply()
    }

    private fun loadHistory(): List<PlaylistItem> {
        val prefs = context.getSharedPreferences("besoplayer_history", Context.MODE_PRIVATE)
        val json = prefs.getString("history_items_json", null) ?: return emptyList()
        return try {
            gson.fromJson(json, Array<PlaylistItem>::class.java).toList()
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun saveHistory(items: List<PlaylistItem>) {
        val json = gson.toJson(items)
        context.getSharedPreferences("besoplayer_history", Context.MODE_PRIVATE)
            .edit()
            .putString("history_items_json", json)
            .apply()
    }

    data class ImportResult(
        val accountsAdded: Int,
        val epgAdded: Int,
        val favoritesAdded: Int,
        val radiosAdded: Int = 0
    )
}
