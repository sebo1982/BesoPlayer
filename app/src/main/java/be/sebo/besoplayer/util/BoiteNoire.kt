package be.sebo.besoplayer.util

import android.app.ActivityManager
import android.content.Context
import android.net.TrafficStats
import android.os.Debug
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Boîte noire de la télé (28/11/2026).
 *
 * Le 28/11 de 09:10 à 10:03, la Bravia a saccadé sans arrêt ; Sébastien l'a redémarrée et tout est revenu. Le
 * redémarrage avait effacé le journal d'Android : impossible de savoir si la cause était la télé (14,5 jours sans
 * redémarrer), BesoPlayer (11 h sans être relancé) ou le serveur. Cette boîte noire note chaque minute, dans un
 * fichier qui reste après un redémarrage :
 *  - depuis quand tournent la télé et l'appli, l'état du lecteur et ce qu'il lit ;
 *  - le débit reçu, les images affichées et perdues, les rechargements et les erreurs de lecture ;
 *  - les ménages de mémoire (nombre et durée), le plus long gel de l'écran, la mémoire libre de la télé, le tas ;
 *  - les mises à jour de listes en cours.
 * Et, sur le moment : un gel de l'écran de plus de 3 s (avec la pile du fil principal), les mises à jour de listes
 * (reportées, interrompues, faites), les demandes de mémoire d'Android, les erreurs et relances du lecteur.
 * Android 9 ne transmet pas les blocages aux applis (à partir d'Android 11 seulement) : le guetteur les voit lui-même.
 *
 * Fichier : Android/data/be.sebo.besoplayer/files/boite-noire.txt, lisible par adb sur Android 9 ; au-delà de
 * 512 Ko il devient boite-noire-1.txt (l'ancien est effacé) : environ 2 jours en tout. Télé seulement.
 * Rien n'y est écrit de secret : ni adresse de flux, ni compte, seulement le titre de ce qui joue.
 * Tout se fait sur deux petits fils à basse priorité ; une erreur ici ne doit jamais gêner l'appli.
 */
object BoiteNoire {

    const val FICHIER = "boite-noire.txt"
    const val FICHIER_ANCIEN = "boite-noire-1.txt"
    const val TAILLE_MAX_OCTETS = 512L * 1024
    /** Gel de l'écran noté sur le moment au-delà de cette durée. */
    const val GEL_NOTE_MS = 3_000L
    private const val PAS_GUETTEUR_MS = 500L
    private const val MINUTE_MS = 60_000L

    private val demarree = AtomicBoolean(false)
    @Volatile private var dossier: File? = null
    @Volatile private var appli: Context? = null

    // Compteurs de la minute en cours
    private val recharges = AtomicInteger()
    private val erreurs = AtomicInteger()
    private val imagesAffichees = AtomicLong()
    private val imagesPerdues = AtomicLong()
    private val gelMaxMs = AtomicLong()
    private val majEnCours = AtomicInteger()
    // Avance du lecteur la plus basse et la plus haute de la minute (13/12/2026, util/ChargementTele) ; -1 : rien lu
    private val reserveMinMs = AtomicLong(Long.MAX_VALUE)
    private val reserveMaxMs = AtomicLong(-1L)

    /** État du lecteur, tenu par PlayerViewModel : « lit », « recharge », « pause » ou « arrêt ». */
    @Volatile var etatLecture: String = "arrêt"
    /** Titre de ce qui joue (sans adresse). */
    @Volatile var titre: String = ""

    // Relevés précédents (fil de la boîte noire seulement)
    private var dernierRecu = -1L
    private var dernierGcNombre = -1L
    private var dernierGcTempsMs = -1L
    private var derniereMinute = 0L
    // Relevés précédents des images (fil principal, appels toutes les 10 s)
    private var dernierRendu = -1L
    private var dernierPerdu = -1L

    private val ecrivain by lazy {
        Executors.newSingleThreadScheduledExecutor { tache ->
            Thread(tache, "BesoPlayer-boite-noire").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }
        }
    }

    fun demarrer(context: Context) {
        if (!demarree.compareAndSet(false, true)) return
        val app = context.applicationContext
        appli = app
        try {
            ecrivain.execute {
                dossier = try { app.getExternalFilesDir(null) } catch (_: Throwable) { null } ?: app.filesDir
                derniereMinute = SystemClock.elapsedRealtime()
                dernierRecu = recuParAppli()
                dernierGcNombre = statGc("art.gc.gc-count")
                dernierGcTempsMs = statGc("art.gc.gc-time")
                ecrire(BoiteNoireTexte.evenement(heure(),
                    "Démarrage de BesoPlayer · télé allumée depuis ${BoiteNoireTexte.duree(SystemClock.elapsedRealtime())}"))
            }
            ecrivain.scheduleAtFixedRate({ ecrireMinute() }, MINUTE_MS, MINUTE_MS, TimeUnit.MILLISECONDS)
            demarrerGuetteur()
        } catch (_: Throwable) {
            // Jamais de plantage à cause de la boîte noire
        }
    }

    /** Note un fait sur le moment (mise à jour de liste, erreur, demande de mémoire…). */
    fun evenement(texte: String) {
        if (!demarree.get()) return
        val quand = heure()
        try { ecrivain.execute { ecrire(BoiteNoireTexte.evenement(quand, texte)) } } catch (_: Throwable) {}
    }

    fun noterRecharge() { if (demarree.get()) recharges.incrementAndGet() }

    fun noterErreur(texte: String) {
        if (!demarree.get()) return
        erreurs.incrementAndGet()
        evenement(texte)
    }

    /** Mise à jour de listes qui commence (+1) ou se termine (-1). */
    fun majListes(ecart: Int) { if (demarree.get()) majEnCours.addAndGet(ecart) }

    /** Avance du lecteur en ms, notée par util/ChargementTele à chaque décision de chargement (fil de lecture). */
    fun noterReserve(ms: Long) {
        if (!demarree.get()) return
        reserveMinMs.accumulateAndGet(ms) { a, b -> minOf(a, b) }
        reserveMaxMs.accumulateAndGet(ms) { a, b -> maxOf(a, b) }
    }

    /** Compteurs du décodeur vidéo (fil principal, toutes les 10 s) ; 0 et 0 quand aucune vidéo ne joue. */
    @Synchronized
    fun noterImages(rendu: Long, perdu: Long) {
        if (!demarree.get()) return
        imagesAffichees.addAndGet(BoiteNoireTexte.ecart(rendu, dernierRendu))
        imagesPerdues.addAndGet(BoiteNoireTexte.ecart(perdu, dernierPerdu))
        dernierRendu = rendu
        dernierPerdu = perdu
    }

    private fun ecrireMinute() {
        try {
            val app = appli ?: return
            val maintenant = SystemClock.elapsedRealtime()
            val dureeMs = (maintenant - derniereMinute).coerceAtLeast(1L)
            derniereMinute = maintenant
            val recu = recuParAppli()
            val gcNombre = statGc("art.gc.gc-count")
            val gcTemps = statGc("art.gc.gc-time")
            val memoire = ActivityManager.MemoryInfo()
            (app.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)?.getMemoryInfo(memoire)
            val tas = Runtime.getRuntime()
            val reserveMax = reserveMaxMs.getAndSet(-1L)
            val reserveMin = reserveMinMs.getAndSet(Long.MAX_VALUE)
            val stockage = ReserveDisqueTele.bilan()
            val bilan = BilanMinute(
                heure = heure(),
                teleDepuisMs = maintenant,
                appliDepuisMs = maintenant - Process.getStartElapsedRealtime(),
                etat = etatLecture,
                titre = titre,
                recuOctets = if (recu < 0 || dernierRecu < 0) -1L else BoiteNoireTexte.ecart(recu, dernierRecu),
                dureeMs = dureeMs,
                recharges = recharges.getAndSet(0),
                imagesAffichees = imagesAffichees.getAndSet(0L),
                imagesPerdues = imagesPerdues.getAndSet(0L),
                erreurs = erreurs.getAndSet(0),
                gcNombre = BoiteNoireTexte.ecart(gcNombre, dernierGcNombre),
                gcTempsMs = BoiteNoireTexte.ecart(gcTemps, dernierGcTempsMs),
                gelMaxMs = gelMaxMs.getAndSet(0L),
                memoireLibreOctets = memoire.availMem,
                memoireBasse = memoire.lowMemory,
                tasUtiliseOctets = tas.totalMemory() - tas.freeMemory(),
                tasMaxOctets = tas.maxMemory(),
                majListes = majEnCours.get(),
                reserveMinMs = if (reserveMax < 0) -1L else reserveMin,
                reserveMaxMs = reserveMax,
                stockageOctets = stockage?.first ?: -1L,
                stockageSecondes = stockage?.second ?: -1L,
                stockageConnexions = stockage?.third ?: 0
            )
            dernierRecu = recu
            dernierGcNombre = gcNombre
            dernierGcTempsMs = gcTemps
            ecrire(BoiteNoireTexte.ligneMinute(bilan))
        } catch (_: Throwable) {}
    }

    /**
     * Guetteur du fil principal : lui envoie un petit message toutes les 0,5 s et mesure le temps qu'il met à le
     * traiter. Le plus long de la minute va dans la ligne ; au-delà de 3 s, un événement avec la pile du fil
     * principal, prise pendant le gel (elle dit ce qui l'occupait).
     */
    private fun demarrerGuetteur() {
        val principal = Handler(Looper.getMainLooper())
        Thread({
            while (true) {
                try {
                    val envoi = SystemClock.uptimeMillis()
                    val arrivee = AtomicLong(0L)
                    principal.post { arrivee.set(SystemClock.uptimeMillis()) }
                    Thread.sleep(PAS_GUETTEUR_MS)
                    var pile: String? = null
                    while (arrivee.get() == 0L) {
                        if (pile == null && SystemClock.uptimeMillis() - envoi >= GEL_NOTE_MS) {
                            pile = BoiteNoireTexte.pileCourte(Looper.getMainLooper().thread.stackTrace, 10)
                        }
                        Thread.sleep(100)
                    }
                    val gel = arrivee.get() - envoi
                    gelMaxMs.accumulateAndGet(gel) { a, b -> maxOf(a, b) }
                    if (gel >= GEL_NOTE_MS) {
                        evenement("Écran figé ${BoiteNoireTexte.secondes(gel)}" + (pile?.let { " · pile : $it" } ?: ""))
                    }
                } catch (_: InterruptedException) {
                    return@Thread
                } catch (_: Throwable) {
                    // On continue de guetter
                }
            }
        }, "BesoPlayer-guetteur").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }.start()
    }

    private fun ecrire(ligne: String) {
        try {
            val d = dossier ?: return
            val f = File(d, FICHIER)
            if (BoiteNoireTexte.doitTourner(f.length(), TAILLE_MAX_OCTETS)) {
                val ancien = File(d, FICHIER_ANCIEN)
                ancien.delete()
                f.renameTo(ancien)
            }
            f.appendText(ligne + "\n", Charsets.UTF_8)
        } catch (_: Throwable) {}
    }

    private fun recuParAppli(): Long = try { TrafficStats.getUidRxBytes(Process.myUid()) } catch (_: Throwable) { -1L }

    private fun statGc(nom: String): Long = try { Debug.getRuntimeStat(nom)?.toLongOrNull() ?: -1L } catch (_: Throwable) { -1L }

    private fun heure(): String = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.FRANCE).format(Date())
}

