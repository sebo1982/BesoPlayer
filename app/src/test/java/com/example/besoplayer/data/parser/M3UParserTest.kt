package com.example.besoplayer.data.parser

import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Listes M3U « bizarres », telles qu'on les reçoit des fournisseurs ou qu'on les enregistre sous Windows. */
class M3UParserTest {

    private fun lire(texte: String) = M3UParser.parse(texte.lineSequence())

    @Test
    fun listeSimple() {
        val items = lire(
            "#EXTM3U\n" +
                "#EXTINF:-1 tvg-id=\"tf1.fr\" tvg-logo=\"http://logo/tf1.png\" group-title=\"France\",TF1 HD\n" +
                "http://serveur/live/1.ts"
        )
        assertEquals(1, items.size)
        val tf1 = items[0]
        assertEquals("TF1 HD", tf1.title)
        assertEquals("http://serveur/live/1.ts", tf1.url)
        assertEquals("tf1.fr", tf1.tvgId)
        assertEquals("http://logo/tf1.png", tf1.logo)
        assertEquals("France", tf1.group)
    }

    @Test
    fun virguleDansLeTitre() {
        val items = lire("#EXTINF:-1 group-title=\"Films\",Je vais bien, ne t'en fais pas (2006)\nhttp://s/movie/1.mkv")
        assertEquals("Je vais bien, ne t'en fais pas (2006)", items[0].title)
    }

    @Test
    fun virguleSansAttributs() {
        assertEquals("Bonjour, la France", lire("#EXTINF:-1,Bonjour, la France\nhttp://s/1.ts")[0].title)
    }

    @Test
    fun virguleDansUnAttributEntreGuillemets() {
        val items = lire("#EXTINF:-1 tvg-name=\"Bonjour, la France\" group-title=\"Infos, Direct\",Bonjour la France\nhttp://s/2.ts")
        assertEquals("Bonjour la France", items[0].title)
        assertEquals("Infos, Direct", items[0].group)
    }

