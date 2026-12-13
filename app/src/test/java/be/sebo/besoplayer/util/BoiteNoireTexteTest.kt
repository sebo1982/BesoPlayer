package be.sebo.besoplayer.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Mise en forme de la boîte noire de la télé (28/11/2026) : une ligne par minute, lisible par une personne. */
class BoiteNoireTexteTest {

    @Test
    fun ecartDesCompteurs() {
        assertEquals(0L, BoiteNoireTexte.ecart(10L, -1L)) // premier relevé
        assertEquals(0L, BoiteNoireTexte.ecart(-1L, 5L)) // compteur indisponible
        assertEquals(5L, BoiteNoireTexte.ecart(15L, 10L))
        assertEquals(3L, BoiteNoireTexte.ecart(3L, 10L)) // reparti de zéro (nouvelle vidéo)
    }

    @Test
    fun fichierTourneAuDelaDeLaTailleMax() {
        assertTrue(BoiteNoireTexte.doitTourner(512L * 1024, BoiteNoire.TAILLE_MAX_OCTETS))
        assertFalse(BoiteNoireTexte.doitTourner(100L, BoiteNoire.TAILLE_MAX_OCTETS))
    }

    @Test
    fun durees() {
        assertEquals("0 s", BoiteNoireTexte.duree(0L))
        assertEquals("45 s", BoiteNoireTexte.duree(45_000L))
        assertEquals("4 min 05 s", BoiteNoireTexte.duree(245_000L))
        assertEquals("2 h 13 min", BoiteNoireTexte.duree(7_980_000L))
        // La Bravia le 28/11/2026 à 01:02 : 14,5 jours sans redémarrer
        assertEquals("14 j 11 h", BoiteNoireTexte.duree(1_251_028_974L))
    }

    @Test
    fun secondesEtDebit() {
        assertEquals("3,7 s", BoiteNoireTexte.secondes(3_700L))
        assertEquals("3,2 Mbit/s", BoiteNoireTexte.mbits(400_000L, 1_000L))
        assertEquals("512 Mo", BoiteNoireTexte.mo(512L * 1024 * 1024))
    }

    @Test
    fun titreSansSeparateurEtCoupe() {
        assertEquals("¦FR¦ Power", BoiteNoireTexte.titreCourt("|FR| Power"))
        val long = "a".repeat(80)
        val court = BoiteNoireTexte.titreCourt(long, max = 20)
        assertEquals(20, court.length)
        assertTrue(court.endsWith("…"))
    }

    @Test
    fun pileEnUneLigne() {
        val pile = arrayOf(
            StackTraceElement("com.google.gson.Gson", "toJson", "Gson.kt", 12),
            StackTraceElement("be.sebo.besoplayer.data.CacheManager", "saveCacheStream", "CacheManager.kt", 34),
            StackTraceElement("android.os.Looper", "loop", "Looper.java", 193)
        )
        assertEquals("Gson.toJson:12 < CacheManager.saveCacheStream:34", BoiteNoireTexte.pileCourte(pile, 2))
    }

    @Test
    fun evenementSurUneSeuleLigne() {
        assertEquals("2026-11-28 10:00:00 ! Écran figé 3,7 s", BoiteNoireTexte.evenement("2026-11-28 10:00:00", "Écran figé\n3,7 s"))
    }

    @Test
    fun ligneDeLaMinute() {
        val b = BilanMinute(
            heure = "2026-11-28 10:24:00", teleDepuisMs = 1_251_028_974L, appliDepuisMs = 7_980_000L,
            etat = "lit", titre = "|FR| Power : Nemesis () S01 E04", recuOctets = 24_000_000L, dureeMs = 60_000L,
            recharges = 2, imagesAffichees = 1500L, imagesPerdues = 12L, erreurs = 0, gcNombre = 3L, gcTempsMs = 1_200L,
            gelMaxMs = 3_700L, memoireLibreOctets = 512L * 1024 * 1024, memoireBasse = true,
            tasUtiliseOctets = 95L * 1024 * 1024, tasMaxOctets = 192L * 1024 * 1024, majListes = 1
        )
        val ligne = BoiteNoireTexte.ligneMinute(b)
        assertFalse(ligne.contains('\n'))
        assertTrue(ligne, ligne.startsWith("2026-11-28 10:24:00 | télé 14 j 11 h · appli 2 h 13 min | lit « ¦FR¦ Power : Nemesis () S01 E04 »"))
        assertTrue(ligne, ligne.contains("reçu 3,2 Mbit/s"))
        assertTrue(ligne, ligne.contains("images 1500 (25,0/s), perdues 12"))
        assertTrue(ligne, ligne.contains("recharges 2 · erreurs 0"))
        assertTrue(ligne, ligne.contains("ménages 3 (1,2 s)"))
        assertTrue(ligne, ligne.contains("écran figé max 3,7 s"))
        assertTrue(ligne, ligne.contains("mémoire libre 512 Mo · MÉMOIRE BASSE · tas 95/192 Mo"))
        assertTrue(ligne, ligne.endsWith("| listes 1"))
    }

