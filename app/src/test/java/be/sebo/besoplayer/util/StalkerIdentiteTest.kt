package be.sebo.besoplayer.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Identité d'une box MAG pour un portail Stalker (06/12/2026) : sn, device_id, device_id2, stb_type.
 */
class StalkerIdentiteTest {

    @Test
    fun `tous les champs remplis donnent les parametres get_profile`() {
        val p = StalkerIdentite.parametresProfil("SN123", "DEV1", "DEV2", "MAG254")
        assertTrue(p.contains("&sn=SN123"))
        assertTrue(p.contains("&device_id=DEV1"))
        assertTrue(p.contains("&device_id2=DEV2"))
        assertTrue(p.contains("&stb_type=MAG254"))
    }

    @Test
    fun `aucun champ rempli donne une chaine vide (comportement d'avant)`() {
        assertEquals("", StalkerIdentite.parametresProfil("", "  ", null, ""))
    }

    @Test
    fun `seul le champ rempli apparait`() {
        assertEquals("&device_id=DEV1", StalkerIdentite.parametresProfil(null, "DEV1", null, null))
    }

    @Test
    fun `une valeur avec espace est encodee`() {
        val p = StalkerIdentite.parametresProfil("A B", null, null, null)
        assertTrue(p.contains("sn=A%20B") || p.contains("sn=A+B"))
    }

    @Test
    fun `modele par defaut MAG250 quand vide`() {
        assertEquals("MAG250", StalkerIdentite.modele(null))
        assertEquals("MAG250", StalkerIdentite.modele(" "))
        assertEquals("MAG254", StalkerIdentite.modele("MAG254"))
    }

    @Test
    fun `un autre modele que la MAG250 prend la signature relevee des MAG254, plus celle calculee du 6 decembre`() {
        val attendu = "Mozilla/5.0 (QtEmbedded; U; Linux; C) AppleWebKit/533.3 (KHTML, like Gecko) MAG200 stbapp ver: 4 rev: 1812 Mobile Safari/533.3"
        assertEquals(attendu, StalkerIdentite.userAgent("MAG254"))
        assertEquals(attendu, StalkerIdentite.userAgent("mag254"))
        assertEquals(attendu, StalkerIdentite.userAgent("MAG424"))
        assertFalse(StalkerIdentite.userAgent("MAG254").contains("rev: 254"))
    }

    @Test
    fun `user agent par defaut = signature reelle de la MAG250, mot pour mot comme avant`() {
        val avant = "Mozilla/5.0 (QtEmbedded; U; Linux; C) AppleWebKit/533.3 (KHTML, like Gecko) MAG200 stbapp ver: 2 rev: 250 Safari/533.3"
        assertEquals(avant, StalkerIdentite.userAgent(null))
        assertEquals(avant, StalkerIdentite.userAgent(""))
        assertEquals(avant, StalkerIdentite.userAgent("  "))
        assertEquals(avant, StalkerIdentite.userAgent("MAG250"))
        assertEquals(avant, StalkerIdentite.userAgent("mag250"))
    }

    @Test
    fun `sans identite, les en-tetes restent ceux d'avant`() {
        assertEquals("Model: MAG250; Link: WiFi", StalkerIdentite.xUserAgent(null))
        assertEquals("", StalkerIdentite.parametresProfil(null, null, null, null))
    }

    @Test
    fun `x user agent reprend le modele`() {
        assertEquals("Model: MAG250; Link: WiFi", StalkerIdentite.xUserAgent(null))
        assertEquals("Model: MAG322; Link: WiFi", StalkerIdentite.xUserAgent("MAG322"))
    }

    // 21/12/2026 : connexion annoncée, liste des modèles, agent personnalisé

    @Test
    fun `l'exemple de sebo1982 donne exactement Model MAG254 Link Ethernet`() {
        assertEquals("Model: MAG254; Link: Ethernet", StalkerIdentite.xUserAgent("MAG254", "Ethernet"))
        assertEquals("Model: MAG254; Link: Ethernet", StalkerIdentite.xUserAgent(" mag254 ", "ethernet"))
    }

    @Test
    fun `sans choix de connexion, le Wi-Fi d'avant reste`() {
        assertEquals("Model: MAG250; Link: WiFi", StalkerIdentite.xUserAgent(null, null))
        assertEquals("Model: MAG250; Link: WiFi", StalkerIdentite.xUserAgent("", " "))
        assertEquals("Model: MAG254; Link: WiFi", StalkerIdentite.xUserAgent("MAG254", "WiFi"))
        assertEquals("Model: MAG254; Link: WiFi", StalkerIdentite.xUserAgent("MAG254", "n'importe quoi"))
    }

