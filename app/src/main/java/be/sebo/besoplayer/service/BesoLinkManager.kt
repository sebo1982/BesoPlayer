package be.sebo.besoplayer.service

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Log
import be.sebo.besoplayer.data.model.PlaylistItem
import be.sebo.besoplayer.util.Appairage
import be.sebo.besoplayer.util.ClientBesoLink
import be.sebo.besoplayer.util.DeviceUtils
import be.sebo.besoplayer.util.ProtocoleBesoLink
import be.sebo.besoplayer.util.ServeurBesoLink
import com.google.gson.Gson
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import java.net.InetSocketAddress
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
        /** Sauvegarde reçue ; [de] = nom de l'appareil appairé qui l'envoie (24/11/2026). */
        data class Backup(val data: String, val de: String? = null) : BesoLinkCommand()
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

    /** Erreur d'envoi à montrer telle quelle (déjà en français). */
    class EchecEnvoi(message: String) : Exception(message)

    // --- APPAIRAGE (24/11/2026) ---
    // Avant, la télé obéissait en clair à n'importe quel appareil du réseau. Maintenant, chaque appareil s'appaire
    // une fois par un code à 6 chiffres affiché sur celui qui reçoit, puis chaque message est chiffré et signé avec
    // la clé du couple (util/ProtocoleBesoLink.kt, util/Srp6a.kt). Les appareils inconnus sont ignorés.

    private val registre by lazy { StockageAppairage.registre(context) }
    private val nomLocal: () -> String = { StockageAppairage.nomAppareil(context) }
    private val serveurSecurise by lazy { ServeurBesoLink(registre, nomLocal) }
    private val clientSecurise by lazy { ClientBesoLink(registre, nomLocal) }

    init {
        // Lecture du registre (fichier + coffre d'Android) hors du fil de l'écran, dès le démarrage
        scope.launch { try { registre } catch (e: Exception) { Log.w(TAG, "Registre des appareils appairés : ${e.message}") } }
    }

    /** Appareils appairés, pour les réglages. */
    val appairages: StateFlow<List<Appairage>> get() = registre.liste

    /** Oublie un appareil : il devra s'appairer de nouveau pour piloter ou être piloté. */
    fun oublierAppairage(id: String) {
        scope.launch { registre.oublier(id) }
    }

    /**
     * L'appli est-elle à l'écran ? (MainActivity, onStart et onStop). Sans elle, personne ne verrait un code
     * d'appairage ni la confirmation d'une sauvegarde reçue : ces demandes sont alors refusées.
     */
    @Volatile
    var ecranVisible = false

    /** Demande d'appairage affichée sur CET appareil (il montre le code, l'autre le tape). */
    data class DemandeAffichee(
        val idClient: String,
        val nomClient: String,
        val code: String,
        val expireA: Long,
        val qr: android.graphics.Bitmap?,
        val reussi: Boolean? = null,
        val resultat: String? = null
    )

    private val _demandeAffichee = MutableStateFlow<DemandeAffichee?>(null)
    val demandeAffichee = _demandeAffichee.asStateFlow()

    @Volatile
    private var refuserDemandeEnCours: (() -> Unit)? = null

    /** Bouton « Refuser » (ou Retour) pendant qu'un code est affiché. */
    fun refuserDemande() {
        val refuser = refuserDemandeEnCours
        if (refuser == null) {
            _demandeAffichee.value = null
            return
        }
        refuserDemandeEnCours = null
        // Écriture réseau : jamais sur le fil de l'écran
        scope.launch { refuser() }
    }

    /** Ferme le message de fin (réussi ou non). */
    fun fermerDemande() {
        if (_demandeAffichee.value?.resultat != null) _demandeAffichee.value = null
    }

    private val ecranServeur = object : ServeurBesoLink.Ecran {
        override fun peutAfficher(): Boolean = ecranVisible

        // Une sauvegarde reçue se confirme à l'écran : appli fermée, elle est refusée (l'envoyeur le sait)
        override fun peutRecevoir(motCle: String): Boolean = motCle != "BACKUP" || ecranVisible

        override fun montrerCode(idClient: String, nomClient: String, code: String, expireA: Long, refuser: () -> Unit): Boolean =
            synchronized(this) {
                val actuelle = _demandeAffichee.value
                if (actuelle != null && actuelle.resultat == null) return false
                refuserDemandeEnCours = refuser
                // Le code QR contient le code : le téléphone peut le scanner au lieu de le taper
                val qr = be.sebo.besoplayer.util.CodeQr.image("besolink://appairage?id=${registre.idLocal()}&code=$code")
                _demandeAffichee.value = DemandeAffichee(idClient, nomClient, code, expireA, qr)
                true
            }

        override fun terminer(nomClient: String, reussi: Boolean, message: String) {
            refuserDemandeEnCours = null
            val fin = (_demandeAffichee.value ?: DemandeAffichee("", nomClient, "", 0L, null))
                .copy(qr = null, reussi = reussi, resultat = message)
            _demandeAffichee.value = fin
            Log.w(TAG, "Appairage de « $nomClient » : $message")
            scope.launch {
                delay(6_000)
                if (_demandeAffichee.value === fin) _demandeAffichee.value = null
            }
        }
    }

    /** Appairage vu depuis CET appareil, qui tape le code affiché sur l'autre. */
    sealed class SaisieAppairage {
        abstract val nomServeur: String
        data class Connexion(override val nomServeur: String) : SaisieAppairage()
        data class Code(val idServeur: String, override val nomServeur: String) : SaisieAppairage()
        data class Verification(override val nomServeur: String) : SaisieAppairage()
        data class Reussi(override val nomServeur: String) : SaisieAppairage()
        data class Echec(override val nomServeur: String, val message: String) : SaisieAppairage()
    }

    private val _saisieAppairage = MutableStateFlow<SaisieAppairage?>(null)
    val saisieAppairage = _saisieAppairage.asStateFlow()

    @Volatile
    private var codeAttendu: CompletableDeferred<String?>? = null

    @Volatile
    private var saisieAnnulee = false

    // Un seul appairage à la fois : plusieurs envois simultanés attendent le même
    private val verrouAppairage = Mutex()

    /** Code tapé (ou scanné) sur cet appareil. */
    fun saisirCode(code: String) {
        codeAttendu?.complete(code)
    }

    /** Bouton « Annuler » pendant l'appairage. */
    fun annulerSaisie() {
        saisieAnnulee = true
        codeAttendu?.complete(null)
        _saisieAppairage.value = null
    }

    /** Ferme le message de fin (réussi ou non). */
    fun fermerSaisie() {
        _saisieAppairage.value = null
    }

    // --- TV SIDE: REGISTRATION & SERVER ---

    private var isServerRunning = false
    private var lastRemoteIp: String? = null
    private var lastRemotePort: Int = 8080
    // Télé : un téléphone écoute-t-il encore ? (voir util/EtatTelecommande.kt, mesure du 20/11/2026)
    private val ecouteTelephone = be.sebo.besoplayer.util.EcouteTelephone()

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
                    for (candidat in be.sebo.besoplayer.util.RythmeBesoLink.PORTS_ECOUTE) {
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
                    Log.w("BesoLink", "Attempt $attempt: ports ${be.sebo.besoplayer.util.RythmeBesoLink.PORTS_ECOUTE} busy, retrying in 300ms...")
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
        _syncQrCode.value = be.sebo.besoplayer.util.CodeQr.image(data)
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

    /**
     * Connexion entrante : accueil sécurisé, puis message chiffré d'un appareil appairé, ou demande d'appairage.
     * Tout le reste (ancienne version, appareil inconnu, message rejoué ou modifié) est ignoré.
     */
    private fun handleClient(socket: Socket) {
        scope.launch {
            val ip = socket.inetAddress?.hostAddress
            try {
                // Délai maximal entre deux paquets : un appareil qui se connecte sans rien envoyer
                // ne garde plus une connexion ouverte indéfiniment.
                socket.soTimeout = 15_000
                val entree = socket.getInputStream().bufferedReader(Charsets.UTF_8)
                val issue = serveurSecurise.traiter(
                    entree,
                    socket.getOutputStream(),
                    ecranServeur,
                    fermer = { try { socket.close() } catch (_: Exception) {} },
                    delaiLecture = { ms -> try { socket.soTimeout = ms } catch (_: Exception) {} }
                )
                when (issue) {
                    is ServeurBesoLink.Issue.Message -> traiterMessage(issue.ligne, issue.appareil, ip)
                    is ServeurBesoLink.Issue.Appaire -> Log.w(TAG, "Appairé avec « ${issue.appareil.nom} » ($ip)")
                    is ServeurBesoLink.Issue.Refus -> Log.w(TAG, "Connexion de $ip refusée : ${issue.raison}")
                }
            } catch (e: IOException) {
                // L'autre appareil est parti en cours de route : rien à noter
                Log.w(TAG, "Connexion de $ip interrompue : ${e.message}")
            } catch (e: Exception) {
                Log.e("BesoLink", "Error handling BesoLink client: ${e.message}", e)
                be.sebo.besoplayer.util.CrashJournal.note("Liaison avec l'autre appareil (réception)", e)
            } finally {
                // Connexion toujours refermée, même en cas d'erreur
                try { socket.close() } catch (_: Exception) {}
            }
        }
    }

    /** Message déjà ouvert et autorisé (appareil appairé, rôle vérifié). */
    private suspend fun traiterMessage(rawInput: String, appareil: Appairage, ip: String?) {
        if (ProtocoleBesoLink.motCle(rawInput) in ProtocoleBesoLink.ORDRES) {
            // Seul un appareil appairé qui pilote celui-ci reçoit ensuite son état (avant : quiconque avait écrit)
            lastRemoteIp = ip
            // Tout ordre du téléphone (question d'état, lecture, touche) prouve qu'il écoute.
            ecouteTelephone.noterMessage(android.os.SystemClock.elapsedRealtime())
        }
        when {
            rawInput.startsWith("PLAY ") -> {
                val json = rawInput.substring(5)
                val playCmd = gson.fromJson(json, BesoLinkCommand.Play::class.java)
                _receivedCommand.emit(playCmd)
            }
            rawInput.startsWith("BACKUP ") -> {
                val json = rawInput.substring(7)
                Log.d("BesoLink", "Backup command received, data size: ${json.length} bytes")
                _receivedCommand.emit(BesoLinkCommand.Backup(json, appareil.nom))
            }
            rawInput.startsWith("REMOTE ") -> {
                val key = rawInput.substring(7).trim()
                Log.d("BesoLink", "Remote command received: $key")
                _receivedCommand.emit(BesoLinkCommand.Remote(key))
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

    // --- ENVOI SÉCURISÉ ---

    /**
     * Envoie une ligne chiffrée à l'appareil à cette adresse. Renvoie null si elle a été acceptée, sinon la raison,
     * en français. [interactif] : envoi voulu par la personne (touche, lecture, sauvegarde) ; si l'appareil n'est pas
     * appairé, l'appairage s'ouvre à l'écran, puis l'ordre est refait si [rejouer] (lecture, sauvegarde ; pas une
     * touche, qui serait appliquée en retard). Une erreur réseau remonte en IOException, comme avant.
     */
    private suspend fun envoyerSecurise(
        adresse: InetSocketAddress,
        ligne: String,
        interactif: Boolean,
        rejouer: Boolean,
        delaiConnexionMs: Int = 2000,
        delaiReponseMs: Int = 4000,
        signalerEchec: Boolean = interactif
    ): String? = withContext(Dispatchers.IO) {
        var envoi = essayerEnvoi(adresse, ligne, delaiConnexionMs, delaiReponseMs)
        if (envoi is ClientBesoLink.Envoi.NonAppaire) {
            val nom = envoi.nomServeur
            if (!interactif) return@withContext "pas appairé avec « $nom »"
            if (!ecranVisible) {
                val motif = "Ouvrez BesoPlayer pour appairer « $nom »."
                if (signalerEchec) signaler(motif)
                return@withContext motif
            }
            if (!appairer(adresse, envoi.idServeur, nom)) return@withContext "« $nom » n'est pas appairé."
            if (!rejouer) return@withContext "appairé : ordre à refaire"
            envoi = essayerEnvoi(adresse, ligne, delaiConnexionMs, delaiReponseMs)
        }
        val motif = when (envoi) {
            ClientBesoLink.Envoi.Ok -> null
            ClientBesoLink.Envoi.AncienneVersion -> "L'autre appareil a une ancienne version de BesoPlayer : mettez-le à jour."
            is ClientBesoLink.Envoi.NonAppaire -> "« ${envoi.nomServeur} » n'est pas appairé."
            is ClientBesoLink.Envoi.Refuse -> when (envoi.reponse) {
                "ECRAN" -> "Ouvrez BesoPlayer sur « ${envoi.nomServeur} », puis réessayez."
                "INTERDIT" -> "« ${envoi.nomServeur} » refuse cet ordre."
                else -> "« ${envoi.nomServeur} » n'a pas confirmé la réception."
            }
        }
        if (motif != null) {
            Log.w(TAG, "Envoi « ${ProtocoleBesoLink.motCle(ligne)} » vers ${adresse.hostString} non accepté : $motif")
            if (interactif && signalerEchec) signaler(motif)
        }
        motif
    }

    private fun essayerEnvoi(adresse: InetSocketAddress, ligne: String, delaiConnexionMs: Int, delaiReponseMs: Int): ClientBesoLink.Envoi =
        Socket().use { s ->
            s.soTimeout = delaiReponseMs
            s.connect(adresse, delaiConnexionMs)
            clientSecurise.envoyer(s.getInputStream().bufferedReader(Charsets.UTF_8), s.getOutputStream(), ligne)
        }

    /** Appaire cet appareil avec celui à cette adresse : le code s'affiche là-bas et se tape ici. Vrai si c'est fait. */
    private suspend fun appairer(adresse: InetSocketAddress, idServeur: String, nomServeur: String): Boolean = verrouAppairage.withLock {
        // Pendant l'attente du verrou, un autre envoi vient peut-être d'appairer cet appareil
        val deja = registre.trouver(idServeur)
        if (deja != null && System.currentTimeMillis() - deja.depuis < 60_000L) return@withLock true

        saisieAnnulee = false
        _saisieAppairage.value = SaisieAppairage.Connexion(nomServeur)
        val resultat = try {
            withContext(Dispatchers.IO) {
                Socket().use { s ->
                    s.soTimeout = 5_000
                    s.connect(adresse, 3_000)
                    clientSecurise.appairer(
                        s.getInputStream().bufferedReader(Charsets.UTF_8),
                        s.getOutputStream(),
                        fermer = { try { s.close() } catch (_: Exception) {} },
                        delaiLecture = { ms -> try { s.soTimeout = ms } catch (_: Exception) {} }
                    ) { id, nom -> demanderCode(id, nom) }
                }
            }
        } catch (e: IOException) {
            ClientBesoLink.ResultatAppairage.Echec("« $nomServeur » ne répond pas. Vérifiez qu'il est allumé et sur le même réseau.")
        }
        when (resultat) {
            is ClientBesoLink.ResultatAppairage.Reussi -> {
                Log.w(TAG, "Appairé avec « ${resultat.appareil.nom} »")
                if (!saisieAnnulee) _saisieAppairage.value = SaisieAppairage.Reussi(resultat.appareil.nom)
                true
            }
            is ClientBesoLink.ResultatAppairage.Echec -> {
                Log.w(TAG, "Appairage avec « $nomServeur » non fait : ${resultat.message}")
                if (!saisieAnnulee) _saisieAppairage.value = SaisieAppairage.Echec(nomServeur, resultat.message)
                false
            }
            ClientBesoLink.ResultatAppairage.Annule -> {
                _saisieAppairage.value = null
                false
            }
        }
    }

    /** Attend le code tapé ou scanné (null = annulé ou temps écoulé). */
    private suspend fun demanderCode(idServeur: String, nomServeur: String): String? {
        if (saisieAnnulee) return null
        val attente = CompletableDeferred<String?>()
        codeAttendu = attente
        _saisieAppairage.value = SaisieAppairage.Code(idServeur, nomServeur)
        return try {
            val code = withTimeoutOrNull(ProtocoleBesoLink.DUREE_CODE_MS) { attente.await() }
            if (code != null) _saisieAppairage.value = SaisieAppairage.Verification(nomServeur)
            code
        } finally {
            codeAttendu = null
        }
    }

    private var dernierSignal: Pair<String, Long>? = null

    /** Message court à l'écran, pour un envoi voulu par la personne qui n'a pas abouti (une fois par 30 s). */
    private fun signaler(texte: String) {
        val maintenant = android.os.SystemClock.elapsedRealtime()
        val dernier = dernierSignal
        if (dernier != null && dernier.first == texte && maintenant - dernier.second < 30_000L) return
        dernierSignal = texte to maintenant
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            try {
                android.widget.Toast.makeText(context, texte, android.widget.Toast.LENGTH_LONG).show()
            } catch (_: Exception) {}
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

    private fun adresse(tv: NsdServiceInfo) = InetSocketAddress(tv.host, tv.port)

    fun sendPlayCommand(tv: NsdServiceInfo, item: PlaylistItem, position: Long = 0, queue: List<PlaylistItem>? = null) {
        scope.launch {
            val ligne = "PLAY ${gson.toJson(BesoLinkCommand.Play(item, position, queue))}"
            try {
                val motif = envoyerSecurise(adresse(tv), ligne, interactif = true, rejouer = true, delaiConnexionMs = 5000)
                if (motif == null) Log.d("BesoLink", "Play Command sent to ${tv.serviceName} at pos $position with queue size ${queue?.size ?: 0}")
            } catch (e: Exception) {
                Log.e("BesoLink", "Error sending play command, retrying once", e)
                reResolveAndSendCommand(tv, ligne, interactif = true, rejouer = true) { success ->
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

    /** Envoie une sauvegarde ; lève une exception si elle n'a pas été acceptée ([EchecEnvoi] : raison en français). */
    suspend fun sendBackupToIp(ip: String, port: Int, backupJson: String) = withContext(Dispatchers.IO) {
        try {
            // Délais longs : la sauvegarde complète pèse plusieurs mégaoctets
            val motif = envoyerSecurise(
                InetSocketAddress(ip, port), "BACKUP $backupJson",
                interactif = true, rejouer = true, delaiConnexionMs = 10_000, delaiReponseMs = 30_000, signalerEchec = false
            )
            if (motif != null) throw EchecEnvoi(motif)
            Log.d("BesoLink", "Backup successfully sent to $ip:$port")
        } catch (e: EchecEnvoi) {
            throw e
        } catch (e: Exception) {
            Log.e("BesoLink", "Error sending backup to $ip:$port", e)
            throw e
        }
    }

    fun sendRemoteCommand(tv: NsdServiceInfo, key: String, onResult: (Boolean) -> Unit = {}) {
        scope.launch {
            val ligne = "REMOTE $key"
            // OK juste après un texte : le texte arrive d'abord, sinon la télé quitte le champ avant de l'avoir reçu
            ordreTexte.laisserPasserTexte(1_500)
            try {
                val motif = envoyerSecurise(adresse(tv), ligne, interactif = true, rejouer = false)
                if (motif == null) Log.d("BesoLink", "Remote Command $key sent to ${tv.serviceName}")
                onResult(motif == null)
            } catch (e: Exception) {
                Log.e("BesoLink", "Error sending remote command to ${tv.serviceName}, attempting re-resolve", e)
                // Si l'envoi échoue, on tente de re-résoudre le service via NSD pour mettre à jour l'IP/Port
                reResolveAndSendCommand(tv, ligne, interactif = true, rejouer = false, onResult = onResult)
            }
        }
    }

    fun sendRemoteCommandToHost(host: String, port: Int, key: String, onResult: (Boolean) -> Unit = {}) {
        scope.launch {
            try {
                val motif = envoyerSecurise(InetSocketAddress(host, port), "REMOTE $key", interactif = true, rejouer = false)
                if (motif == null) Log.d("BesoLink", "Remote Command $key sent to $host:$port")
                onResult(motif == null)
            } catch (e: Exception) {
                Log.e("BesoLink", "Error sending remote command to $host:$port: ${e.message}")
                onResult(false)
            }
        }
    }

    // Textes de la télécommande envoyés l'un après l'autre, le plus récent en dernier (23/12/2026, util/OrdreTexte)
    private val ordreTexte = be.sebo.besoplayer.util.OrdreTexte()

    fun sendTextCommand(tv: NsdServiceInfo, text: String, onResult: (Boolean) -> Unit = {}) {
        ordreTexte.lancer(scope) {
            val ligne = "TEXT $text"
            try {
                val motif = envoyerSecurise(adresse(tv), ligne, interactif = true, rejouer = false)
                if (motif == null) Log.d("BesoLink", "Text Command sent to ${tv.serviceName}")
                onResult(motif == null)
            } catch (e: Exception) {
                Log.e("BesoLink", "Error sending text command to ${tv.serviceName}, attempting re-resolve", e)
                reResolveAndSendCommand(tv, ligne, interactif = true, rejouer = false, onResult = onResult)
            }
        }
    }

    private fun reResolveAndSendCommand(
        tv: NsdServiceInfo,
        ligne: String,
        interactif: Boolean,
        rejouer: Boolean,
        onResult: (Boolean) -> Unit
    ) {
        nsdManager.resolveService(tv, object : NsdManager.ResolveListener {
            override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                onResult(false)
            }

            override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                scope.launch {
                    try {
                        val motif = envoyerSecurise(
                            InetSocketAddress(serviceInfo.host, serviceInfo.port), ligne,
                            interactif = interactif, rejouer = rejouer, delaiConnexionMs = 3000
                        )
                        // Mettre à jour la liste des TVs connues avec les nouvelles infos
                        _discoveredTvs.value = _discoveredTvs.value.map {
                            if (it.serviceName == serviceInfo.serviceName) serviceInfo else it
                        }
                        onResult(motif == null)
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
                envoyerSecurise(adresse(tv), "SEEK $position", interactif = true, rejouer = false)
            } catch (e: IOException) {
                Log.w("BesoLink", "Seek non envoyé à ${tv.serviceName} : ${e.message}")
            } catch (e: Exception) {
                be.sebo.besoplayer.util.CrashJournal.note("Télécommande (déplacement dans la vidéo)", e)
            }
        }
    }

    fun sendSeekCommandToHost(host: String, port: Int, position: Long) {
        scope.launch {
            try {
                val motif = envoyerSecurise(InetSocketAddress(host, port), "SEEK $position", interactif = true, rejouer = false)
                if (motif == null) Log.d("BesoLink", "Seek Command sent to $host:$port -> $position ms")
            } catch (e: Exception) {
                Log.e("BesoLink", "Error sending seek command to $host:$port: ${e.message}")
            }
        }
    }

    /**
     * Télécommande ouverte (24/11/2026) : première question d'état vers cette télé. Si elle ne connaît pas encore
     * cet appareil, l'appairage s'ouvre tout de suite (avant : seulement à la première touche), puis la question
     * est reposée une fois appairé. [fin] reçoit vrai si la télé a répondu (déjà appairée, appairage fait, refusé
     * ou annulé : on n'insiste plus pendant cette ouverture), faux si elle n'a pas pu être jointe (éteinte,
     * ancienne adresse : la question suivante réessaie). Lancée dans la portée du gestionnaire : le scanner du code
     * QR, qui passe l'appli en arrière-plan, ne l'interrompt pas.
     */
    fun questionOuvertureTelecommande(host: String, port: Int, fin: (Boolean) -> Unit) {
        scope.launch {
            val jointe = try {
                val myPort = serverSocket?.localPort ?: 8080
                val motif = envoyerSecurise(InetSocketAddress(host, port), "GET_STATE $myPort", interactif = true, rejouer = true)
                if (motif == null) Log.d("BesoLink", "Question d'ouverture envoyée à $host:$port")
                true
            } catch (e: IOException) {
                Log.w(TAG, "Télécommande : $host:$port injoignable à l'ouverture : ${e.message}")
                false
            } catch (e: Exception) {
                Log.w(TAG, "Télécommande : question d'ouverture vers $host:$port non faite : ${e.message}")
                false
            }
            fin(jointe)
        }
    }

    // Questions d'état suivantes : jamais d'appairage pour elles (elles partent toutes seules, toutes les 15 s à 1 min)

    fun sendGetStateCommand(tv: NsdServiceInfo) {
        scope.launch {
            val myPort = serverSocket?.localPort ?: 8080
            val ligne = "GET_STATE $myPort"
            try {
                val motif = envoyerSecurise(adresse(tv), ligne, interactif = false, rejouer = false)
                if (motif == null) Log.d("BesoLink", "GetState Command sent to ${tv.serviceName} with myPort $myPort")
            } catch (e: Exception) {
                Log.e("BesoLink", "Error sending GetState command to ${tv.serviceName}, attempting re-resolve", e)
                reResolveAndSendCommand(tv, ligne, interactif = false, rejouer = false) {}
            }
        }
    }

    fun sendGetStateCommandToHost(host: String, port: Int) {
        scope.launch {
            try {
                val myPort = serverSocket?.localPort ?: 8080
                val motif = envoyerSecurise(InetSocketAddress(host, port), "GET_STATE $myPort", interactif = false, rejouer = false)
                if (motif == null) Log.d("BesoLink", "GetState Command sent to $host:$port with myPort $myPort")
            } catch (e: Exception) {
                Log.e("BesoLink", "Error sending GetState command to $host:$port: ${e.message}")
            }
        }
    }

    suspend fun requestStateFromHost(host: String, port: Int): BesoLinkCommand.State? = withContext(Dispatchers.IO) {
        try {
            val myPort = serverSocket?.localPort ?: 8080
            val motif = envoyerSecurise(InetSocketAddress(host, port), "GET_STATE $myPort", interactif = false, rejouer = false)
            if (motif == null) Log.d("BesoLink", "GetState Command sent to $host:$port with myPort $myPort")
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
                val motif = envoyerSecurise(InetSocketAddress(ip, targetPort), "STATE $json", interactif = false, rejouer = false)
                if (motif == null) ecouteTelephone.noterSucces() else ecouteTelephone.noterEchec()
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
        // Port d'écoute donné par le téléphone dans sa question d'état (avant : 8080 en dur)
        val port = lastRemotePort
        scope.launch {
            try {
                val cmd = BesoLinkCommand.KeyboardState(isFocused, text)
                val json = gson.toJson(cmd)
                val motif = envoyerSecurise(InetSocketAddress(ip, port), "KEYBOARD $json", interactif = false, rejouer = false)
                if (motif == null) Log.d("BesoLink", "Sent keyboard state: $isFocused, text: $text to $ip")
            } catch (e: Exception) {
                // Remote likely gone
            }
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

    private companion object {
        const val TAG = "BesoLink"
    }
}
