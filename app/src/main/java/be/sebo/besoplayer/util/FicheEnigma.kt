package be.sebo.besoplayer.util

import java.net.URLEncoder

/**
 * Lecture des réponses d'un serveur Enigma (enigma2.php d'un panneau Xtream Codes) pour remplir les fiches.
 *
 * Constaté le 23/11/2026 sur le serveur de Sébastien (réponses relues, identifiants masqués) :
 * - films (get_vod_streams) : <description> en base64, des lignes « CLÉ: valeur » (YOUTUBE_TRAILER, GENRE, PLOT,
 *   CAST, RATING, DIRECTOR, RELEASEDATE, TMDB_ID, DURATION_SECS, DURATION, BITRATE) ;
 * - séries (get_series) : ni image ni description ; <playlist_url> = …&type=get_seasons&series_id=N ;
 * - saisons (get_seasons) : titres « Season N », <playlist_url> = …&type=get_series_streams&series_id=N&season=S ;
 * - épisodes (get_series_streams) : titres « 01x01 - Nom », <desc_image> = affiche de la série,
 *   <stream_url> = …/series/<utilisateur>/<mot de passe>/<numéro>.<extension>, description vide.
 * Le même serveur refuse player_api.php (« UDONTHAVEACCESS ») : pas de voie Xtream pour ce compte.
 */
object FicheEnigma {

    private val REGEX_LIGNE = Regex("([A-Z][A-Z_]{1,29}):\\s?(.*)")
    private val REGEX_NOMBRE = Regex("\\d{1,3}")

    /** Lignes « CLÉ: valeur » d'une description décodée ; une ligne sans clé prolonge la valeur précédente. */
    fun lireDescription(texte: String?): Map<String, String> {
        if (texte.isNullOrBlank()) return emptyMap()
        val res = LinkedHashMap<String, String>()
        var cle: String? = null
        for (ligne in texte.lines()) {
            val propre = ligne.trim()
            val m = REGEX_LIGNE.matchEntire(propre)
            if (m != null) {
                cle = m.groupValues[1]
                res[cle] = m.groupValues[2].trim()
            } else if (cle != null && propre.isNotEmpty()) {
                res[cle] = (res[cle].orEmpty() + " " + propre).trim()
            }
        }
        return res
    }

    /**
     * Numéro TheMovieDB d'une description (« TMDB_ID: 281957 ») ; null s'il manque ou vaut 0.
     * Sans motif ni découpage : appelé pour chaque film d'une liste (71 531 dans « All » le 23/11/2026).
     */
    fun numeroTmdb(texte: String?): String? {
        if (texte.isNullOrEmpty()) return null
        val i = texte.indexOf("TMDB_ID:")
        if (i < 0) return null
        var k = i + "TMDB_ID:".length
        while (k < texte.length && (texte[k] == ' ' || texte[k] == '\t')) k++
        val debut = k
        while (k < texte.length && texte[k].isDigit()) k++
        val n = texte.substring(debut, k).trimStart('0')
        return n.ifEmpty { null }
    }

    /** Valeur d'un paramètre d'une adresse (« season » de …&season=2), sans tenir compte de la casse. */
    fun parametre(adresse: String?, nom: String): String? {
        if (adresse.isNullOrBlank() || !adresse.contains('?')) return null
        return adresse.substringAfter('?').split('&')
            .firstOrNull { it.substringBefore('=').equals(nom, ignoreCase = true) && it.contains('=') }
            ?.substringAfter('=')
            ?.takeIf { it.isNotBlank() }
    }

    /** Numéro d'une saison : celui de son adresse (« season=2 »), sinon le nombre de son titre (« Season 2 »). */
    fun numeroSaison(titre: String?, adresse: String?): String? {
        val depuisAdresse = parametre(adresse, "season")
        if (depuisAdresse != null && depuisAdresse.all { it.isDigit() }) return depuisAdresse.trimStart('0').ifEmpty { "0" }
        val m = titre?.let { REGEX_NOMBRE.find(it) } ?: return null
        return m.value.trimStart('0').ifEmpty { "0" }
    }

    /** Numéro d'un flux : …/series/u/p/4397.mkv donne « 4397 » ; null si le dernier morceau n'est pas un nombre. */
    fun numeroFlux(adresse: String?): String? {
        if (adresse.isNullOrBlank()) return null
        val dernier = adresse.substringBefore('?').trimEnd('/').substringAfterLast('/').substringBefore('.')
        return dernier.takeIf { it.isNotEmpty() && it.all { c -> c.isDigit() } }
    }

    /**
     * Adresse d'une demande au serveur, sur le modèle de celles qu'il donne lui-même
     * (…/enigma2.php?username=…&password=…&type=…&series_id=…). Identifiants encodés.
     */
    fun adresse(compte: String, utilisateur: String, motDePasse: String, type: String, vararg parametres: Pair<String, String>): String {
        val sb = StringBuilder(compte.substringBefore('?'))
            .append("?username=").append(encoder(utilisateur))
            .append("&password=").append(encoder(motDePasse))
            .append("&type=").append(encoder(type))
        parametres.forEach { (k, v) -> sb.append('&').append(k).append('=').append(encoder(v)) }
        return sb.toString()
    }

    /** Titre affiché d'une saison, en français comme pour les autres comptes. */
    fun titreSaison(numero: String): String = "Saison $numero"

    private fun encoder(s: String): String = URLEncoder.encode(s, "UTF-8")
}
