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
    private fun objet(
        etiquette: String = "v1.0.12-20261211",
        prerelease: Boolean = false,
        draft: Boolean = false,
        nomFichier: String = "BesoPlayer.apk",
        adresse: String = "https://github.com/sebo1982/BesoPlayer/releases/download/v1.0.12-20261211/BesoPlayer.apk",
        taille: Long = 12742145,
        digest: String? = "sha256:$empreinte",
        corps: String = """Nouveautés de la 1.0.12 :\n- Les vidéos passent en paysage sur le téléphone.\n\nLien de téléchargement : https://github.com/sebo1982/BesoPlayer/releases/latest/download/BesoPlayer.apk"""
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
          "body": "$corps"
        }
    """.trimIndent()

    private fun reponse(
        etiquette: String = "v1.0.12-20261211",
        prerelease: Boolean = false,
        draft: Boolean = false,
        nomFichier: String = "BesoPlayer.apk",
        adresse: String = "https://github.com/sebo1982/BesoPlayer/releases/download/v1.0.12-20261211/BesoPlayer.apk",
        taille: Long = 12742145,
        digest: String? = "sha256:$empreinte"
    ) = objet(etiquette, prerelease, draft, nomFichier, adresse, taille, digest)

    // Texte réel de la publication 1.2.0 (lu sur GitHub le 16/12/2026), lien et empreinte compris
    private val texte120 = """
        Nouveautés de la 1.2.0 :
        - Sur téléphone, pincez la vidéo à 2 doigts pour zoomer de 100 % à 400 %, et déplacez l'image avec les 2 mêmes doigts.
        - Un petit cran se fait sentir quand l'image remplit juste l'écran, pour couper les bandes noires d'un coup. Le repère « Zoom 150 % » s'affiche pendant le geste.
        - Le zoom revient à 100 % à chaque nouvelle chaîne ou vidéo, et quand vous changez de format d'image.
        - Pendant le pincement, rien d'autre ne réagit : ni changement de chaîne, ni volume, ni luminosité. À un doigt, tout marche comme avant.
        - Les sous-titres gardent leur place et leur taille pendant le zoom.
        - Rien ne change sur Android TV. Comptes, profils, réglages et progressions sont gardés.

        Les appareils en 1.0.13 ou plus récente se mettent à jour seuls (contrôle toutes les 6 h ; Réglages > À propos > « Rechercher une mise à jour » pour ne pas attendre). Sinon, installez-la par-dessus votre version actuelle.

        Lien de téléchargement, toujours la dernière version : https://github.com/sebo1982/BesoPlayer/releases/latest/download/BesoPlayer.apk

        Pour Android 7 et plus récent, téléphones et Android TV.
        Empreinte SHA-256 du fichier : 8917B2D438D14DA2378CB241FBB1C8A4BE85DFC47F080B1E762D24D3DA5919CF
    """.trimIndent()

    // Début réel de la publication 1.0.18 (lu sur GitHub le 16/12/2026) : une ligne technique, pas une note
    private val texte118 = "Version finale signée de BesoPlayer 1.0.18 (be.sebo.besoplayer), construite le 14/12/2026 à partir de la version a885991.\n\nEmpreinte SHA-256 du fichier : 5E9CC4A9"

    private fun publication(numero: String, note: List<String> = listOf("Nouveauté de la $numero")) = MiseAJour.Publication(
        numero = numero,
        etiquette = "v$numero-20261216",
        titre = "BesoPlayer $numero",
        adresse = MiseAJour.DEBUT_ADRESSE_FICHIER + "v$numero-20261216/BesoPlayer.apk",
        taille = 12_791_401L,
        sha256 = null,
        note = note
    )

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
        // La note : la liste sous « Nouveautés de la … : », sans le lien qui suit
        assertEquals(listOf("Les vidéos passent en paysage sur le téléphone."), p.note)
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
        assertEquals("https://github.com/sebo1982/BesoPlayer/releases/latest", MiseAJour.ADRESSE_PAGE_DERNIERE)
        assertEquals("https://api.github.com/repos/sebo1982/BesoPlayer/releases?per_page=15", MiseAJour.ADRESSE_LISTE)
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
    fun controle_a_l_ouverture_au_plus_toutes_les_15_minutes() {
        val t = 1_765_400_000_000L
        assertTrue(MiseAJour.doitControler(0L, t))
        assertFalse(MiseAJour.doitControler(t, t + 60_000))
        assertFalse(MiseAJour.doitControler(t, t + MiseAJour.PAUSE_CONTROLE_MS - 1))
        assertTrue(MiseAJour.doitControler(t, t + MiseAJour.PAUSE_CONTROLE_MS))
        // Horloge revenue en arrière (appareil resté sans courant) : on contrôle
        assertTrue(MiseAJour.doitControler(t, t - 1000))
    }

    @Test
    fun plus_tard_jusqu_au_lendemain() {
        val jour = 20_438L
        assertFalse(MiseAJour.reportee(0L, jour))
        assertTrue(MiseAJour.reportee(jour, jour))
        assertFalse(MiseAJour.reportee(jour, jour + 1))
        // Horloge revenue en arrière : pas bloquée
        assertFalse(MiseAJour.reportee(jour, jour - 1))
    }

    @Test
    fun renvoi_de_la_page_derniere_version() {
        // Renvoi réel constaté le 16/12/2026 : 302 vers l'étiquette de la 1.2.0
        val e = MiseAJour.etiquetteDepuisRenvoi("https://github.com/sebo1982/BesoPlayer/releases/tag/v1.2.0-20261215")
        assertEquals("v1.2.0-20261215", e)
        assertEquals("1.2.0", MiseAJour.numeroEtiquette(e!!))
        assertEquals("v1.2.1-20261216", MiseAJour.etiquetteDepuisRenvoi("/sebo1982/BesoPlayer/releases/tag/v1.2.1-20261216"))
        // Ailleurs que ce dépôt, ou pas une étiquette : refusé
        assertNull(MiseAJour.etiquetteDepuisRenvoi("https://github.com/sebo1982/BesoPlayer-app/releases/tag/v1.0.19-20261215"))
        assertNull(MiseAJour.etiquetteDepuisRenvoi("https://github.com/sebo1982/BesoPlayer/releases"))
        assertNull(MiseAJour.etiquetteDepuisRenvoi("https://exemple.com/sebo1982/BesoPlayer/releases/tag/v9.9.9"))
        assertNull(MiseAJour.etiquetteDepuisRenvoi(null))
    }

    @Test
    fun note_tiree_du_texte_reel_de_la_1_2_0() {
        val note = MiseAJour.noteDeVersion(texte120)
        assertEquals(6, note.size)
        assertTrue(note[0].startsWith("Sur téléphone, pincez la vidéo"))
        assertEquals("Rien ne change sur Android TV. Comptes, profils, réglages et progressions sont gardés.", note[5])
        // Ni le titre, ni le lien, ni l'empreinte
        assertFalse(note.any { it.startsWith("Nouveautés") || "https://" in it || "SHA-256" in it })
    }

    @Test
    fun pas_de_note_pour_les_publications_techniques_d_avant_la_1_0_19() {
        assertTrue(MiseAJour.noteDeVersion(texte118).isEmpty())
        assertTrue(MiseAJour.noteDeVersion("").isEmpty())
        assertTrue(MiseAJour.noteDeVersion(null).isEmpty())
        assertTrue(MiseAJour.noteDeVersion("Nouveautés de la 1.0.12").isEmpty())
    }

    @Test
    fun note_titre_seul_puis_liste_et_mise_en_forme_retiree() {
        val corps = "## Nouveautés\n\n- **Le zoom** : pincez la vidéo\n* Voir [le guide](https://exemple.com) pour `tout`\n\nEmpreinte : 1234"
        assertEquals(listOf("Le zoom : pincez la vidéo", "Voir le guide pour tout"), MiseAJour.noteDeVersion(corps))
        // Une ligne d'introduction avant la note est sautée
        assertEquals(listOf("Un point"), MiseAJour.noteDeVersion("Publication du 16/12\n\nNouveautés de la 1.2.1 :\n- Un point"))
    }

    @Test
    fun note_limitee_en_points() {
        val corps = "Nouveautés de la 2.0 :\n" + (1..20).joinToString("\n") { "- Point $it" }
        val note = MiseAJour.noteDeVersion(corps)
        assertEquals(MiseAJour.NOTE_MAX_POINTS, note.size)
        assertEquals("Point 1", note.first())
    }

    @Test
    fun liste_des_versions_et_la_plus_recente() {
        val json = "[" + listOf(
            objet(etiquette = "v1.2.0-20261215", adresse = MiseAJour.DEBUT_ADRESSE_FICHIER + "v1.2.0-20261215/BesoPlayer.apk"),
            objet(etiquette = "v1.3.0-20261220", prerelease = true, adresse = MiseAJour.DEBUT_ADRESSE_FICHIER + "v1.3.0-20261220/BesoPlayer.apk"),
            objet(etiquette = "v1.2.1-20261216", adresse = MiseAJour.DEBUT_ADRESSE_FICHIER + "v1.2.1-20261216/BesoPlayer.apk"),
            objet(etiquette = "v1.0.19-20261215", nomFichier = "Autre.apk")
        ).joinToString(",") + "]"
        val liste = MiseAJour.lireListe(json)
        assertEquals(listOf("1.2.0", "1.2.1"), liste.map { it.numero })
        assertEquals("1.2.1", MiseAJour.plusRecente(liste)?.numero)
        assertTrue(MiseAJour.lireListe("{}").isEmpty())
        assertTrue(MiseAJour.lireListe(null).isEmpty())
        assertNull(MiseAJour.plusRecente(emptyList()))
    }

    @Test
    fun nouveautes_depuis_la_version_de_l_appareil() {
        val liste = listOf(
            publication("1.0.18", note = emptyList()),
            publication("1.0.19"),
            publication("1.2.0"),
            publication("1.2.1"),
            publication("1.2.2")
        )
        // Appareil en 1.0.18 : la plus récente d'abord, la 1.0.18 (sans note) n'y est pas
        assertEquals(listOf("1.2.2", "1.2.1", "1.2.0", "1.0.19"), MiseAJour.nouveautes(liste, "1.0.18").map { it.numero })
        // Appareil à jour : rien
        assertTrue(MiseAJour.nouveautes(liste, "1.2.2").isEmpty())
        // Après l'installation de la 1.2.1 depuis la 1.2.0 : seulement la 1.2.1
        assertEquals(listOf("1.2.1"), MiseAJour.nouveautes(liste, depuis = "1.2.0", jusqua = "1.2.1").map { it.numero })
        // Au plus 5 versions
        val longue = (1..9).map { publication("2.0.$it") }
        assertEquals(MiseAJour.NOTE_MAX_VERSIONS, MiseAJour.nouveautes(longue, "1.0").size)
        assertEquals("2.0.9", MiseAJour.nouveautes(longue, "1.0").first().numero)
    }

    @Test
    fun note_apres_mise_a_jour_seulement_si_pas_deja_vue() {
        // Arrivée par l'ancienne mise à jour ou à la main : la note est montrée
        assertTrue(MiseAJour.noteApresAMontrer("1.2.0", "1.2.1", null))
        assertTrue(MiseAJour.noteApresAMontrer("1.2.0", "1.2.1", "1.2.0"))
        // Déjà lue dans la fenêtre de proposition : pas deux fois
        assertFalse(MiseAJour.noteApresAMontrer("1.2.0", "1.2.1", "1.2.1"))
        // Première ouverture, ou même version
        assertFalse(MiseAJour.noteApresAMontrer(null, "1.2.1", null))
        assertFalse(MiseAJour.noteApresAMontrer("1.2.1", "1.2.1", null))
    }

    @Test
    fun texte_avant_installation() {
        // Téléphone Android 12+ autorisé, notifications permises (S25)
        assertEquals(
            "BesoPlayer va se fermer quelques secondes pour s'installer. Une notification vous permettra ensuite de le rouvrir.",
            MiseAJour.texteInstallation(sansConfirmation = true, sdk = 37, tele = false, notifications = true)
        )
        // Télé Android 9 (Bravia) : confirmation d'Android, puis réouverture seule
        assertEquals(
            "Android va vous demander de confirmer avec « Installer ». BesoPlayer se rouvrira ensuite tout seul.",
            MiseAJour.texteInstallation(sansConfirmation = false, sdk = 28, tele = true, notifications = true)
        )
        // Box Android 11 : pas de réouverture seule
        assertTrue(MiseAJour.texteInstallation(false, 30, tele = true, notifications = true).endsWith("Rouvrez ensuite BesoPlayer."))
        // Notifications coupées sur un téléphone
        assertTrue(MiseAJour.texteInstallation(true, 34, tele = false, notifications = false).endsWith("Rouvrez ensuite BesoPlayer."))
    }

    @Test
    fun taille_en_mo() {
        assertEquals("12,2 Mo", MiseAJour.texteTaille(12_791_401L))
        assertEquals("", MiseAJour.texteTaille(0L))
    }

    @Test
    fun textes_des_reglages() {
        assertEquals("Aucune recherche pour l'instant", MiseAJour.texteEtat(MiseAJour.Etat.Inconnu, null))
        assertEquals("BesoPlayer est à jour (vérifié le 11/12 à 16:40)", MiseAJour.texteEtat(MiseAJour.Etat.AJour(1L), "11/12 à 16:40"))
        assertEquals("Téléchargement de la version 1.0.13… 45 %", MiseAJour.texteEtat(MiseAJour.Etat.Telechargement("1.0.13", 45), null))
        assertEquals("Version 1.0.13 prête à installer", MiseAJour.texteEtat(MiseAJour.Etat.Prete("1.0.13"), null))
        assertEquals("Version 1.2.1 disponible", MiseAJour.texteEtat(MiseAJour.Etat.Disponible("1.2.1"), null))
        // Plus jamais « quand vous quitterez BesoPlayer » : rien ne s'installe appli fermée
        assertFalse(MiseAJour.texteEtat(MiseAJour.Etat.Prete("1.0.13"), null).contains("quitterez"))
    }

    @Test
    fun message_apres_une_mise_a_jour() {
        assertEquals("BesoPlayer est passé en version 1.0.13", MiseAJour.messageApres("1.0.12", "1.0.13"))
        // Première ouverture avec la mise à jour automatique : rien à dire
        assertNull(MiseAJour.messageApres(null, "1.0.13"))
        assertNull(MiseAJour.messageApres("1.0.13", "1.0.13"))
    }
}
