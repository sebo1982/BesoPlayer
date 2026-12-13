package be.sebo.besoplayer.util

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/** Réserve de lecture sur le stockage (13/12/2026, lot reserve-disque) : un faux serveur qui compte ses connexions. */
class ReserveDisqueTest {

    @get:Rule
    val dossier = TemporaryFolder()

    private val ko = 1024L
    private val reserves = mutableListOf<ReserveDisque>()
    private val journal = CopyOnWriteArrayList<String>()

    private val reglagesEssai = ReglagesReserveDisque(
        morceau = 16 * 1024,
        tuyauMax = 64 * ko,
        toleranceSaut = 128 * ko,
        // Long par défaut : seul le test de la réserve pleine le raccourcit (pas d'ouverture de plus selon la vitesse)
        suspensionApresMs = 60_000,
        reprisePlace = 64 * ko,
        veilleurMs = 300,
        essaisReprise = 2,
        attenteRepriseMs = 20,
        attenteFinMs = 500
    )

    /** Serveur de fichier : octet de la position p = fonction de p ; compte les connexions ouvertes en même temps. */
    private class FauxServeur(val taille: Long, val parLecture: Int = 8 * 1024) {
        val enCours = AtomicInteger()
        val maxEnCours = AtomicInteger()
        val ouvertures = CopyOnWriteArrayList<Long>()
        @Volatile var refus: IOException? = null
        /** Coupe la connexion quand elle atteint cette position (une fois) ; -1 : jamais. */
        @Volatile var couperA = -1L
        /** Après la coupure, le serveur refuse toute nouvelle connexion. */
        @Volatile var refuserApresCoupure = false
        @Volatile var bloque = false

        fun octet(p: Long): Byte = ((p * 31 + p / 251) and 0xFF).toByte()

        fun connexion(): ConnexionAmont = object : ConnexionAmont {
            private var pos = 0L
            private val ouverte = AtomicBoolean(false)

            override fun ouvrir(position: Long): Long {
                ouverte.set(true)
                val n = enCours.incrementAndGet()
                maxEnCours.accumulateAndGet(n) { a, b -> maxOf(a, b) }
                ouvertures.add(position)
                refus?.let { throw it }
                pos = position
                return taille - position
            }

            override fun lire(tampon: ByteArray, decalage: Int, longueur: Int): Int {
                while (bloque) Thread.sleep(5)
                val c = couperA
                if (c in 0..pos) {
                    couperA = -1
                    if (refuserApresCoupure) refus = IOException("serveur parti")
                    throw IOException("connexion coupée")
                }
                if (pos >= taille) return -1
                var n = minOf(longueur.toLong(), parLecture.toLong(), taille - pos).toInt()
                if (c >= 0) n = minOf(n.toLong(), c - pos).toInt()
                for (i in 0 until n) tampon[decalage + i] = octet(pos + i)
                pos += n
                return n
            }

            override fun fermer() {
                if (ouverte.getAndSet(false)) enCours.decrementAndGet()
            }
        }
    }

    private fun reserve(
        serveur: FauxServeur,
        capacite: Long = 256 * ko,
        reglages: ReglagesReserveDisque = reglagesEssai,
        fichier: File = File(dossier.root, "reserve.bin")
    ): ReserveDisque =
        ReserveDisque({ serveur.connexion() }, fichier, capacite, reglages, journal = { journal.add(it) })
            .also { reserves.add(it) }

    @After
    fun liberer() {
        reserves.forEach { it.liberer() }
    }

