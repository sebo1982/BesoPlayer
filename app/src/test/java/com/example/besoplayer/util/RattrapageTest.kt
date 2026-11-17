package com.example.besoplayer.util

import com.example.besoplayer.util.Rattrapage.Demande
import com.example.besoplayer.util.Rattrapage.Fournisseur
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.TimeZone

/**
 * Émission du dimanche 15/11/2026 de 20:00 à 21:00, heure de Bruxelles (19:00 à 20:00 UTC),
 * demandée le lundi 16/11/2026 à 10:00, heure de Bruxelles (09:00 UTC).
 */
class RattrapageTest {

    private val bruxelles = TimeZone.getTimeZone("Europe/Brussels")
    private val debut = 1794769200L * 1000
    private val fin = 1794772800L * 1000
    private val maintenant = 1794819600L * 1000

    private fun demande(
        url: String,
        mode: String? = null,
        modele: String? = null,
        fournisseur: Fournisseur = Fournisseur.M3U,
        urlCompte: String? = null,
        utilisateur: String = "",
        motDePasse: String = "",
        fuseauServeur: TimeZone? = null
    ) = Demande(url, mode, modele, fournisseur, urlCompte, utilisateur, motDePasse, debut, fin, maintenant, fuseauServeur, bruxelles)

    // --- Comportements gardés à l'identique ---

    @Test
    fun stalker_inchange() {
        val url = "stalker://http://portail.example/c/|00:1A:79:00:00:01|ffmpeg http://localhost/ch/123|123"
        assertEquals(
            "stalker://http://portail.example/c/|00:1A:79:00:00:01|ffmpeg http://localhost/ch/123|123|archive|1794769200|3600",
            Rattrapage.adresse(demande(url, mode = "default", fournisseur = Fournisseur.STALKER))
        )
    }

    @Test
    fun stalker_mal_forme_ne_plante_plus() {
        assertNull(Rattrapage.adresse(demande("stalker://abc|def", fournisseur = Fournisseur.STALKER)))
    }

    @Test
    fun modele_complet_et_marqueurs_d_avant() {
        val modele = "http://arch.example/{Y}/{m}/{d}/{H}-{M}-{S}.ts?s=\${start}&u={utc}&e=\${end}&ue={utcend}" +
            "&d=\${duration}&dd={duration}&o=\${offset}&oo={offset}&t=\${timestamp}&n=\${now}"
        assertEquals(
            "http://arch.example/2026/11/15/20-00-00.ts?s=1794769200&u=1794769200&e=1794772800&ue=1794772800" +
                "&d=3600&dd=3600&o=50400&oo=50400&t=1794819600&n=1794819600",
            Rattrapage.adresse(demande("http://tv.example/ch/1.ts", mode = "default", modele = modele))
        )
    }

    @Test
    fun modele_commencant_par_point_d_interrogation_ajoute_a_la_chaine() {
        assertEquals(
            "http://tv.example/ch/1.m3u8?utc=1794769200&lutc=1794819600",
            Rattrapage.adresse(demande("http://tv.example/ch/1.m3u8", mode = "append", modele = "?utc={utc}&lutc={lutc}"))
        )
    }

    @Test
    fun identifiants_et_numero_du_flux() {
        assertEquals(
            "http://a.example/tv/u1/p1/555/1794769200",
            Rattrapage.adresse(
                demande(
                    "http://a.example/live/u1/p1/555.ts", mode = "default",
                    modele = "http://a.example/tv/\${username}/\${password}/{id}/\${start}", utilisateur = "u1", motDePasse = "p1"
                )
            )
        )
    }

    @Test
    fun m3u_avec_identifiants_dans_l_adresse_inchange() {
        assertEquals(
            "http://m.example:8000/timeshift/u2/p2/60/2026-11-15:20-00/42.ts",
            Rattrapage.adresse(demande("http://m.example:8000/play?username=u2&password=p2&stream_id=42", mode = "default"))
        )
    }

    // --- Ce qui marche désormais ---

    @Test
    fun modele_relatif_commencant_par_esperluette_ajoute_a_la_chaine() {
        assertEquals(
            "http://tv.example/ch/1?token=a&start=1794769200&dur=3600",
            Rattrapage.adresse(demande("http://tv.example/ch/1?token=a", mode = "append", modele = "&start={utc}&dur={duration}"))
        )
    }

    @Test
    fun marqueurs_avec_format_et_diviseur() {
        assertEquals(
            "http://a.example/x?from=2026-11-15T20:00:00&min=60&ago=14&fin=20261115210000",
            Rattrapage.adresse(
                demande(
                    "http://tv.example/ch/1", mode = "default",
                    modele = "http://a.example/x?from={utc:Y-m-dTH:M:S}&min={duration:60}&ago={offset:3600}&fin=\${end:YmdHMS}"
                )
            )
        )
    }

    @Test
    fun mode_shift_sans_et_avec_parametres() {
        assertEquals(
            "http://tv.example/ch/1.m3u8?utc=1794769200&lutc=1794819600",
            Rattrapage.adresse(demande("http://tv.example/ch/1.m3u8", mode = "shift"))
        )
        assertEquals(
            "http://tv.example/ch/1.m3u8?token=a&utc=1794769200&lutc=1794819600",
            Rattrapage.adresse(demande("http://tv.example/ch/1.m3u8?token=a", mode = "timeshift"))
        )
    }

