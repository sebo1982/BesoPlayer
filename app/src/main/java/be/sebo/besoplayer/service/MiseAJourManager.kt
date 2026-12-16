package be.sebo.besoplayer.service

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.pm.PackageInfoCompat
import be.sebo.besoplayer.BuildConfig
import be.sebo.besoplayer.util.MiseAJour
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.MessageDigest
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Mise à jour de BesoPlayer (11/12/2026 ; proposée à l'ouverture depuis le 16/12/2026) : contrôle du dépôt public
 * sebo1982/BesoPlayer (celui du code, depuis la 1.0.19 ; avant : sebo1982/BesoPlayer-app), notes des versions,
 * téléchargement sur « Mettre à jour », vérification et installation par l'installateur d'Android. Les règles (quand
 * contrôler, notes, textes) sont dans util/MiseAJour ; le choix du moment, dans PlayerViewModel (il connaît la
 * lecture) ; la fenêtre, dans ui/components/FenetreMiseAJour, affichée par l'activité principale.
 *
 * Absente des versions d'essai et du banc (BuildConfig.MAJ_AUTO faux) : elles ont une autre signature ou un autre
 * nom, et ne doivent jamais être remplacées par la version publiée. Google Play interdit ce mécanisme : une version
 * Play devra le couper (MAJ_AUTO faux) et retirer les autorisations d'installation du manifeste.
 */
@Singleton
class MiseAJourManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val client: OkHttpClient
) {
    /** Faux dans les versions d'essai et du banc : rien ne se contrôle ni ne s'installe. */
    val actif: Boolean = BuildConfig.MAJ_AUTO

    private val prefs = context.getSharedPreferences(FICHIER_REGLAGES, Context.MODE_PRIVATE)
    private val dossier = File(context.filesDir, "mise-a-jour")
    private val verrou = Mutex()
    private val proprietaire = AtomicReference<Any?>(null)

    /** Contrôle léger : le renvoi de la page « dernière version » est lu, pas suivi. */
    private val clientSansRenvoi: OkHttpClient by lazy {
        client.newBuilder().followRedirects(false).followSslRedirects(false).build()
    }

    private val _etat = MutableStateFlow<MiseAJour.Etat>(MiseAJour.Etat.Inconnu)
    val etat: StateFlow<MiseAJour.Etat> = _etat.asStateFlow()

    private val _auto = MutableStateFlow(prefs.getBoolean(CLE_AUTO, true))
    /** Réglage « Proposer les mises à jour à l'ouverture » (À propos), allumé par défaut, propre à chaque appareil. */
    val auto: StateFlow<Boolean> = _auto.asStateFlow()

    private val _fenetre = MutableStateFlow<MiseAJour.Fenetre?>(null)
    /** Fenêtre de mise à jour à l'écran (proposition, ou ce qui a changé), affichée par l'activité principale. */
    val fenetre: StateFlow<MiseAJour.Fenetre?> = _fenetre.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    /** Messages courts pour l'écran (installation annulée…), relayés par PlayerViewModel. */
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private val _visible = MutableStateFlow(true)
    /** BesoPlayer à l'écran (onStart / onStop de l'activité). */
    val visible: StateFlow<Boolean> = _visible.asStateFlow()

    private val _retours = MutableStateFlow(0)
    /** Nombre de retours à l'écran depuis l'ouverture : chacun peut déclencher un contrôle. */
    val retours: StateFlow<Int> = _retours.asStateFlow()

    /** Dernière version connue plus récente que l'appli, et ce qui change depuis la version de l'appareil. */
    @Volatile private var proposition: MiseAJour.Publication? = null
    @Volatile private var nouveautesProposees: List<MiseAJour.Nouveautes> = emptyList()
    @Volatile private var fichierPret: File? = null
    @Volatile private var numeroPret: String? = null
    /** Écran de confirmation d'Android reçu alors que BesoPlayer était caché : montré au retour. */
    @Volatile private var confirmationEnAttente: Intent? = null

    /** Dernier contrôle (réussi ou non : un réseau absent ne fait pas réessayer à chaque retour). */
    val dernierControle: Long get() = prefs.getLong(CLE_CONTROLE, 0L)

    /** Android 12+ et BesoPlayer autorisé à installer des applis : la mise à jour se fait sans confirmation. */
    val sansConfirmationPossible: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && context.packageManager.canRequestPackageInstalls()

    /** Les notifications de BesoPlayer sont permises (pour dire comment le rouvrir après l'installation). */
    val notificationsPermises: Boolean
        get() = try { NotificationManagerCompat.from(context).areNotificationsEnabled() } catch (e: Exception) { false }

    /** Une seule boucle de décision, même si plusieurs écrans ont leur exemplaire de PlayerViewModel. */
    fun prendreLaMain(qui: Any): Boolean = proprietaire.compareAndSet(null, qui)
    fun rendreLaMain(qui: Any) { proprietaire.compareAndSet(qui, null) }

    /** L'activité passe à l'écran ou en est retirée (PlayerViewModel.appliVisible). */
    fun noterVisibilite(visible: Boolean) {
        if (visible && !_visible.value) _retours.value = _retours.value + 1
        _visible.value = visible
        MiseAJourFaiteReceiver.appliVisible = visible
        if (visible) {
            // BesoPlayer est rouvert : la notification « BesoPlayer est à jour » n'a plus lieu d'être
            try { NotificationManagerCompat.from(context).cancel(MiseAJourFaiteReceiver.ID_NOTIFICATION) } catch (e: Exception) { }
            // Écran « Installer » d'Android arrivé pendant l'absence : on le montre maintenant
            if (confirmationEnAttente != null && _fenetre.value != null) ouvrirConfirmation()
        }
    }

    fun setAuto(valeur: Boolean) {
        prefs.edit().putBoolean(CLE_AUTO, valeur).apply()
        _auto.value = valeur
    }

    /** « Plus tard » ou installation annulée aujourd'hui : plus de fenêtre avant le lendemain. */
    fun reporteeAujourdhui(): Boolean = MiseAJour.reportee(prefs.getLong(CLE_REPORT, 0L), jourLocal())

    /** « Plus tard » : plus de fenêtre avant le lendemain (Réglages > À propos reste possible). */
    fun reporter() {
        prefs.edit().putLong(CLE_REPORT, jourLocal()).apply()
    }

    /** Fenêtre de proposition de la version connue, si elle est plus récente que l'appli ; null sinon. */
    fun fenetreProposition(): MiseAJour.Fenetre? {
        val p = proposition ?: return null
        if (!MiseAJour.estPlusRecente(p.numero, BuildConfig.VERSION_NAME)) return null
        return MiseAJour.Fenetre(MiseAJour.Sorte.PROPOSITION, p.numero, BuildConfig.VERSION_NAME, nouveautesProposees, p.taille)
    }

    /** Montre la fenêtre ; une note montrée dans une proposition ne sera pas remontrée après l'installation. */
    fun montrer(f: MiseAJour.Fenetre) {
        if (f.sorte == MiseAJour.Sorte.PROPOSITION && f.nouveautes.isNotEmpty()) {
            prefs.edit().putString(CLE_NOTE_VUE, f.numero).apply()
        }
        Log.w(TAG, "Fenêtre ${f.sorte} de la version ${f.numero} (${f.nouveautes.size} note(s))")
        _fenetre.value = f
    }

    fun fermerFenetre() {
        _fenetre.value = null
    }

    /**
     * À la première ouverture après une mise à jour : ce qui a changé depuis la version d'avant (fenêtre), sauf si la
     * note a déjà été vue dans la proposition ou ne se lit pas ; sinon le message court. null si la version n'a pas
     * changé (ou première ouverture). Note l'ouverture.
     */
    suspend fun apresMiseAJour(): MiseAJour.Apres? = withContext(Dispatchers.IO) {
        if (!actif) return@withContext null
        val actuelle = BuildConfig.VERSION_NAME
        val vue = prefs.getString(CLE_VERSION_VUE, null)
        prefs.edit().putString(CLE_VERSION_VUE, actuelle).apply()
        val message = MiseAJour.messageApres(vue, actuelle) ?: return@withContext null
        if (vue == null || !MiseAJour.noteApresAMontrer(vue, actuelle, prefs.getString(CLE_NOTE_VUE, null))) {
            return@withContext MiseAJour.Apres(null, message)
        }
        val notes = try {
            MiseAJour.nouveautes(lireListe(), depuis = vue, jusqua = actuelle)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Notes de la version $actuelle illisibles : ${e.message}")
            emptyList()
        }
        prefs.edit().putString(CLE_NOTE_VUE, actuelle).apply()
        MiseAJour.Apres(
            if (notes.isEmpty()) null else MiseAJour.Fenetre(MiseAJour.Sorte.INSTALLEE, actuelle, vue, notes),
            message
        )
    }

    /**
     * À l'ouverture : range ce qu'a laissé une session précédente (fichiers déjà installés ou à moitié téléchargés,
     * sessions d'installation abandonnées) et garde une version déjà téléchargée et vérifiée.
     */
    suspend fun preparer() = withContext(Dispatchers.IO) {
        if (!actif) return@withContext
        try {
            val installateur = context.packageManager.packageInstaller
            installateur.mySessions.forEach { s ->
                try { installateur.abandonSession(s.sessionId) } catch (e: Exception) { }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Sessions d'installation non rangées : ${e.message}")
        }
        val fichiers = dossier.listFiles().orEmpty()
        var meilleur: Pair<File, String>? = null
        for (f in fichiers) {
            val numero = Regex("""^BesoPlayer-(\d+(?:\.\d+)*)\.apk$""").find(f.name)?.groupValues?.get(1)
            if (numero == null || !MiseAJour.estPlusRecente(numero, BuildConfig.VERSION_NAME)) {
                f.delete()
                continue
            }
            if (meilleur == null || MiseAJour.comparer(numero, meilleur.second) > 0) {
                meilleur?.first?.delete()
                meilleur = f to numero
            } else {
                f.delete()
            }
        }
        meilleur?.let { (f, numero) ->
            val probleme = verifierAppli(f)
            if (probleme == null) {
                fichierPret = f
                numeroPret = numero
                _etat.value = MiseAJour.Etat.Prete(numero)
                Log.w(TAG, "Version $numero déjà téléchargée et vérifiée : prête")
            } else {
                f.delete()
                Log.w(TAG, "Fichier de la version $numero écarté : $probleme")
            }
        }
    }

    /**
     * Cherche une version plus récente : d'abord le renvoi de la page publique (léger), puis, seulement si elle est
     * plus récente (ou la page illisible), la liste des versions pour les notes et le fichier. Rien n'est téléchargé
     * ici (16/12/2026 : seulement sur « Mettre à jour »). Vrai si une version plus récente est connue.
     */
    suspend fun verifier(): Boolean = withContext(Dispatchers.IO) {
        if (!actif) return@withContext false
        if (!verrou.tryLock()) return@withContext proposition != null
        try {
            val avant = _etat.value
            if (avant is MiseAJour.Etat.Installation || avant is MiseAJour.Etat.Telechargement) {
                return@withContext proposition != null
            }
            _etat.value = MiseAJour.Etat.Verification
            val maintenant = System.currentTimeMillis()
            prefs.edit().putLong(CLE_CONTROLE, maintenant).apply()
            val installee = BuildConfig.VERSION_NAME
            val numeroPage = try {
                numeroDeLaPage()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Page de la dernière version illisible : ${e.message}")
                null
            }
            if (numeroPage != null && !MiseAJour.estPlusRecente(numeroPage, installee)) {
                Log.w(TAG, "À jour : $installee, publiée $numeroPage (page)")
                oublierProposition()
                _etat.value = MiseAJour.Etat.AJour(maintenant)
                return@withContext false
            }
            val liste = lireListe()
            val derniere = MiseAJour.plusRecente(liste) ?: throw IOException("aucune version publiée lisible")
            if (!MiseAJour.estPlusRecente(derniere.numero, installee)) {
                Log.w(TAG, "À jour : $installee, publiée ${derniere.numero}")
                oublierProposition()
                _etat.value = MiseAJour.Etat.AJour(maintenant)
                return@withContext false
            }
            proposition = derniere
            nouveautesProposees = MiseAJour.nouveautes(liste, installee)
            val fichier = File(dossier, "BesoPlayer-${derniere.numero}.apk")
            val dejaLa = numeroPret == derniere.numero && fichierPret?.exists() == true ||
                (fichier.exists() && verifierFichier(fichier, derniere) == null)
            if (dejaLa) {
                fichierPret = fichier
                numeroPret = derniere.numero
                _etat.value = MiseAJour.Etat.Prete(derniere.numero)
            } else {
                _etat.value = MiseAJour.Etat.Disponible(derniere.numero)
            }
            Log.w(TAG, "Version ${derniere.numero} disponible (installée $installee), notes de ${nouveautesProposees.size} version(s)")
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Contrôle impossible : ${e.message}")
            // Une version déjà connue reste proposable : l'erreur ne remplace pas son état
            val connue = proposition
            _etat.value = when {
                connue == null -> MiseAJour.Etat.Echec("Recherche impossible : ${messageErreur(e)}")
                numeroPret == connue.numero && fichierPret?.exists() == true -> MiseAJour.Etat.Prete(connue.numero)
                else -> MiseAJour.Etat.Disponible(connue.numero)
            }
            connue != null
        } finally {
            verrou.unlock()
        }
    }

    /** « Mettre à jour » : télécharge (si besoin) et vérifie la version proposée. Vrai si elle est prête à installer. */
    suspend fun telechargerVersion(): Boolean = withContext(Dispatchers.IO) {
        if (!actif) return@withContext false
        val p = proposition
        if (p == null) {
            // Version prête d'une session précédente, sans contrôle depuis
            return@withContext numeroPret != null && fichierPret?.exists() == true
        }
        if (numeroPret == p.numero && fichierPret?.exists() == true) {
            _etat.value = MiseAJour.Etat.Prete(p.numero)
            return@withContext true
        }
        if (!verrou.tryLock()) return@withContext false
        try {
            val destination = File(dossier, "BesoPlayer-${p.numero}.apk")
            if (!(destination.exists() && verifierFichier(destination, p) == null)) {
                telecharger(p, destination)
                verifierFichier(destination, p)?.let { probleme ->
                    destination.delete()
                    throw IOException(probleme)
                }
            }
            // Une seule version gardée : celle-ci
            dossier.listFiles().orEmpty().filter { it != destination }.forEach { it.delete() }
            fichierPret = destination
            numeroPret = p.numero
            Log.w(TAG, "Version ${p.numero} téléchargée et vérifiée : prête")
            _etat.value = MiseAJour.Etat.Prete(p.numero)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Téléchargement impossible : ${e.message}")
            _etat.value = MiseAJour.Etat.Echec("Téléchargement impossible : ${messageErreur(e)}")
            false
        } finally {
            verrou.unlock()
        }
    }

    /** Lance l'installation de la version prête ; Android répond à MiseAJourReceiver. */
    suspend fun installer(): Boolean = withContext(Dispatchers.IO) {
        if (!actif) return@withContext false
        val fichier = fichierPret
        val numero = numeroPret
        if (fichier == null || numero == null || !fichier.exists()) {
            fichierPret = null
            numeroPret = null
            return@withContext false
        }
        if (_etat.value is MiseAJour.Etat.Installation) return@withContext false
        _etat.value = MiseAJour.Etat.Installation(numero)
        try {
            val installateur = context.packageManager.packageInstaller
            val parametres = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(context.packageName)
                setSize(fichier.length())
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) setInstallReason(PackageManager.INSTALL_REASON_USER)
                // Android 12+ : sans confirmation si BesoPlayer se met à jour lui-même et y est autorisé ; sinon
                // Android répond « confirmation nécessaire » (STATUS_PENDING_USER_ACTION), géré par surResultat
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                }
            }
            val id = installateur.createSession(parametres)
            installateur.openSession(id).use { session ->
                session.openWrite(MiseAJour.NOM_FICHIER, 0, fichier.length()).use { sortie ->
                    fichier.inputStream().use { it.copyTo(sortie) }
                    session.fsync(sortie)
                }
                val retour = Intent(context, MiseAJourReceiver::class.java)
                    .setAction(MiseAJourReceiver.ACTION_RESULTAT)
                    .putExtra(MiseAJourReceiver.EXTRA_NUMERO, numero)
                // Modifiable : Android y ajoute le résultat (exigé sur Android 12+, l'intention reste nommément la nôtre)
                val drapeaux = PendingIntent.FLAG_UPDATE_CURRENT or
                    (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
                val attente = PendingIntent.getBroadcast(context, id, retour, drapeaux)
                // Repère pour MiseAJourFaiteReceiver : cette installation vient de « Mettre à jour », BesoPlayer doit
                // pouvoir se rouvrir. Écrit tout de suite : Android ferme l'appli pendant l'installation.
                prefs.edit().putString(CLE_RELANCE, "$numero|${System.currentTimeMillis()}").commit()
                session.commit(attente.intentSender)
            }
            Log.w(TAG, "Installation de la version $numero demandée à Android (sans confirmation possible : $sansConfirmationPossible)")
            true
        } catch (e: Exception) {
            Log.w(TAG, "Installation impossible : ${e.message}")
            prefs.edit().remove(CLE_RELANCE).apply()
            _etat.value = MiseAJour.Etat.Echec("Installation impossible : ${messageErreur(e)}")
            false
        }
    }

    /** Réponse d'Android à une installation (MiseAJourReceiver). */
    fun surResultat(intent: Intent) {
        val statut = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val numero = intent.getStringExtra(MiseAJourReceiver.EXTRA_NUMERO) ?: numeroPret ?: "?"
        val detail = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        Log.w(TAG, "Réponse d'Android pour la version $numero : statut $statut ${detail.orEmpty()}")
        when (statut) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                confirmationEnAttente = lireIntention(intent)
                _etat.value = MiseAJour.Etat.Prete(numero)
                if (_visible.value) ouvrirConfirmation()
            }
            PackageInstaller.STATUS_SUCCESS -> {
                // En général, Android a déjà fermé BesoPlayer pour le remplacer
                _etat.value = MiseAJour.Etat.AJour(System.currentTimeMillis())
            }
            PackageInstaller.STATUS_FAILURE_ABORTED, PackageInstaller.STATUS_FAILURE_BLOCKED -> {
                // Refusée ou fermée par la personne (Android ou Play Protect « Ne pas installer ») : comme « Plus
                // tard », reproposée le lendemain ; Réglages > À propos reste possible tout de suite
                prefs.edit().remove(CLE_RELANCE).apply()
                reporter()
                _etat.value = MiseAJour.Etat.Prete(numero)
                _fenetre.value = null
                _messages.tryEmit("Mise à jour annulée : elle vous sera reproposée demain")
            }
            else -> {
                prefs.edit().remove(CLE_RELANCE).apply()
                _etat.value = MiseAJour.Etat.Echec(
                    "Installation refusée par Android (code $statut)" + (detail?.let { " : $it" } ?: "")
                )
            }
        }
    }

    /** Montre l'écran de confirmation d'Android reçu plus tôt ; faux s'il n'y en a pas. */
    fun ouvrirConfirmation(): Boolean {
        val intention = confirmationEnAttente ?: return false
        confirmationEnAttente = null
        return try {
            context.startActivity(intention.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (e: Exception) {
            Log.w(TAG, "Écran de confirmation impossible à ouvrir : ${e.message}")
            false
        }
    }

    private fun oublierProposition() {
        proposition = null
        nouveautesProposees = emptyList()
    }

    /** Numéro de la dernière version d'après le renvoi de la page publique ; null si le renvoi n'est pas lisible. */
    private fun numeroDeLaPage(): String? {
        val requete = Request.Builder()
            .url(MiseAJour.ADRESSE_PAGE_DERNIERE)
            .head()
            .header("User-Agent", "BesoPlayer/${BuildConfig.VERSION_NAME}")
            .build()
        clientSansRenvoi.newCall(requete).execute().use { r ->
            if (r.code !in 300..399) return null
            val etiquette = MiseAJour.etiquetteDepuisRenvoi(r.header("Location")) ?: return null
            return MiseAJour.numeroEtiquette(etiquette)
        }
    }

    /** Dernières versions publiées (API publique de GitHub, 60 lectures par heure pour toute la maison). */
    private fun lireListe(): List<MiseAJour.Publication> {
        val requete = Request.Builder()
            .url(MiseAJour.ADRESSE_LISTE)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "BesoPlayer/${BuildConfig.VERSION_NAME}")
            .build()
        val json = client.newCall(requete).execute().use { r ->
            if (r.code == 404) throw IOException("aucune version publiée")
            if (r.code == 403 || r.code == 429) throw IOException("GitHub limite les lectures pour l'instant")
            if (!r.isSuccessful) throw IOException("GitHub a répondu ${r.code}")
            r.body?.string()
        }
        return MiseAJour.lireListe(json)
    }

    private fun telecharger(publication: MiseAJour.Publication, destination: File) {
        dossier.mkdirs()
        val partiel = File(dossier, destination.name + ".part")
        val requete = Request.Builder()
            .url(publication.adresse)
            .header("User-Agent", "BesoPlayer/${BuildConfig.VERSION_NAME}")
            .build()
        client.newCall(requete).execute().use { r ->
            if (!r.isSuccessful) throw IOException("téléchargement refusé (${r.code})")
            val corps = r.body ?: throw IOException("téléchargement vide")
            val total = if (publication.taille > 0) publication.taille else corps.contentLength()
            if (total > MiseAJour.TAILLE_MAX) throw IOException("fichier trop lourd")
            var recu = 0L
            var dernier = -1
            _etat.value = MiseAJour.Etat.Telechargement(publication.numero, 0)
            corps.byteStream().use { entree ->
                partiel.outputStream().use { sortie ->
                    val tampon = ByteArray(64 * 1024)
                    while (true) {
                        val n = entree.read(tampon)
                        if (n < 0) break
                        sortie.write(tampon, 0, n)
                        recu += n
                        if (recu > MiseAJour.TAILLE_MAX) throw IOException("fichier trop lourd")
                        if (total > 0) {
                            val pourcent = ((recu * 100) / total).toInt().coerceIn(0, 100)
                            if (pourcent != dernier) {
                                dernier = pourcent
                                _etat.value = MiseAJour.Etat.Telechargement(publication.numero, pourcent)
                            }
                        }
                    }
                }
            }
        }
        if (destination.exists()) destination.delete()
        if (!partiel.renameTo(destination)) {
            partiel.delete()
            throw IOException("fichier impossible à ranger")
        }
    }

    /** Problème du fichier téléchargé (taille, empreinte, appli), ou null s'il est bon. */
    private fun verifierFichier(fichier: File, publication: MiseAJour.Publication): String? {
        if (publication.taille > 0 && fichier.length() != publication.taille) return "taille différente de celle publiée"
        if (!MiseAJour.empreinteConforme(publication.sha256, sha256(fichier))) return "empreinte différente de celle publiée"
        return verifierAppli(fichier)
    }

    /** Même nom d'appli, numéro interne plus grand, même signature ; null si tout va bien. */
    @Suppress("DEPRECATION")
    private fun verifierAppli(fichier: File): String? {
        val pm = context.packageManager
        val drapeau = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val archive = pm.getPackageArchiveInfo(fichier.absolutePath, drapeau) ?: return "fichier abîmé"
        if (archive.packageName != context.packageName) return "autre appli (${archive.packageName})"
        val installee = try { pm.getPackageInfo(context.packageName, drapeau) } catch (e: Exception) { return "appli installée illisible" }
        if (PackageInfoCompat.getLongVersionCode(archive) <= PackageInfoCompat.getLongVersionCode(installee)) {
            return "numéro interne pas plus récent"
        }
        val signaturesArchive = empreintesSignature(archive)
        val signaturesInstallee = empreintesSignature(installee)
        // Signature illisible d'un côté (rare) : Android la vérifiera lui-même à l'installation
        if (signaturesArchive != null && signaturesInstallee != null && signaturesArchive.none { it in signaturesInstallee }) {
            return "signature différente"
        }
        return null
    }

    @Suppress("DEPRECATION")
    private fun empreintesSignature(info: PackageInfo): Set<String>? {
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.let { if (it.hasMultipleSigners()) it.apkContentsSigners else it.signingCertificateHistory }
        } else {
            info.signatures
        }
        return signatures?.map { sha256(it.toByteArray()) }?.toSet()?.takeIf { it.isNotEmpty() }
    }

    /** Jour du calendrier de l'appareil (jours depuis 1970, heure locale), pour « Plus tard » jusqu'au lendemain. */
    private fun jourLocal(t: Long = System.currentTimeMillis()): Long =
        Math.floorDiv(t + TimeZone.getDefault().getOffset(t), 86_400_000L)

    @Suppress("DEPRECATION")
    private fun lireIntention(intent: Intent): Intent? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        else intent.getParcelableExtra(Intent.EXTRA_INTENT)

    private fun messageErreur(e: Exception): String = when (e) {
        is UnknownHostException, is ConnectException -> "pas de connexion à GitHub"
        is SocketTimeoutException -> "GitHub ne répond pas"
        else -> e.message ?: e.javaClass.simpleName
    }

    private fun sha256(fichier: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        fichier.inputStream().use { entree ->
            val tampon = ByteArray(64 * 1024)
            while (true) {
                val n = entree.read(tampon)
                if (n < 0) break
                md.update(tampon, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun sha256(octets: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(octets).joinToString("") { "%02x".format(it) }

    /** Accès depuis MiseAJourReceiver (un récepteur n'a pas d'injection directe). */
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Acces {
        fun miseAJour(): MiseAJourManager
    }

    companion object {
        private const val TAG = "MiseAJour"
        internal const val FICHIER_REGLAGES = "mise_a_jour"
        private const val CLE_AUTO = "auto"
        private const val CLE_CONTROLE = "dernier_controle"
        private const val CLE_VERSION_VUE = "version_vue"
        /** Jour du dernier « Plus tard » (jours depuis 1970, heure locale). */
        private const val CLE_REPORT = "report_jour"
        /** Version dont la note a déjà été montrée (proposition ou après l'installation). */
        private const val CLE_NOTE_VUE = "note_vue"
        /** « numéro|heure » de la dernière installation lancée par « Mettre à jour » (MiseAJourFaiteReceiver). */
        internal const val CLE_RELANCE = "relance"
    }
}
