package be.sebo.besoplayer.util

import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.io.RandomAccessFile
import java.util.ArrayDeque
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/*
 * Réserve de lecture sur le stockage de la télé (13/12/2026, lot reserve-disque).
 *
 * Le 13/12 à 22:03 sur la Bravia (Vigil S02E04), la réserve en mémoire de 2 min (util/ReserveLecture) s'est vidée en
 * 15 min : de 21:48 à 22:03 la télé téléchargeait sans arrêt, mais le serveur ne donnait plus que 8,6 à 9 Mbit/s
 * pour un passage qui en demandait ~10 (estimé), avec des pertes en route. À 21:32, le même serveur donnait 15 Mbit/s.
 * La mémoire de la télé ne permet pas plus de 128 Mo : on garde donc de l'avance sur le stockage (jusqu'à 768 Mo,
 * ~10 min à 10 Mbit/s), remplie quand le serveur va plus vite que la vidéo, consommée quand il va moins vite.
 *
 * Règles :
 *  - UNE SEULE connexion au serveur à la fois, comme avant : le téléchargeur est le seul à parler au serveur ; le
 *    lecteur (Media3) ne lit que la réserve. À chaque saut hors de la réserve, l'ancienne connexion est fermée avant
 *    la nouvelle (comme le fait Media3 lui-même, ProgressiveMediaPeriod 1.9.4).
 *  - Le stockage ne sert qu'au surplus : tant que le lecteur suit, les données passent par un petit tuyau en mémoire
 *    (4 Mo) ; elles ne vont sur le stockage que quand la réserve en mémoire du lecteur est pleine.
 *  - Réserve pleine pendant 20 s : la connexion est fermée, puis rouverte à la bonne position quand 64 Mo se sont
 *    libérés (un serveur garde mal une connexion muette).
 *  - Coupure en cours de route : nouvel essai à la bonne position (1 s, 2 s, 4 s) ; ensuite, l'erreur n'arrive au
 *    lecteur qu'après la dernière donnée reçue.
 *  - Saut en avant de 1 Mo au plus ou dans ce qui est déjà reçu : pas de nouvelle connexion.
 *  - Stockage en panne : la réserve continue en tuyau seul (comme avant, mais sans élan).
 *  - Plus aucun lecteur depuis 90 s (lecture arrêtée) : le téléchargement s'arrête et le fichier est effacé.
 * Rien d'Android ici : testable seul (ReserveDisqueTest). Branchement Media3 et télé : util/ReserveDisqueTele.
 */

/** Une connexion au serveur du fichier (Media3 derrière, voir util/ReserveDisqueTele). */
interface ConnexionAmont {
    /** Ouvre à [position] ; rend le nombre d'octets jusqu'à la fin du fichier, ou -1 s'il est inconnu. */
    @Throws(IOException::class)
    fun ouvrir(position: Long): Long

    /** Lit au plus [longueur] octets ; -1 à la fin du fichier. */
    @Throws(IOException::class)
    fun lire(tampon: ByteArray, decalage: Int, longueur: Int): Int

    fun fermer()
}

/** Réglages de la réserve (valeurs de la télé par défaut ; les tests les raccourcissent). */
data class ReglagesReserveDisque(
    /** Taille d'un morceau lu au serveur. */
    val morceau: Int = 64 * 1024,
    /** Tuyau en mémoire entre le téléchargeur et le lecteur. */
    val tuyauMax: Long = 4L * 1024 * 1024,
    /** Saut en avant au-delà de ce qui est reçu, attendu plutôt que rouvert. */
    val toleranceSaut: Long = 1L * 1024 * 1024,
    /** Réserve pleine depuis ce temps : connexion fermée. */
    val suspensionApresMs: Long = 20_000,
    /** Place libérée avant de rouvrir une connexion fermée (au plus le quart de la capacité). */
    val reprisePlace: Long = 64L * 1024 * 1024,
    /** Plus aucun lecteur depuis ce temps : téléchargement arrêté. */
    val veilleurMs: Long = 90_000,
    /** Essais après une coupure en cours de route. */
    val essaisReprise: Int = 3,
    /** Attente avant le 1er essai (puis double à chaque fois). */
    val attenteRepriseMs: Long = 1_000,
    /** Attente de la fin de l'ancienne connexion avant d'en ouvrir une autre. */
    val attenteFinMs: Long = 3_000
)

