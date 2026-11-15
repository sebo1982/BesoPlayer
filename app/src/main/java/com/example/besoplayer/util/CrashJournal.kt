package com.example.besoplayer.util

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.util.Log
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Carnet de plantages local.
 *
 * - Note chaque plantage Java ou Kotlin de l'application dans un fichier privé de l'appareil.
 * - Au démarrage suivant, ajoute ce qu'Android a lui-même relevé depuis (blocages, plantages natifs,
 *   arrêts forcés), à partir d'Android 11.
 * - Rien n'est envoyé ailleurs : l'utilisateur copie ou partage le rapport lui-même.
 * - Les identifiants des fournisseurs (utilisateur, mot de passe, adresse MAC, jetons) sont masqués.
 * - Garde aussi en mémoire, sans rien écrire, les erreurs qui ne font pas planter ([note]) :
 *   elles sont jointes au rapport du prochain plantage.
 */
object CrashJournal {

    private const val TAG = "CrashJournal"
    private const val DOSSIER = "plantages"
    private const val A_LIRE = "a_lire.txt"
    private const val PRECEDENT = "precedent.txt"
    private const val TAILLE_MAX = 64 * 1024
    private const val PREFS = "carnet_plantages"
    private const val CLE_DERNIERE_SORTIE = "derniere_sortie_vue"

    @Volatile
    private var installe = false

    /** À appeler une seule fois, au tout début de Application.onCreate. */
    fun install(context: Context) {
        if (installe) return
        installe = true
        val appContext = context.applicationContext
        val precedent = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { fil, erreur ->
            try {
                ecrire(appContext, rapportPlantage(appContext, fil, erreur))
            } catch (_: Throwable) {
                // Le carnet ne doit jamais empêcher Android de terminer le plantage normalement.
            }
            precedent?.uncaughtException(fil, erreur)
        }
    }

    /**
     * Rapport en attente de lecture, ou null. Lit aussi les sorties relevées par Android.
     * À appeler hors du fil principal.
     */
    @Synchronized
    fun pendingReport(context: Context): String? {
        val appContext = context.applicationContext
        try {
            collecterSortiesAndroid(appContext)
        } catch (t: Throwable) {
            Log.w(TAG, "Lecture des sorties Android impossible", t)
        }
        val fichier = File(dossier(appContext), A_LIRE)
        return try {
            if (fichier.exists()) fichier.readText().takeIf { it.isNotBlank() } else null
        } catch (t: Throwable) {
            null
        }
    }

