package be.sebo.besoplayer.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MiseAJourTest {

    private val empreinte = "646db8d10595a9dff075cf14f883a516a03f4f05d23da56b7173e2489bcc41f1"

    // Calquée sur la réponse réelle de l'API (11/12/2026, alors pour sebo1982/BesoPlayer-app), raccourcie ; adresses
    // passées au dépôt du code sebo1982/BesoPlayer le 15/12/2026 (1.0.19), même forme de réponse.
    private fun reponse(
        etiquette: String = "v1.0.12-20261211",
        prerelease: Boolean = false,
        draft: Boolean = false,
        nomFichier: String = "BesoPlayer.apk",
        adresse: String = "https://github.com/sebo1982/BesoPlayer/releases/download/v1.0.12-20261211/BesoPlayer.apk",
        taille: Long = 12742145,
        digest: String? = "sha256:$empreinte"
    ) = """
        {
          "url": "https://api.github.com/repos/sebo1982/BesoPlayer/releases/1",
          "tag_name": "$etiquette",
          "target_commitish": "main",
          "name": "BesoPlayer 1.0.12 du 11/12/2026",
          "draft": $draft,
          "prerelease": $prerelease,
          "assets": [
            {
              "name": "$nomFichier",
              "content_type": "application/vnd.android.package-archive",
              "size": $taille,
              ${if (digest != null) "\"digest\": \"$digest\"," else ""}
              "browser_download_url": "$adresse"
            }
          ],
          "body": "Nouveautés de la 1.0.12"
        }
    """.trimIndent()

    @Test
    fun lit_la_publication_reelle() {
        val p = MiseAJour.lirePublication(reponse())
        assertNotNull(p)
        p!!
        assertEquals("1.0.12", p.numero)
        assertEquals("v1.0.12-20261211", p.etiquette)
        assertEquals("BesoPlayer 1.0.12 du 11/12/2026", p.titre)
        assertEquals(12742145L, p.taille)
        assertEquals(empreinte, p.sha256)
        assertTrue(p.adresse.startsWith(MiseAJour.DEBUT_ADRESSE_FICHIER))
    }

    @Test
    fun refuse_pre_version_brouillon_et_reponse_illisible() {
        assertNull(MiseAJour.lirePublication(reponse(prerelease = true)))
        assertNull(MiseAJour.lirePublication(reponse(draft = true)))
        assertNull(MiseAJour.lirePublication("pas du json"))
        assertNull(MiseAJour.lirePublication(""))
        assertNull(MiseAJour.lirePublication(null))
        assertNull(MiseAJour.lirePublication("[1,2,3]"))
    }

    @Test
    fun refuse_un_autre_fichier_ou_un_autre_depot() {
        assertNull(MiseAJour.lirePublication(reponse(nomFichier = "Autre.apk")))
        assertNull(MiseAJour.lirePublication(reponse(adresse = "https://exemple.com/BesoPlayer.apk")))
        assertNull(MiseAJour.lirePublication(reponse(adresse = "https://github.com/quelquun/BesoPlayer/releases/download/v1/BesoPlayer.apk")))
        assertNull(MiseAJour.lirePublication(reponse(taille = MiseAJour.TAILLE_MAX + 1)))
    }

    @Test
    fun source_le_depot_du_code_plus_l_ancien_depot_de_l_appli() {
        // 15/12/2026 : les mises à jour partent du dépôt du code, rendu public ; l'ancien dépôt BesoPlayer-app reste
        // public en archive (dernière version : la 1.0.19), mais ses fichiers ne sont plus acceptés.
        assertEquals("https://api.github.com/repos/sebo1982/BesoPlayer/releases/latest", MiseAJour.ADRESSE_DERNIERE)
        assertNull(MiseAJour.lirePublication(reponse(adresse = "https://github.com/sebo1982/BesoPlayer-app/releases/download/v1.0.18-20261214/BesoPlayer.apk")))
        assertNull(MiseAJour.lirePublication(reponse(adresse = "https://github.com/sebo1982/BesoPlayerX/releases/download/v1/BesoPlayer.apk")))
        assertNotNull(MiseAJour.lirePublication(reponse(adresse = "https://github.com/sebo1982/BesoPlayer/releases/download/v1.0.19-20261215/BesoPlayer.apk")))
    }

    @Test
    fun sans_empreinte_publiee_la_publication_reste_lisible() {
        val p = MiseAJour.lirePublication(reponse(digest = null))
        assertNotNull(p)
        assertNull(p!!.sha256)
        assertNull(MiseAJour.lirePublication(reponse(digest = "md5:abc"))!!.sha256)
    }

    @Test
    fun numero_tire_de_l_etiquette() {
        assertEquals("1.0.13", MiseAJour.numeroEtiquette("v1.0.13-20261212"))
        assertEquals("0.96", MiseAJour.numeroEtiquette("v0.96-beta-20261125"))
        assertEquals("1.0", MiseAJour.numeroEtiquette("v1.0-20261126"))
        assertEquals("2.1.0", MiseAJour.numeroEtiquette("2.1.0"))
        assertNull(MiseAJour.numeroEtiquette("latest"))
    }

    @Test
    fun comparaison_chiffre_par_chiffre() {
        assertTrue(MiseAJour.comparer("1.0.10", "1.0.9") > 0)
        assertTrue(MiseAJour.comparer("1.0.13", "1.0.12") > 0)
        assertTrue(MiseAJour.comparer("1.1", "1.0.99") > 0)
        assertEquals(0, MiseAJour.comparer("1.0", "1.0.0"))
        assertTrue(MiseAJour.comparer("1.0.12", "1.0.13") < 0)
    }

    @Test
    fun seulement_plus_recente_jamais_un_retour_en_arriere() {
        assertTrue(MiseAJour.estPlusRecente("1.0.13", "1.0.12"))
        assertFalse(MiseAJour.estPlusRecente("1.0.12", "1.0.12"))
        assertFalse(MiseAJour.estPlusRecente("1.0.11", "1.0.12"))
        // Une version d'essai numérotée plus haut que la publiée ne redescend pas
        assertFalse(MiseAJour.estPlusRecente("1.0.12", "1.0.13"))
    }

    @Test
    fun passage_de_1_0_20_a_1_2_0() {
        // 15/12/2026 : la version qui suit la 1.0.20 (installée seulement sur un téléphone d'essai) est publiée en 1.2.0.
        assertEquals("1.2.0", MiseAJour.numeroEtiquette("v1.2.0-20261215"))
        assertTrue(MiseAJour.estPlusRecente("1.2.0", "1.0.20"))
        assertTrue(MiseAJour.estPlusRecente("1.2.0", "1.0.19"))
        assertTrue(MiseAJour.estPlusRecente("1.2.0", "1.0.9"))
        assertFalse(MiseAJour.estPlusRecente("1.0.20", "1.2.0"))
        assertFalse(MiseAJour.estPlusRecente("1.2.0", "1.2.0"))
        assertEquals("BesoPlayer est passé en version 1.2.0", MiseAJour.messageApres("1.0.20", "1.2.0"))
    }

    @Test
    fun empreinte_publiee() {
        assertEquals(empreinte, MiseAJour.empreinteDepuisDigest("sha256:${empreinte.uppercase()}"))
        assertNull(MiseAJour.empreinteDepuisDigest("sha256:1234"))
        assertNull(MiseAJour.empreinteDepuisDigest("sha512:$empreinte"))
        assertTrue(MiseAJour.empreinteConforme(empreinte, empreinte.uppercase()))
        assertFalse(MiseAJour.empreinteConforme(empreinte, "0".repeat(64)))
        assertTrue(MiseAJour.empreinteConforme(null, "0".repeat(64)))
    }

    @Test
    fun controle_toutes_les_6_heures() {
        val t = 1_765_400_000_000L
        assertTrue(MiseAJour.doitVerifier(0L, t))
        assertFalse(MiseAJour.doitVerifier(t, t + 60_000))
        assertFalse(MiseAJour.doitVerifier(t, t + MiseAJour.INTERVALLE_MS - 1))
        assertTrue(MiseAJour.doitVerifier(t, t + MiseAJour.INTERVALLE_MS))
        // Horloge revenue en arrière (portable resté sans courant) : on contrôle
        assertTrue(MiseAJour.doitVerifier(t, t - 1000))
    }

    private fun geste(
        auto: Boolean = true,
        prete: Boolean = true,
        lecture: Boolean = false,
        visible: Boolean = false,
        sansConfirmation: Boolean = true,
        demandeRecente: Boolean = false
    ) = MiseAJour.geste(auto, prete, lecture, visible, sansConfirmation, demandeRecente)

    @Test
    fun jamais_pendant_une_lecture_ni_reglage_coupe() {
        assertEquals(MiseAJour.Geste.RIEN, geste(lecture = true))
        assertEquals(MiseAJour.Geste.RIEN, geste(lecture = true, sansConfirmation = false, visible = true))
        assertEquals(MiseAJour.Geste.RIEN, geste(auto = false))
        assertEquals(MiseAJour.Geste.RIEN, geste(prete = false))
    }

    @Test
    fun sans_confirmation_seulement_appli_quittee() {
        assertEquals(MiseAJour.Geste.INSTALLER_SANS_ECRAN, geste(visible = false))
        // Pas sous les doigts : l'appli se fermerait en s'installant
        assertEquals(MiseAJour.Geste.RIEN, geste(visible = true))
        // Refusée dans Play Protect il y a moins de 6 h : pas de nouvelle fenêtre à chaque tour
        assertEquals(MiseAJour.Geste.RIEN, geste(visible = false, demandeRecente = true))
    }

    @Test
    fun avec_confirmation_seulement_appli_ouverte_et_pas_trop_souvent() {
        assertEquals(MiseAJour.Geste.DEMANDER_A_L_ECRAN, geste(sansConfirmation = false, visible = true))
        assertEquals(MiseAJour.Geste.RIEN, geste(sansConfirmation = false, visible = false))
        assertEquals(MiseAJour.Geste.RIEN, geste(sansConfirmation = false, visible = true, demandeRecente = true))
    }

    @Test
    fun textes_des_reglages() {
        assertEquals("Aucune recherche pour l'instant", MiseAJour.texteEtat(MiseAJour.Etat.Inconnu, null, true))
        assertEquals("BesoPlayer est à jour (vérifié le 11/12 à 16:40)", MiseAJour.texteEtat(MiseAJour.Etat.AJour(1L), "11/12 à 16:40", true))
        assertEquals("Téléchargement de la version 1.0.13… 45 %", MiseAJour.texteEtat(MiseAJour.Etat.Telechargement("1.0.13", 45), null, true))
        assertEquals("Version 1.0.13 prête à installer", MiseAJour.texteEtat(MiseAJour.Etat.Prete("1.0.13"), null, false))
        assertTrue(MiseAJour.texteEtat(MiseAJour.Etat.Prete("1.0.13"), null, true).contains("quand vous quitterez BesoPlayer"))
    }

    @Test
    fun message_apres_une_mise_a_jour() {
        assertEquals("BesoPlayer est passé en version 1.0.13", MiseAJour.messageApres("1.0.12", "1.0.13"))
        // Première ouverture avec la mise à jour automatique : rien à dire
        assertNull(MiseAJour.messageApres(null, "1.0.13"))
        assertNull(MiseAJour.messageApres("1.0.13", "1.0.13"))
    }
}
