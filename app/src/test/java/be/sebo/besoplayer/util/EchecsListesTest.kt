package be.sebo.besoplayer.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Listes refusées par un serveur (07/12/2026, règle de Sébastien) : nouvel essai 24 h après un refus, compte en
 * erreur et plus de mise à jour automatique après 2 refus de suite.
 */
class EchecsListesTest {

    private val h = 60L * 60 * 1000
    private val t0 = 1_765_000_000_000L

    @Test
    fun `sans refus noté la mise à jour part`() {
        assertTrue(EchecsListes.peutRessayer(null, t0))
        assertTrue(EchecsListes.peutRessayer(EchecsListes.Etat(0, t0), t0))
    }

    @Test
    fun `après un refus on attend 24 h et non 15 min`() {
        val un = EchecsListes.apresRefus(null, t0)
        assertEquals(1, un.refus)
        assertFalse(EchecsListes.peutRessayer(un, t0 + 15 * 60 * 1000))
        assertFalse(EchecsListes.peutRessayer(un, t0 + 23 * h))
        assertTrue(EchecsListes.peutRessayer(un, t0 + 24 * h))
        assertFalse(EchecsListes.enErreur(un))
    }

    @Test
    fun `un 2e refus de suite met le compte en erreur et arrête les essais`() {
        val deux = EchecsListes.apresRefus(EchecsListes.apresRefus(null, t0), t0 + 24 * h)
        assertTrue(EchecsListes.enErreur(deux))
        assertFalse(EchecsListes.peutRessayer(deux, t0 + 24 * h))
        assertFalse(EchecsListes.peutRessayer(deux, t0 + 30 * 24 * h))
    }

    @Test
    fun `une horloge revenue de plus de 24 h en arrière ne bloque pas pour toujours`() {
        val un = EchecsListes.apresRefus(null, t0)
        assertTrue(EchecsListes.peutRessayer(un, t0 - 25 * h))
        assertFalse(EchecsListes.peutRessayer(un, t0 - 1 * h))
    }

    @Test
    fun `l'état se relit tel qu'il a été écrit`() {
        val etat = EchecsListes.Etat(2, t0)
        assertEquals(etat, EchecsListes.lire(EchecsListes.texte(etat)))
        assertNull(EchecsListes.lire(null))
        assertNull(EchecsListes.lire("abc"))
        assertNull(EchecsListes.lire("1;x"))
    }

    @Test
    fun `seules les listes refusées 2 fois sont en erreur, par compte et dans l'ordre`() {
        val entrees = mapOf(
            EchecsListes.cle(7, "series") to "2;$t0",
            EchecsListes.cle(7, "live") to "2;$t0",
            EchecsListes.cle(7, "vod") to "1;$t0",
            EchecsListes.cle(9, EchecsListes.TYPE_M3U) to "2;$t0",
            "illisible" to "2;$t0",
            EchecsListes.cle(12, "vod") to "texte abîmé"
        )
        assertEquals(mapOf(7L to listOf("live", "series"), 9L to listOf("m3u")), EchecsListes.erreursParCompte(entrees))
    }

    @Test
    fun `la raison du refus est gardée, et l'ancien format se relit encore`() {
        val etat = EchecsListes.apresRefus(null, t0, "Réponse ; illisible\nici")
        assertEquals("Réponse ; illisible ici", etat.raison)
        assertEquals(etat, EchecsListes.lire(EchecsListes.texte(etat)))
        assertEquals(EchecsListes.Etat(1, t0, ""), EchecsListes.lire("1;$t0"))
    }

    @Test
    fun `l'erreur d'un compte donne la raison et l'heure du refus le plus récent`() {
        val entrees = mapOf(
            EchecsListes.cle(7, "vod") to "2;$t0;Ancienne raison",
            EchecsListes.cle(7, "series") to "2;${t0 + h};Le serveur ne répond pas (délai dépassé).",
            EchecsListes.cle(7, "live") to "1;${t0 + 2 * h};Pas encore en erreur"
        )
        val erreur = EchecsListes.erreursDetaillees(entrees)[7L]!!
        assertEquals(listOf("vod", "series"), erreur.types)
        assertEquals("Le serveur ne répond pas (délai dépassé).", erreur.raison)
        assertEquals(t0 + h, erreur.depuis)
    }

