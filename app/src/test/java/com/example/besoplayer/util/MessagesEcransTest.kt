package com.example.besoplayer.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 21/11/2026 : des messages « en cours » restaient affichés pour toujours sur le téléphone et la TV
 * (aucune durée, et leur suite partait souvent sur un autre écran).
 */
class MessagesEcransTest {

    private enum class Ecran { ACCUEIL, SERIES, REGLAGES }

    @Test
    fun messagesEnCoursEtFinaux() {
        assertTrue(MessagesEcrans.estEnCours("Connexion au serveur..."))
        assertTrue(MessagesEcrans.estEnCours("🔗 Connexion à BRAVIA..."))
        assertFalse(MessagesEcrans.estEnCours("✅ 12 dossiers chargés."))
        assertFalse(MessagesEcrans.estEnCours("Sauvegarde terminée ✅"))
        assertFalse(MessagesEcrans.estEnCours("Affichage actualisé 🔄"))
        assertFalse(MessagesEcrans.estEnCours("Exception dossiers ❌"))
    }

    @Test
    fun unMessageEnCoursADesormaisUneDuree() {
        assertEquals(MessagesEcrans.DUREE_EN_COURS_MS, MessagesEcrans.duree("Connexion au serveur..."))
        assertEquals(MessagesEcrans.DUREE_FINAL_MS, MessagesEcrans.duree("Clé TMDB enregistrée ✅"))
    }

    @Test
    fun laSuiteSurUnAutreEcranRetireLeMessageEnCours() {
        // Démarrage sur l'accueil, puis la personne ouvre les séries avant la suite
        val r1 = MessagesEcrans.apresMessage(emptyMap(), emptyMap(), Ecran.ACCUEIL, "Connexion au serveur...")
        assertEquals("Connexion au serveur...", r1.statuts[Ecran.ACCUEIL])

        val r2 = MessagesEcrans.apresMessage(r1.statuts, r1.enCoursEmis, Ecran.SERIES, "✅ 12 dossiers chargés.")
        // Avant : « Connexion au serveur... » restait pour toujours sur l'accueil
        assertFalse(r2.statuts.containsKey(Ecran.ACCUEIL))
        assertEquals("✅ 12 dossiers chargés.", r2.statuts[Ecran.SERIES])
        assertTrue(r2.enCoursEmis.isEmpty())
    }

    @Test
    fun unMessagePoseAutrementNEstPasRetire() {
        val r1 = MessagesEcrans.apresMessage(emptyMap(), emptyMap(), Ecran.SERIES, "Connexion au serveur...")
        // L'indexation écrit elle-même sur l'écran des séries
        val avecIndexation = r1.statuts + (Ecran.SERIES to "[Compte] Indexation SERIES...")
        val r2 = MessagesEcrans.apresMessage(avecIndexation, r1.enCoursEmis, Ecran.REGLAGES, "Clé TMDB enregistrée ✅")
        assertEquals("[Compte] Indexation SERIES...", r2.statuts[Ecran.SERIES])
    }

    @Test
    fun unMessageEnCoursEstSuivi() {
        val r = MessagesEcrans.apresMessage(emptyMap(), emptyMap(), Ecran.REGLAGES, "Sauvegarde en cours...")
        assertEquals(mapOf(Ecran.REGLAGES to "Sauvegarde en cours..."), r.enCoursEmis)
        val r2 = MessagesEcrans.apresMessage(r.statuts, r.enCoursEmis, Ecran.REGLAGES, "Sauvegarde terminée ✅")
        assertEquals("Sauvegarde terminée ✅", r2.statuts[Ecran.REGLAGES])
        assertTrue(r2.enCoursEmis.isEmpty())
    }

    @Test
    fun retirerSeulementSiLeMessageNAPasChange() {
        val statuts = mapOf(Ecran.SERIES to "[Compte] Indexation terminée ✅")
        assertTrue(MessagesEcrans.retirerSiInchange(statuts, Ecran.SERIES, "[Compte] Indexation terminée ✅").isEmpty())
        assertEquals(statuts, MessagesEcrans.retirerSiInchange(statuts, Ecran.SERIES, "Autre ✅"))
    }
}
