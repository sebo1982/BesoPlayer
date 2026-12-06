package be.sebo.besoplayer.util

import org.junit.Assert.assertEquals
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
    fun `user agent cale sur le modele`() {
        val ua = StalkerIdentite.userAgent("MAG254")
        assertTrue(ua.contains("MAG254"))
        assertTrue(ua.contains("rev: 254"))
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
}
