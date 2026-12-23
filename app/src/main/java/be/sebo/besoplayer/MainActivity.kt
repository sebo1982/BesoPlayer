package be.sebo.besoplayer

import android.os.Bundle
import android.content.Intent
import android.net.Uri
import android.view.View
import android.app.PictureInPictureParams
import android.util.Rational
import android.content.res.Configuration
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.activity.viewModels
import androidx.lifecycle.lifecycleScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.ui.Modifier
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import android.os.Build
import android.app.AppOpsManager
import android.Manifest
import android.content.pm.PackageManager
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import be.sebo.besoplayer.data.model.PlaylistItem
import be.sebo.besoplayer.ui.screens.MainPlayerScreen
import be.sebo.besoplayer.ui.screens.MainPlayerScreenTv
import be.sebo.besoplayer.ui.theme.BesoPlayerTheme
import be.sebo.besoplayer.util.DeviceUtils
import be.sebo.besoplayer.viewmodel.PlayerViewModel
import be.sebo.besoplayer.viewmodel.LocalPlayerViewModel
import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.cast.tv.CastReceiverContext
import dagger.hilt.android.AndroidEntryPoint

@androidx.media3.common.util.UnstableApi
@AndroidEntryPoint
class MainActivity : AppCompatActivity() {

    private companion object {
        /** Autorisation « réseau local » d'Android 17 (Manifest.permission.ACCESS_LOCAL_NETWORK). */
        const val PERMISSION_RESEAU_LOCAL = "android.permission.ACCESS_LOCAL_NETWORK"
    }

    private val viewModel: PlayerViewModel by viewModels()
    private var lastInjectedText = ""

    @javax.inject.Inject
    lateinit var besoLink: be.sebo.besoplayer.service.BesoLinkManager

    // Rapport du dernier plantage en attente (carnet local), proposé une fois l'écran prêt
    private var rapportPlantage by mutableStateOf<String?>(null)

    // Mode télé ou téléphone en cours : la télécommande (service du téléphone) ne tourne jamais sur la télé
    private var modeTeleActif = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        // Configuration pour le plein écran
        WindowCompat.setDecorFitsSystemWindows(window, false)
        enableEdgeToEdge()
        
        // Empêcher la mise en veille au niveau activité
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        // Déterminer le mode TV de manière asynchrone pour ne pas bloquer le démarrage
        var isTvModeActive by mutableStateOf(DeviceUtils.isTv(this, "system"))
        modeTeleActif = isTvModeActive
        
        lifecycleScope.launch {
            // tvModeOverride (DataStore) est réémis à CHAQUE enregistrement d'un réglage : sans distinctUntilChanged,
            // chaque enregistrement ajoutait une écoute BesoLink de plus (une touche du téléphone appliquée plusieurs
            // fois). collectLatest + coroutineScope : les écoutes du mode précédent s'arrêtent quand le mode change.
            viewModel.tvModeOverride.distinctUntilChanged().collectLatest { override -> coroutineScope {
                val newIsTv = DeviceUtils.isTv(this@MainActivity, override)
                if (newIsTv != isTvModeActive) {
                    isTvModeActive = newIsTv
                }
                modeTeleActif = newIsTv
                if (newIsTv) arreterTelecommande() else demarrerTelecommande()
                
                if (newIsTv) {
                    // Démarrer le service de lecture (qui gère BesoLink) en arrière-plan sur TV
                    val serviceIntent = Intent(this@MainActivity, be.sebo.besoplayer.service.PlaybackService::class.java)
                    try {
                        startService(serviceIntent)
                    } catch (e: Exception) {
                        androidx.core.content.ContextCompat.startForegroundService(this@MainActivity, serviceIntent)
                    }

                    // Écouter les commandes BesoLink
                    launch {
                        besoLink.receivedCommand.collect { command ->
                            when (command) {
                                is be.sebo.besoplayer.service.BesoLinkManager.BesoLinkCommand.Remote -> {
                                    handleRemoteCommand(command.key)
                                }
                                is be.sebo.besoplayer.service.BesoLinkManager.BesoLinkCommand.Seek -> {
                                    runOnUiThread { viewModel.player.seekTo(command.position) }
                                }
                                is be.sebo.besoplayer.service.BesoLinkManager.BesoLinkCommand.Text -> {
                                    // Un seul chemin par texte (23/12/2026, util/TexteTelecommande). Avant, clavier de la
                                    // télé fermé, le champ recevait le texte entier ET ses lettres une par une : un
                                    // texte collé depuis le téléphone finissait en mélange des deux.
                                    runOnUiThread {
                                        val texte = be.sebo.besoplayer.util.TexteTelecommande.nettoyer(command.text)
                                        if (viewModel.recevoirTexteTelephone(texte)) {
                                            // Rien n'a été tapé comme des touches : la prochaine fois, tout est à taper
                                            lastInjectedText = ""
                                        } else {
                                            handleRemoteText(texte)
                                        }
                                    }
                                }
                                else -> {}
                            }
                        }
                    }

                    // Synchronisation du texte clavier
                    launch {
                        viewModel.currentInputText.collect { text ->
                            if (viewModel.isImeActive.value) {
                                besoLink.sendKeyboardState(true, text)
                            }
                        }
                    }
                }
            } }
        }