    @Test
    fun marqueInvisibleEnTeteDeFichier() {
        val items = lire("\uFEFF#EXTM3U\n#EXTINF:-1,Chaîne A\nhttp://s/a.ts\n#EXTINF:-1,Chaîne B\nhttp://s/b.ts")
        assertEquals(2, items.size)
        assertEquals("Chaîne A", items[0].title)
        // Même identifiant qu'avant la correction (la marque occupait le rang 0) : favoris et historique gardés.
        assertEquals("m3u_1_${"http://s/a.ts".hashCode()}", items[0].id)
    }

    @Test
    fun identifiantsInchangesSansMarque() {
        val items = lire("#EXTM3U\n#EXTINF:-1,A\nhttp://s/a.ts\n#EXTINF:-1,B\nhttp://s/b.ts")
        assertEquals("m3u_0_${"http://s/a.ts".hashCode()}", items[0].id)
        assertEquals("m3u_1_${"http://s/b.ts".hashCode()}", items[1].id)
    }

    @Test
    fun attributsDansLeDesordreEtEnMajuscules() {
        val c = lire("#EXTINF:-1 catchup-days=\"3\" Group-Title=\"Sport\" tvg-ID=\"sport1\" catchup=\"default\",Sport 1\nhttp://s/s1.ts")[0]
        assertEquals("default", c.catchup)
        assertEquals(3, c.catchupDays)
        assertEquals("Sport", c.group)
        assertEquals("sport1", c.tvgId)
    }

    @Test
    fun replaySansDureeDonneSeptJours() {
        val c = lire("#EXTINF:-1 catchup=\"default\" catchup-source=\"?utc={utc}\",Replay\nhttp://s/r.ts")[0]
        assertEquals(7, c.catchupDays)
        assertEquals("?utc={utc}", c.catchupSource)
    }

    @Test
    fun guillemetsSimplesEtValeursSansGuillemets() {
        val c = lire("#EXTINF:-1 tvg-logo='http://l/x.png' group-title=Musique,Radio X\nhttp://s/x.mp3")[0]
        assertEquals("http://l/x.png", c.logo)
        assertEquals("Musique", c.group)
        assertEquals("Radio X", c.title)
    }

    @Test
    fun finsDeLigneWindowsLignesVidesEtOptions() {
        val items = lire("#EXTM3U\r\n\r\n#EXTINF:-1 group-title=\"A\",Un\r\n#EXTVLCOPT:http-user-agent=Test\r\nhttp://s/1.ts\r\n\r\n")
        assertEquals(1, items.size)
        assertEquals("Un", items[0].title)
        assertEquals("http://s/1.ts", items[0].url)
    }

    @Test
    fun adressesSansDescription() {
        val items = lire("#EXTM3U\nhttp://s/1.ts\nhttp://s/2.ts")
        assertEquals(listOf("Chaîne 1", "Chaîne 2"), items.map { it.title })
        assertEquals("Général", items[0].group)
    }

    @Test
    fun titreVideRepliSurTvgName() {
        assertEquals("France 2", lire("#EXTINF:-1 tvg-name=\"France 2\",\nhttp://s/f2.ts")[0].title)
    }

    @Test
    fun descriptionEnMinuscules() {
        val c = lire("#extinf:-1 group-title=\"X\",Petit\nhttp://s/p.ts")[0]
        assertEquals("Petit", c.title)
        assertEquals("X", c.group)
    }

    @Test
    fun guillemetsMalFermesNeBloquentRien() {
        val items = lire("#EXTINF:-1 tvg-name=\"Sans fin group-title=\"Y\",Titre\nhttp://s/t.ts\n#EXTINF:-1,Suivante\nhttp://s/u.ts")
        assertEquals(2, items.size)
        assertTrue(items[0].title.isNotBlank())
        assertEquals("Suivante", items[1].title)
    }

    @Test
    fun attributEcritDansLeTitreIgnore() {
        assertFalse(lire("#EXTINF:-1 group-title=\"Musique\",Le titre radio=\"true\"\nhttp://s/m.ts")[0].isRadio)
    }

    @Test
    fun radioEtContenuAdulte() {
        val items = lire("#EXTINF:-1 radio=\"true\",Radio A\nhttp://s/r.mp3\n#EXTINF:-1 group-title=\"XXX 18+\",Film\nhttp://s/f.ts")
        assertTrue(items[0].isRadio)
        assertTrue(items[1].isLocked)
        assertFalse(items[0].isLocked)
    }

    @Test
    fun identifiantsTmdbEtImdbNeDebordentPas() {
        val items = lire("#EXTINF:-1 tmdb-id=\"123\" imdb_id=\"tt0111161\",Film\nhttp://s/1.mkv\n#EXTINF:-1,Autre\nhttp://s/2.mkv")
        assertEquals("123", items[0].tmdbId)
        assertEquals("tt0111161", items[0].imdbId)
        assertNull(items[1].tmdbId)
        assertNull(items[1].imdbId)
    }

    @Test
    fun grandeListeLueVite() {
        val texte = buildString {
            appendLine("#EXTM3U")
            repeat(50_000) {
                appendLine("#EXTINF:-1 tvg-id=\"c$it\" tvg-logo=\"http://l/$it.png\" group-title=\"G${it % 50}\",Chaîne n°$it")
                appendLine("http://s/live/$it.ts")
            }
        }
        val debut = System.nanoTime()
        val items = lire(texte)
        val ms = (System.nanoTime() - debut) / 1_000_000
        assertEquals(50_000, items.size)
        assertTrue("trop lent : $ms ms", ms < 5_000)
    }

    @Test
    fun apercuDUnePetiteListeSansLaConsommer() {
        val source = Buffer().writeUtf8("#EXTM3U\n#EXTINF:-1,A\nhttp://s/a.ts\n")
        assertTrue(M3UParser.ressembleAUneListe(M3UParser.apercu(source)))
        assertEquals("#EXTM3U", source.readUtf8Line())
    }

    @Test
    fun apercuLimiteAHuitKo() {
        val source = Buffer().writeUtf8("#EXTM3U\n" + "x".repeat(20_000))
        assertEquals(8192, M3UParser.apercu(source).length)
    }

    @Test
    fun reconnaissanceDUneListe() {
        assertTrue(M3UParser.ressembleAUneListe("#EXTINF:-1,A\nhttp://s/a.ts"))
        assertTrue(M3UParser.ressembleAUneListe("\uFEFF#extm3u\n"))
        assertFalse(M3UParser.ressembleAUneListe("<html><body>Accès refusé</body></html>"))
    }
}