    @Test
    fun ligneSansVideoNiCompteurReseau() {
        val b = BilanMinute(
            heure = "2026-11-28 03:00:00", teleDepuisMs = 60_000L, appliDepuisMs = 30_000L, etat = "arrêt",
            titre = "TF1", recuOctets = -1L, dureeMs = 60_000L, recharges = 0, imagesAffichees = 0L, imagesPerdues = 0L,
            erreurs = 0, gcNombre = 0L, gcTempsMs = 0L, gelMaxMs = 2L, memoireLibreOctets = 300L * 1024 * 1024,
            memoireBasse = false, tasUtiliseOctets = 50L * 1024 * 1024, tasMaxOctets = 192L * 1024 * 1024, majListes = 0
        )
        val ligne = BoiteNoireTexte.ligneMinute(b)
        assertTrue(ligne, ligne.contains("| arrêt | reçu ? |"))
        assertFalse(ligne, ligne.contains("MÉMOIRE BASSE"))
        assertFalse(ligne, ligne.contains("réserve"))
    }

    @Test
    fun reserveDuLecteurEnFinDeLigne() {
        // 13/12/2026 (lot reserve-vod) : avance la plus basse et la plus haute de la minute, après « listes »
        val b = BilanMinute(
            heure = "2026-12-13 21:30:00", teleDepuisMs = 60_000L, appliDepuisMs = 30_000L, etat = "lit",
            titre = "Vigil (2021) fr S02 E03", recuOctets = 67_000_000L, dureeMs = 60_000L, recharges = 0,
            imagesAffichees = 1500L, imagesPerdues = 0L, erreurs = 0, gcNombre = 1L, gcTempsMs = 50L, gelMaxMs = 20L,
            memoireLibreOctets = 800L * 1024 * 1024, memoireBasse = false, tasUtiliseOctets = 180L * 1024 * 1024,
            tasMaxOctets = 512L * 1024 * 1024, majListes = 0, reserveMinMs = 2_400L, reserveMaxMs = 118_900L
        )
        val ligne = BoiteNoireTexte.ligneMinute(b)
        assertTrue(ligne, ligne.endsWith("| listes 0 | réserve 2 à 118 s"))
        assertFalse(ligne, ligne.contains("stockage"))
    }

    @Test
    fun reserveSurLeStockageApresLaReserveDuLecteur() {
        // 13/12/2026 (lot reserve-disque) : avance sur le stockage en fin de minute, en Mo et en secondes de vidéo
        val b = BilanMinute(
            heure = "2026-12-13 23:30:00", teleDepuisMs = 60_000L, appliDepuisMs = 30_000L, etat = "lit",
            titre = "Vigil (2021) fr S02 E05", recuOctets = 112_000_000L, dureeMs = 60_000L, recharges = 0,
            imagesAffichees = 1500L, imagesPerdues = 0L, erreurs = 0, gcNombre = 0L, gcTempsMs = 0L, gelMaxMs = 0L,
            memoireLibreOctets = 650L * 1024 * 1024, memoireBasse = false, tasUtiliseOctets = 190L * 1024 * 1024,
            tasMaxOctets = 512L * 1024 * 1024, majListes = 0, reserveMinMs = 104_000L, reserveMaxMs = 110_000L,
            stockageOctets = 300L * 1024 * 1024 + 5, stockageSecondes = 251L, stockageConnexions = 1
        )
        val ligne = BoiteNoireTexte.ligneMinute(b)
        assertTrue(ligne, ligne.endsWith("| réserve 104 à 110 s | stockage 300 Mo ≈ 251 s · connexions 1"))
        // Durée pas encore connue : seulement les Mo
        val sansDuree = BoiteNoireTexte.ligneMinute(b.copy(stockageSecondes = -1L, stockageConnexions = 0))
        assertTrue(sansDuree, sansDuree.endsWith("| stockage 300 Mo · connexions 0"))
    }
}