/** Une minute de la boîte noire (valeurs déjà ramenées à la minute). */
data class BilanMinute(
    val heure: String,
    val teleDepuisMs: Long,
    val appliDepuisMs: Long,
    val etat: String,
    val titre: String,
    /** -1 : inconnu (compteur indisponible). */
    val recuOctets: Long,
    val dureeMs: Long,
    val recharges: Int,
    val imagesAffichees: Long,
    val imagesPerdues: Long,
    val erreurs: Int,
    val gcNombre: Long,
    val gcTempsMs: Long,
    val gelMaxMs: Long,
    val memoireLibreOctets: Long,
    val memoireBasse: Boolean,
    val tasUtiliseOctets: Long,
    val tasMaxOctets: Long,
    val majListes: Int,
    /** Avance du lecteur la plus basse et la plus haute de la minute, en ms ; -1 : rien de lu (13/12/2026). */
    val reserveMinMs: Long = -1L,
    val reserveMaxMs: Long = -1L,
    /** Avance de la réserve sur le stockage en fin de minute (util/ReserveDisque) ; -1 : pas de réserve (13/12/2026). */
    val stockageOctets: Long = -1L,
    /** La même en secondes de vidéo ; -1 : durée pas encore connue. */
    val stockageSecondes: Long = -1L,
    /** Connexions au serveur ouvertes par la réserve pendant la minute. */
    val stockageConnexions: Int = 0
)