object ReserveDisqueRegles {
    const val MO = 1024L * 1024
    const val CAPACITE_MAX = 768L * MO
    const val CAPACITE_MIN = 64L * MO
    /** Place laissée libre sur la télé en plus de la réserve. */
    const val GARDE_LIBRE = 512L * MO

    /** Capacité de la réserve pour une place libre donnée : la moitié de ce qui dépasse la garde, 0 si trop peu. */
    fun capacite(libre: Long): Long {
        val brute = minOf(CAPACITE_MAX, (libre - GARDE_LIBRE) / 2)
        val arrondie = brute / MO * MO
        return if (arrondie < CAPACITE_MIN) 0L else arrondie
    }

    /** Durée de la vidéo en cours (ms), notée par util/ChargementTele ; -1 : inconnue. */
    @Volatile
    var dureeCouranteMs: Long = -1L

    /** Secondes de vidéo dans [octets], d'après la taille et la durée du fichier ; -1 si on ne sait pas. */
    fun secondes(octets: Long, longueurTotale: Long, dureeMs: Long): Long =
        if (octets < 0 || longueurTotale <= 0 || dureeMs <= 0) -1L else octets * dureeMs / longueurTotale / 1000
}

class ReserveDisque(
    private val nouvelleConnexion: () -> ConnexionAmont,
    private val fichier: File,
    /** Octets sur le stockage ; 0 = tuyau seul. */
    val capacite: Long,
    private val reglages: ReglagesReserveDisque = ReglagesReserveDisque(),
    private val horloge: () -> Long = { System.nanoTime() / 1_000_000 },
    private val journal: (String) -> Unit = {}
) {
    private val verrou = ReentrantLock()
    private val change = verrou.newCondition()
    /** Une ouverture (et donc un redémarrage) à la fois. */
    private val ouvertures = ReentrantLock()

    /** Un bloc du tuyau : [taille] octets utiles au début de [octets] (le dernier se remplit encore). */
    private class Bloc(val octets: ByteArray) {
        var taille = 0
    }

    // ---- Protégé par [verrou] ----
    @Volatile private var generation = 0
    @Volatile private var liberee = false
    private var telechargeur: Telechargeur? = null
    /** Prochain octet que le lecteur lira. */
    private var lecture = 0L
    /** Fin de ce qui est reçu (exclue). */
    private var ecrit = 0L
    /** Données sur le stockage : [debutDisque, finDisque) ; le tuyau suit, de max(lecture, finDisque) à [ecrit]. */
    private var debutDisque = 0L
    private var finDisque = 0L
    private val tuyau = ArrayDeque<Bloc>()
    /** Dernier bloc du tuyau, que le téléchargeur remplit encore : jamais déversé ni rendu tant qu'il l'est. */
    private var enRemplissage: Bloc? = null
    private var octetsTuyau = 0L
    /** Octets déjà lus dans le premier bloc du tuyau. */
    private var decalageTete = 0
    private var longueurTotale = -1L
    private var fin = false
    private var erreur: IOException? = null
    /** La 1re connexion de cette génération a répondu. */
    private var ouverte = false
    private var erreurOuverture: IOException? = null
    private var disqueHS = capacite <= 0
    /** Une lecture du stockage a échoué : la prochaine ouverture repart du serveur. */
    private var erreurDisque = false
    private var lecteursOuverts = 0
    private var derniereActivite = horloge()
    private var ecriture: RandomAccessFile? = null

    // ---- Compteurs (boîte noire, tests) ----
    private val connexions = AtomicInteger()
    private val connexionsBilan = AtomicInteger()
    private val octetsSurDisque = AtomicLong()

    // Blocs réutilisés : pas de déchets pour le ramasse-miettes de la télé
    private val blocsLibres = ConcurrentLinkedQueue<ByteArray>()
    private val nombreBlocsLibres = AtomicInteger()

    val connexionsOuvertes: Int get() = connexions.get()
    val octetsEcritsSurStockage: Long get() = octetsSurDisque.get()

    /** Avance de la réserve sur le lecteur, en octets (tuyau et stockage). */
    fun avanceOctets(): Long = verrou.withLock { (ecrit - lecture).coerceAtLeast(0L) }

    fun longueur(): Long = verrou.withLock { longueurTotale }

    /** Connexions ouvertes depuis le dernier appel (une ligne par minute dans la boîte noire). */
    fun connexionsDepuisDernierBilan(): Int = connexionsBilan.getAndSet(0)

    fun lecteur(): Lecture = Lecture()

    /** Arrête tout sans attendre (fil principal) : connexion fermée en arrière-plan, fichier effacé. */
    fun liberer() {
        val ancien: Telechargeur?
        verrou.withLock {
            if (liberee) return
            liberee = true
            generation++
            ancien = telechargeur
            telechargeur = null
            viderTuyau()
            fermerEcriture()
            change.signalAll()
        }
        val fil = Thread({
            ancien?.arreter()
            verrou.withLock { fermerEcriture() }
        }, "BesoPlayer:reserve-fin")
        fil.isDaemon = true
        fil.start()
    }

    // ---- Lecteur (un par chargement de Media3) ----

    inner class Lecture {
        private var gen = -1
        /** Octets encore permis par cette ouverture ; -1 : jusqu'à la fin. */
        private var restant = -1L
        private var lectureDisque: RandomAccessFile? = null
        private var compte = false

        /** Ouvre à [position] ; [longueur] -1 = jusqu'à la fin. Rend les octets lisibles, ou -1 si inconnu. */
        @Throws(IOException::class)
        fun ouvrir(position: Long, longueur: Long): Long {
            try {
                ouvertures.lockInterruptibly()
            } catch (e: InterruptedException) {
                throw InterruptedIOException()
            }
            try {
                var ancien: Telechargeur? = null
                var repartir = false
                verrou.withLock {
                    // Compté dès l'ouverture (même longue) : le veilleur sait qu'une lecture est là ; fermer() décompte
                    if (!compte) { lecteursOuverts++; compte = true }
                    derniereActivite = horloge()
                    if (liberee) throw IOException("réserve libérée")
                    if (!peutReutiliser(position)) {
                        repartir = true
                        generation++
                        ancien = telechargeur
                        telechargeur = null
                        change.signalAll()
                    }
                }
                if (repartir) {
                    // L'ancienne connexion se ferme AVANT la nouvelle : une seule à la fois chez le fournisseur
                    ancien?.arreter()
                    verrou.withLock {
                        if (liberee) throw IOException("réserve libérée")
                        repartirDe(position)
                        val t = Telechargeur(generation, position)
                        telechargeur = t
                        t.start()
                    }
                }
                verrou.withLock {
                    val g = generation
                    while (!ouverte && erreurOuverture == null && !liberee && g == generation) attendre()
                    if (liberee || g != generation) throw IOException("lecture remplacée")
                    erreurOuverture?.let { throw it }
                    sauterJusqua(position, g)
                    gen = g
                    restant = longueur
                    derniereActivite = horloge()
                    val jusquALaFin = if (longueurTotale >= 0) (longueurTotale - position).coerceAtLeast(0L) else -1L
                    return when {
                        longueur >= 0 && jusquALaFin >= 0 -> minOf(longueur, jusquALaFin)
                        longueur >= 0 -> longueur
                        else -> jusquALaFin
                    }
                }
            } finally {
                ouvertures.unlock()
            }
        }

        /** Lit au plus [longueur] octets ; -1 à la fin. Attend les données si le serveur n'a pas encore suivi. */
        @Throws(IOException::class)
        fun lire(tampon: ByteArray, decalage: Int, longueur: Int): Int {
            if (longueur == 0) return 0
            if (restant == 0L) return -1
            val voulu = if (restant > 0) minOf(longueur.toLong(), restant).toInt() else longueur
            var posDisque = 0L
            var nDisque = 0
            verrou.withLock {
                while (true) {
                    if (liberee || gen != generation) throw IOException("lecture remplacée")
                    derniereActivite = horloge()
                    if (lecture < finDisque) {
                        val dansFichier = lecture % capacite
                        nDisque = minOf(voulu.toLong(), finDisque - lecture, capacite - dansFichier).toInt()
                        posDisque = lecture
                        break
                    }
                    if (octetsTuyau > 0) {
                        val tete = tuyau.peekFirst()!!
                        val pas = minOf(voulu, tete.taille - decalageTete)
                        System.arraycopy(tete.octets, decalageTete, tampon, decalage, pas)
                        consommerTete(pas)
                        if (restant > 0) restant -= pas
                        return pas
                    }
                    if (fin) return -1
                    erreur?.let { throw it }
                    attendre()
                }
            }
            // Hors du verrou : cette zone du stockage ne peut pas être réécrite tant que « lecture » n'a pas avancé
            try {
                val f = lectureDisque ?: RandomAccessFile(fichier, "r").also { lectureDisque = it }
                f.seek(posDisque % capacite)
                f.readFully(tampon, decalage, nDisque)
            } catch (e: IOException) {
                verrou.withLock { erreurDisque = true; disqueHS = true }
                journal("Réserve sur le stockage : lecture impossible (${e.message}), on repart du serveur")
                throw e
            }
            verrou.withLock {
                if (liberee || gen != generation || lecture != posDisque) throw IOException("lecture remplacée")
                lecture += nDisque
                change.signalAll()
            }
            if (restant > 0) restant -= nDisque
            return nDisque
        }

        fun fermer() {
            try { lectureDisque?.close() } catch (_: IOException) {}
            lectureDisque = null
            if (compte) {
                verrou.withLock {
                    lecteursOuverts = (lecteursOuverts - 1).coerceAtLeast(0)
                    derniereActivite = horloge()
                    change.signalAll()
                }
                compte = false
            }
            gen = -1
        }
    }

    // ---- Téléchargeur (un seul à la fois) ----

    private inner class Telechargeur(val gen: Int, depart: Long) : Thread("BesoPlayer:reserve") {
        @Volatile private var connexion: ConnexionAmont? = null
        private var position = depart

        init { isDaemon = true }

        private fun actif(): Boolean = !liberee && gen == generation

        /** Demande l'arrêt et attend la fermeture de la connexion (fil du lecteur ou fil de fin, jamais le principal). */
        fun arreter() {
            verrou.withLock { change.signalAll() }
            try {
                join(reglages.attenteFinMs)
                if (isAlive) {
                    // Serveur muet : on ferme la connexion depuis ici pour débloquer la lecture
                    try { connexion?.fermer() } catch (_: Exception) {}
                    join(1_000)
                }
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }

        private fun fermerConnexion() {
            val c = connexion ?: return
            connexion = null
            try { c.fermer() } catch (_: Exception) {}
        }

        override fun run() {
            var premiere = true
            var suspendue = false
            var essais = 0
            try {
                while (true) {
                    // 1. Connexion fermée (réserve pleine) : attendre la place
                    if (connexion == null && !premiere) {
                        verrou.withLock {
                            while (actif() && !placePourRouvrir()) {
                                if (veilleurEchu()) { arreterParVeilleur(); return }
                                change.await(250, TimeUnit.MILLISECONDS)
                            }
                            if (!actif()) return
                        }
                    }
                    // 2. Ouvrir à la position voulue
                    if (connexion == null) {
                        val c = nouvelleConnexion()
                        val reste = try {
                            c.ouvrir(position)
                        } catch (e: IOException) {
                            try { c.fermer() } catch (_: Exception) {}
                            if (premiere) {
                                verrou.withLock { if (gen == generation) { erreurOuverture = e; change.signalAll() } }
                                return
                            }
                            essais++
                            if (!attendreAvantReprise(essais, e)) return
                            continue
                        }
                        val garder = verrou.withLock {
                            if (!actif()) false else {
                                connexions.incrementAndGet()
                                connexionsBilan.incrementAndGet()
                                if (premiere) {
                                    longueurTotale = if (reste >= 0) position + reste else -1L
                                    ouverte = true
                                    change.signalAll()
                                }
                                true
                            }
                        }
                        if (!garder) { try { c.fermer() } catch (_: Exception) {}; return }
                        connexion = c
                        if (!premiere) {
                            journal(
                                if (suspendue) "Réserve sur le stockage : connexion rouverte à ${position / ReserveDisqueRegles.MO} Mo"
                                else "Réserve sur le stockage : connexion reprise à ${position / ReserveDisqueRegles.MO} Mo après une coupure"
                            )
                        }
                        premiere = false
                        suspendue = false
                    }
                    // 3. Lire dans le bloc en cours de remplissage (ou un neuf, ajouté vide au bout du tuyau).
                    //    Le serveur rend ~8 Ko par lecture (Okio) : un bloc de 64 Ko se remplit jusqu'au bout, sans
                    //    blocs à moitié vides ni déchets (vu sur la télé le 13/12 à 22:42 : tas à 270 Mo).
                    val c = connexion ?: continue
                    var choisi: Bloc? = null
                    verrou.withLock {
                        if (!actif()) return
                        choisi = enRemplissage ?: Bloc(prendreBloc()).also { neuf ->
                            enRemplissage = neuf
                            tuyau.addLast(neuf)
                        }
                    }
                    val bloc = choisi ?: return
                    val debut = verrou.withLock { bloc.taille }
                    // Hors du verrou : on écrit après « taille », zone que le lecteur ne lit pas encore
                    val n = try {
                        c.lire(bloc.octets, debut, bloc.octets.size - debut)
                    } catch (e: IOException) {
                        fermerConnexion()
                        if (!verrou.withLock { actif() }) return
                        essais++
                        if (!attendreAvantReprise(essais, e)) return
                        continue
                    }
                    if (n < 0) {
                        fermerConnexion()
                        verrou.withLock { if (actif()) { fin = true; change.signalAll() } }
                        return
                    }
                    if (n == 0) continue
                    essais = 0
                    // 4. Publier les octets reçus, puis attendre de la place si la réserve est pleine
                    var pleineDepuis = -1L
                    verrou.withLock {
                        if (!actif() || enRemplissage !== bloc) return
                        bloc.taille += n
                        octetsTuyau += n
                        ecrit += n
                        if (bloc.taille >= bloc.octets.size) enRemplissage = null
                        nettoyerTete()
                        deverser()
                        position = ecrit
                        change.signalAll()
                        if (longueurTotale in 0..ecrit) {
                            // Tout le fichier est reçu
                            fin = true
                            change.signalAll()
                        }
                        while (actif() && !fin && !placePourUnMorceau()) {
                            if (veilleurEchu()) { arreterParVeilleur(); return }
                            if (pleineDepuis < 0) pleineDepuis = horloge()
                            if (horloge() - pleineDepuis >= reglages.suspensionApresMs) { suspendue = true; break }
                            change.await(250, TimeUnit.MILLISECONDS)
                        }
                        if (actif() && veilleurEchu()) { arreterParVeilleur(); return }
                        if (!actif()) return
                    }
                    if (verrou.withLock { fin }) { fermerConnexion(); return }
                    if (suspendue) {
                        journal("Réserve sur le stockage : pleine (${avanceOctets() / ReserveDisqueRegles.MO} Mo d'avance), connexion fermée en attendant")
                        fermerConnexion()
                    }
                }
            } catch (_: InterruptedException) {
                // arrêt
            } finally {
                fermerConnexion()
                verrou.withLock {
                    if (telechargeur === this) telechargeur = null
                    if (liberee) fermerEcriture()
                    change.signalAll()
                }
            }
        }

        /** Après une coupure : attend 1 s, 2 s, 4 s… ; au-delà des essais, l'erreur reste pour le lecteur. */
        private fun attendreAvantReprise(essais: Int, e: IOException): Boolean {
            val mo = position / ReserveDisqueRegles.MO
            if (essais > reglages.essaisReprise) {
                // Journal d'abord : la boîte noire note l'abandon avant que le lecteur reçoive l'erreur
                journal("Réserve sur le stockage : coupure à $mo Mo (${e.message}), abandon après ${essais - 1} essais")
                verrou.withLock { if (actif()) { erreur = e; change.signalAll() } }
                return false
            }
            val delai = reglages.attenteRepriseMs shl (essais - 1)
            journal("Réserve sur le stockage : coupure à $mo Mo (${e.message}), nouvel essai dans ${delai / 1000.0} s")
            return verrou.withLock {
                val finAttente = horloge() + delai
                while (actif() && horloge() < finAttente) change.await(minOf(250L, delai), TimeUnit.MILLISECONDS)
                actif()
            }
        }

        /** Sous le verrou. */
        private fun veilleurEchu(): Boolean =
            lecteursOuverts == 0 && horloge() - derniereActivite > reglages.veilleurMs

        /** Sous le verrou : plus de lecteur, la lecture est arrêtée ; tout est remis à zéro et le fichier effacé. */
        private fun arreterParVeilleur() {
            if (telechargeur === this) telechargeur = null
            generation++
            viderTuyau()
            ouverte = false
            lecture = ecrit
            debutDisque = ecrit
            finDisque = ecrit
            fermerEcriture()
            change.signalAll()
            journal("Réserve sur le stockage : plus de lecture depuis ${reglages.veilleurMs / 1000} s, téléchargement arrêté")
        }
    }

    // ---- Sous le verrou ----

    private fun attendre() {
        try {
            change.await(250, TimeUnit.MILLISECONDS)
        } catch (e: InterruptedException) {
            throw InterruptedIOException()
        }
    }

    private fun peutReutiliser(position: Long): Boolean {
        if (!ouverte || erreurOuverture != null || erreurDisque) return false
        if (position < lecture) return false
        if (position <= ecrit) return true
        return telechargeur != null && !fin && erreur == null && position - ecrit <= reglages.toleranceSaut
    }

    private fun repartirDe(position: Long) {
        viderTuyau()
        lecture = position
        ecrit = position
        debutDisque = position
        finDisque = position
        longueurTotale = -1L
        fin = false
        erreur = null
        ouverte = false
        erreurOuverture = null
        erreurDisque = false
        // Un lecteur est en train d'ouvrir : le veilleur ne doit pas croire la lecture arrêtée (vu par les tests)
        derniereActivite = horloge()
    }

    private fun sauterJusqua(position: Long, g: Int) {
        while (lecture < position) {
            if (liberee || g != generation) throw IOException("lecture remplacée")
            if (lecture < finDisque) {
                lecture = minOf(position, finDisque)
                change.signalAll()
                continue
            }
            if (octetsTuyau > 0) {
                val tete = tuyau.peekFirst()!!
                val pas = minOf((tete.taille - decalageTete).toLong(), position - lecture).toInt()
                consommerTete(pas)
                continue
            }
            if (fin) return
            erreur?.let { throw it }
            attendre()
        }
    }

    private fun consommerTete(pas: Int) {
        decalageTete += pas
        octetsTuyau -= pas
        lecture += pas
        nettoyerTete()
        change.signalAll()
    }

    /** Retire de la tête les blocs entièrement lus, sauf celui que le téléchargeur remplit encore. */
    private fun nettoyerTete() {
        while (true) {
            val tete = tuyau.peekFirst() ?: return
            if (tete === enRemplissage || decalageTete < tete.taille) return
            tuyau.pollFirst()
            decalageTete = 0
            rendreBloc(tete.octets)
        }
    }

    /** Tuyau trop plein (le lecteur ne lit plus) : les plus anciens blocs vont sur le stockage, dans l'ordre. */
    private fun deverser() {
        while (octetsTuyau > reglages.tuyauMax && !disqueHS) {
            val tete = tuyau.peekFirst() ?: return
            if (tete === enRemplissage) return
            val longueur = tete.taille - decalageTete
            if (lecture >= finDisque) {
                // Plus rien d'utile sur le stockage : il repart de la position du lecteur
                debutDisque = lecture
                finDisque = lecture
            }
            if (finDisque + longueur - lecture > capacite) return
            try {
                ecrireDisque(finDisque, tete.octets, decalageTete, longueur)
            } catch (e: IOException) {
                disqueHS = true
                journal("Réserve sur le stockage : écriture impossible (${e.message}), on continue sans le stockage")
                return
            }
            finDisque += longueur
            octetsSurDisque.addAndGet(longueur.toLong())
            tuyau.pollFirst()
            decalageTete = 0
            octetsTuyau -= longueur
            rendreBloc(tete.octets)
        }
    }

    private fun ecrireDisque(position: Long, octets: ByteArray, decalage: Int, longueur: Int) {
        val f = ecriture ?: RandomAccessFile(fichier, "rw").also { ecriture = it }
        var p = position
        var d = decalage
        var reste = longueur
        while (reste > 0) {
            val dansFichier = p % capacite
            val bloc = minOf(reste.toLong(), capacite - dansFichier).toInt()
            f.seek(dansFichier)
            f.write(octets, d, bloc)
            p += bloc
            d += bloc
            reste -= bloc
        }
    }

    /** Place pour un morceau de plus : dans le tuyau, ou sur le stockage après déversement. */
    private fun placePourUnMorceau(): Boolean {
        val avance = ecrit - lecture
        return if (disqueHS) octetsTuyau + reglages.morceau <= reglages.tuyauMax
        else avance + reglages.morceau <= capacite + reglages.tuyauMax
    }

    private fun placePourRouvrir(): Boolean {
        val avance = ecrit - lecture
        return if (disqueHS) octetsTuyau <= reglages.tuyauMax / 2
        else avance <= capacite + reglages.tuyauMax - minOf(reglages.reprisePlace, capacite / 4)
    }

    private fun viderTuyau() {
        while (true) {
            val b = tuyau.pollFirst() ?: break
            // Le bloc en remplissage n'est pas réutilisé : un ancien téléchargeur pourrait encore y écrire
            if (b !== enRemplissage) rendreBloc(b.octets)
        }
        enRemplissage = null
        octetsTuyau = 0
        decalageTete = 0
    }

    private fun fermerEcriture() {
        try { ecriture?.close() } catch (_: IOException) {}
        ecriture = null
        try { fichier.delete() } catch (_: Exception) {}
    }

    private fun prendreBloc(): ByteArray {
        val b = blocsLibres.poll() ?: return ByteArray(reglages.morceau)
        nombreBlocsLibres.decrementAndGet()
        return b
    }

    private fun rendreBloc(b: ByteArray) {
        if (b.size != reglages.morceau) return
        if (nombreBlocsLibres.incrementAndGet() > 96) { nombreBlocsLibres.decrementAndGet(); return }
        blocsLibres.offer(b)
    }
}