    @Test
    fun `les refus d'un compte ne prennent pas ceux d'un autre`() {
        val cles = listOf("1_live", "1_vod", "15_live", "11_m3u", "illisible")
        assertEquals(listOf("1_live", "1_vod"), EchecsListes.clesDuCompte(cles, 1))
        assertEquals(listOf("15_live"), EchecsListes.clesDuCompte(cles, 15))
    }

    @Test
    fun `la carte d'un compte désactivé dit depuis quand, quoi, pourquoi et comment réessayer`() {
        val bruxelles = java.util.TimeZone.getTimeZone("Europe/Brussels")
        val instant = java.util.GregorianCalendar(bruxelles).apply {
            clear()
            set(2026, java.util.Calendar.DECEMBER, 8, 0, 17, 0)
        }.timeInMillis
        val erreur = EchecsListes.Erreur(listOf("vod"), "Adresse du serveur introuvable. Vérifie l'adresse et la connexion internet.", instant)
        assertEquals(
            "⚠️ Désactivé le 08/12 à 00:17 · Refusé 2 fois de suite : films " +
                "(Adresse du serveur introuvable. Vérifie l'adresse et la connexion internet) · Réactiver le compte pour réessayer",
            EchecsListes.messageCarte(erreur, compteActif = false, fuseau = bruxelles)
        )
        // Sans raison notée (refus d'avant le 07/12 13:30) : pas de parenthèses vides
        assertEquals(
            "⚠️ Désactivé le 08/12 à 00:17 · Liste refusée 2 fois de suite · Réactiver le compte pour réessayer",
            EchecsListes.messageCarte(EchecsListes.Erreur(listOf("m3u"), "", instant), compteActif = false, fuseau = bruxelles)
        )
        // Compte resté actif (erreur notée par la version d'avant) : on propose Actualiser
        assertEquals(
            "⚠️ Refusé 2 fois de suite : séries · plus de mise à jour automatique · Actualiser (↻) pour réessayer",
            EchecsListes.messageCarte(EchecsListes.Erreur(listOf("series"), "", instant), compteActif = true, fuseau = bruxelles)
        )
    }

    @Test
    fun `la carte du compte dit ce qui est refusé`() {
        assertEquals("Liste refusée 2 fois de suite", EchecsListes.resume(listOf("m3u")))
        assertEquals("Refusé 2 fois de suite : films, séries", EchecsListes.resume(listOf("vod", "series")))
    }

    @Test
    fun `un échec sans internet sur l'appareil ne compte pas comme un refus`() {
        assertFalse(EchecsListes.refusACompter(false))
        assertTrue(EchecsListes.refusACompter(true))
        // Android ne sait pas dire : on compte, comme avant
        assertTrue(EchecsListes.refusACompter(null))
    }

    @Test
    fun `une liste vide ne remplace pas une ancienne liste`() {
        assertNull(EchecsListes.listeRecue(emptyList<String>(), miseAJourAutomatique = true))
        assertNull(EchecsListes.listeRecue<String>(null, miseAJourAutomatique = true))
        assertEquals(listOf("a"), EchecsListes.listeRecue(listOf("a"), miseAJourAutomatique = true))
        // Premier chargement : un compte sans séries reste accepté
        assertEquals(emptyList<String>(), EchecsListes.listeRecue(emptyList<String>(), miseAJourAutomatique = false))
    }