    /** Le rapport a été vu : il devient le « précédent » et n'est plus proposé. */
    @Synchronized
    fun markSeen(context: Context) {
        try {
            val d = dossier(context.applicationContext)
            val aLire = File(d, A_LIRE)
            if (aLire.exists()) {
                val precedent = File(d, PRECEDENT)
                precedent.delete()
                if (!aLire.renameTo(precedent)) aLire.delete()
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Rapport non archivé", t)
        }
    }

    /** Masque les identifiants qui peuvent apparaître dans les adresses des flux. */
    fun masquer(texte: String): String {
        var t = texte
        t = PARAMETRES_SENSIBLES.replace(t) { m -> m.groupValues[1] + "=***" }
        t = CHEMIN_XTREAM.replace(t) { m -> "/" + m.groupValues[1] + "/***/***/" }
        t = ADRESSE_MAC.replace(t, "**:**:**:**:**:**")
        return t
    }

    // --- Notes : erreurs qui ne font pas planter l'appli ---

    private const val NOTES_MAX = 40
    private const val NOTE_INTERVALLE_MS = 60_000L
    private val notes = ArrayDeque<String>()
    private val derniereNote = HashMap<String, Long>()

    /**
     * Note une erreur qui ne fait pas planter l'appli (liste illisible, envoi raté vers la télé…).
     *
     * Les notes restent en mémoire : rien n'est écrit sur l'appareil ni envoyé. Les 40 dernières sont
     * jointes au rapport du prochain plantage. La même erreur au même endroit n'est notée qu'une fois
     * par minute, et une annulation (changement d'écran ou de chaîne) n'est pas notée.
     */
    fun note(endroit: String, erreur: Throwable? = null, detail: String? = null) {
        if (MessageErreur.estAnnulation(erreur)) return
        val maintenant = System.currentTimeMillis()
        val cle = endroit + "|" + (erreur?.javaClass?.name ?: detail.orEmpty())
        synchronized(notes) {
            val avant = derniereNote[cle]
            if (avant != null && maintenant - avant < NOTE_INTERVALLE_MS) return
            if (derniereNote.size > 200) derniereNote.clear()
            derniereNote[cle] = maintenant
        }
        val quoi = masquer(buildString {
            if (!detail.isNullOrBlank()) append(detail)
            if (erreur != null) {
                if (isNotEmpty()) append(" ; ")
                append(erreur.javaClass.simpleName)
                erreur.message?.takeIf { it.isNotBlank() }?.let { append(" : ").append(it.take(300)) }
                lieuDansLeCode(erreur)?.let { append(" (").append(it).append(')') }
            }
        })
        val heure = SimpleDateFormat("HH:mm:ss", Locale.FRANCE).format(Date(maintenant))
        synchronized(notes) {
            notes.addLast("$heure $endroit : $quoi")
            while (notes.size > NOTES_MAX) notes.removeFirstOrNull()
        }
        try {
            Log.w(TAG, "$endroit : $quoi")
        } catch (_: Throwable) {
            // Tests sur ordinateur : le journal d'Android n'existe pas.
        }
    }

    /** Notes de la session en cours, de la plus ancienne à la plus récente. */
    fun notesRecentes(): List<String> = synchronized(notes) { notes.toList() }

    /** Pour les tests seulement. */
    internal fun viderNotes() {
        synchronized(notes) {
            notes.clear()
            derniereNote.clear()
        }
    }

    /** Premier endroit du code de l'appli dans la pile de l'erreur (fichier et ligne). */
    private fun lieuDansLeCode(erreur: Throwable): String? {
        var c: Throwable? = erreur
        var profondeur = 0
        while (c != null && profondeur < 5) {
            c.stackTrace.firstOrNull { it.className.startsWith("com.example.besoplayer") }?.let {
                return "${it.fileName}:${it.lineNumber}"
            }
            c = c.cause
            profondeur++
        }
        return null
    }

    // --- Interne ---

    private val PARAMETRES_SENSIBLES =
        Regex("""(?i)\b(username|password|user|pass|pwd|token|access_token|api_key|mac|sn|serial)=([^&\s"']+)""")
    private val CHEMIN_XTREAM =
        Regex("""(?i)/(live|movie|series|timeshift)/([^/\s]+)/([^/\s]+)/""")
    private val ADRESSE_MAC =
        Regex("""(?i)\b[0-9a-f]{2}([:-])[0-9a-f]{2}(\1[0-9a-f]{2}){4}\b""")

    private fun dossier(context: Context): File =
        File(context.filesDir, DOSSIER).apply { if (!exists()) mkdirs() }

    private fun maintenant(): String =
        SimpleDateFormat("dd/MM/yyyy 'à' HH:mm:ss", Locale.FRANCE).format(Date())

    private fun date(ms: Long): String =
        SimpleDateFormat("dd/MM/yyyy 'à' HH:mm:ss", Locale.FRANCE).format(Date(ms))

    private fun entete(context: Context): String {
        val version = try {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            "${info.versionName} (${androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(info)})"
        } catch (_: Throwable) {
            "inconnue"
        }
        val mode = try {
            if (DeviceUtils.isTv(context)) "télé" else "téléphone ou tablette"
        } catch (_: Throwable) {
            "inconnu"
        }
        val rt = Runtime.getRuntime()
        val utiliseeMo = (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024)
        val maxMo = rt.maxMemory() / (1024 * 1024)
        return buildString {
            appendLine("Version : $version")
            appendLine("Appareil : ${Build.MANUFACTURER} ${Build.MODEL} ($mode), Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("Mémoire de l'appli : $utiliseeMo Mo utilisés sur $maxMo Mo")
        }
    }

    private fun rapportPlantage(context: Context, fil: Thread, erreur: Throwable): String {
        val pile = StringWriter().also { erreur.printStackTrace(PrintWriter(it)) }.toString()
        return buildString {
            appendLine("=== Plantage du ${maintenant()} ===")
            append(entete(context))
            appendLine("Fil : ${fil.name}")
            appendLine()
            append(masquer(pile))
            val notesSession = notesRecentes()
            if (notesSession.isNotEmpty()) {
                appendLine()
                appendLine("Dernières erreurs notées avant le plantage (${notesSession.size}) :")
                notesSession.forEach { appendLine("- $it") }
            }
        }
    }

    @Synchronized
    private fun ecrire(context: Context, rapport: String) {
        val fichier = File(dossier(context), A_LIRE)
        val ancien = if (fichier.exists()) fichier.readText() else ""
        var tout = if (ancien.isBlank()) rapport else ancien.trimEnd() + "\n\n" + rapport
        if (tout.length > TAILLE_MAX) tout = "(début du carnet coupé)\n" + tout.takeLast(TAILLE_MAX)
        fichier.writeText(tout)
    }

    /** Sorties relevées par Android (11 et plus) que le carnet ne peut pas attraper lui-même. */
    private fun collecterSortiesAndroid(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val dejaVu = prefs.getLong(CLE_DERNIERE_SORTIE, 0L)
        val sorties = am.getHistoricalProcessExitReasons(context.packageName, 0, 10)
            .filter { it.timestamp > dejaVu && aSignaler(it) }
            .sortedBy { it.timestamp }
            .takeLast(5)
        val plusRecente = am.getHistoricalProcessExitReasons(context.packageName, 0, 1)
            .firstOrNull()?.timestamp ?: dejaVu
        if (sorties.isNotEmpty()) {
            val texte = buildString {
                appendLine("=== Relevé par Android depuis le dernier démarrage ===")
                append(entete(context))
                for (s in sorties) {
                    appendLine()
                    appendLine("- ${raison(s.reason)} le ${date(s.timestamp)}")
                    s.description?.takeIf { it.isNotBlank() }?.let { appendLine("  Détail : ${masquer(it)}") }
                    appendLine("  Importance au moment de l'arrêt : ${importance(s.importance)}")
                    if (s.reason == ApplicationExitInfo.REASON_ANR) {
                        filPrincipalPendantBlocage(s)?.let {
                            appendLine("  Fil principal pendant le blocage :")
                            append(masquer(it))
                        }
                    }
                }
            }
            ecrire(context, texte)
        }
        if (plusRecente > dejaVu) prefs.edit().putLong(CLE_DERNIERE_SORTIE, plusRecente).apply()
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.R)
    private fun aSignaler(s: ApplicationExitInfo): Boolean = when (s.reason) {
        ApplicationExitInfo.REASON_ANR,
        ApplicationExitInfo.REASON_CRASH_NATIVE,
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE,
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> true
        // Un plantage Java ou Kotlin est déjà noté par le carnet lui-même (REASON_CRASH).
        // Manque de mémoire : seulement si l'appli était à l'écran.
        ApplicationExitInfo.REASON_LOW_MEMORY ->
            s.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE
        else -> false
    }

    private fun raison(code: Int): String = when (code) {
        ApplicationExitInfo.REASON_ANR -> "Blocage (l'appli ne répondait plus)"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "Plantage dans du code natif (décodeur, bibliothèque)"
        ApplicationExitInfo.REASON_CRASH -> "Arrêt imposé par Android"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "Arrêt pour consommation excessive"
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "Échec au démarrage"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "Arrêt par manque de mémoire"
        else -> "Arrêt (code $code)"
    }

    private fun importance(valeur: Int): String = when {
        valeur <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND -> "à l'écran"
        valeur <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE -> "service visible (notification)"
        valeur <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE -> "visible"
        else -> "en arrière-plan"
    }

    /** Extrait la pile du fil principal des traces d'un blocage (au plus 60 lignes). */
    private fun filPrincipalPendantBlocage(s: ApplicationExitInfo): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return try {
            val texte = s.traceInputStream?.use { flux ->
                val tampon = ByteArray(512 * 1024)
                var lus = 0
                while (lus < tampon.size) {
                    val n = flux.read(tampon, lus, tampon.size - lus)
                    if (n <= 0) break
                    lus += n
                }
                String(tampon, 0, lus, Charsets.UTF_8)
            } ?: return null
            val debut = texte.indexOf("\"main\"")
            if (debut < 0) return null
            texte.substring(debut).lineSequence().takeWhile { it.isNotBlank() }.take(60)
                .joinToString("\n", postfix = "\n") { "    $it" }
        } catch (_: Throwable) {
            null
        }
    }
}