    @Test
    fun mode_flussonic() {
        assertEquals(
            "http://list.tv:8888/325/mono-timeshift_rel-50400.m3u8?token=secret",
            Rattrapage.adresse(demande("http://list.tv:8888/325/mono.m3u8?token=secret", mode = "fs"))
        )
        assertEquals(
            "http://list.tv:8888/325/timeshift_rel-50400.m3u8?token=secret",
            Rattrapage.adresse(demande("http://list.tv:8888/325/index.m3u8?token=secret", mode = "flussonic"))
        )
        assertEquals(
            "http://list.tv:8888/325/timeshift_abs-1794769200.ts?token=secret",
            Rattrapage.adresse(demande("http://list.tv:8888/325/mpegts?token=secret", mode = "flussonic"))
        )
    }

    @Test
    fun mode_xc_depuis_l_adresse_de_la_chaine() {
        assertEquals(
            "http://list.tv:8080/timeshift/my@account.xc/my_password/60/2026-11-15:20-00/1477.ts",
            Rattrapage.adresse(demande("http://list.tv:8080/my@account.xc/my_password/1477", mode = "xc"))
        )
        assertEquals(
            "http://list.tv:8080/timeshift/my@account.xc/my_password/60/2026-11-15:20-00/1477.m3u8",
            Rattrapage.adresse(demande("http://list.tv:8080/live/my@account.xc/my_password/1477.m3u8", mode = "xc"))
        )
    }

    @Test
    fun compte_xtream_a_l_heure_du_serveur() {
        val chaine = "http://srv.example:8080/live/user/pass/1477.ts"
        val compte = "http://srv.example:8080/get.php?username=user&password=pass"
        assertEquals(
            "http://srv.example:8080/timeshift/user/pass/60/2026-11-15:20-00/1477.ts",
            Rattrapage.adresse(
                demande(
                    chaine, mode = "default", fournisseur = Fournisseur.XTREAM, urlCompte = compte, utilisateur = "user",
                    motDePasse = "pass", fuseauServeur = TimeZone.getTimeZone("Europe/Amsterdam")
                )
            )
        )
        // Serveur réglé en heure universelle : même adresse qu'avant le lot 4b2
        assertEquals(
            "http://srv.example:8080/timeshift/user/pass/60/2026-11-15:19-00/1477.ts",
            Rattrapage.adresse(
                demande(
                    chaine, mode = "default", fournisseur = Fournisseur.XTREAM, urlCompte = compte, utilisateur = "user",
                    motDePasse = "pass", fuseauServeur = TimeZone.getTimeZone("UTC")
                )
            )
        )
        // Fuseau du serveur inconnu : heure de l'appareil
        assertEquals(
            "http://srv.example:8080/timeshift/user/pass/60/2026-11-15:20-00/1477.ts",
            Rattrapage.adresse(
                demande(chaine, mode = "default", fournisseur = Fournisseur.XTREAM, urlCompte = compte, utilisateur = "user", motDePasse = "pass")
            )
        )
    }

    @Test
    fun m3u_annoncee_sans_modele_a_l_adresse_de_type_xtream() {
        assertEquals(
            "http://x.example:8080/timeshift/u/p/60/2026-11-15:20-00/99.ts",
            Rattrapage.adresse(demande("http://x.example:8080/u/p/99", mode = "default"))
        )
    }

    @Test
    fun rien_a_construire() {
        assertNull(Rattrapage.adresse(demande("http://tv.example/ch/1.ts", mode = "default")))
        assertNull(Rattrapage.adresse(demande("http://192.168.1.10/1:0:19:1:2:3:0:0:0:", fournisseur = Fournisseur.ENIGMA)))
        assertNull(Rattrapage.adresse(demande("http://srv/live/u/p/1.ts", fournisseur = Fournisseur.XTREAM, urlCompte = "")))
    }

    // --- Outils ---

    @Test
    fun fuseau_du_serveur() {
        assertEquals("Europe/Amsterdam", Rattrapage.fuseauDuServeur("Europe/Amsterdam", null, null)?.id)
        assertEquals(3600000, Rattrapage.fuseauDuServeur("Pas/UnFuseau", "2026-11-16 10:00:00", 1794819600L)?.rawOffset)
        assertEquals(-18000000, Rattrapage.fuseauDuServeur(null, "2026-11-16 04:00:12", 1794819600L)?.rawOffset)
        assertNull(Rattrapage.fuseauDuServeur(null, null, null))
        assertNull(Rattrapage.fuseauDuServeur("", "n'importe quoi", 1794819600L))
    }

    @Test
    fun adresse_de_base_et_parametres() {
        assertEquals("http://h.example", Rattrapage.adresseDeBase("http://h.example:80/x/y"))
        assertEquals("https://h.example:8443", Rattrapage.adresseDeBase("https://h.example:8443/a?b=c"))
        assertNull(Rattrapage.adresseDeBase(""))
        assertEquals("a b", Rattrapage.parametre("http://h/p?x=1&nom=a+b&y", "nom"))
        assertEquals("", Rattrapage.parametre("http://h/p?x=1&y", "y"))
        assertNull(Rattrapage.parametre("http://h/p", "x"))
        assertEquals("42", Rattrapage.identifiantFlux("http://h/play?stream_id=42&id=7"))
        assertEquals("1477", Rattrapage.identifiantFlux("http://h/live/u/p/1477.ts"))
        assertEquals("0", Rattrapage.identifiantFlux("http://h/live/u/p/abc.ts"))
    }
}
