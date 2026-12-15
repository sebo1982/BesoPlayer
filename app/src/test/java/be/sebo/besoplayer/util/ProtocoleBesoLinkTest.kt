package be.sebo.besoplayer.util

import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

/**
 * Conversation sécurisée entre deux appareils BesoPlayer (24/11/2026), sur de vraies connexions locales :
 * appairage par code, ordres chiffrés, et ce qu'un appareil du réseau non appairé (ou une ancienne version) ne peut plus faire.
 */
class ProtocoleBesoLinkTest {

    private class Memoire : RegistreAppairage.Stockage {
        private var contenu: String? = null
        override fun lire() = contenu
        override fun ecrire(contenu: String) { this.contenu = contenu }
    }

    private class EcranTest(@Volatile var visible: Boolean = true, @Volatile var recevoirSauvegarde: Boolean = true) : ServeurBesoLink.Ecran {
        val code = AtomicReference<String?>(null)
        val refuser = AtomicReference<(() -> Unit)?>(null)
        val fins = CopyOnWriteArrayList<Pair<Boolean, String>>()
        override fun peutAfficher() = visible
        override fun peutRecevoir(motCle: String) = recevoirSauvegarde || motCle != "BACKUP"
        override fun montrerCode(idClient: String, nomClient: String, code: String, expireA: Long, refuser: () -> Unit): Boolean {
            this.code.set(code)
            this.refuser.set(refuser)
            return true
        }
        override fun terminer(nomClient: String, reussi: Boolean, message: String) {
            fins.add(reussi to message)
        }
    }

    private val tele = RegistreAppairage(Memoire())
    private val telephone = RegistreAppairage(Memoire())
    private val ecranTele = EcranTest()
    private val serveurTele = ServeurBesoLink(tele, { "BRAVIA 4K" })
    private val clientTelephone = ClientBesoLink(telephone, { "S25 sebo1982" })

