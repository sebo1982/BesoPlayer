package be.sebo.besoplayer.util

import java.net.URLEncoder

/**
 * Identité d'une box MAG pour un portail Stalker/Ministra (06/12/2026).
 *
 * Champs facultatifs par compte. Tous vides = comportement d'avant (seule la MAC est envoyée).
 * sn / device_id / device_id2 / stb_type partent dans la requête get_profile du handshake ;
 * stb_type pilote aussi le User-Agent (une box MAG250 et une MAG254 ne s'annoncent pas pareil).
 *
 * Fonctions pures, sans état, pour être testables sans réseau.
 */
object StalkerIdentite {

    const val STB_DEFAUT = "MAG250"

    data class Identite(
        val sn: String? = null,
        val deviceId: String? = null,
        val deviceId2: String? = null,
        val stbType: String? = null
    )

    /** Nettoie une valeur : null si vide/blanche, sinon rognée. */
    fun propre(valeur: String?): String? = valeur?.trim()?.takeIf { it.isNotBlank() }

    /** Modèle de box effectif : le stb_type du compte, sinon MAG250. */
    fun modele(stbType: String?): String = propre(stbType) ?: STB_DEFAUT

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
     * User-Agent d'une box MAG : la signature réelle de la MAG250 quand aucun modèle n'est choisi (ou MAG250),
     * sinon une signature calée sur le modèle choisi (ex. MAG254 -> "MAG254 … rev: 254").
     */
    fun userAgent(stbType: String?): String {
        val modele = modele(stbType)
        if (modele.equals(STB_DEFAUT, ignoreCase = true)) return UA_MAG250
        val rev = Regex("(\\d{3})").find(modele)?.value ?: "250"
        return "Mozilla/5.0 (QtEmbedded; U; Linux; C) AppleWebKit/533.3 (KHTML, like Gecko) " +
            "$modele stbapp ver: 2 rev: $rev Safari/533.3"
    }

    /** En-tête X-User-Agent : "Model: MAG250; Link: WiFi". */
    fun xUserAgent(stbType: String?): String = "Model: ${modele(stbType)}; Link: WiFi"
}
