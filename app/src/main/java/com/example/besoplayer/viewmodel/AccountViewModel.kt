package com.example.besoplayer.viewmodel

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.besoplayer.data.model.M3UAccount
import com.example.besoplayer.data.repository.M3UAccountRepository
import com.example.besoplayer.data.repository.XtreamRepository
import com.example.besoplayer.data.repository.StalkerRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.GzipSource
import okio.buffer
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import javax.inject.Inject

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.example.besoplayer.data.parser.M3UParser

@HiltViewModel
class AccountViewModel @Inject constructor(
    private val repository: M3UAccountRepository,
    private val xtreamRepository: XtreamRepository,
    private val stalkerRepository: StalkerRepository,
    private val enigmaRepository: com.example.besoplayer.data.repository.EnigmaRepository,
    @ApplicationContext private val context: Context,
    private val dnsManager: com.example.besoplayer.data.network.DnsManager,
    private val okHttpClient: OkHttpClient
) : ViewModel() {

    private val gson = Gson()

    // Client des listes M3U et Enigma : celui de l'appli (DNS choisi dans les réglages, connexions
    // partagées), avec un délai de connexion plus court
    private val listClient: OkHttpClient by lazy {
        okHttpClient.newBuilder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    val allAccounts = repository.allAccounts
    val activeAccounts = repository.activeAccounts

    private val _latestStatus = MutableStateFlow<String?>(null)
    val latestStatus: StateFlow<String?> = _latestStatus.asStateFlow()

    private val _validationSteps = MutableStateFlow<List<ValidationStep>>(emptyList())
    val validationSteps: StateFlow<List<ValidationStep>> = _validationSteps.asStateFlow()

    private val _uiState = MutableStateFlow<AccountUiState>(AccountUiState.Idle)
    val uiState: StateFlow<AccountUiState> = _uiState.asStateFlow()

    private var currentJob: Job? = null

    init {
        viewModelScope.launch {
            uiState.collect { state ->
                when (state) {
                    is AccountUiState.Success -> {
                        _latestStatus.value = state.message
                        kotlinx.coroutines.delay(10000)
                        if (_latestStatus.value == state.message) _latestStatus.value = null
                    }
                    is AccountUiState.Error -> {
                        _latestStatus.value = "❌ ${state.message}"
                    }
                    else -> {}
                }
            }
        }

        // Écouter les événements réseau pour enrichir les étapes de validation
        viewModelScope.launch {
            xtreamRepository.networkEvents.collect { event ->
                updateValidationStepWithNetwork(event.code)
            }
        }
        viewModelScope.launch {
            stalkerRepository.networkEvents.collect { event ->
                updateValidationStepWithNetwork(event.code)
            }
        }
    }

    private fun updateValidationStepWithNetwork(code: Int) {
        val steps = _validationSteps.value.toMutableList()
        val index = steps.indexOfFirst { it.status == StepStatus.LOADING }
        if (index != -1) {
            steps[index] = steps[index].copy(code = code)
            _validationSteps.value = steps
        }
    }

    private fun startValidation(steps: List<String>) {
        _validationSteps.value = steps.map { ValidationStep(it) }
    }

    fun clearValidationSteps() {
        _validationSteps.value = emptyList()
        _uiState.value = AccountUiState.Idle
    }

    private fun updateStep(name: String, status: StepStatus, message: String? = null) {
        val steps = _validationSteps.value.toMutableList()
        val index = steps.indexOfFirst { it.name == name }
        if (index != -1) {
            steps[index] = steps[index].copy(status = status, message = message)
            _validationSteps.value = steps
        }
    }

    override fun onCleared() {
        super.onCleared()
        currentJob?.cancel()
    }

    /**
     * Ajoute un compte M3U direct avec validation
     */
    fun addM3uAccount(name: String, url: String) {
        if (name.isBlank() || url.isBlank()) {
            _uiState.value = AccountUiState.Error("Nom et URL obligatoires")
            return
        }

        viewModelScope.launch(Dispatchers.IO) {
            _uiState.value = AccountUiState.LoadingAccounts
            startValidation(listOf("Vérification URL", "Test Accessibilité", "Analyse M3U"))
            try {
                updateStep("Vérification URL", StepStatus.LOADING)
                val validation = validateM3uUrl(url)
                if (validation.isSuccess) {
                    updateStep("Vérification URL", StepStatus.SUCCESS)
                    updateStep("Analyse M3U", StepStatus.SUCCESS)
                    repository.addAccount(
                        name = name,
                        url = url.trim(),
                        username = null,
                        password = null,
                        macAddress = null
                    )
                    _uiState.value = AccountUiState.Success("Compte M3U ajouté et validé")
                } else {
                    updateStep("Vérification URL", StepStatus.ERROR, validation.exceptionOrNull()?.message)
                    _uiState.value = AccountUiState.Error("URL invalide ou inaccessible")
                }
            } catch (e: Exception) {
                _uiState.value = AccountUiState.Error("Erreur: ${e.message}")
            }
        }
    }

    /**
     * Teste une URL M3U sans sauvegarder
     */
    fun testM3uConnection(url: String, onResult: (Boolean, String) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            val result = validateM3uUrl(url)
            if (result.isSuccess) {
                onResult(true, "Lien valide : ${result.getOrNull()}")
            } else {
                onResult(false, "Lien invalide : ${result.exceptionOrNull()?.message}")
            }
        }
    }

    private suspend fun validateM3uUrl(url: String): Result<String> = withContext(Dispatchers.IO) {
        try {
            val urlObj = java.net.URL(url.trim())
            val host = if (urlObj.port != -1 && urlObj.port != 80 && urlObj.port != 443) {
                "${urlObj.host}:${urlObj.port}"
            } else {
                urlObj.host
            }
            
            val client = OkHttpClient.Builder()
                .connectTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
                .dns(dnsManager) // DNS
                .addInterceptor { chain ->
                    val resp = chain.proceed(chain.request())
                    updateValidationStepWithNetwork(resp.code)
                    resp
                }
                .build()
            
            val request = Request.Builder()
                .url(url.trim())
                .header("Accept", "*/*")
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/139.0.0.0 Safari/537.36")
                .header("Accept-Language", "en-US,en;q=0.5")
                .header("Host", host)
                .header("Connection", "Close")
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext Result.failure(Exception("HTTP ${response.code}"))
                
                val body = response.body ?: return@withContext Result.failure(Exception("Corps vide"))
                
                // Pour la validation, on ne lit que le début du fichier (8KB) pour économiser la data et la RAM
                val source = body.source()
                val preview = source.peek().readUtf8(8192)
                
                if (preview.contains("#EXTM3U", ignoreCase = true)) {
                    Result.success("Playlist valide")
                } else {
                    Result.failure(Exception("Format non reconnu (Manque #EXTM3U)"))
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Ajoute un compte Xtream Codes
     */
    fun addXtreamAccount(
        name: String,
        host: String,
        port: String,
        username: String,
        password: String
    ) {
        if (name.isBlank() || host.isBlank() || username.isBlank() || password.isBlank()) {
            _uiState.value = AccountUiState.Error("Tous les champs Xtream sont obligatoires")
            return
        }

        viewModelScope.launch(Dispatchers.IO) {
            _uiState.value = AccountUiState.LoadingAccounts
            startValidation(listOf("Connexion au serveur", "Authentification", "Vérification statut"))
            try {
                val baseUrl = buildXtreamBaseUrl(host, port)
                
                updateStep("Connexion au serveur", StepStatus.LOADING)
                val authResult = xtreamRepository.authenticate(baseUrl, username, password)

                if (authResult.isSuccess) {
                    updateStep("Connexion au serveur", StepStatus.SUCCESS)
                    updateStep("Authentification", StepStatus.SUCCESS)
                    
                    updateStep("Vérification statut", StepStatus.LOADING)
                    val authResponse = authResult.getOrThrow()
                    val userInfo = authResponse.user_info

                    if (userInfo?.status == "Expired") {
                        updateStep("Vérification statut", StepStatus.ERROR, "Compte expiré")
                        _uiState.value = AccountUiState.Error("Compte expiré")
                        return@launch
                    }
                    if (userInfo?.status == "Banned") {
                        updateStep("Vérification statut", StepStatus.ERROR, "Compte banni")
                        _uiState.value = AccountUiState.Error("Compte banni")
                        return@launch
                    }
                    
                    updateStep("Vérification statut", StepStatus.SUCCESS, "Expire: ${userInfo?.exp_date}")

                    val m3uUrl = xtreamRepository.buildM3uUrl(baseUrl, username, password)

                    repository.addAccount(
                        name = name,
                        url = m3uUrl,
                        username = username,
                        password = password,
                        macAddress = null,
                        expiryDate = userInfo?.exp_date
                    )

                    _uiState.value = AccountUiState.Success("Compte Xtream ajouté")
                } else {
                    updateStep("Connexion au serveur", StepStatus.ERROR, authResult.exceptionOrNull()?.message)
                    val error = authResult.exceptionOrNull()
                    val msg = error?.message ?: ""
                    val userFriendlyMessage = when {
                        msg.contains("JsonReader.setLenient") || msg.contains("MalformedJsonException") ->
                            "Réponse invalide du serveur (HTML au lieu de JSON). Vérifiez l'URL ou le port."
                        msg.contains("Unable to resolve host") -> "Serveur introuvable. Vérifiez l'URL."
                        msg.contains("timeout") -> "Le serveur a mis trop de temps à répondre."
                        else -> msg.ifBlank { "Erreur inconnue" }
                    }
                    _uiState.value = AccountUiState.Error(
                        "Échec connexion: $userFriendlyMessage"
                    )
                }
            } catch (e: Exception) {
                _uiState.value = AccountUiState.Error("Erreur Xtream: ${e.message}")
            }
        }
    }

    /**
     * Teste un compte Xtream sans le sauvegarder
     */
    fun testXtreamConnection(
        host: String,
        port: String,
        username: String,
        password: String,
        onResult: (Boolean, String) -> Unit
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val baseUrl = buildXtreamBaseUrl(host, port)
                val authResult = xtreamRepository.authenticate(baseUrl, username, password)

                if (authResult.isSuccess) {
                    val userInfo = authResult.getOrThrow().user_info
                    val message = "Connecté! Status: ${userInfo?.status}, Expire: ${userInfo?.exp_date ?: "N/A"}"
                    onResult(true, message)
                } else {
                    val error = authResult.exceptionOrNull()
                    val msg = error?.message ?: ""
                    val userFriendlyMessage = when {
                        msg.contains("JsonReader.setLenient") || msg.contains("MalformedJsonException") ->
                            "Réponse invalide du serveur (HTML au lieu de JSON)."
                        msg.contains("Unable to resolve host") -> "Serveur introuvable."
                        msg.contains("timeout") -> "Délai d'attente dépassé."
                        else -> msg.ifBlank { "Erreur inconnue" }
                    }
                    onResult(false, userFriendlyMessage)
                }
            } catch (e: Exception) {
                onResult(false, e.message ?: "Erreur de connexion")
            }
        }
    }

    /**
     * Récupère les chaînes Live d'un compte Xtream
     */
    fun getXtreamLiveStreams(
        account: M3UAccount,
        onResult: (Result<List<com.example.besoplayer.data.remote.XtreamLiveStream>>) -> Unit
    ) {
        val username = account.username ?: return
        val password = account.password ?: return
        val baseUrl = extractBaseUrl(account.url) ?: return

        viewModelScope.launch(Dispatchers.IO) {
            val result = xtreamRepository.getLiveStreams(baseUrl, username, password)
            onResult(result)
        }
    }

    /**
     * Ajoute un compte Stalker (MAC Portal)
     * Effectue un handshake pour valider la MAC avant de sauvegarder
     */
    fun addStalkerAccount(name: String, portalUrl: String, macAddress: String) {
        if (portalUrl.isBlank() || macAddress.isBlank()) {
            _uiState.value = AccountUiState.Error("URL et MAC obligatoires")
            return
        }

        val cleanMac = macAddress.uppercase().trim()

        // Validation format MAC
        if (!isValidMacAddress(cleanMac)) {
            _uiState.value = AccountUiState.Error("Format MAC invalide (XX:XX:XX:XX:XX:XX)")
            return
        }

        viewModelScope.launch(Dispatchers.IO) {
            _uiState.value = AccountUiState.LoadingAccounts
            startValidation(listOf("Handshake", "Chargement profil", "Vérification expiration"))
            try {
                // Tester la connexion avant de sauvegarder
                updateStep("Handshake", StepStatus.LOADING)
                val testResult = stalkerRepository.testConnection(portalUrl, cleanMac)

                if (testResult.isSuccess) {
                    updateStep("Handshake", StepStatus.SUCCESS)
                    updateStep("Chargement profil", StepStatus.SUCCESS)
                    updateStep("Vérification expiration", StepStatus.SUCCESS)
                    
                    val expiry = stalkerRepository.getExpirationDate()
                    repository.addAccount(
                        name = name.ifBlank { "Stalker: $cleanMac" },
                        url = portalUrl.trim().removeSuffix("/"),
                        username = null,
                        password = null,
                        macAddress = cleanMac,
                        expiryDate = expiry
                    )
                    _uiState.value = AccountUiState.Success("Compte Stalker ajouté")
                } else {
                    updateStep("Handshake", StepStatus.ERROR, testResult.exceptionOrNull()?.message)
                    _uiState.value = AccountUiState.Error(
                        "Connexion échouée: ${testResult.exceptionOrNull()?.message}"
                    )
                }
            } catch (e: Exception) {
                _uiState.value = AccountUiState.Error("Erreur Stalker: ${e.message}")
            }
        }
    }

    /**
     * Teste un portail Stalker sans sauvegarder
     */
    fun testStalkerConnection(
        portalUrl: String,
        macAddress: String,
        onResult: (Boolean, String) -> Unit
    ) {
        val cleanMac = macAddress.uppercase().trim()

        if (!isValidMacAddress(cleanMac)) {
            onResult(false, "Format MAC invalide")
            return
        }

        viewModelScope.launch(Dispatchers.IO) {
            val result = stalkerRepository.testConnection(portalUrl, cleanMac)
            if (result.isSuccess) {
                onResult(true, result.getOrThrow())
            } else {
                onResult(false, result.exceptionOrNull()?.message ?: "Erreur de connexion")
            }
        }
    }

    fun updateStalkerAccount(id: Long, name: String, portalUrl: String, macAddress: String) {
        if (portalUrl.isBlank() || macAddress.isBlank()) {
            _uiState.value = AccountUiState.Error("URL et MAC obligatoires")
            return
        }

        val cleanMac = macAddress.uppercase().trim()
        if (!isValidMacAddress(cleanMac)) {
            _uiState.value = AccountUiState.Error("Format MAC invalide")
            return
        }

        viewModelScope.launch(Dispatchers.IO) {
            _uiState.value = AccountUiState.LoadingAccounts
            try {
                val existing = repository.getAccountById(id)
                if (existing != null) {
                    val updated = existing.copy(
                        name = name.ifBlank { "Stalker: $cleanMac" },
                        url = portalUrl.trim().removeSuffix("/"),
                        macAddress = cleanMac,
                        expiryDate = stalkerRepository.getExpirationDate()
                    )
                    repository.updateAccount(updated)
                    _uiState.value = AccountUiState.Success("Compte Stalker mis à jour")
                }
            } catch (e: Exception) {
                _uiState.value = AccountUiState.Error("Erreur: ${e.message}")
            }
        }
    }

    fun updateM3uAccount(id: Long, name: String, url: String) {
        if (name.isBlank() || url.isBlank()) {
            _uiState.value = AccountUiState.Error("Nom et URL obligatoires")
            return
        }

        viewModelScope.launch(Dispatchers.IO) {
            _uiState.value = AccountUiState.LoadingAccounts
            try {
                val existing = repository.getAccountById(id)
                if (existing != null) {
                    val updated = existing.copy(
                        name = name,
                        url = url.trim()
                    )
                    repository.updateAccount(updated)
                    _uiState.value = AccountUiState.Success("Compte M3U mis à jour")
                }
            } catch (e: Exception) {
                _uiState.value = AccountUiState.Error("Erreur: ${e.message}")
            }
        }
    }

    fun updateXtreamAccount(id: Long, name: String, host: String, port: String, username: String, password: String) {
        if (name.isBlank() || host.isBlank() || username.isBlank() || password.isBlank()) {
            _uiState.value = AccountUiState.Error("Tous les champs sont obligatoires")
            return
        }

        viewModelScope.launch(Dispatchers.IO) {
            _uiState.value = AccountUiState.LoadingAccounts
            try {
                val existing = repository.getAccountById(id)
                if (existing != null) {
                    val baseUrl = buildXtreamBaseUrl(host, port)
                    val m3uUrl = xtreamRepository.buildM3uUrl(baseUrl, username, password)
                    val updated = existing.copy(
                        name = name,
                        url = m3uUrl,
                        username = username,
                        password = password
                    )
                    repository.updateAccount(updated)
                    _uiState.value = AccountUiState.Success("Compte Xtream mis à jour")
                }
            } catch (e: Exception) {
                _uiState.value = AccountUiState.Error("Erreur: ${e.message}")
            }
        }
    }

    fun toggleAccountActivation(account: M3UAccount, active: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.toggleAccountActive(account.id, active)
        }
    }

    fun deleteAccount(account: M3UAccount) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.deleteAccount(account)
        }
    }

    /**
     * Récupère la liste de tous les groupes (Live, VOD, Series) pour un compte
     */
    fun fetchGroupsForAccount(account: M3UAccount, onResult: (List<String>) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.value = AccountUiState.LoadingPlaylist(account.id)
            try {
                val groups = when (account.getAccountType()) {
                    com.example.besoplayer.data.model.AccountType.M3U -> {
                        val items = openListStream(account.url).bufferedReader().use { reader ->
                            M3UParser.parse(reader.lineSequence())
                        }
                        items.mapNotNull { it.group }.distinct().sorted()
                    }
                    com.example.besoplayer.data.model.AccountType.XTREAM -> {
                        val baseUrl = extractBaseUrl(account.url) ?: ""
                        val user = account.username ?: ""
                        val pass = account.password ?: ""
                        val live = xtreamRepository.getLiveCategories(baseUrl, user, pass).getOrNull() ?: emptyList()
                        val vod = xtreamRepository.getVodCategories(baseUrl, user, pass).getOrNull() ?: emptyList()
                        val series = xtreamRepository.getSeriesCategories(baseUrl, user, pass).getOrNull() ?: emptyList()
                        (live + vod + series).mapNotNull { it.category_name }.distinct().sorted()
                    }
                    com.example.besoplayer.data.model.AccountType.STALKER -> {
                        val live = stalkerRepository.getFolders(account.url, account.macAddress.orEmpty(), "live").getOrNull() ?: emptyList()
                        val vod = stalkerRepository.getFolders(account.url, account.macAddress.orEmpty(), "vod").getOrNull() ?: emptyList()
                        val series = stalkerRepository.getFolders(account.url, account.macAddress.orEmpty(), "series").getOrNull() ?: emptyList()
                        (live + vod + series).map { it.title }.distinct().sorted()
                    }
                    com.example.besoplayer.data.model.AccountType.ENIGMA -> {
                        val enigmaUrl = buildEnigmaM3uUrl(account)
                        val items = openListStream(enigmaUrl).bufferedReader().use { reader ->
                            M3UParser.parse(reader.lineSequence())
                        }
                        items.mapNotNull { it.group }.distinct().sorted()
                    }
                }
                onResult(groups)
                _uiState.value = AccountUiState.Ready
            } catch (e: Exception) {
                Log.e("AccountViewModel", "Error fetching groups", e)
                _uiState.value = AccountUiState.Error("Impossible de charger les groupes")
            }
        }
    }

    /**
     * Récupère les bouquets catégorisés (Live, VOD, Séries)
     */
    fun fetchCategorizedGroupsForAccount(
        account: M3UAccount,
        onResult: (live: List<String>, vod: List<String>, series: List<String>) -> Unit
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.value = AccountUiState.LoadingPlaylist(account.id)
            try {
                val result = when (account.getAccountType()) {
                    com.example.besoplayer.data.model.AccountType.M3U -> {
                        val trimmed = account.url.trim()
                        val cacheFileName = "playlist_${trimmed.hashCode()}.m3u"
                        val cacheFile = File(context.cacheDir, cacheFileName)
                        
                        val inputStream = if (cacheFile.exists()) {
                            Log.d("AccountViewModel", "Using cache for categorized groups: ${cacheFile.absolutePath}")
                            cacheFile.inputStream()
                        } else {
                            // Adresse jamais écrite dans le journal : elle contient souvent les identifiants du compte
                            Log.d("AccountViewModel", "No cache found, downloading playlist")
                            openListStream(trimmed)
                        }

                        val items = inputStream.use { stream ->
                            M3UParser.parse(
                                stream.bufferedReader().lineSequence()
                            )
                        }
                        
                        val live = items.filter { !isMovie(it) && !isSeries(it) && !it.isRadio }
                            .mapNotNull { it.group }.distinct().sorted()
                        val vod = items.filter { isMovie(it) }
                            .mapNotNull { it.group }.distinct().sorted()
                        val series = items.filter { isSeries(it) }
                            .mapNotNull { it.group }.distinct().sorted()
                        
                        Triple(live, vod, series)
                    }
                    com.example.besoplayer.data.model.AccountType.XTREAM -> {
                        val baseUrl = extractBaseUrl(account.url) ?: ""
                        val user = account.username ?: ""
                        val pass = account.password ?: ""
                        val liveRes = xtreamRepository.getLiveCategories(baseUrl, user, pass)
                        val vodRes = xtreamRepository.getVodCategories(baseUrl, user, pass)
                        val seriesRes = xtreamRepository.getSeriesCategories(baseUrl, user, pass)
                        
                        val live = liveRes.getOrNull()?.mapNotNull { it.category_name } ?: emptyList()
                        val vod = vodRes.getOrNull()?.mapNotNull { it.category_name } ?: emptyList()
                        val series = seriesRes.getOrNull()?.mapNotNull { it.category_name } ?: emptyList()
                        
                        if (live.isEmpty() && vod.isEmpty() && series.isEmpty()) {
                            // Tenter de logguer l'erreur si tout est vide
                            Log.e("AccountViewModel", "Xtream categories are empty. Live error: ${liveRes.exceptionOrNull()?.message}")
                        }
                        
                        Triple(live.distinct().sorted(), vod.distinct().sorted(), series.distinct().sorted())
                    }
                    com.example.besoplayer.data.model.AccountType.STALKER -> {
                        val liveRes = stalkerRepository.getFolders(account.url, account.macAddress.orEmpty(), "live")
                        val vodRes = stalkerRepository.getFolders(account.url, account.macAddress.orEmpty(), "vod")
                        val seriesRes = stalkerRepository.getFolders(account.url, account.macAddress.orEmpty(), "series")
                        
                        val live = liveRes.getOrNull()?.map { it.title } ?: emptyList()
                        val vod = vodRes.getOrNull()?.map { it.title } ?: emptyList()
                        val series = seriesRes.getOrNull()?.map { it.title } ?: emptyList()
                        
                        if (live.isEmpty() && vod.isEmpty() && series.isEmpty()) {
                            Log.e("AccountViewModel", "Stalker categories are empty. Live error: ${liveRes.exceptionOrNull()?.message}")
                        }
                        
                        Triple(live.distinct().sorted(), vod.distinct().sorted(), series.distinct().sorted())
                    }
                    com.example.besoplayer.data.model.AccountType.ENIGMA -> {
                        if (account.url.contains("enigma2.php")) {
                            val user = account.username ?: ""
                            val pass = account.password ?: ""
                            val liveRes = enigmaRepository.getLiveCategories(account.url, user, pass)
                            val vodRes = enigmaRepository.getVodCategories(account.url, user, pass)
                            val seriesRes = enigmaRepository.getSeriesCategories(account.url, user, pass)
                            
                            Triple(
                                liveRes.getOrNull()?.mapNotNull { it.category_name }?.distinct()?.sorted() ?: emptyList(),
                                vodRes.getOrNull()?.mapNotNull { it.category_name }?.distinct()?.sorted() ?: emptyList(),
                                seriesRes.getOrNull()?.mapNotNull { it.category_name }?.distinct()?.sorted() ?: emptyList()
                            )
                        } else {
                            // Enigma2 local est traité comme un M3U généré dynamiquement
                            val enigmaUrl = buildEnigmaM3uUrl(account)
                            val items = openListStream(enigmaUrl).bufferedReader().use { reader ->
                                M3UParser.parse(reader.lineSequence())
                            }
                            val live = items.mapNotNull { it.group }.distinct().sorted()
                            Triple(live, emptyList(), emptyList())
                        }
                    }
                }
                onResult(result.first, result.second, result.third)
                _uiState.value = AccountUiState.Ready
            } catch (e: Exception) {
                Log.e("AccountViewModel", "Error fetching categorized groups", e)
                _uiState.value = AccountUiState.Error("Erreur de chargement des bouquets : ${e.message}")
            }
        }
    }

    /**
     * Ouvre une liste (M3U, Enigma). En http et https : client commun de l'appli (délais maximum,
     * DNS choisi dans les réglages), connexion refermée avec le flux. Sinon : fichier local
     * ou fichier choisi sur l'appareil. Toujours refermer le flux avec use { }.
     */
    private fun openListStream(url: String): java.io.InputStream {
        val adresse = url.trim()
        if (adresse.startsWith("http://", ignoreCase = true) || adresse.startsWith("https://", ignoreCase = true)) {
            val requete = Request.Builder()
                .url(adresse)
                // Même User-Agent que le lecteur, pour ne pas être refusé par certains fournisseurs
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/139.0.0.0 Safari/537.36")
                .build()
            val reponse = listClient.newCall(requete).execute()
            if (!reponse.isSuccessful) {
                val code = reponse.code
                reponse.close()
                throw java.io.IOException("Le serveur a répondu $code")
            }
            val corps = reponse.body
            if (corps == null) {
                reponse.close()
                throw java.io.IOException("Réponse vide du serveur")
            }
            return corps.byteStream()
        }
        if (adresse.startsWith("content://", ignoreCase = true)) {
            return context.contentResolver.openInputStream(Uri.parse(adresse))
                ?: throw java.io.IOException("Fichier illisible")
        }
        return java.net.URL(adresse).openStream()
    }

    private fun isMovie(item: com.example.besoplayer.data.model.PlaylistItem): Boolean {
        val group = item.group?.uppercase() ?: ""
        return group.contains("MOVIES") || group.contains("FILMS") || group.contains("CINEMA") || group.contains("VOD")
    }

    private fun isSeries(item: com.example.besoplayer.data.model.PlaylistItem): Boolean {
        val group = item.group?.uppercase() ?: ""
        return group.contains("SERIES") || group.contains("SERIE") || group.contains("TV SHOWS")
    }

    fun updateHiddenGroups(account: M3UAccount, hiddenGroups: Set<String>) {
        viewModelScope.launch(Dispatchers.IO) {
            val json = gson.toJson(hiddenGroups)
            repository.updateAccount(account.copy(hiddenGroupsJson = json))
        }
    }

    fun getHiddenGroups(account: M3UAccount): Set<String> {
        return try {
            if (account.hiddenGroupsJson.isNullOrBlank()) emptySet()
            else gson.fromJson(account.hiddenGroupsJson, object : TypeToken<Set<String>>() {}.type)
        } catch (e: Exception) { emptySet() }
    }

    fun clearUiState() {
        _uiState.value = AccountUiState.Idle
    }

    fun importM3UFromUri(uri: Uri, customName: String? = null) {
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.value = AccountUiState.LoadingAccounts
            try {
                val fileName = "playlist_local_${System.currentTimeMillis()}.m3u"
                val localFile = File(context.filesDir, fileName)

                withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(localFile).use { output ->
                            input.copyTo(output)
                        }
                    } ?: throw Exception("Fichier inaccessible")
                }

                val accountName = customName ?: uri.lastPathSegment ?: "Fichier local ${System.currentTimeMillis()}"
                repository.addAccount(
                    name = accountName,
                    url = Uri.fromFile(localFile).toString(),
                    username = null,
                    password = null,
                    macAddress = null
                )
                _uiState.value = AccountUiState.Success("Fichier M3U local ajouté")
            } catch (e: Exception) {
                Log.e("AccountViewModel", "Erreur import fichier", e)
                _uiState.value = AccountUiState.Error("Erreur import: ${e.message}")
            }
        }
    }

    fun addEnigmaAccount(
        name: String,
        host: String,
        webPort: String,
        streamPort: String,
        user: String,
        pass: String,
        useTranscoding: Boolean
    ) {
        if (name.isBlank() || host.isBlank()) {
            _uiState.value = AccountUiState.Error("Nom et IP obligatoires")
            return
        }

        viewModelScope.launch(Dispatchers.IO) {
            _uiState.value = AccountUiState.LoadingAccounts
            startValidation(listOf("Connexion au serveur", "Vérification API"))
            try {
                updateStep("Connexion au serveur", StepStatus.LOADING)
                
                val isApi = host.contains("enigma2.php") || !webPort.equals("80") && !webPort.equals("8080") && host.startsWith("http")
                var cleanHost = host.removeSuffix("/")
                if (!isApi && !cleanHost.startsWith("http")) {
                    cleanHost = "http://$cleanHost"
                }
                
                // Si c'est une API mais que l'utilisateur n'a pas mis le script .php
                if (isApi && !cleanHost.contains("enigma2.php")) {
                    cleanHost = if (cleanHost.endsWith("/")) "${cleanHost}enigma2.php" else "$cleanHost/enigma2.php"
                }
                
                val enigmaUrl = if (isApi) {
                    cleanHost
                } else {
                    val justHost = host.removePrefix("http://").removePrefix("https://").removeSuffix("/")
                    val port = webPort.ifBlank { "80" }
                    val sPort = streamPort.ifBlank { "8001" }
                    Uri.Builder()
                        .scheme("enigma2")
                        .encodedAuthority("$justHost:$port")
                        .appendQueryParameter("streamPort", sPort)
                        .appendQueryParameter("transcode", useTranscoding.toString())
                        .build()
                        .toString()
                }

                // Test de connexion
                val testUrl = if (isApi) {
                    "$cleanHost?username=$user&password=$pass&type=get_live_categories"
                } else {
                    val justHost = host.removePrefix("http://").removePrefix("https://").removeSuffix("/")
                    val port = webPort.ifBlank { "80" }
                    "http://$justHost:$port/web/deviceinfo"
                }
                
                val client = OkHttpClient.Builder()
                    .connectTimeout(15, TimeUnit.SECONDS)
                    .addInterceptor { chain ->
                        val req = chain.request().newBuilder()
                            .header("User-Agent", "Lavf/60.16.100")
                            .header("Connection", "close")
                            .header("Accept-Encoding", "identity")
                            .header("icy-metadata", "1")
                            .build()
                        chain.proceed(req)
                    }
                    .build()
                val request = Request.Builder().url(testUrl).build()
                
                val finalRequest = if (!isApi && user.isNotBlank()) {
                    val credential = okhttp3.Credentials.basic(user, pass)
                    request.newBuilder().header("Authorization", credential).build()
                } else request

                client.newCall(finalRequest).execute().use { resp ->
                    if (resp.isSuccessful) {
                        updateStep("Connexion au serveur", StepStatus.SUCCESS)
                        updateStep("Vérification API", StepStatus.SUCCESS)
                        
                        repository.addAccount(
                            name = name,
                            url = enigmaUrl,
                            username = user.ifBlank { null },
                            password = pass.ifBlank { null },
                            macAddress = null
                        )
                        _uiState.value = AccountUiState.Success(if (isApi) "Serveur Enigma API ajouté" else "Décodeur Enigma2 ajouté")
                    } else {
                        updateStep("Connexion au serveur", StepStatus.ERROR, "HTTP ${resp.code}")
                        _uiState.value = AccountUiState.Error("Le serveur a répondu avec l'erreur ${resp.code}")
                    }
                }
            } catch (e: Exception) {
                _uiState.value = AccountUiState.Error("Erreur Enigma: ${e.message}")
            }
        }
    }

    private fun buildEnigmaM3uUrl(account: M3UAccount): String {
        if (account.url.contains("enigma2.php")) {
            return "${account.url}?username=${account.username}&password=${account.password}&type=get_live_categories" // fallback
        }
        val uri = Uri.parse(account.url)
        val host = uri.authority
        val user = account.username
        val pass = account.password
        
        val baseUrl = if (user != null && pass != null) {
            "http://$user:$pass@$host"
        } else {
            "http://$host"
        }
        
        return "$baseUrl/web/services.m3u"
    }

    fun updateEnigmaAccount(id: Long, name: String, host: String, webPort: String, streamPort: String, user: String, pass: String, useTranscoding: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            val cleanHost = host.removePrefix("http://").removePrefix("https://").removeSuffix("/")
            val enigmaUrl = Uri.Builder()
                .scheme("enigma2")
                .encodedAuthority("$cleanHost:${webPort.ifBlank { "80" }}")
                .appendQueryParameter("streamPort", streamPort.ifBlank { "8001" })
                .appendQueryParameter("transcode", useTranscoding.toString())
                .build()
                .toString()
                
            repository.getAccountById(id)?.let {
                repository.updateAccount(it.copy(
                    name = name,
                    url = enigmaUrl,
                    username = user.ifBlank { null },
                    password = pass.ifBlank { null }
                ))
                _uiState.value = AccountUiState.Success("Compte Enigma2 mis à jour")
            }
        }
    }

    // ============ HELPERS ============

    private fun buildXtreamBaseUrl(host: String, port: String): String {
        val isHttps = host.startsWith("https://")
        val protocol = if (isHttps) "https://" else "http://"
        val cleanHost = host.removePrefix("http://").removePrefix("https://").removeSuffix("/")
        
        return if (port.isBlank()) {
            "$protocol$cleanHost"
        } else {
            "$protocol$cleanHost:$port"
        }
    }

    private fun extractBaseUrl(m3uUrl: String): String? {
        return try {
            val url = java.net.URL(m3uUrl)
            "${url.protocol}://${url.host}${if (url.port != -1 && url.port != 80 && url.port != 443) ":${url.port}" else ""}"
        } catch (e: Exception) {
            null
        }
    }

    private fun isValidMacAddress(mac: String): Boolean {
        return mac.matches(Regex("^([0-9A-F]{2}:){5}[0-9A-F]{2}$"))
    }
}

sealed class AccountUiState {
    object Idle : AccountUiState()
    object Loading : AccountUiState()
    object LoadingAccounts : AccountUiState()
    data class LoadingPlaylist(val accountId: Long) : AccountUiState()
    object LoadingEpg : AccountUiState()
    object Ready : AccountUiState()
    data class Success(val message: String) : AccountUiState()
    data class Error(val message: String) : AccountUiState()
}

data class ValidationStep(
    val name: String,
    val status: StepStatus = StepStatus.PENDING,
    val code: Int? = null,
    val message: String? = null
)

enum class StepStatus { PENDING, LOADING, SUCCESS, ERROR }