    private fun <T> attendre(lire: () -> T?): T {
        val fin = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < fin) {
            lire()?.let { return it }
            Thread.sleep(10)
        }
        throw AssertionError("Rien reçu à temps")
    }

    /** Une connexion : [serveur] côté « télé » sur un fil, [client] côté « téléphone ». */
    private fun <T> connexion(serveur: ServeurBesoLink, ecran: EcranTest, client: suspend (Socket) -> T): Pair<T, ServeurBesoLink.Issue?> {
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { ss ->
            val issue = AtomicReference<ServeurBesoLink.Issue?>()
            val fil = thread {
                ss.accept().use { s ->
                    s.soTimeout = 10_000
                    issue.set(
                        try {
                            serveur.traiter(s.getInputStream().bufferedReader(), s.getOutputStream(), ecran, { s.close() }, { s.soTimeout = it })
                        } catch (e: IOException) {
                            ServeurBesoLink.Issue.Refus("réseau : ${e.message}")
                        }
                    )
                }
            }
            val resultat = Socket(InetAddress.getLoopbackAddress(), ss.localPort).use { s ->
                s.soTimeout = 10_000
                runBlocking { client(s) }
            }
            fil.join(10_000)
            return resultat to issue.get()
        }
    }

    private fun appairer(
        serveur: ServeurBesoLink = serveurTele,
        ecran: EcranTest = ecranTele,
        codeTape: suspend (String) -> String? = { it }
    ): Pair<ClientBesoLink.ResultatAppairage, ServeurBesoLink.Issue?> =
        connexion(serveur, ecran) { s ->
            clientTelephone.appairer(s.getInputStream().bufferedReader(), s.getOutputStream(), { s.close() }, { s.soTimeout = it }) { _, _ ->
                codeTape(attendre { ecran.code.get() })
            }
        }

    private fun envoyer(ligne: String, client: ClientBesoLink = clientTelephone, serveur: ServeurBesoLink = serveurTele, ecran: EcranTest = ecranTele) =
        connexion(serveur, ecran) { s -> client.envoyer(s.getInputStream().bufferedReader(), s.getOutputStream(), ligne) }

    private fun autreCode(code: String) = ((code.toInt() + 1) % 1_000_000).toString().padStart(6, '0')

    // --- Appairage ---

    @Test
    fun appairageParCodePuisOrdreChiffre() {
        val (resultat, issue) = appairer()
        assertTrue(resultat is ClientBesoLink.ResultatAppairage.Reussi)
        assertTrue(issue is ServeurBesoLink.Issue.Appaire)
        val cote1 = tele.trouver(telephone.idLocal())!!
        val cote2 = telephone.trouver(tele.idLocal())!!
        assertEquals("S25 sebo1982", cote1.nom)
        assertEquals("BRAVIA 4K", cote2.nom)
        assertTrue(cote1.cleOctets().contentEquals(cote2.cleOctets()))
        assertTrue(cote1.ilMePilote && !cote1.jeLePilote)
        assertTrue(cote2.jeLePilote && !cote2.ilMePilote)
        assertTrue(ecranTele.fins.single().first)

        val (envoi, recu) = envoyer("PLAY {\"title\":\"TF1\"}")
        assertEquals(ClientBesoLink.Envoi.Ok, envoi)
        assertEquals("PLAY {\"title\":\"TF1\"}", (recu as ServeurBesoLink.Issue.Message).ligne)
        assertEquals(telephone.idLocal(), recu.appareil.id)
    }

    @Test
    fun mauvaisCodeNiAppaireNiDeuxiemeEssai() {
        val (resultat, issue) = appairer { code -> autreCode(code) }
        assertTrue((resultat as ClientBesoLink.ResultatAppairage.Echec).message.contains("Code incorrect"))
        assertTrue(issue is ServeurBesoLink.Issue.Refus)
        assertNull(tele.trouver(telephone.idLocal()))
        assertNull(telephone.trouver(tele.idLocal()))
        assertFalse(ecranTele.fins.single().first)
    }

    @Test
    fun troisMauvaisCodesBloquentLesDemandes() {
        repeat(3) { appairer { code -> autreCode(code) } }
        val (resultat, _) = appairer()
        assertTrue((resultat as ClientBesoLink.ResultatAppairage.Echec).message.contains("Trop d'essais"))
    }

    @Test
    fun appliFermeeSurLaTelePasDeCode() {
        val ecran = EcranTest(visible = false)
        val (resultat, _) = appairer(ecran = ecran) { throw AssertionError("aucun code ne doit être demandé") }
        assertTrue((resultat as ClientBesoLink.ResultatAppairage.Echec).message.contains("Ouvrez BesoPlayer"))
        assertNull(ecran.code.get())
    }

    @Test
    fun refusSurLaTeleArreteLaSaisie() {
        val (resultat, _) = connexion(serveurTele, ecranTele) { s ->
            clientTelephone.appairer(s.getInputStream().bufferedReader(), s.getOutputStream(), { s.close() }, { s.soTimeout = it }) { _, _ ->
                thread { attendre { ecranTele.refuser.get() }.invoke() }
                awaitCancellation()
            }
        }
        assertTrue((resultat as ClientBesoLink.ResultatAppairage.Echec).message.contains("refusée"))
        assertNull(telephone.trouver(tele.idLocal()))
        assertEquals("Demande refusée.", ecranTele.fins.single().second)
    }

    @Test
    fun annulationSurLeTelephone() {
        val (resultat, _) = appairer { null }
        assertEquals(ClientBesoLink.ResultatAppairage.Annule, resultat)
        assertNull(tele.trouver(telephone.idLocal()))
        assertTrue(ecranTele.fins.single().second.contains("annulée"))
    }

    @Test
    fun codeExpireRefuse() {
        val horloge = AtomicLong(1_000_000L)
        val serveur = ServeurBesoLink(tele, { "BRAVIA 4K" }, horloge = { horloge.get() })
        val (resultat, _) = appairer(serveur = serveur) { code ->
            horloge.addAndGet(ProtocoleBesoLink.DUREE_CODE_MS + 1_000L)
            code
        }
        assertTrue((resultat as ClientBesoLink.ResultatAppairage.Echec).message.contains("expiré"))
        assertNull(tele.trouver(telephone.idLocal()))
    }

    // --- Ce qu'un appareil non appairé ne peut plus faire ---

    @Test
    fun ordreSansAppairageRefuse() {
        val (envoi, issue) = envoyer("REMOTE OK")
        assertEquals(ClientBesoLink.Envoi.NonAppaire(tele.idLocal(), "BRAVIA 4K"), envoi)
        assertTrue(issue is ServeurBesoLink.Issue.Refus)
    }

    @Test
    fun ancienneVersionIgnoree() {
        // Une ancienne version écrit son ordre en clair sans lire l'accueil
        val (_, issue) = connexion(serveurTele, ecranTele) { s ->
            s.getOutputStream().write("BACKUP {\"accounts\":[]}\n".toByteArray())
            s.getOutputStream().flush()
            Thread.sleep(200)
        }
        assertTrue((issue as ServeurBesoLink.Issue.Refus).raison.contains("ancienne version"))
    }

    @Test
    fun faussesIdentiteRefusee() {
        appairer()
        // Un autre appareil qui reprend l'identifiant du téléphone, sans sa clé
        val (_, issue) = connexion(serveurTele, ecranTele) { s ->
            val entree = s.getInputStream().bufferedReader()
            val accueil = ProtocoleBesoLink.lireAccueil(entree.readLine())!!
            val faux = ProtocoleBesoLink.sceller(ByteArray(32), ProtocoleBesoLink.aad(accueil.idServeur, telephone.idLocal(), accueil.defi), "REMOTE OK")
            ProtocoleBesoLink.ecrire(s.getOutputStream(), "MSG ${telephone.idLocal()} $faux")
            assertEquals("INCONNU", entree.readLine())
        }
        assertTrue(issue is ServeurBesoLink.Issue.Refus)
    }

    @Test
    fun messageEnregistrePuisRenvoyeRefuse() {
        appairer()
        val cle = telephone.trouver(tele.idLocal())!!.cleOctets()
        var capture = ""
        // 1re connexion : un message valide, que quelqu'un enregistrerait sur le réseau
        val (_, premier) = connexion(serveurTele, ecranTele) { s ->
            val entree = s.getInputStream().bufferedReader()
            val accueil = ProtocoleBesoLink.lireAccueil(entree.readLine())!!
            capture = "MSG ${telephone.idLocal()} " + ProtocoleBesoLink.sceller(cle, ProtocoleBesoLink.aad(accueil.idServeur, telephone.idLocal(), accueil.defi), "REMOTE OK")
            ProtocoleBesoLink.ecrire(s.getOutputStream(), capture)
            assertEquals("OK", entree.readLine())
        }
        assertTrue(premier is ServeurBesoLink.Issue.Message)
        // 2e connexion : le même message renvoyé tel quel ne passe plus (nouveau défi)
        val (_, second) = connexion(serveurTele, ecranTele) { s ->
            val entree = s.getInputStream().bufferedReader()
            entree.readLine()
            ProtocoleBesoLink.ecrire(s.getOutputStream(), capture)
            assertEquals("INCONNU", entree.readLine())
        }
        assertTrue(second is ServeurBesoLink.Issue.Refus)
    }

    @Test
    fun chaqueAppareilResteDansSonRole() {
        appairer()
        // Le téléphone ne peut pas se faire passer pour la télé (état de lecture)
        val (envoi, _) = envoyer("STATE {}")
        assertEquals("INTERDIT", (envoi as ClientBesoLink.Envoi.Refuse).reponse)
        // La télé renvoie son état au téléphone, mais ne peut pas lui donner d'ordre
        val ecranTelephone = EcranTest()
        val serveurTelephone = ServeurBesoLink(telephone, { "S25 sebo1982" })
        val clientTele = ClientBesoLink(tele, { "BRAVIA 4K" })
        val (etat, recu) = envoyer("STATE {\"position\":5}", clientTele, serveurTelephone, ecranTelephone)
        assertEquals(ClientBesoLink.Envoi.Ok, etat)
        assertEquals("STATE {\"position\":5}", (recu as ServeurBesoLink.Issue.Message).ligne)
        val (ordre, _) = envoyer("PLAY {}", clientTele, serveurTelephone, ecranTelephone)
        assertEquals("INTERDIT", (ordre as ClientBesoLink.Envoi.Refuse).reponse)
    }

    @Test
    fun teleQuiOublieLeTelephoneDemandeUnNouvelAppairage() {
        appairer()
        tele.oublier(telephone.idLocal())
        val (envoi, _) = envoyer("REMOTE OK")
        assertTrue(envoi is ClientBesoLink.Envoi.NonAppaire)
    }

    @Test
    fun sauvegardeRefuseeQuandLAppliNestPasALecran() {
        appairer()
        ecranTele.recevoirSauvegarde = false
        val (sauvegarde, _) = envoyer("BACKUP {}")
        assertEquals("ECRAN", (sauvegarde as ClientBesoLink.Envoi.Refuse).reponse)
        val (touche, _) = envoyer("REMOTE OK")
        assertEquals(ClientBesoLink.Envoi.Ok, touche)
    }

    @Test
    fun grosseSauvegardeTransmiseEntiere() {
        appairer()
        val gros = "BACKUP {\"x\":\"" + "é".repeat(2_000_000) + "\"}"
        val (envoi, recu) = envoyer(gros)
        assertEquals(ClientBesoLink.Envoi.Ok, envoi)
        assertEquals(gros, (recu as ServeurBesoLink.Issue.Message).ligne)
    }

    // --- Briques ---

    @Test
    fun scelleOuvertSeulementAvecLaMemeCleEtLaMemeConnexion() {
        val cle = ByteArray(32) { 3 }
        val aad = ProtocoleBesoLink.aad("a".repeat(32), "b".repeat(32), "defi1")
        val scelle = ProtocoleBesoLink.sceller(cle, aad, "TEXT Bonjour « télé »")
        assertEquals("TEXT Bonjour « télé »", ProtocoleBesoLink.ouvrir(cle, aad, scelle))
        assertNull(ProtocoleBesoLink.ouvrir(cle, ProtocoleBesoLink.aad("a".repeat(32), "b".repeat(32), "defi2"), scelle))
        assertNull(ProtocoleBesoLink.ouvrir(ByteArray(32) { 4 }, aad, scelle))
        assertNull(ProtocoleBesoLink.ouvrir(cle, aad, "pas du base64 !"))
        val abime = scelle.substring(0, 20) + (if (scelle[20] == 'A') 'B' else 'A') + scelle.substring(21)
        assertNull(ProtocoleBesoLink.ouvrir(cle, aad, abime))
    }

    @Test
    fun accueilLuOuRejete() {
        val id = "0123456789abcdef0123456789abcdef"
        val a = ProtocoleBesoLink.lireAccueil(ProtocoleBesoLink.ligneAccueil(id, "ZGVmaQ==", "BRAVIA 4K GB"))
        assertNotNull(a)
        assertEquals("BRAVIA 4K GB", a!!.nomServeur)
        assertNull(ProtocoleBesoLink.lireAccueil(null))
        assertNull(ProtocoleBesoLink.lireAccueil("PLAY {}"))
        assertNull(ProtocoleBesoLink.lireAccueil("BESOLINK2 pasunid defi bm9t"))
    }

    @Test
    fun codesASixChiffres() {
        repeat(2_000) {
            val code = ProtocoleBesoLink.nouveauCode()
            assertTrue(ProtocoleBesoLink.codeValide(code))
        }
        assertFalse(ProtocoleBesoLink.codeValide("12345"))
        assertFalse(ProtocoleBesoLink.codeValide("12a456"))
    }
}
