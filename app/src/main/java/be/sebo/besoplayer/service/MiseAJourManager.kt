package be.sebo.besoplayer.service

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.os.Build
import android.util.Log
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
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Mise à jour automatique de BesoPlayer (11/12/2026) : contrôle du dépôt public sebo1982/BesoPlayer (celui du code,
 * depuis la 1.0.19 ; avant : sebo1982/BesoPlayer-app),
 * téléchargement, vérification et installation par l'installateur d'Android. Les règles (quand contrôler, quand
 * installer, textes) sont dans util/MiseAJour ; la boucle qui décide, dans PlayerViewModel (elle connaît la lecture).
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

    private val _etat = MutableStateFlow<MiseAJour.Etat>(MiseAJour.Etat.Inconnu)
    val etat: StateFlow<MiseAJour.Etat> = _etat.asStateFlow()

    private val _auto = MutableStateFlow(prefs.getBoolean(CLE_AUTO, true))
    /** Réglage « Mises à jour automatiques » (À propos), allumé par défaut, propre à chaque appareil. */
    val auto: StateFlow<Boolean> = _auto.asStateFlow()

    /** BesoPlayer à l'écran (onStart / onStop de l'activité), tenu par PlayerViewModel. */
    @Volatile var appliVisible: Boolean = false

    @Volatile private var fichierPret: File? = null
    @Volatile private var numeroPret: String? = null
    /** Écran de confirmation d'Android reçu alors que BesoPlayer était caché : montré au prochain moment calme. */
    @Volatile private var confirmationEnAttente: Intent? = null

    /** Dernier contrôle (réussi ou non : un réseau absent ne fait pas réessayer chaque minute). */
    val dernierControle: Long get() = prefs.getLong(CLE_CONTROLE, 0L)

    /** Android 12+ et BesoPlayer autorisé à installer des applis : la mise à jour se fait sans confirmation. */
    val sansConfirmationPossible: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && context.packageManager.canRequestPackageInstalls()

    /** Une seule boucle de décision, même si plusieurs écrans ont leur exemplaire de PlayerViewModel. */
    fun prendreLaMain(qui: Any): Boolean = proprietaire.compareAndSet(null, qui)
    fun rendreLaMain(qui: Any) { proprietaire.compareAndSet(qui, null) }

    fun setAuto(valeur: Boolean) {
        prefs.edit().putBoolean(CLE_AUTO, valeur).apply()
        _auto.value = valeur
    }

    fun demandeRecente(maintenant: Long): Boolean {
        val d = prefs.getLong(CLE_DEMANDE, 0L)
        return d > 0L && maintenant >= d && maintenant - d < MiseAJour.INTERVALLE_MS
    }

    fun noterDemande(maintenant: Long) { prefs.edit().putLong(CLE_DEMANDE, maintenant).apply() }

    /** À l'ouverture : « BesoPlayer est passé en version … » une seule fois après une mise à jour. */
    fun messageApresMiseAJour(): String? {
        val actuelle = BuildConfig.VERSION_NAME
        val vue = prefs.getString(CLE_VERSION_VUE, null)
        prefs.edit().putString(CLE_VERSION_VUE, actuelle).apply()
        return MiseAJour.messageApres(vue, actuelle)
    }

    /**
     * À l'ouverture : range ce qu'a laissé une session précédente (fichiers déjà installés ou à moitié téléchargés,
     * sessions d'installation abandonnées) et reprend une version déjà téléchargée et vérifiée.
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
     * Contrôle la dernière version publiée et, si elle est plus récente, la télécharge et la vérifie.
     * [force] : demandé depuis les Réglages (télécharge aussi sur le réseau mobile).
     */
    suspend fun verifier(force: Boolean) = withContext(Dispatchers.IO) {
        if (!actif) return@withContext
        if (!verrou.tryLock()) return@withContext
        try {
            val avant = _etat.value
            if (avant is MiseAJour.Etat.Installation) return@withContext
            if (avant is MiseAJour.Etat.Prete && fichierPret?.exists() == true && !force) return@withContext
            _etat.value = MiseAJour.Etat.Verification
            val maintenant = System.currentTimeMillis()
            prefs.edit().putLong(CLE_CONTROLE, maintenant).apply()
            val requete = Request.Builder()
                .url(MiseAJour.ADRESSE_DERNIERE)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "BesoPlayer/${BuildConfig.VERSION_NAME}")
                .build()
            val json = client.newCall(requete).execute().use { r ->
                if (r.code == 404) throw IOException("aucune version publiée")
                if (!r.isSuccessful) throw IOException("GitHub a répondu ${r.code}")
                r.body?.string()
            }
            val publication = MiseAJour.lirePublication(json) ?: throw IOException("réponse de GitHub illisible")
            if (!MiseAJour.estPlusRecente(publication.numero, BuildConfig.VERSION_NAME)) {
                Log.w(TAG, "À jour : ${BuildConfig.VERSION_NAME}, publiée ${publication.numero}")
                _etat.value = MiseAJour.Etat.AJour(maintenant)
                return@withContext
            }
            val destination = File(dossier, "BesoPlayer-${publication.numero}.apk")
            val dejaLa = destination.exists() && verifierFichier(destination, publication) == null
            if (!dejaLa) {
                if (!force && reseauFacture()) {
                    Log.w(TAG, "Version ${publication.numero} disponible : téléchargement au prochain Wi-Fi")
                    _etat.value = MiseAJour.Etat.Disponible(publication.numero)
                    return@withContext
                }
                telecharger(publication, destination)
                verifierFichier(destination, publication)?.let { probleme ->
                    destination.delete()
                    throw IOException(probleme)
                }
            }
            // Une seule version gardée : la plus récente
            dossier.listFiles().orEmpty().filter { it != destination }.forEach { it.delete() }
            fichierPret = destination
            numeroPret = publication.numero
            Log.w(TAG, "Version ${publication.numero} téléchargée et vérifiée : prête")
            _etat.value = MiseAJour.Etat.Prete(publication.numero)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Contrôle impossible : ${e.message}")
            _etat.value = MiseAJour.Etat.Echec("Recherche impossible : ${messageErreur(e)}")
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
                session.commit(attente.intentSender)
            }
            Log.w(TAG, "Installation de la version $numero demandée à Android (sans confirmation possible : $sansConfirmationPossible)")
            true
        } catch (e: Exception) {
            Log.w(TAG, "Installation impossible : ${e.message}")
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
                if (appliVisible) ouvrirConfirmation()
            }
            PackageInstaller.STATUS_SUCCESS -> {
                // En général, Android a déjà fermé BesoPlayer pour le remplacer
                _etat.value = MiseAJour.Etat.AJour(System.currentTimeMillis())
            }
            PackageInstaller.STATUS_FAILURE_ABORTED, PackageInstaller.STATUS_FAILURE_BLOCKED -> {
                // Refusée ou fermée par la personne (Android ou Play Protect « Ne pas installer ») : redemandée au
                // plus tôt dans 6 h, ou tout de suite par le bouton des Réglages
                noterDemande(System.currentTimeMillis())
                _etat.value = MiseAJour.Etat.Prete(numero)
            }
            else -> {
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

    private fun reseauFacture(): Boolean = try {
        (context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).isActiveNetworkMetered
    } catch (e: Exception) {
        false
    }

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
        private const val FICHIER_REGLAGES = "mise_a_jour"
        private const val CLE_AUTO = "auto"
        private const val CLE_CONTROLE = "dernier_controle"
        private const val CLE_DEMANDE = "derniere_demande"
        private const val CLE_VERSION_VUE = "version_vue"
    }
}