    private fun attendreQue(ms: Long = 3_000, condition: () -> Boolean): Boolean {
        val fin = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < fin) {
            if (condition()) return true
            Thread.sleep(5)
        }
        return condition()
    }

    private fun lire(l: ReserveDisque.Lecture, max: Long = Long.MAX_VALUE, pauseMs: Long = 0): ByteArray {
        val sortie = ByteArrayOutputStream()
        val t = ByteArray(10_000)
        while (sortie.size() < max) {
            val n = l.lire(t, 0, minOf(t.size.toLong(), max - sortie.size()).toInt())
            if (n < 0) break
            sortie.write(t, 0, n)
            if (pauseMs > 0) Thread.sleep(pauseMs)
        }
        return sortie.toByteArray()
    }

    private fun verifier(serveur: FauxServeur, depart: Long, octets: ByteArray) {
        for (i in octets.indices) {
            if (octets[i] != serveur.octet(depart + i)) fail("octet faux à la position ${depart + i}")
        }
    }

    @Test(timeout = 20_000)
    fun litToutDansLOrdreEnPassantParLeStockage() {
        val serveur = FauxServeur(taille = 3 * 1024 * ko)
        val r = reserve(serveur)
        val l = r.lecteur()
        assertEquals(serveur.taille, l.ouvrir(0, -1))
        // Lecteur plus lent que le serveur : le surplus passe par le stockage, qui fait plusieurs tours
        val octets = lire(l, pauseMs = 2)
        assertEquals(serveur.taille, octets.size.toLong())
        verifier(serveur, 0, octets)
        assertTrue("stockage utilisé : ${r.octetsEcritsSurStockage}", r.octetsEcritsSurStockage > r.capacite)
        assertEquals(1, serveur.maxEnCours.get())
        l.fermer()
    }

    @Test(timeout = 20_000)
    fun reservePleineNeDepassePasLaCapaciteEtFermeLaConnexionPuisLaRouvre() {
        val serveur = FauxServeur(taille = 2 * 1024 * ko)
        val r = reserve(serveur, reglages = reglagesEssai.copy(suspensionApresMs = 200))
        val l = r.lecteur()
        l.ouvrir(0, -1)
        // Le lecteur ne lit plus (sa réserve en mémoire est pleine) : la réserve se remplit, puis la connexion se ferme
        assertTrue(attendreQue { serveur.enCours.get() == 0 })
        val avance = r.avanceOctets()
        assertTrue("avance $avance", avance <= r.capacite + reglagesEssai.tuyauMax + reglagesEssai.morceau)
        assertTrue("avance $avance", avance >= r.capacite)
        assertTrue(journal.any { it.contains("connexion fermée") })
        // Le lecteur reprend : connexion rouverte là où la réserve s'arrêtait, rien de perdu
        val octets = lire(l)
        verifier(serveur, 0, octets)
        assertEquals(serveur.taille, octets.size.toLong())
        assertEquals(avance, serveur.ouvertures[1])
        assertEquals(1, serveur.maxEnCours.get())
        assertTrue(journal.any { it.contains("connexion rouverte") })
        l.fermer()
    }

    @Test(timeout = 20_000)
    fun sautProcheDansLaReserveSansNouvelleConnexion() {
        val serveur = FauxServeur(taille = 2 * 1024 * ko)
        val r = reserve(serveur, reglages = reglagesEssai.copy(suspensionApresMs = 60_000))
        val l = r.lecteur()
        l.ouvrir(0, -1)
        verifier(serveur, 0, lire(l, max = 10 * ko))
        assertTrue(attendreQue { r.avanceOctets() >= 200 * ko })
        l.fermer()
        // Le lecteur rouvre plus loin (saut, index du fichier) : on prend dans la réserve
        val l2 = r.lecteur()
        assertEquals(serveur.taille - 150 * ko, l2.ouvrir(150 * ko, -1))
        verifier(serveur, 150 * ko, lire(l2, max = 20 * ko))
        assertEquals(listOf(0L), serveur.ouvertures.toList())
        l2.fermer()
    }

    @Test(timeout = 20_000)
    fun sautLointainOuEnArriereUneSeuleConnexionALaFois() {
        val serveur = FauxServeur(taille = 4 * 1024 * ko)
        val r = reserve(serveur)
        val l = r.lecteur()
        l.ouvrir(0, -1)
        verifier(serveur, 0, lire(l, max = 10 * ko))
        l.fermer()
        val loin = 3 * 1024 * ko
        val l2 = r.lecteur()
        assertEquals(serveur.taille - loin, l2.ouvrir(loin, -1))
        verifier(serveur, loin, lire(l2, max = 50 * ko))
        l2.fermer()
        val l3 = r.lecteur()
        l3.ouvrir(50 * ko, -1)
        verifier(serveur, 50 * ko, lire(l3, max = 50 * ko))
        l3.fermer()
        assertEquals(listOf(0L, loin, 50 * ko), serveur.ouvertures.toList())
        assertEquals(1, serveur.maxEnCours.get())
    }

    @Test(timeout = 20_000)
    fun coupureEnCoursDeRouteRepriseALaBonnePositionSansPerte() {
        val serveur = FauxServeur(taille = 2 * 1024 * ko)
        serveur.couperA = 500 * ko
        val r = reserve(serveur)
        val l = r.lecteur()
        l.ouvrir(0, -1)
        val octets = lire(l)
        assertEquals(serveur.taille, octets.size.toLong())
        verifier(serveur, 0, octets)
        assertEquals(500 * ko, serveur.ouvertures[1])
        assertEquals(1, serveur.maxEnCours.get())
        assertTrue(journal.any { it.contains("reprise à 0 Mo après une coupure") })
        l.fermer()
    }

    @Test(timeout = 20_000)
    fun refusALOuvertureRemonteTelQuelPuisNouvelEssai() {
        val serveur = FauxServeur(taille = 1024 * ko)
        val refus = IOException("403 Forbidden")
        serveur.refus = refus
        val r = reserve(serveur)
        val l = r.lecteur()
        try {
            l.ouvrir(0, -1)
            fail("le refus du serveur devait remonter")
        } catch (e: IOException) {
            assertSame(refus, e)
        }
        l.fermer()
        assertEquals(0, serveur.enCours.get())
        serveur.refus = null
        val l2 = r.lecteur()
        assertEquals(serveur.taille, l2.ouvrir(0, -1))
        verifier(serveur, 0, lire(l2, max = 5 * ko))
        l2.fermer()
    }

    @Test(timeout = 20_000)
    fun serveurPartiLesDonneesRecuesSeLisentPuisLErreurArrive() {
        val serveur = FauxServeur(taille = 2 * 1024 * ko)
        serveur.couperA = 200 * ko
        serveur.refuserApresCoupure = true
        val r = reserve(serveur)
        val l = r.lecteur()
        l.ouvrir(0, -1)
        val sortie = ByteArrayOutputStream()
        val t = ByteArray(10_000)
        try {
            while (true) {
                val n = l.lire(t, 0, t.size)
                if (n < 0) fail("pas de fin : le serveur est parti")
                sortie.write(t, 0, n)
            }
        } catch (e: IOException) {
            assertEquals("serveur parti", e.message)
        }
        assertEquals(200 * ko, sortie.size().toLong())
        verifier(serveur, 0, sortie.toByteArray())
        assertTrue(journal.any { it.contains("abandon après 2 essais") })
        l.fermer()
    }

    @Test(timeout = 20_000)
    fun stockageImpossibleLaLectureContinueEnTuyau() {
        val serveur = FauxServeur(taille = 1024 * ko)
        val r = reserve(serveur, fichier = File(dossier.root, "absent/encore/reserve.bin"))
        val l = r.lecteur()
        l.ouvrir(0, -1)
        val octets = lire(l, pauseMs = 2)
        assertEquals(serveur.taille, octets.size.toLong())
        verifier(serveur, 0, octets)
        assertEquals(0L, r.octetsEcritsSurStockage)
        assertTrue(journal.any { it.contains("écriture impossible") })
        assertEquals(1, serveur.maxEnCours.get())
        l.fermer()
    }

    @Test(timeout = 20_000)
    fun finDuFichierEtLongueurDemandee() {
        val serveur = FauxServeur(taille = 512 * ko)
        val r = reserve(serveur)
        val l = r.lecteur()
        assertEquals(1000L, l.ouvrir(serveur.taille - 1000, -1))
        val octets = lire(l)
        assertEquals(1000, octets.size)
        verifier(serveur, serveur.taille - 1000, octets)
        assertEquals(-1, l.lire(ByteArray(10), 0, 10))
        l.fermer()
        // Demande bornée (index du fichier) : pas un octet de plus
        val l2 = r.lecteur()
        assertEquals(300L, l2.ouvrir(5_000, 300))
        val borne = lire(l2)
        assertEquals(300, borne.size)
        verifier(serveur, 5_000, borne)
        l2.fermer()
    }

    @Test(timeout = 20_000)
    fun plusDeLecteurTelechargementArreteEtFichierEfface() {
        val serveur = FauxServeur(taille = 4 * 1024 * ko)
        val fichier = File(dossier.root, "reserve.bin")
        val r = reserve(serveur, fichier = fichier)
        val l = r.lecteur()
        l.ouvrir(0, -1)
        lire(l, max = 10 * ko)
        assertTrue(attendreQue { fichier.exists() })
        l.fermer()
        assertTrue(attendreQue(5_000) { journal.any { it.contains("téléchargement arrêté") } })
        assertTrue(attendreQue { serveur.enCours.get() == 0 && !fichier.exists() })
        // La lecture reprend plus tard : nouvelle connexion, tout va bien
        val l2 = r.lecteur()
        l2.ouvrir(20 * ko, -1)
        verifier(serveur, 20 * ko, lire(l2, max = 10 * ko))
        l2.fermer()
    }

    @Test(timeout = 20_000)
    fun libererFermeLaConnexionEtEffaceLeFichier() {
        val serveur = FauxServeur(taille = 4 * 1024 * ko)
        val fichier = File(dossier.root, "reserve.bin")
        val r = reserve(serveur, fichier = fichier)
        val l = r.lecteur()
        l.ouvrir(0, -1)
        lire(l, max = 10 * ko)
        assertTrue(attendreQue { fichier.exists() })
        r.liberer()
        assertTrue(attendreQue { serveur.enCours.get() == 0 && !fichier.exists() })
        try {
            l.lire(ByteArray(10), 0, 10)
            fail("la réserve est libérée")
        } catch (_: IOException) {
        }
        l.fermer()
        try {
            r.lecteur().ouvrir(0, -1)
            fail("la réserve est libérée")
        } catch (_: IOException) {
        }
    }

    @Test(timeout = 20_000)
    fun lecteurInterrompuParUnSautDuLecteur() {
        val serveur = FauxServeur(taille = 1024 * ko)
        serveur.bloque = true
        val r = reserve(serveur)
        val erreur = AtomicReference<Throwable?>(null)
        val fil = Thread {
            val l = r.lecteur()
            try {
                l.ouvrir(0, -1)
                l.lire(ByteArray(100), 0, 100)
            } catch (e: Throwable) {
                erreur.set(e)
            } finally {
                l.fermer()
            }
        }
        fil.start()
        Thread.sleep(200)
        fil.interrupt()
        fil.join(3_000)
        assertFalse(fil.isAlive)
        assertTrue("${erreur.get()}", erreur.get() is InterruptedIOException)
        serveur.bloque = false
    }

    @Test
    fun capaciteSelonLaPlaceLibre() {
        val mo = ReserveDisqueRegles.MO
        assertEquals(768 * mo, ReserveDisqueRegles.capacite(2_150 * mo))
        assertEquals(256 * mo, ReserveDisqueRegles.capacite(1_024 * mo))
        assertEquals(64 * mo, ReserveDisqueRegles.capacite(640 * mo))
        assertEquals(0L, ReserveDisqueRegles.capacite(600 * mo))
        assertEquals(0L, ReserveDisqueRegles.capacite(0))
        // 300 Mo d'un fichier de 3 000 Mo qui dure 50 min = 5 min
        assertEquals(300L, ReserveDisqueRegles.secondes(300 * mo, 3_000 * mo, 3_000_000))
        assertEquals(-1L, ReserveDisqueRegles.secondes(300 * mo, -1, 3_000_000))
        assertEquals(-1L, ReserveDisqueRegles.secondes(300 * mo, 3_000 * mo, -1))
    }
}
