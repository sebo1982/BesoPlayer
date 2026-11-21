package com.example.besoplayer.service

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Log
import com.example.besoplayer.data.model.PlaylistItem
import com.example.besoplayer.util.DeviceUtils
import com.google.gson.Gson
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.ServerSocket
import java.net.Socket
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class BesoLinkManager @Inject constructor(
    private val context: Context
) {
    private val nsdManager = context.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? android.net.wifi.WifiManager
    private var multicastLock: android.net.wifi.WifiManager.MulticastLock? = null

    private val serviceType = "_besolink._tcp"
    private val serviceName = "BesoPlayer"
    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null

    fun acquireMulticastLock() {
        try {
            if (multicastLock == null) {
                multicastLock = wifiManager?.createMulticastLock("BesoLinkMulticastLock")?.apply {
                    setReferenceCounted(false)
                }
            }
            if (multicastLock?.isHeld == false) {
                multicastLock?.acquire()
                Log.d("BesoLink", "MulticastLock acquired")
            }
        } catch (e: Exception) {
            Log.e("BesoLink", "Error acquiring MulticastLock: ${e.message}")
        }
    }

    fun releaseMulticastLock() {
        try {
            if (multicastLock?.isHeld == true) {
                multicastLock?.release()
                Log.d("BesoLink", "MulticastLock released")
            }
        } catch (e: Exception) {}
    }
    
    private val _discoveredTvs = MutableStateFlow<List<NsdServiceInfo>>(emptyList())
    val discoveredTvs = _discoveredTvs.asStateFlow()

    private val gson = Gson()
    private var scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var serverSocket: ServerSocket? = null
    
    // Pas de rejeu (replay = 0) : avec replay = 1, le dernier ordre reçu (lire, touche, sauvegarde…) était
    // redonné à chaque nouvel auditeur (service recréé, écran relancé) et s'exécutait une seconde fois.
    private val _receivedCommand = MutableSharedFlow<BesoLinkCommand>(replay = 0, extraBufferCapacity = 64)
    val receivedCommand = _receivedCommand.asSharedFlow()

    // Dernier état de lecture reçu de la TV, pour un écran qui s'ouvre après coup (télécommande)
    private val _lastState = MutableStateFlow<BesoLinkCommand.State?>(null)
    val lastState = _lastState.asStateFlow()

    // Image du code de jumelage, fabriquée sur l'appareil (CodeQr) : rien n'est envoyé à un service en ligne.
    private val _syncQrCode = MutableStateFlow<android.graphics.Bitmap?>(null)
    val syncQrCode = _syncQrCode.asStateFlow()

    private val _isServerActive = MutableStateFlow(false)
    val isServerActive = _isServerActive.asStateFlow()

    sealed class BesoLinkCommand {
        data class Play(val item: PlaylistItem, val position: Long = 0, val queue: List<PlaylistItem>? = null) : BesoLinkCommand()
        data class Backup(val data: String) : BesoLinkCommand()
        data class Remote(val key: String) : BesoLinkCommand()
        data class Text(val text: String) : BesoLinkCommand()
        data class KeyboardState(val isFocused: Boolean, val text: String? = null) : BesoLinkCommand()
        data class Seek(val position: Long) : BesoLinkCommand()
        object GetState : BesoLinkCommand()
        data class State(
            val position: Long,
            val duration: Long,
            val isPlaying: Boolean,
            val title: String?,
            val item: PlaylistItem? = null,
            val mac: String? = null
        ) : BesoLinkCommand()
    }

    // --- TV SIDE: REGISTRATION & SERVER ---

    private var isServerRunning = false
    private var lastRemoteIp: String? = null
    private var lastRemotePort: Int = 8080
    // Télé : un téléphone écoute-t-il encore ? (voir util/EtatTelecommande.kt, mesure du 20/11/2026)
    private val ecouteTelephone = com.example.besoplayer.util.EcouteTelephone()

    fun startServer(force: Boolean = false) {
        if ((!force && !DeviceUtils.isTv(context)) || isServerRunning) return
        
        scope.launch {
            try {
                acquireMulticastLock()
                // Petit délai pour laisser le réseau se stabiliser sur certaines TV
                if (!force) delay(2000)
                
                // Si serverSocket existe déjà et est ouvert sur le port 8080, ne pas le fermer
                if (serverSocket != null && !serverSocket!!.isClosed && serverSocket!!.localPort == 8080) {
                    Log.d("BesoLink", "Server already running on port 8080")
                    isServerRunning = true
                    _isServerActive.value = true
                    return@launch
                }

                try { serverSocket?.close() } catch (_: Exception) {}

                isServerRunning = true
                _isServerActive.value = true
                
                var port = 8080
                var bound = false

                // Ports fixes essayés dans l'ordre (util/RythmeBesoLink.PORTS_ECOUTE) : 8080, puis des ports de
                // secours qui restent les mêmes d'un démarrage à l'autre (sur la Bravia, VLC garde 8080). Trois
                // tours espacés de 300 ms pour un port encore en TIME_WAIT (Samsung/One UI), SO_REUSEADDR *AVANT* le bind.
                tours@ for (attempt in 1..3) {
                    for (candidat in com.example.besoplayer.util.RythmeBesoLink.PORTS_ECOUTE) {
                        val essai = ServerSocket()
                        try {
                            essai.reuseAddress = true
                            essai.bind(java.net.InetSocketAddress(candidat))
                            serverSocket = essai
                            port = candidat
                            bound = true
                            break@tours
                        } catch (e: Exception) {
                            // Port pris : on referme cet essai (l'ancien code le laissait ouvert) et on passe au suivant
                            try { essai.close() } catch (_: Exception) {}
                        }
                    }
                    Log.w("BesoLink", "Attempt $attempt: ports ${com.example.besoplayer.util.RythmeBesoLink.PORTS_ECOUTE} busy, retrying in 300ms...")
                    delay(300)
                }
                if (bound && port != 8080) Log.i("BesoLink", "Port 8080 busy, fixed fallback port $port")

                if (!bound) {
                    Log.w("BesoLink", "Fixed ports unavailable, falling back to ephemeral port")
                    serverSocket = ServerSocket(0).apply { reuseAddress = true }
                    port = serverSocket!!.localPort
                }

                registerService(port)
                generateSyncQrCode(port)

                Log.d("BesoLink", "Receiver server started on port $port")
                
                while (isActive) {
                    val socket = try {
                        serverSocket?.accept()
                    } catch (e: Exception) {
                        null
                    } ?: break
                    handleClient(socket)
                }
            } catch (e: Exception) {
                Log.e("BesoLink", "Receiver error (startServer): ${e.message}", e)
                isServerRunning = false
                _isServerActive.value = false
            }
        }
    }

    private fun generateSyncQrCode(port: Int) {
        val ip = DeviceUtils.getLocalIpAddress() ?: return
        // Même contenu qu'avant : le téléphone (scanQrCodeSync) le lit sans changement.
        val data = "besolink://sync?ip=$ip&port=$port&name=${android.os.Build.MODEL}"
        _syncQrCode.value = com.example.besoplayer.util.CodeQr.image(data)
    }

    private fun registerService(port: Int) {
        registrationListener?.let {
            try { nsdManager.unregisterService(it) } catch (_: Exception) {}
        }
        registrationListener = null

        val cleanModel = android.os.Build.MODEL.replace(Regex("""\s*\(\d+\)$"""), "").trim()
        val desiredServiceName = "${this@BesoLinkManager.serviceName}-$cleanModel"

        val serviceInfo = NsdServiceInfo().apply {
            serviceName = desiredServiceName
            setServiceType(this@BesoLinkManager.serviceType)
            setPort(port)
        }

        registrationListener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) {
                Log.d("BesoLink", "BesoLink Service registered: ${info.serviceName}")
            }
            override fun onRegistrationFailed(info: NsdServiceInfo, error: Int) {}
            override fun onServiceUnregistered(info: NsdServiceInfo) {}
            override fun onUnregistrationFailed(info: NsdServiceInfo, error: Int) {}
        }

        try {
            nsdManager.registerService(serviceInfo, NsdManager.PROTOCOL_DNS_SD, registrationListener)
        } catch (e: Exception) {
            Log.e("BesoLink", "Error registering NSD service: ${e.message}")
        }
    }

    private fun handleClient(socket: Socket) {
        scope.launch {
            try {
                // Délai maximal entre deux paquets : un appareil qui se connecte sans rien envoyer
                // ne garde plus une connexion ouverte indéfiniment.
                socket.soTimeout = 15_000
                lastRemoteIp = socket.inetAddress.hostAddress
                val rawInput = socket.getInputStream().bufferedReader(Charsets.UTF_8).readLine()?.trim()
                if (!rawInput.isNullOrEmpty()) {
                    // Tout message du téléphone (question d'état, ordre, touche) prouve qu'il écoute.
                    // STATE est le seul message qui vient de la télé : il ne compte pas.
                    if (!rawInput.startsWith("STATE ")) ecouteTelephone.noterMessage(android.os.SystemClock.elapsedRealtime())
                    when {
                        rawInput.startsWith("PLAY ") -> {
                            val json = rawInput.substring(5)
                            val playCmd = gson.fromJson(json, BesoLinkCommand.Play::class.java)
                            _receivedCommand.emit(playCmd)
                        }
                        rawInput.startsWith("BACKUP ") -> {
                            val json = rawInput.substring(7)
                            Log.d("BesoLink", "Backup command received, data size: ${json.length} bytes")
                            _receivedCommand.emit(BesoLinkCommand.Backup(json))
                        }
                        rawInput.startsWith("REMOTE ") -> {
                            val key = rawInput.substring(7).trim()
                            Log.d("BesoLink", "Remote command received: $key")
                            _receivedCommand.emit(rawInput.substring(7).trim().let { BesoLinkCommand.Remote(it) })
                        }
                        rawInput.startsWith("TEXT ") -> {
                            val text = rawInput.substring(5)
                            Log.d("BesoLink", "Text command received: $text")
                            _receivedCommand.emit(BesoLinkCommand.Text(text))
                        }
                        rawInput.startsWith("SEEK ") -> {
                            val pos = rawInput.substring(5).trim().toLongOrNull() ?: 0L
                            _receivedCommand.emit(BesoLinkCommand.Seek(pos))
                        }
                        rawInput.startsWith("STATE ") -> {
                            val json = rawInput.substring(6)
                            val state = gson.fromJson(json, BesoLinkCommand.State::class.java)
                            _lastState.value = state
                            _receivedCommand.emit(state)
                        }
                        rawInput.startsWith("KEYBOARD ") -> {
                            val json = rawInput.substring(9)
                            val state = gson.fromJson(json, BesoLinkCommand.KeyboardState::class.java)
                            _receivedCommand.emit(state)
                        }
                        rawInput.startsWith("GET_STATE") -> {
                            val parts = rawInput.trim().split(" ")
                            if (parts.size > 1) {
                                parts[1].toIntOrNull()?.let { lastRemotePort = it }
                            }
                            Log.d("BesoLink", "GetState command received from $lastRemoteIp:$lastRemotePort")
                            _receivedCommand.emit(BesoLinkCommand.GetState)
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e("BesoLink", "Error handling BesoLink client: ${e.message}", e)
                com.example.besoplayer.util.CrashJournal.note("Liaison avec l'autre appareil (réception)", e)
            } finally {
                // Connexion toujours refermée, même en cas d'erreur
                try { socket.close() } catch (_: Exception) {}
            }
        }
    }

    // --- MOBILE SIDE: DISCOVERY & COMMAND ---

    fun startDiscovery() {
        // En mode mobile, on ne démarre pas le serveur mais on cherche les autres
        acquireMulticastLock()
        stopDiscovery()
        _discoveredTvs.value = emptyList()

        discoveryListener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {
                Log.d("BesoLink", "BesoLink Discovery started")
            }
            override fun onServiceFound(service: NsdServiceInfo) {
                // Filtrer le propre appareil par nom de modèle ( NSD peut parfois voir son propre service )
                val localModel = android.os.Build.MODEL
                if (service.serviceName.contains(localModel)) return

                if (service.serviceType == serviceType || service.serviceType == "$serviceType.") {
                    nsdManager.resolveService(service, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
                        override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                            _discoveredTvs.value = (_discoveredTvs.value + serviceInfo).distinctBy { it.host ?: it.serviceName }
                        }
                    })
                }
            }
            override fun onServiceLost(service: NsdServiceInfo) {
                _discoveredTvs.value = _discoveredTvs.value.filter { it.serviceName != service.serviceName }
            }
            override fun onDiscoveryStopped(regType: String) {}
            override fun onStartDiscoveryFailed(regType: String, errorCode: Int) {
                try { nsdManager.stopServiceDiscovery(this) } catch(e: Exception) {}
            }
            override fun onStopDiscoveryFailed(regType: String, errorCode: Int) {
                try { nsdManager.stopServiceDiscovery(this) } catch(e: Exception) {}
            }
        }

        nsdManager.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD, discoveryListener)
    }

    fun stopDiscovery() {
        discoveryListener?.let {
            try { nsdManager.stopServiceDiscovery(it) } catch (e: Exception) {}
        }
        discoveryListener = null
    }

    fun sendPlayCommand(tv: NsdServiceInfo, item: PlaylistItem, position: Long = 0, queue: List<PlaylistItem>? = null) {
        scope.launch {
            try {
                val socket = Socket()
                socket.connect(java.net.InetSocketAddress(tv.host, tv.port), 5000)
                val cmd = BesoLinkCommand.Play(item, position, queue)
                val json = gson.toJson(cmd)
                socket.getOutputStream().write("PLAY $json\n".toByteArray())
                socket.close()
                Log.d("BesoLink", "Play Command sent to ${tv.serviceName} at pos $position with queue size ${queue?.size ?: 0}")
            } catch (e: Exception) {
                Log.e("BesoLink", "Error sending play command, retrying once", e)
                val cmd = BesoLinkCommand.Play(item, position, queue)
                reResolveAndSendCommand(tv, "PLAY ${gson.toJson(cmd)}\n") { success ->
                    if (!success) Log.e("BesoLink", "Play Command retry failed")
                }
            }
        }
    }

    fun sendBackup(tv: NsdServiceInfo, backupJson: String) {
        val host = tv.host?.hostAddress ?: return
        scope.launch {
            try {
                sendBackupToIp(host, tv.port, backupJson)
            } catch (e: Exception) {}
        }
    }

    suspend fun sendBackupToIp(ip: String, port: Int, backupJson: String) = withContext(Dispatchers.IO) {
        var socket: Socket? = null
        try {
            socket = Socket()
            // Timeout de connexion de 10 secondes pour éviter de bloquer l'UI mobile
            socket.connect(java.net.InetSocketAddress(ip, port), 10000)
            
            val out = socket.getOutputStream()
            // On envoie le préfixe et le JSON sur une seule ligne
            val data = "BACKUP $backupJson\n"
            out.write(data.toByteArray(Charsets.UTF_8))
            out.flush()
            
            Log.d("BesoLink", "Backup successfully sent to $ip:$port")
        } catch (e: Exception) {
            Log.e("BesoLink", "Error sending backup to $ip:$port", e)
            throw e
        } finally {
            try { socket?.close() } catch (e: Exception) {}
        }
    }

    fun sendRemoteCommand(tv: NsdServiceInfo, key: String, onResult: (Boolean) -> Unit = {}) {
        scope.launch {
            try {
                // Utiliser un timeout court pour détecter rapidement si la TV est vraiment là
                val socket = Socket()
                socket.connect(java.net.InetSocketAddress(tv.host, tv.port), 2000)
                socket.getOutputStream().write("REMOTE $key\n".toByteArray())
                socket.close()
                Log.d("BesoLink", "Remote Command $key sent to ${tv.serviceName}")
                onResult(true)
            } catch (e: Exception) {
                Log.e("BesoLink", "Error sending remote command to ${tv.serviceName}, attempting re-resolve", e)
                // Si l'envoi échoue, on tente de re-résoudre le service via NSD pour mettre à jour l'IP/Port
                reResolveAndSendCommand(tv, "REMOTE $key\n", onResult)
            }
        }
    }

    fun sendRemoteCommandToHost(host: String, port: Int, key: String, onResult: (Boolean) -> Unit = {}) {
        scope.launch {
            try {
                envoyerLigne(java.net.InetSocketAddress(host, port), "REMOTE $key\n")
                Log.d("BesoLink", "Remote Command $key sent to $host:$port")
                onResult(true)
            } catch (e: Exception) {
                Log.e("BesoLink", "Error sending remote command to $host:$port: ${e.message}")
                onResult(false)
            }
        }
    }

    fun sendTextCommand(tv: NsdServiceInfo, text: String, onResult: (Boolean) -> Unit = {}) {
        scope.launch {
            try {
                val socket = Socket()
                socket.connect(java.net.InetSocketAddress(tv.host, tv.port), 2000)
                socket.getOutputStream().write("TEXT $text\n".toByteArray(Charsets.UTF_8))
                socket.close()
                Log.d("BesoLink", "Text Command sent to ${tv.serviceName}")
                onResult(true)
            } catch (e: Exception) {
                Log.e("BesoLink", "Error sending text command to ${tv.serviceName}, attempting re-resolve", e)
                reResolveAndSendCommand(tv, "TEXT $text\n", onResult)
            }
        }
    }

    private fun reResolveAndSendCommand(tv: NsdServiceInfo, fullCommand: String, onResult: (Boolean) -> Unit) {
        nsdManager.resolveService(tv, object : NsdManager.ResolveListener {
            override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                onResult(false)
            }

            override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                scope.launch {
                    try {
                        val socket = Socket()
                        socket.connect(java.net.InetSocketAddress(serviceInfo.host, serviceInfo.port), 3000)
                        socket.getOutputStream().write(fullCommand.toByteArray())
                        socket.close()
                        // Mettre à jour la liste des TVs connues avec les nouvelles infos
                        _discoveredTvs.value = _discoveredTvs.value.map { 
                            if (it.serviceName == serviceInfo.serviceName) serviceInfo else it 
                        }
                        onResult(true)
                    } catch (e: Exception) {
                        onResult(false)
                    }
                }
            }
        })
    }

    fun sendSeekCommand(tv: NsdServiceInfo, position: Long) {
        scope.launch {
            try {
                envoyerLigne(java.net.InetSocketAddress(tv.host, tv.port), "SEEK $position\n")
            } catch (e: Exception) {
                com.example.besoplayer.util.CrashJournal.note("Télécommande (déplacement dans la vidéo)", e)
            }
        }
    }

    fun sendSeekCommandToHost(host: String, port: Int, position: Long) {
        scope.launch {
            try {
                envoyerLigne(java.net.InetSocketAddress(host, port), "SEEK $position\n")
                Log.d("BesoLink", "Seek Command sent to $host:$port -> $position ms")
            } catch (e: Exception) {
                Log.e("BesoLink", "Error sending seek command to $host:$port: ${e.message}")
            }
        }
    }

    fun sendGetStateCommand(tv: NsdServiceInfo) {
        scope.launch {
            try {
                val socket = Socket()
                socket.connect(java.net.InetSocketAddress(tv.host, tv.port), 2000)
                val myPort = serverSocket?.localPort ?: 8080
                socket.getOutputStream().write("GET_STATE $myPort\n".toByteArray(Charsets.UTF_8))
                socket.getOutputStream().flush()
                socket.close()
                Log.d("BesoLink", "GetState Command sent to ${tv.serviceName} with myPort $myPort")
            } catch (e: Exception) {
                Log.e("BesoLink", "Error sending GetState command to ${tv.serviceName}, attempting re-resolve", e)
                val myPort = serverSocket?.localPort ?: 8080
                reResolveAndSendCommand(tv, "GET_STATE $myPort\n") {}
            }
        }
    }

    fun sendGetStateCommandToHost(host: String, port: Int) {
        scope.launch {
            try {
                val myPort = serverSocket?.localPort ?: 8080
                envoyerLigne(java.net.InetSocketAddress(host, port), "GET_STATE $myPort\n")
                Log.d("BesoLink", "GetState Command sent to $host:$port with myPort $myPort")
            } catch (e: Exception) {
                Log.e("BesoLink", "Error sending GetState command to $host:$port: ${e.message}")
            }
        }
    }

    suspend fun requestStateFromHost(host: String, port: Int): BesoLinkCommand.State? = withContext(Dispatchers.IO) {
        try {
            val socket = Socket()
            socket.connect(java.net.InetSocketAddress(host, port), 2000)
            val myPort = serverSocket?.localPort ?: 8080
            socket.getOutputStream().write("GET_STATE $myPort\n".toByteArray(Charsets.UTF_8))
            socket.getOutputStream().flush()
            socket.close()
            Log.d("BesoLink", "GetState Command sent to $host:$port with myPort $myPort")
        } catch (e: Exception) {
            Log.e("BesoLink", "Error sending GetState command to $host:$port: ${e.message}")
        }
        return@withContext null
    }

    fun sendPlaybackState(
        position: Long,
        duration: Long,
        isPlaying: Boolean,
        title: String?,
        item: PlaylistItem? = null,
        mac: String? = null
    ) {
        val ip = lastRemoteIp ?: return
        val targetPort = lastRemotePort
        scope.launch {
            try {
                val cleanTitle = title?.replace("\n", " ")?.replace("\r", " ")?.trim()
                val state = BesoLinkCommand.State(position, duration, isPlaying, cleanTitle, item, mac)
                val json = gson.toJson(state)
                envoyerLigne(java.net.InetSocketAddress(ip, targetPort), "STATE $json\n")
                ecouteTelephone.noterSucces()
            } catch (e: Exception) {
                ecouteTelephone.noterEchec()
                Log.e("BesoLink", "Error sending playback state to $ip:$targetPort: ${e.message}")
            }
        }
    }

    /**
     * Télé : vrai si un téléphone lui a écrit récemment (RythmeBesoLink.ECOUTE_TELE_MS) et que les envois vers lui
     * aboutissent. Sinon l'état n'est plus poussé : il repart à la prochaine question du téléphone.
     */
    fun telephoneALEcoute(): Boolean =
        lastRemoteIp != null && ecouteTelephone.aLEcoute(android.os.SystemClock.elapsedRealtime())

    fun sendKeyboardState(isFocused: Boolean, text: String? = null) {
        val ip = lastRemoteIp ?: return
        scope.launch {
            try {
                val cmd = BesoLinkCommand.KeyboardState(isFocused, text)
                val json = gson.toJson(cmd)
                envoyerLigne(java.net.InetSocketAddress(ip, 8080), "KEYBOARD $json\n")
                Log.d("BesoLink", "Sent keyboard state: $isFocused, text: $text to $ip")
            } catch (e: Exception) {
                // Remote likely gone
            }
        }
    }

    /**
     * Envoie une ligne à l'autre appareil : connexion et écriture avec délai maximal,
     * connexion toujours refermée, même en cas d'échec (plus de connexions oubliées).
     */
    private fun envoyerLigne(adresse: java.net.InetSocketAddress, ligne: String, delaiConnexionMs: Int = 2000) {
        Socket().use { socket ->
            socket.soTimeout = 5000
            socket.connect(adresse, delaiConnexionMs)
            val sortie = socket.getOutputStream()
            sortie.write(ligne.toByteArray(Charsets.UTF_8))
            sortie.flush()
        }
    }

    fun stopServer() {
        registrationListener?.let {
            try { nsdManager.unregisterService(it) } catch (e: Exception) {}
        }
        registrationListener = null
        serverSocket?.close()
        serverSocket = null
        isServerRunning = false
        _isServerActive.value = false
        _syncQrCode.value = null
    }

    fun stopAll() {
        stopDiscovery()
        stopServer()
        scope.cancel()
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    }
}