        handleCastIntent(intent)
        handleBesoLinkIntent(intent)
        handleSyncIntent(intent)

        // Carnet de plantages : lu hors du fil principal, le rapport en attente s'affiche ensuite.
        // Depuis le 27/11/2026, seulement si « Afficher le rapport au démarrage » est activé (Réglages > Options
        // avancées). Le carnet est lu dans tous les cas (relevés d'Android compris) ; coupé, le rapport n'est pas
        // marqué vu et reste en attente pour le jour où la fenêtre est remise.
        lifecycleScope.launch {
            val rapport = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                be.sebo.besoplayer.util.CrashJournal.pendingReport(applicationContext)
            }
            // Réglage illisible (fichier des réglages abîmé) : on garde le comportement d'avant, la fenêtre
            val afficher = try {
                viewModel.showCrashReportOnStartup.first()
            } catch (e: java.io.IOException) {
                true
            }
            rapportPlantage = if (afficher) rapport else null
        }

        // Écouter l'ouverture/fermeture du clavier virtuel (IME) sur TV et notifier la télécommande
        val rootView = window.decorView.rootView
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(rootView) { _, insets ->
            val isImeVisible = insets.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime())
            viewModel.setImeActive(isImeVisible)
            
            val currentText = if (isImeVisible) viewModel.currentInputText.value else ""
            besoLink.sendKeyboardState(isImeVisible, currentText)
            insets
        }

        setContent {
            val tvModeOverride by viewModel.tvModeOverride.collectAsStateWithLifecycle("ask")
            var selectedMode by remember { mutableStateOf<String?>(null) }
            
            val showDialog = tvModeOverride == "ask" && selectedMode == null
            val effectiveOverride = selectedMode ?: if (tvModeOverride == "ask") "system" else tvModeOverride
            val isTv = DeviceUtils.isTv(this, effectiveOverride)

            BesoPlayerTheme {
                androidx.compose.runtime.CompositionLocalProvider(LocalPlayerViewModel provides viewModel) {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.background
                    ) {
                        Box(modifier = Modifier.fillMaxSize()) {
                            if (isTv) {
                                MainPlayerScreenTv(viewModel = viewModel)
                            } else {
                                // La télécommande du téléphone (service de synchronisation) démarre dans onResume
                                // et quand le mode change, plus à chaque redessin de l'écran

                                MainPlayerScreen(viewModel = viewModel)
                            }

                            if (showDialog) {
                                ModeSelectionDialog(
                                    onSelectMode = { mode ->
                                        viewModel.setTvModeOverride(mode)
                                        selectedMode = mode
                                    }
                                )
                            }

                            // Rapport du dernier plantage, après le choix du mode s'il est demandé
                            val rapport = rapportPlantage
                            if (!showDialog && rapport != null) {
                                be.sebo.besoplayer.ui.components.CrashReportDialog(
                                    report = rapport,
                                    onDismiss = {
                                        rapportPlantage = null
                                        lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                                            be.sebo.besoplayer.util.CrashJournal.markSeen(applicationContext)
                                        }
                                    }
                                )
                            }

                            // Mise à jour (16/12/2026, ui/components/FenetreMiseAJour) : nouvelle version proposée à
                            // l'ouverture, ou ce qui a changé après l'installation ; après le choix du mode et le
                            // rapport de plantage, jamais par-dessus
                            if (!showDialog && rapport == null) {
                                val fenetreMaj by viewModel.fenetreMiseAJour.collectAsStateWithLifecycle()
                                val etatMaj by viewModel.etatMiseAJour.collectAsStateWithLifecycle()
                                fenetreMaj?.let { f ->
                                    be.sebo.besoplayer.ui.components.FenetreMiseAJour(
                                        fenetre = f,
                                        etat = etatMaj,
                                        tele = isTv,
                                        texteInstallation = remember(f.numero, isTv) { viewModel.texteInstallationMiseAJour(isTv) },
                                        onMettreAJour = { viewModel.accepterMiseAJour() },
                                        onPlusTard = { viewModel.reporterMiseAJour() },
                                        onFermer = { viewModel.fermerFenetreMiseAJour() }
                                    )
                                }
                            }

                            // Appairage BesoLink (code affiché ou à taper) et sauvegarde reçue à confirmer, au-dessus
                            // de tout l'écran (24/11/2026). Avant, la sauvegarde ne se confirmait que dans les réglages,
                            // et le service de lecture de la télé l'importait d'office.
                            if (!showDialog) {
                                be.sebo.besoplayer.ui.components.AppairageBesoLink(besoLink = besoLink, isTv = isTv)
                                val sauvegardeRecue by viewModel.pendingBackupData.collectAsStateWithLifecycle()
                                val sauvegardeDe by viewModel.pendingBackupFrom.collectAsStateWithLifecycle()
                                if (sauvegardeRecue != null) {
                                    be.sebo.besoplayer.ui.components.SauvegardeRecue(
                                        de = sauvegardeDe,
                                        onImporter = { viewModel.confirmImport() },
                                        onRefuser = { viewModel.cancelImport() }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Appliquer le mode immersif après setContent
        enableImmersiveMode()

        checkAndRequestPermissions()
    }

    override fun onStart() {
        super.onStart()
        // BesoLink : l'appli est visible, elle peut afficher un code d'appairage ou confirmer une sauvegarde reçue
        besoLink.ecranVisible = true
        // Guide : recalculé dès le retour à l'écran, plus du tout appli cachée (26/11/2026, util/RythmeGuide)
        viewModel.appliVisible(true)
    }

    override fun onStop() {
        besoLink.ecranVisible = false
        viewModel.appliVisible(false)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        if (!modeTeleActif) demarrerTelecommande()
    }

    /** Télécommande du téléphone : service qui suit la lecture sur la télé (jamais sur la télé elle-même). */
    private fun demarrerTelecommande() {
        try {
            startService(Intent(this, be.sebo.besoplayer.service.BesoLinkWidgetSyncService::class.java))
        } catch (e: Exception) {
            // Android refuse un démarrage depuis l'arrière-plan : il reprendra au prochain retour dans l'appli
            android.util.Log.e("MainActivity", "Erreur lancement sync service: ${e.message}")
        }
    }

    private fun arreterTelecommande() {
        try {
            stopService(Intent(this, be.sebo.besoplayer.service.BesoLinkWidgetSyncService::class.java))
        } catch (e: Exception) {
            android.util.Log.e("MainActivity", "Erreur arrêt sync service: ${e.message}")
        }
    }

    private fun handleRemoteCommand(key: String) {
        val keyCode = when (key) {
            "UP" -> android.view.KeyEvent.KEYCODE_DPAD_UP
            "DOWN" -> android.view.KeyEvent.KEYCODE_DPAD_DOWN
            "LEFT" -> android.view.KeyEvent.KEYCODE_DPAD_LEFT
            "RIGHT" -> android.view.KeyEvent.KEYCODE_DPAD_RIGHT
            "OK" -> android.view.KeyEvent.KEYCODE_DPAD_CENTER
            "BACK" -> android.view.KeyEvent.KEYCODE_BACK
            // Bouton maison du téléphone : l'Accueil de BesoPlayer (07/12/2026, util/AccueilTelecommande). Avant, la
            // touche Accueil d'Android, qu'une appli n'a pas le droit de fabriquer : rien ne se passait.
            "HOME" -> {
                runOnUiThread { viewModel.accueilDepuisTelecommande() }
                -1
            }
            "MENU" -> android.view.KeyEvent.KEYCODE_MENU
            "VOL_UP" -> android.view.KeyEvent.KEYCODE_VOLUME_UP
            "VOL_DOWN" -> android.view.KeyEvent.KEYCODE_VOLUME_DOWN
            "MUTE" -> android.view.KeyEvent.KEYCODE_VOLUME_MUTE
            "PLAY" -> {
                runOnUiThread { viewModel.player.play() }
                android.view.KeyEvent.KEYCODE_MEDIA_PLAY
            }
            "PAUSE" -> {
                runOnUiThread { viewModel.player.pause() }
                android.view.KeyEvent.KEYCODE_MEDIA_PAUSE
            }
            "PLAY_PAUSE" -> {
                runOnUiThread {
                    if (viewModel.player.isPlaying) viewModel.player.pause() else viewModel.player.play()
                }
                android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            }
            "STOP" -> {
                runOnUiThread { viewModel.stopAndShowMenu() }
                -1
            }
            "NEXT" -> {
                runOnUiThread { viewModel.playNext() }
                -1
            }
            "PREVIOUS" -> {
                runOnUiThread { viewModel.playPrevious() }
                -1
            }
            "SUBTITLES", "AUDIO", "TRACKS" -> {
                runOnUiThread { viewModel.showTrackSelection() }
                -1
            }
            "REWIND" -> {
                runOnUiThread { viewModel.seekBackward() }
                -1
            }
            "FAST_FORWARD" -> {
                runOnUiThread { viewModel.seekForward() }
                -1
            }
            "POWER" -> android.view.KeyEvent.KEYCODE_POWER
            else -> -1
        }

        if (keyCode != -1) {
            Thread {
                try {
                    val inst = android.app.Instrumentation()
                    inst.sendKeyDownUpSync(keyCode)
                } catch (e: Exception) {
                    android.util.Log.e("BesoLink", "Error injecting key event", e)
                    runOnUiThread {
                        try {
                            dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, keyCode))
                            dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, keyCode))
                        } catch (_: Exception) {}
                    }
                }
            }.start()
        }
    }

    private fun handleRemoteText(text: String) {
        val oldText = lastInjectedText
        lastInjectedText = text

        Thread {
            try {
                val inst = android.app.Instrumentation()
                
                // Calculer le Diff
                if (text.startsWith(oldText)) {
                    // AJOUT : On ne tape que les nouveaux caractères
                    val newChars = text.substring(oldText.length)
                    if (newChars.isNotEmpty()) {
                        inst.sendStringSync(newChars)
                    }
                } else if (oldText.startsWith(text)) {
                    // SUPPRESSION : On envoie des Backspaces
                    val deleteCount = oldText.length - text.length
                    repeat(deleteCount) {
                        inst.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_DEL)
                    }
                } else {
                    // CHANGEMENT COMPLET
                    repeat(oldText.length) {
                        inst.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_DEL)
                    }
                    inst.sendStringSync(text)
                }
            } catch (e: Exception) {
                android.util.Log.e("BesoLink", "Error injecting text with Instrumentation", e)
                runOnUiThread {
                    val charMap = android.view.KeyCharacterMap.load(android.view.KeyCharacterMap.VIRTUAL_KEYBOARD)
                    val events = charMap.getEvents(text.toCharArray())
                    if (events != null) {
                        for (event in events) {
                            val updatedEvent = android.view.KeyEvent.changeTimeRepeat(
                                event, 
                                android.os.SystemClock.uptimeMillis(), 
                                0
                            )
                            window.decorView.dispatchKeyEvent(updatedEvent)
                        }
                    }
                }
            }
        }.start()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            lifecycleScope.launch {
                val isPipEnabled = viewModel.isPipEnabled.first()
                if (isPipEnabled && viewModel.player.isPlaying) {
                    val aspectRatio = Rational(16, 9)
                    val params = PictureInPictureParams.Builder()
                        .setAspectRatio(aspectRatio)
                        .build()
                    enterPictureInPictureMode(params)
                }
            }
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        viewModel.setPipMode(isInPictureInPictureMode)
    }

    private fun checkAndRequestPermissions() {
        val permissions = mutableListOf<String>()
        
        if (android.os.Build.VERSION.SDK_INT <= android.os.Build.VERSION_CODES.S_V2) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                permissions.add(Manifest.permission.READ_EXTERNAL_STORAGE)
            }
            if (android.os.Build.VERSION.SDK_INT <= android.os.Build.VERSION_CODES.P) {
                if (ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                    permissions.add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                }
            }
        } else {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                permissions.add(Manifest.permission.POST_NOTIFICATIONS)
            }
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_VIDEO) != PackageManager.PERMISSION_GRANTED) {
                permissions.add(Manifest.permission.READ_MEDIA_VIDEO)
            }
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                if (ContextCompat.checkSelfPermission(this, Manifest.permission.NEARBY_WIFI_DEVICES) != PackageManager.PERMISSION_GRANTED) {
                    permissions.add(Manifest.permission.NEARBY_WIFI_DEVICES)
                }
            }
            // Android 17 (API 37) : le réseau local est bloqué par défaut pour une appli qui cible 37. Sans cette
            // autorisation, Android ouvrait sa propre fenêtre de choix d'appareil en même temps que « Beso-Link »
            // (constaté sur le S25 le 20/11/2026). Même groupe « Appareils à proximité » que NEARBY_WIFI_DEVICES :
            // déjà accordée si celle-ci l'est. developer.android.com/privacy-and-security/local-network-permission
            if (android.os.Build.VERSION.SDK_INT >= 37) {
                if (ContextCompat.checkSelfPermission(this, PERMISSION_RESEAU_LOCAL) != PackageManager.PERMISSION_GRANTED) {
                    permissions.add(PERMISSION_RESEAU_LOCAL)
                }
            }
        }

        if (permissions.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, permissions.toTypedArray(), 1001)
        }
    }

    private fun handleCastIntent(intent: Intent?) {}

    private fun handleBesoLinkIntent(intent: Intent?) {
        intent?.getStringExtra("EXTRA_PLAY_ITEM_JSON")?.let { json ->
            try {
                val item = com.google.gson.Gson().fromJson(json, be.sebo.besoplayer.data.model.PlaylistItem::class.java)
                val position = intent.getLongExtra("EXTRA_PLAY_POSITION", 0L)
                // Envoyée depuis le téléphone : plein écran, et une seule fois (le ViewModel reçoit aussi l'ordre)
                viewModel.lireDepuisBesoLink(item, position)
                intent.removeExtra("EXTRA_PLAY_ITEM_JSON")
                intent.removeExtra("EXTRA_PLAY_POSITION")
            } catch (e: Exception) {
                android.util.Log.e("BesoLink", "Error parsing remote play item", e)
            }
        }
    }

    private fun handleSyncIntent(intent: Intent?) {
        intent?.data?.let { uri ->
            if (uri.scheme == "besolink" && uri.host == "sync") {
                val ip = uri.getQueryParameter("ip")
                val port = uri.getQueryParameter("port")?.toIntOrNull() ?: 8080
                val name = uri.getQueryParameter("name") ?: "TV"
                if (ip != null) {
                    viewModel.saveLastTvInfo(ip, port, name)
                    viewModel.syncAllData(ip, port, name)
                }
            }
        }
    }

    private fun enableImmersiveMode() {
        val windowInsetsController = WindowCompat.getInsetsController(window, window.decorView)
        windowInsetsController.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        windowInsetsController.hide(WindowInsetsCompat.Type.systemBars())
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleCastIntent(intent)
        handleBesoLinkIntent(intent)
        handleSyncIntent(intent)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // Plus au simple passage en arrière-plan (niveau 20, envoyé à chaque écran verrouillé ou changement d'appli) :
        // seulement sous une vraie pression (util/MemoireSections, 25/11/2026). Avant, « >= 15 » l'incluait.
        val vider = be.sebo.besoplayer.util.MemoireSections.viderSurNiveau(level)
        // Boîte noire de la télé (28/11/2026) : 20 = appli passée en arrière-plan ; au-delà, vraie pression
        be.sebo.besoplayer.util.BoiteNoire.evenement(
            "Android demande de la mémoire (niveau $level)" + if (vider) " : listes vidées" else ""
        )
        if (vider) {
            viewModel.clearMemoryCaches()
        }
        // Réserve des films de la télé (13/12/2026, util/ReserveLecture) : mémoire basse ou critique pendant que
        // l'appli tourne = pas plus de 15 s d'avance pendant 5 min (sans effet sur le téléphone)
        if (be.sebo.besoplayer.util.ReserveLecture.doitFreiner(level)) {
            be.sebo.besoplayer.util.ReserveLecture.freiner(android.os.SystemClock.elapsedRealtime())
            be.sebo.besoplayer.util.BoiteNoire.evenement("Réserve des films limitée à 15 s pendant 5 min (mémoire, niveau $level)")
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        // Avis vérifié d'abord (17/12/2026, util/MemoireSections.viderSurAlerte) : l'émulateur Android de Windows l'envoie
        // toutes les 10 minutes à toutes les applis, mémoire libre ou pas
        val memoire = android.app.ActivityManager.MemoryInfo()
        val lue = try {
            (getSystemService(android.content.Context.ACTIVITY_SERVICE) as android.app.ActivityManager).getMemoryInfo(memoire)
            true
        } catch (e: Exception) { false }
        if (lue && !be.sebo.besoplayer.util.MemoireSections.viderSurAlerte(memoire.lowMemory, memoire.availMem, memoire.threshold)) {
            val texte = "Avis « mémoire basse » d'Android ignoré : ${memoire.availMem / 1_048_576} Mo libres " +
                "(seuil ${memoire.threshold / 1_048_576} Mo), listes et fiches gardées"
            android.util.Log.w("PlayerViewModel", texte)
            be.sebo.besoplayer.util.BoiteNoire.evenement(texte)
            return
        }
        be.sebo.besoplayer.util.BoiteNoire.evenement("Android manque de mémoire : listes vidées, réserve des films limitée à 15 s pendant 5 min")
        be.sebo.besoplayer.util.ReserveLecture.freiner(android.os.SystemClock.elapsedRealtime())
        viewModel.clearMemoryCaches()
    }
}