/** Mise en forme de la boîte noire, sans rien d'Android : testable seule (BoiteNoireTexteTest). */
object BoiteNoireTexte {

    /** Écart entre deux relevés d'un compteur cumulé : 0 au premier relevé ou si inconnu, la valeur neuve s'il est reparti de zéro. */
    fun ecart(nouveau: Long, ancien: Long): Long = when {
        nouveau < 0 || ancien < 0 -> 0L
        nouveau < ancien -> nouveau
        else -> nouveau - ancien
    }

    fun doitTourner(tailleOctets: Long, maxOctets: Long): Boolean = tailleOctets >= maxOctets

    /** « 14 j 11 h », « 2 h 13 min », « 4 min 05 s », « 45 s ». */
    fun duree(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        val j = s / 86_400
        val h = (s % 86_400) / 3_600
        val m = (s % 3_600) / 60
        val sec = s % 60
        return when {
            j > 0 -> "$j j $h h"
            h > 0 -> "$h h ${"%02d".format(m)} min"
            m > 0 -> "$m min ${"%02d".format(sec)} s"
            else -> "$sec s"
        }
    }

    /** « 3,7 s » */
    fun secondes(ms: Long): String = String.format(Locale.FRANCE, "%.1f s", ms / 1000.0)

    /** « 3,2 Mbit/s » */
    fun mbits(octets: Long, dureeMs: Long): String =
        String.format(Locale.FRANCE, "%.1f Mbit/s", octets * 8.0 / (dureeMs.coerceAtLeast(1L) / 1000.0) / 1_000_000.0)