    @Test
    fun `connexion enregistree seulement pour Ethernet`() {
        assertEquals("Ethernet", StalkerIdentite.lienEnregistre("Ethernet"))
        assertEquals("Ethernet", StalkerIdentite.lienEnregistre("ETHERNET"))
        assertNull(StalkerIdentite.lienEnregistre("WiFi"))
        assertNull(StalkerIdentite.lienEnregistre(""))
        assertNull(StalkerIdentite.lienEnregistre(null))
    }

    @Test
    fun `la liste commence par la MAG250 et contient la MAG254`() {
        assertEquals("MAG250", StalkerIdentite.MODELES.first())
        assertTrue(StalkerIdentite.MODELES.contains("MAG254"))
        assertEquals(StalkerIdentite.MODELES.size, StalkerIdentite.MODELES.distinct().size)
    }

    @Test
    fun `modele de la liste ecrit comme dans la liste, autre modele tel qu'ecrit sans point-virgule`() {
        assertEquals("MAG254", StalkerIdentite.modeleEnregistre(" mag254 "))
        assertEquals("MAG540", StalkerIdentite.modeleEnregistre("MAG540"))
        assertNull(StalkerIdentite.modeleEnregistre("  "))
        assertEquals("MAG254", StalkerIdentite.modele("mag254"))
        assertEquals("MAG540", StalkerIdentite.modele("MAG;540"))
        assertEquals("MAG250", StalkerIdentite.modele(";"))
    }

    @Test
    fun `un modele ecrit en minuscules garde l'agent de la MAG250`() {
        assertEquals(StalkerIdentite.UA_MAG250, StalkerIdentite.userAgent("mag250", null))
        assertEquals(StalkerIdentite.UA_MAG250, StalkerIdentite.userAgent(null, "   "))
    }

    @Test
    fun `l'agent personnalise passe avant celui du modele, mot pour mot`() {
        val perso = "Mozilla/5.0 (QtEmbedded; U; Linux; C) AppleWebKit/533.3 (KHTML, like Gecko) MAG200 stbapp ver: 4 rev: 2721 Mobile Safari/533.3"
        assertEquals(perso, StalkerIdentite.userAgent("MAG254", perso))
        assertEquals(perso, StalkerIdentite.userAgent(null, "  $perso  "))
    }

    @Test
    fun `l'agent colle avec User-Agent devant ou entre guillemets est nettoye`() {
        assertEquals("Foo/1.0 (MAG254)", StalkerIdentite.agentPropre("User-Agent: Foo/1.0 (MAG254)"))
        assertEquals("Foo/1.0", StalkerIdentite.agentPropre("user-agent:Foo/1.0"))
        assertEquals("Foo/1.0", StalkerIdentite.agentPropre("\"Foo/1.0\""))
    }

    @Test
    fun `l'agent ne garde que ce qu'un en-tete accepte`() {
        assertEquals("Foo 1.0", StalkerIdentite.agentPropre("Foo\n1.0"))
        assertEquals("Mdle", StalkerIdentite.agentPropre("Mødèle"))
        assertNull(StalkerIdentite.agentPropre("éàù"))
        assertNull(StalkerIdentite.agentPropre(null))
        StalkerIdentite.agentPropre("A\u0000B\tC")!!.forEach { assertTrue(it in ' '..'~') }
    }

    @Test
    fun `changer le modele, la connexion ou l'agent change l'empreinte de la session`() {
        val base = StalkerIdentite.Identite(stbType = "MAG254")
        assertEquals(base.empreinte(), StalkerIdentite.Identite(stbType = "mag254").empreinte())
        assertEquals(base.empreinte(), StalkerIdentite.Identite(stbType = "MAG254", lien = "WiFi").empreinte())
        assertNotEquals(base.empreinte(), base.copy(lien = "Ethernet").empreinte())
        assertNotEquals(base.empreinte(), base.copy(stbType = "MAG322").empreinte())
        assertNotEquals(base.empreinte(), base.copy(agent = "Foo/1.0").empreinte())
        assertNotEquals(base.empreinte(), base.copy(sn = "SN1").empreinte())
    }

    @Test
    fun `un compte sans aucune option garde la meme empreinte qu'un compte en MAG250 Wi-Fi`() {
        assertEquals(
            StalkerIdentite.Identite().empreinte(),
            StalkerIdentite.Identite(stbType = "MAG250", lien = "WiFi").empreinte()
        )
    }
}