@Composable
fun ModeSelectionDialog(
    onSelectMode: (String) -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val detectedIsTv = remember { DeviceUtils.isTv(context, "system") }

    androidx.compose.material3.AlertDialog(
        onDismissRequest = { },
        title = {
            androidx.compose.material3.Text(
                text = "Bienvenue dans BesoPlayer",
                style = androidx.compose.material3.MaterialTheme.typography.titleLarge,
                color = androidx.compose.ui.graphics.Color.White
            )
        },
        text = {
            androidx.compose.foundation.layout.Column(
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(16.dp)
            ) {
                androidx.compose.material3.Text(
                    text = "Choisissez l'interface avec laquelle vous souhaitez utiliser l'application. Vous pourrez modifier ce choix à tout moment dans Paramètres > Options > Mode TV.",
                    style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                    color = androidx.compose.ui.graphics.Color.LightGray
                )

                androidx.compose.foundation.layout.Row(
                    modifier = androidx.compose.ui.Modifier.fillMaxWidth(),
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)
                ) {
                    androidx.compose.material3.Button(
                        onClick = { onSelectMode("forced_tv") },
                        modifier = androidx.compose.ui.Modifier.weight(1f),
                        colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                            containerColor = if (detectedIsTv) androidx.compose.material3.MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color(0xFF333333)
                        ),
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp)
                    ) {
                        androidx.compose.foundation.layout.Column(
                            horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
                            modifier = androidx.compose.ui.Modifier.padding(vertical = 8.dp)
                        ) {
                            androidx.compose.material3.Icon(
                                imageVector = androidx.compose.material.icons.Icons.Default.Tv,
                                contentDescription = null,
                                modifier = Modifier.size(32.dp)
                            )
                            androidx.compose.foundation.layout.Spacer(modifier = Modifier.height(4.dp))
                            androidx.compose.material3.Text("Mode TV", fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                            androidx.compose.material3.Text(
                                text = if (detectedIsTv) "Recommandé" else "Télécommande",
                                style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
                                color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.7f)
                            )
                        }
                    }

                    androidx.compose.material3.Button(
                        onClick = { onSelectMode("forced_mobile") },
                        modifier = Modifier.weight(1f),
                        colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                            containerColor = if (!detectedIsTv) androidx.compose.material3.MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color(0xFF333333)
                        ),
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp)
                    ) {
                        Column(
                            horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
                            modifier = Modifier.padding(vertical = 8.dp)
                        ) {
                            androidx.compose.material3.Icon(
                                imageVector = androidx.compose.material.icons.Icons.Default.Smartphone,
                                contentDescription = null,
                                modifier = Modifier.size(32.dp)
                            )
                            androidx.compose.foundation.layout.Spacer(modifier = androidx.compose.ui.Modifier.height(4.dp))
                            androidx.compose.material3.Text("Mode Mobile", fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                            androidx.compose.material3.Text(
                                text = if (!detectedIsTv) "Recommandé" else "Tactile",
                                style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
                                color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.7f)
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {},
        containerColor = androidx.compose.ui.graphics.Color(0xFF1E1E1E),
        titleContentColor = androidx.compose.ui.graphics.Color.White
    )
}