    /** « 512 Mo » */
    fun mo(octets: Long): String = "${octets / (1024 * 1024)} Mo"

    fun titreCourt(titre: String, max: Int = 60): String {
        val t = titre.replace('\n', ' ').replace('\r', ' ').replace('|', '¦').trim()
        return if (t.length <= max) t else t.take(max - 1) + "…"
    }

    /** Pile du fil principal en une ligne, du plus récent au plus ancien : « Classe.methode:12 < Classe.autre:34 ». */
    fun pileCourte(pile: Array<StackTraceElement>, max: Int): String =
        pile.asSequence()
            .take(max)
            .joinToString(" < ") { "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" }

    fun evenement(heure: String, texte: String): String = "$heure ! ${texte.replace('\n', ' ')}"

    fun ligneMinute(b: BilanMinute): String {
        val parSeconde = b.imagesAffichees * 1000.0 / b.dureeMs.coerceAtLeast(1L)
        val recu = if (b.recuOctets < 0) "reçu ?" else "reçu ${mbits(b.recuOctets, b.dureeMs)}"
        val lecture = if (b.titre.isBlank() || b.etat == "arrêt") b.etat else "${b.etat} « ${titreCourt(b.titre)} »"
        val basse = if (b.memoireBasse) " · MÉMOIRE BASSE" else ""
        return buildString {
            append(b.heure)
            append(" | télé ").append(duree(b.teleDepuisMs)).append(" · appli ").append(duree(b.appliDepuisMs))
            append(" | ").append(lecture)
            append(" | ").append(recu)
            append(" | images ").append(b.imagesAffichees)
            append(String.format(Locale.FRANCE, " (%.1f/s)", parSeconde))
            append(", perdues ").append(b.imagesPerdues)
            append(" | recharges ").append(b.recharges).append(" · erreurs ").append(b.erreurs)
            append(" | ménages ").append(b.gcNombre).append(" (").append(secondes(b.gcTempsMs)).append(")")
            append(" | écran figé max ").append(secondes(b.gelMaxMs))
            append(" | mémoire libre ").append(mo(b.memoireLibreOctets)).append(basse)
            append(" · tas ").append(b.tasUtiliseOctets / (1024 * 1024)).append('/').append(mo(b.tasMaxOctets))
            append(" | listes ").append(b.majListes)
            // En dernier : les lectures existantes de la boîte noire s'arrêtent à « listes »
            if (b.reserveMaxMs >= 0) {
                append(" | réserve ").append(b.reserveMinMs.coerceAtLeast(0L) / 1000)
                append(" à ").append(b.reserveMaxMs / 1000).append(" s")
            }
            if (b.stockageOctets >= 0) {
                append(" | stockage ").append(b.stockageOctets / (1024 * 1024)).append(" Mo")
                if (b.stockageSecondes >= 0) append(" ≈ ").append(b.stockageSecondes).append(" s")
                append(" · connexions ").append(b.stockageConnexions)
            }
        }
    }
}
