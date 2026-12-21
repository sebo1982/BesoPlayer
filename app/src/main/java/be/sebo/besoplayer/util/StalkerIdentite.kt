package be.sebo.besoplayer.util

import java.net.URLEncoder

/**
 * Identité d'une box MAG pour un portail Stalker/Ministra (06/12/2026, complétée le 21/12/2026).
 *
 * Champs facultatifs par compte. Tous vides = comportement d'avant (seule la MAC est envoyée, MAG250, Wi-Fi).
 * sn / device_id / device_id2 / stb_type partent dans la requête get_profile du handshake ;
 * stb_type pilote aussi le User-Agent et l'en-tête X-User-Agent (« Model: MAG254; Link: Ethernet »).
 *
 * 21/12/2026 (sebo1982 : « modifier l'agent et le type de connection … ex : MAG254 et link: Ethernet ») :
 * - le modèle se choisit dans une liste ([MODELES]) ou s'écrit (« Autre ») ;
 * - la connexion annoncée se choisit : Wi-Fi (défaut, comme avant) ou Ethernet (avant : « Link: WiFi » figé) ;
 * - un agent personnalisé, s'il est rempli, remplace le User-Agent du modèle, mot pour mot.
 *
 * Fonctions pures, sans état, pour être testables sans réseau.
 */
object StalkerIdentite {

    const val STB_DEFAUT = "MAG250"

    /** Modèles proposés dans la liste du compte (le premier est celui d'avant, par défaut). */
    val MODELES = listOf(
        "MAG250", "MAG254", "MAG256", "MAG322", "MAG324", "MAG349", "MAG351", "MAG420", "MAG424", "MAG520", "MAG524"
    )

    /** Connexion annoncée dans X-User-Agent : « Link: WiFi » (défaut, comme avant le 21/12/2026) ou « Link: Ethernet ». */
    const val LIEN_WIFI = "WiFi"
    const val LIEN_ETHERNET = "Ethernet"

    data class Identite(
        val sn: String? = null,
        val deviceId: String? = null,
        val deviceId2: String? = null,
        val stbType: String? = null,
        val lien: String? = null,
        val agent: String? = null
    ) {
        /**
         * Résumé de tout ce que la box annonce au portail. Une session obtenue avec une autre empreinte n'est pas
         * réutilisée : changer le modèle, la connexion ou l'agent d'un compte refait l'identification.
         */
        fun empreinte(): String = listOf(
            propre(sn).orEmpty(), propre(deviceId).orEmpty(), propre(deviceId2).orEmpty(),
            StalkerIdentite.modele(stbType), StalkerIdentite.lien(lien), StalkerIdentite.userAgent(stbType, agent)
        ).joinToString("|").hashCode().toString()
    }

    /** Nettoie une valeur : null si vide/blanche, sinon rognée. */
    fun propre(valeur: String?): String? = valeur?.trim()?.takeIf { it.isNotBlank() }

    /** Seulement ce qu'un en-tête HTTP accepte (ASCII imprimable) : OkHttp refuse le reste et la demande échouerait. */
    private fun imprimable(valeur: String): String = valeur.filter { it in ' '..'~' }

    /**
     * Modèle de box effectif : le stb_type du compte écrit comme dans la liste (« mag254 » -> « MAG254 »), un autre
     * modèle tel qu'écrit (sans « ; », qui couperait l'en-tête), sinon MAG250.
     */
    fun modele(stbType: String?): String {
        val v = propre(stbType) ?: return STB_DEFAUT
        MODELES.firstOrNull { it.equals(v, ignoreCase = true) }?.let { return it }
        return propre(imprimable(v).replace(";", "")) ?: STB_DEFAUT
    }

    /** Modèle à enregistrer sur le compte : null si vide (défaut), le nom de la liste si connu, sinon tel qu'écrit. */
    fun modeleEnregistre(stbType: String?): String? {
        val v = propre(stbType) ?: return null
        return MODELES.firstOrNull { it.equals(v, ignoreCase = true) } ?: v
    }

    /** Connexion annoncée : Ethernet si c'est le choix du compte, sinon Wi-Fi (comme avant). */
    fun lien(valeur: String?): String =
        if (propre(valeur)?.equals(LIEN_ETHERNET, ignoreCase = true) == true) LIEN_ETHERNET else LIEN_WIFI