    @Test
    fun `une liste vide ne remplace jamais une liste pleine, même par Actualiser`() {
        // Règle de SÉBASTIEN du 14/12/2026 (compte « pure » : portail qui répondait vide à tout)
        assertNull(EchecsListes.listeRecue(emptyList<String>(), miseAJourAutomatique = false, ancienne = 1400))
        assertNull(EchecsListes.listeRecue(emptyList<String>(), miseAJourAutomatique = true, ancienne = 1400))
        // Sans ancienne liste : acceptée (compte sans séries)
        assertEquals(emptyList<String>(), EchecsListes.listeRecue(emptyList<String>(), miseAJourAutomatique = false, ancienne = 0))
        // Une liste réduite reste acceptée au premier plan
        assertEquals(listOf("a"), EchecsListes.listeRecue(listOf("a"), miseAJourAutomatique = false, ancienne = 1400))
    }

    @Test
    fun `une liste qui s'effondre ne remplace pas l'ancienne`() {
        val message = listOf("Abonnement expiré")
        assertNull(EchecsListes.listeRecue(message, miseAJourAutomatique = true, ancienne = 2300))
        // 10 % tout juste : acceptée ; en dessous : refusée
        assertEquals(230, EchecsListes.listeRecue(List(230) { it }, miseAJourAutomatique = true, ancienne = 2300)?.size)
        assertNull(EchecsListes.listeRecue(List(229) { it }, miseAJourAutomatique = true, ancienne = 2300))
        // Ancienne liste trop petite pour juger (moins de 100 titres) : acceptée
        assertEquals(message, EchecsListes.listeRecue(message, miseAJourAutomatique = true, ancienne = 99))
        // Premier chargement ou « Actualiser » : toujours acceptée
        assertEquals(message, EchecsListes.listeRecue(message, miseAJourAutomatique = false, ancienne = 2300))
    }

    @Test
    fun `la raison dit ce qui a été reçu`() {
        assertEquals("Liste réduite à 1 titre au lieu de 2 300", EchecsListes.raisonListe(1, 2300))
        assertEquals("Liste réduite à 12 titres au lieu de 41 308", EchecsListes.raisonListe(12, 41308))
        assertEquals("Liste vide au lieu de 1 400 titres", EchecsListes.raisonListe(0, 1400))
        assertEquals("aucune liste reçue", EchecsListes.raisonListe(0, 0))
    }

    @Test
    fun `un abonnement fini met en erreur dès le 1er refus, avec sa date sur la carte`() {
        val fini = EchecsListes.apresRefus(null, t0, EchecsListes.RAISON_FIN + "05/12/2026")
        assertEquals(1, fini.refus)
        assertTrue(EchecsListes.finAbonnement(fini))
        assertTrue(EchecsListes.enErreur(fini))
        assertFalse(EchecsListes.peutRessayer(fini, t0 + 30 * 24 * h))
        // Un refus ordinaire, lui, attend toujours 24 h avant le 2e essai
        assertFalse(EchecsListes.enErreur(EchecsListes.apresRefus(null, t0, "Le serveur ne répond pas")))

        val bruxelles = java.util.TimeZone.getTimeZone("Europe/Brussels")
        val instant = java.util.GregorianCalendar(bruxelles).apply {
            clear()
            set(2026, java.util.Calendar.DECEMBER, 8, 0, 17, 0)
        }.timeInMillis
        val entrees = mapOf(EchecsListes.cle(7, "vod") to EchecsListes.texte(EchecsListes.Etat(1, instant, "Abonnement fini le 05/12/2026")))
        val erreur = EchecsListes.erreursDetaillees(entrees)[7L]!!
        assertEquals(
            "⚠️ Désactivé le 08/12 à 00:17 · Abonnement fini le 05/12/2026 · Refusé : films · Réactiver le compte pour réessayer",
            EchecsListes.messageCarte(erreur, compteActif = false, fuseau = bruxelles)
        )
        assertEquals(
            "⚠️ Abonnement fini le 05/12/2026 · Refusé : films · plus de mise à jour automatique · Actualiser (↻) pour réessayer",
            EchecsListes.messageCarte(erreur, compteActif = true, fuseau = bruxelles)
        )
    }

