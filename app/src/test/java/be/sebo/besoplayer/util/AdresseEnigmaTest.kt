package be.sebo.besoplayer.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Connexions Enigma (22/11/2026) : ports d'un décodeur de nouveau réglables, serveur de fournisseur à part.
 */
class AdresseEnigmaTest {

    private fun ok(r: AdresseEnigma.Resultat) = r as AdresseEnigma.Resultat.Ok
    private fun erreur(r: AdresseEnigma.Resultat) = (r as AdresseEnigma.Resultat.Erreur).message

    @Test
    fun `decodeur avec ses ports, au format deja lu par le lecteur`() {
        val r = ok(AdresseEnigma.decodeur("192.168.1.50", "8080", "8002", false))
        assertEquals("enigma2://192.168.1.50:8080?streamPort=8002&transcode=false", r.urlCompte)
        assertEquals("http://192.168.1.50:8080/web/deviceinfo", r.urlTest)
        assertFalse(r.serveur)
    }

    @Test
    fun `decodeur sans ports saisis prend 80 et 8001, comme avant`() {
        val r = ok(AdresseEnigma.decodeur("192.168.1.50", "", "", true))
        assertEquals("enigma2://192.168.1.50:80?streamPort=8001&transcode=true", r.urlCompte)
    }

    @Test
    fun `adresse ecrite avec http, barre finale ou chemin`() {
        assertEquals(
            "enigma2://vuplus.local:80?streamPort=8001&transcode=false",
            ok(AdresseEnigma.decodeur(" http://vuplus.local/web/ ", "80", "8001", false)).urlCompte
        )
    }

    @Test
    fun `port ecrit dans l'adresse compte quand le champ est reste a 80`() {
        assertEquals(
            "enigma2://192.168.1.50:8080?streamPort=8001&transcode=false",
            ok(AdresseEnigma.decodeur("192.168.1.50:8080", "80", "8001", false)).urlCompte
        )
        // Le champ rempli autrement gagne
        assertEquals(
            "enigma2://192.168.1.50:81?streamPort=8001&transcode=false",
            ok(AdresseEnigma.decodeur("192.168.1.50:8080", "81", "8001", false)).urlCompte
        )
    }

    @Test
    fun `ports invalides refuses avec un message clair`() {
        assertTrue(erreur(AdresseEnigma.decodeur("192.168.1.50", "API", "8001", false)).startsWith("Port Web invalide"))
        assertTrue(erreur(AdresseEnigma.decodeur("192.168.1.50", "80", "70000", false)).startsWith("Port Stream invalide"))
        assertTrue(erreur(AdresseEnigma.decodeur("192.168.1.50", "0", "8001", false)).startsWith("Port Web invalide"))
        assertEquals("Adresse IP obligatoire", erreur(AdresseEnigma.decodeur("  ", "80", "8001", false)))
    }

    @Test
    fun `l'ancienne fenetre donnait IP deux-points API, plus possible`() {
        // Avant : adresse IP sans http + port web force a "API" => "enigma2://192.168.1.50:API?…"
        val r = ok(AdresseEnigma.serveur("192.168.1.50", "seb", "x"))
        assertEquals("http://192.168.1.50/enigma2.php", r.urlCompte)
        assertTrue(r.serveur)
    }

    @Test
    fun `serveur de fournisseur, script ajoute s'il manque, parametres retires`() {
        assertEquals("http://iptv.example.com:8080/enigma2.php", ok(AdresseEnigma.serveur("http://iptv.example.com:8080/", "u", "p")).urlCompte)
        assertEquals("https://iptv.example.com/enigma2.php", ok(AdresseEnigma.serveur("https://iptv.example.com/enigma2.php?username=u&password=p", "u", "p")).urlCompte)
        assertEquals(
            "http://iptv.example.com/enigma2.php?username=u&password=p&type=get_live_categories",
            ok(AdresseEnigma.serveur("iptv.example.com", "u", "p")).urlTest
        )
        assertEquals("URL du serveur obligatoire", erreur(AdresseEnigma.serveur(" ", "u", "p")))
    }

    @Test
    fun `relire un decodeur enregistre pour la fenetre de modification`() {
        val d = AdresseEnigma.lireDecodeur("enigma2://192.168.1.50:8080?streamPort=8002&transcode=true")!!
        assertEquals(AdresseEnigma.Decodeur("192.168.1.50", "8080", "8002", true), d)
        // Sans port ni paramètres : valeurs par défaut (avant : « -1 » affiché comme port web)
        assertEquals(AdresseEnigma.Decodeur("box", "80", "8001", false), AdresseEnigma.lireDecodeur("enigma2://box"))
        assertNull(AdresseEnigma.lireDecodeur("http://iptv.example.com/enigma2.php"))
    }

    @Test
    fun `aller-retour, relire puis reconstruire redonne la meme adresse`() {
        val url = "enigma2://192.168.1.50:8080?streamPort=8002&transcode=false"
        val d = AdresseEnigma.lireDecodeur(url)!!
        assertEquals(url, ok(AdresseEnigma.decodeur(d.hote, d.portWeb, d.portStream, d.transcodage)).urlCompte)
    }

    @Test
    fun `serveur reconnu a son script`() {
        assertTrue(AdresseEnigma.estServeur("http://iptv.example.com/enigma2.php"))
        assertFalse(AdresseEnigma.estServeur("enigma2://192.168.1.50:80?streamPort=8001&transcode=false"))
    }
}