    /** Connexion à enregistrer sur le compte : « Ethernet », ou null pour le Wi-Fi par défaut. */
    fun lienEnregistre(valeur: String?): String? = if (lien(valeur) == LIEN_ETHERNET) LIEN_ETHERNET else null

    /**
     * Agent personnalisé nettoyé : sans « User-Agent: » ni guillemets collés avec, seulement de l'ASCII imprimable
     * (un retour à la ligne ou un caractère accentué ferait échouer la demande), null si rien ne reste.
     */
    fun agentPropre(valeur: String?): String? {
        var v = propre(valeur) ?: return null
        v = imprimable(v.replace('\n', ' ').replace('\r', ' ').replace('\t', ' '))
        v = v.trim().replace(Regex("(?i)^user-agent\\s*:\\s*"), "").trim()
        v = v.removeSurrounding("\"").removeSurrounding("'").trim()
        return v.takeIf { it.isNotBlank() }
    }

    /**
     * Suffixe de requête à coller dans l'URL get_profile :
     * "&sn=...&device_id=...&device_id2=...&stb_type=..." (seuls les champs remplis, valeurs encodées).
     * Vide si aucun champ n'est rempli.
     */
    fun parametresProfil(sn: String?, deviceId: String?, deviceId2: String?, stbType: String?): String {
        val sb = StringBuilder()
        fun ajoute(cle: String, valeur: String?) {
            val v = propre(valeur) ?: return
            sb.append("&").append(cle).append("=").append(URLEncoder.encode(v, "UTF-8"))
        }
        ajoute("sn", sn)
        ajoute("device_id", deviceId)
        ajoute("device_id2", deviceId2)
        ajoute("stb_type", stbType)
        return sb.toString()
    }

    /**
     * User-Agent réel d'une box MAG250 (inchangé depuis avant le 06/12/2026) : le logiciel de la MAG250 s'annonce
     * « MAG200 stbapp ver: 2 rev: 250 », avec « Model: MAG250 » dans X-User-Agent. C'est la signature attendue par
     * les portails ; un compte sans modèle choisi (ou MAG250) l'envoie mot pour mot, comme avant.
     */
    const val UA_MAG250 = "Mozilla/5.0 (QtEmbedded; U; Linux; C) AppleWebKit/533.3 (KHTML, like Gecko) MAG200 stbapp ver: 2 rev: 250 Safari/533.3"

    /**
     * User-Agent des lecteurs qui se présentent en MAG254 (« Model: MAG254; Link: Ethernet »), relevé le 21/12/2026 dans
     * le module Stalker de Kodi (github.com/esxbr/plugin.video.stalker, load_channels.py) : le logiciel « stbapp » des
     * box MAG s'annonce « MAG200 » quel que soit le modèle, ici en version 4. Il remplace la signature calculée le
     * 06/12/2026 pour les autres modèles (« MAG254 stbapp ver: 2 rev: 254 »), qu'aucune box connue n'envoie.
     * Les autres modèles de la liste le prennent aussi (pas de signature vérifiée propre à chacun) : un fournisseur
     * qui en exige une autre se règle par l'agent personnalisé.
     */
    const val UA_MAG254 = "Mozilla/5.0 (QtEmbedded; U; Linux; C) AppleWebKit/533.3 (KHTML, like Gecko) MAG200 stbapp ver: 4 rev: 1812 Mobile Safari/533.3"

    /**
     * User-Agent envoyé au portail : l'agent personnalisé du compte s'il est rempli, sinon la signature réelle de la
     * MAG250 quand aucun modèle n'est choisi (ou MAG250), sinon celle des MAG254 ([UA_MAG254]).
     */
    fun userAgent(stbType: String?, agentPerso: String? = null): String {
        agentPropre(agentPerso)?.let { return it }
        return if (modele(stbType) == STB_DEFAUT) UA_MAG250 else UA_MAG254
    }

    /** En-tête X-User-Agent : "Model: MAG250; Link: WiFi" par défaut, "Model: MAG254; Link: Ethernet" si choisi. */
    fun xUserAgent(stbType: String?, lien: String? = null): String =
        "Model: ${modele(stbType)}; Link: ${StalkerIdentite.lien(lien)}"
}