    // --- Réponses vides d'un compte qui accepte la connexion (règle de SÉBASTIEN, 14/12/2026) ---

    @Test
    fun `des réponses vides de suite ne désactivent jamais le compte, mais attendent 24 h`() {
        var etat = EchecsListes.apresVide(t0, "Liste vide au lieu de 2 300 titres")
        for (jour in 1..5) {
            assertFalse(EchecsListes.enErreur(etat))
            assertFalse(EchecsListes.peutRessayer(etat, etat.dernierRefus + 15 * 60 * 1000))
            assertTrue(EchecsListes.peutRessayer(etat, etat.dernierRefus + 24 * h))
            etat = EchecsListes.apresVide(t0 + jour * 24 * h, "Liste vide au lieu de 2 300 titres")
        }
        assertEquals(1, etat.refus)
        assertTrue(EchecsListes.reponseVide(etat))
        assertTrue(etat.raison.startsWith(EchecsListes.RAISON_VIDE))
    }

    @Test
    fun `un vrai refus après une réponse vide repart de 1, le 2e de suite désactive toujours`() {
        val vide = EchecsListes.apresVide(t0, "aucune liste reçue")
        val un = EchecsListes.apresRefus(vide, t0 + 24 * h, "Le serveur ne répond pas")
        assertEquals(1, un.refus)
        assertFalse(EchecsListes.enErreur(un))
        val deux = EchecsListes.apresRefus(un, t0 + 48 * h, "Le serveur ne répond pas")
        assertEquals(2, deux.refus)
        assertTrue(EchecsListes.enErreur(deux))
    }

    @Test
    fun `une réponse vide efface le refus noté juste avant`() {
        val un = EchecsListes.apresRefus(null, t0, "Le serveur ne répond pas")
        val vide = EchecsListes.apresVide(t0 + 24 * h)
        val apres = EchecsListes.apresRefus(vide, t0 + 48 * h, "Le serveur ne répond pas")
        assertEquals(1, un.refus)
        assertEquals(1, apres.refus)
        assertFalse(EchecsListes.enErreur(apres))
    }

    @Test
    fun `une réponse vide se relit telle quelle et n'apparaît jamais dans les comptes en erreur`() {
        val vide = EchecsListes.apresVide(t0, "Liste vide au lieu de 12 titres")
        val relue = EchecsListes.lire(EchecsListes.texte(vide))
        assertEquals(vide, relue)
        assertTrue(EchecsListes.reponseVide(relue))
        // Même un état bricolé à 2 refus reste hors erreur s'il s'agit de réponses vides
        val entrees = mapOf(
            EchecsListes.cle(4, "live") to EchecsListes.texte(EchecsListes.Etat(2, t0, EchecsListes.RAISON_VIDE + "aucune liste reçue")),
            EchecsListes.cle(5, "live") to EchecsListes.texte(EchecsListes.apresVide(t0))
        )
        assertTrue(EchecsListes.erreursDetaillees(entrees).isEmpty())
        assertFalse(EchecsListes.reponseVide(null))
        assertFalse(EchecsListes.reponseVide(EchecsListes.apresRefus(null, t0, "Liste vide au lieu de 12 titres")))
    }

    @Test
    fun `un compte Xtream accepte la connexion seulement s'il est reconnu et actif`() {
        assertTrue(EchecsListes.xtreamAccepte(1, "Active"))
        assertTrue(EchecsListes.xtreamAccepte(1, " active "))
        assertTrue(EchecsListes.xtreamAccepte(1, null))
        assertTrue(EchecsListes.xtreamAccepte(1, ""))
        assertFalse(EchecsListes.xtreamAccepte(1, "Expired"))
        assertFalse(EchecsListes.xtreamAccepte(1, "Banned"))
        assertFalse(EchecsListes.xtreamAccepte(1, "Disabled"))
        assertFalse(EchecsListes.xtreamAccepte(0, "Active"))
        assertFalse(EchecsListes.xtreamAccepte(null, null))
    }
}
