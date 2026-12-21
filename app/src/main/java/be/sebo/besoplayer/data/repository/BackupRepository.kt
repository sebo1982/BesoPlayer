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
import be.sebo.besoplayer.util.LectureSauvegarde
import com.google.gson.Gson
import kotlinx.coroutines.CancellationException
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
            // Lecture tolérante (24/11/2026) : une sauvegarde d'une ancienne version (progression sans profil…)
            // est complétée avant la conversion, au lieu d'arrêter l'import en route (util/LectureSauvegarde.kt).
            val lecture = LectureSauvegarde.lire(json, gson) ?: return@withContext Result.failure(Exception("Format invalide"))
            val backup = lecture.sauvegarde
            if (lecture.elementsEcartes > 0) {
                Log.w("BackupRepository", "Éléments incomplets écartés de la sauvegarde : ${lecture.elementsEcartes}")
            }

            // Chaque rubrique à part : avant, la première erreur arrêtait tout, après avoir déjà ajouté
            // comptes et radios, sans dire ce qui était repris ou non.
            val nonRepris = mutableListOf<String>()
            suspend fun rubrique(nom: String, bloc: suspend () -> Unit) {
                try {
                    bloc()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e("BackupRepository", "Import : rubrique « $nom » non reprise", e)
                    nonRepris.add(nom)
                }
            }

            var accAdded = 0
            rubrique("comptes") {
                val currentAccounts = accountRepository.allAccounts.first()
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
                            isActive = false, // Les comptes synchronisés/importés sont inactifs par défaut pour éviter la saturation
                            // Options de la box MAG d'un compte Stalker (21/12/2026) : la sauvegarde les contenait déjà
                            // (compte entier), mais l'import les laissait tomber ; un compte transféré vers la télé
                            // repartait en MAG250 Wi-Fi. Absentes d'une ancienne sauvegarde : null, comme avant.
                            stalkerSn = bAcc.stalkerSn,
                            stalkerDeviceId = bAcc.stalkerDeviceId,
                            stalkerDeviceId2 = bAcc.stalkerDeviceId2,
                            stalkerStbType = bAcc.stalkerStbType,
                            stalkerLink = bAcc.stalkerLink,
                            stalkerUserAgent = bAcc.stalkerUserAgent
                        )
                        accAdded++
                    }
                }
            }

            var epgAdded = 0
            rubrique("sources EPG") {
                backup.epgSources?.forEach { bEpg ->
                    val currentList = epgRepository.allSources.first()
                    val exists = currentList.any { it.url == bEpg.url.trim() }
                    if (!exists) {
                        epgRepository.addSource(bEpg.name, bEpg.url)
                        epgAdded++
                    }
                }
            }

            var favAdded = 0
            rubrique("favoris") {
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
            }

            rubrique("DNS") {
                backup.dnsSettings?.let { dns ->
                    dnsSettings.setSelectedProvider(dns.selectedProvider)
                    dns.customProviders.forEach { dnsSettings.addCustomProvider(it) }
                }
            }

            rubrique("Trakt") {
                backup.traktAuth?.let { trakt ->
                    if (!trakt.clientId.isNullOrBlank() && !trakt.clientSecret.isNullOrBlank()) {
                        traktAuth.saveClientCredentials(trakt.clientId, trakt.clientSecret)
                    }
                    // Connexion reprise seulement si l'appareil n'en a pas (24/11/2026) : une connexion qui marche
                    // n'est plus écrasée par celle d'une sauvegarde ou d'un autre appareil. Le code de
                    // renouvellement de Trakt ne sert qu'une fois : deux appareils qui partagent une connexion
                    // finissent par se déconnecter l'un l'autre ; mieux vaut que chacun se connecte par son code QR.
                    if (trakt.accessToken != null && trakt.refreshToken != null && traktAuth.accessToken.first() == null) {
                        traktAuth.saveTokens(trakt.accessToken, trakt.refreshToken)
                    }
                }
            }

            rubrique("TheMovieDB") {
                backup.tmdbSettings?.let { tmdb ->
                    tmdb.apiKey?.let { tmdbSettings.saveApiKey(it) }
                }
            }

            var radiosAdded = 0
            rubrique("radios") {
                backup.radios?.forEach { bRadio ->
                    val currentRadios = radioRepository.allRadios.first()
                    if (currentRadios.none { it.url == bRadio.url }) {
                        radioRepository.addRadio(bRadio.name, bRadio.url, bRadio.logo, bRadio.group)
                        radiosAdded++
                    }
                }
            }

            // Progression (24/11/2026) : celle de l'appareil gagne si elle est plus récente, pour qu'une
            // sauvegarde ancienne (ou l'envoi d'un autre appareil) ne ramène pas un film en arrière.
            var progressionsReprises = 0
            rubrique("progression") {
                backup.playbackProgress?.forEach { progress ->
                    val ici = progressDao.getProgressForProfile(progress.profileId, progress.mediaId)
                    if (ici == null || ici.lastUpdated < progress.lastUpdated) {
                        progressDao.saveProgress(progress)
                        progressionsReprises++
                    }
                }
            }

            rubrique("historique") {
                backup.history?.let { bHistory ->
                    val currentHistory = loadHistory().toMutableList()
                    bHistory.forEach { h ->
                        if (currentHistory.none { it.id == h.id }) {
                            currentHistory.add(h)
                        }
                    }
                    saveHistory(currentHistory)
                }
            }

            // Profils et réglages (22/11/2026) : complètent l'appareil sans rien y remplacer.
            rubrique("profils et réglages") {
                val profilsAjoutes = settings.completerDepuisSauvegarde(backup.profiles, backup.reglages)
                if (profilsAjoutes > 0) Log.w("BackupRepository", "Profils ajoutés depuis la sauvegarde : $profilsAjoutes")
            }

            if (nonRepris.isNotEmpty()) Log.w("BackupRepository", "Import partiel, non repris : ${nonRepris.joinToString(", ")}")
            Result.success(
                ImportResult(
                    accAdded, epgAdded, favAdded, radiosAdded,
                    progressionsReprises = progressionsReprises,
                    nonRepris = nonRepris.toList(),
                    elementsEcartes = lecture.elementsEcartes
                )
            )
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
        val radiosAdded: Int = 0,
        // 24/11/2026 : ce que l'écran peut dire en plus après une restauration.
        val progressionsReprises: Int = 0,
        val nonRepris: List<String> = emptyList(),
        val elementsEcartes: Int = 0
    )
}
