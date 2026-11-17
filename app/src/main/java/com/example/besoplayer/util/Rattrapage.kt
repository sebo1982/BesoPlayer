package com.example.besoplayer.util

import java.net.URLDecoder
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Rattrapage (replay) : construit l'adresse qui rejoue une émission passée.
 * Sorti de PlayerViewModel le 16/11/2026 (lot 4b2). Aucune dépendance Android : tout se teste sur le PC.
 *
 * Ordre suivi (celui d'avant, complété) :
 * 1. Stalker (adresse stalker://) : demande d'archive transmise au portail, format inchangé.
 * 2. Modèle catchup-source de la chaîne : adresse complète, ou ajoutée à l'adresse de la chaîne si elle est relative.
 * 3. Modes M3U sans modèle (référence : client IPTV Simple de Kodi) : shift et timeshift, flussonic et fs, xc.
 * 4. Compte Xtream : adresse timeshift à l'heure du serveur (avant : heure universelle, d'où un décalage).
 * 5. Liste M3U avec username= et password= dans l'adresse : adresse timeshift à l'heure de l'appareil (inchangé).
 * 6. Chaîne M3U annoncée en rattrapage, sans modèle, mais à l'adresse de type Xtream : adresse timeshift.
 */
object Rattrapage {

    enum class Fournisseur { M3U, XTREAM, STALKER, ENIGMA }

    data class Demande(
        val urlChaine: String,
        val mode: String?,
        val modele: String?,
        val fournisseur: Fournisseur,
        val urlCompte: String?,
        val utilisateur: String,
        val motDePasse: String,
        val debutMs: Long,
        val finMs: Long,
        val maintenantMs: Long,
        val fuseauServeur: TimeZone? = null,
        val fuseauAppareil: TimeZone = TimeZone.getDefault()
    )

    private val marqueur = Regex("""\$?\{([A-Za-z][A-Za-z-]*)(?::([^\}]*))?\}""")
    private val absolue = Regex("""^[A-Za-z][A-Za-z0-9+.-]*://""")
    private val flussonicPrecis = Regex("""^(https?://[^/]+)/(.*)/([^/]*)(mpegts|\.m3u8)(\?.+=.+)?$""")
    private val flussonicLarge = Regex("""^(https?://[^/]+)/(.*)/([^?]*)(\?.+=.+)?$""")
    private val adresseXc = Regex("""^(https?://[^/]+)/(?:live/)?([^/]+)/([^/]+)/(\d+)(\.[A-Za-z0-9]+)?$""")

    fun adresse(d: Demande): String? {
        val url = d.urlChaine.trim()
        if (url.startsWith("stalker://")) return adresseStalker(url, d)
        val mode = d.mode?.trim()?.lowercase(Locale.ROOT).orEmpty()
        val modele = d.modele?.trim().orEmpty()

        if (modele.isNotEmpty()) {
            val complet = if (absolue.containsMatchIn(modele)) modele else url + modele
            return remplir(complet, d, url, d.fuseauAppareil)
        }
        when (mode) {
            "shift", "timeshift" ->
                return remplir(url + (if (url.contains('?')) "&" else "?") + "utc={utc}&lutc={lutc}", d, url, d.fuseauAppareil)
            "flussonic", "flussonic-hls", "flussonic-ts", "fs" ->
                return modeleFlussonic(url, mode == "flussonic-ts")?.let { remplir(it, d, url, d.fuseauAppareil) }
            "xc" ->
                return modeleXtreamDepuisChaine(url)?.let { remplir(it, d, url, d.fuseauServeur ?: d.fuseauAppareil) }
        }
        if (d.fournisseur == Fournisseur.XTREAM) return adresseXtream(d, url)
        if ((d.fournisseur == Fournisseur.M3U || d.fournisseur == Fournisseur.ENIGMA) &&
            url.contains("username=") && url.contains("password=")
        ) return adresseM3uIdentifiants(d, url)
        if (mode.isNotEmpty() && d.fournisseur != Fournisseur.ENIGMA) {
            modeleXtreamDepuisChaine(url)?.let { return remplir(it, d, url, d.fuseauAppareil) }
        }
        return null
    }

    /** Remplace les marqueurs du modèle ({utc}, ${start}, {duration:60}, {Y}, {utc:Y-m-d}...) par leurs valeurs. */
    fun remplir(modele: String, d: Demande, urlChaine: String, fuseau: TimeZone): String {
        val debut = d.debutMs / 1000
        val fin = d.finMs / 1000
        val duree = (d.finMs - d.debutMs) / 1000
        val maintenant = d.maintenantMs / 1000
        val decalage = maintenant - debut
        val calDebut = calendrier(debut, fuseau)
        val idFlux by lazy { identifiantFlux(urlChaine) }
        return marqueur.replace(modele) { m ->
            val nom = m.groupValues[1]
            val arg = m.groups[2]?.value
            when (nom) {
                "utc", "start" -> horodatage(debut, arg, fuseau)
                "utcend", "end" -> horodatage(fin, arg, fuseau)
                "lutc", "now", "timestamp" -> horodatage(maintenant, arg, fuseau)
                "duration" -> diviser(duree, arg)
                "offset" -> diviser(decalage, arg)
                "username" -> d.utilisateur
                "password" -> d.motDePasse
                "id" -> idFlux
                else -> if (nom.length == 1) lettre(nom[0], calDebut) ?: m.value else m.value
            }
        }
    }

    /** Modèle Flussonic tiré de l'adresse de la chaîne (mêmes règles que le client IPTV Simple de Kodi). */
    fun modeleFlussonic(url: String, forcerTs: Boolean = false): String? {
        flussonicPrecis.find(url)?.let { m ->
            val hote = m.groupValues[1]
            val canal = m.groupValues[2]
            val type = m.groupValues[3]
            val suite = m.groups[5]?.value ?: ""
            return when {
                m.groupValues[4] == "mpegts" -> "$hote/$canal/timeshift_abs-\${start}.ts$suite"
                type == "index" -> "$hote/$canal/timeshift_rel-{offset:1}.m3u8$suite"
                else -> "$hote/$canal/$type-timeshift_rel-{offset:1}.m3u8$suite"
            }
        }
        flussonicLarge.find(url)?.let { m ->
            val hote = m.groupValues[1]
            val canal = m.groupValues[2]
            val suite = m.groups[4]?.value ?: ""
            return if (forcerTs) "$hote/$canal/timeshift_abs-\${start}.ts$suite" else "$hote/$canal/timeshift_rel-{offset:1}.m3u8$suite"
        }
        return null
    }

    /** Modèle Xtream tiré d'une adresse de chaîne http://hote/[live/]utilisateur/motdepasse/numero[.ext]. */
    fun modeleXtreamDepuisChaine(url: String): String? {
        val m = adresseXc.find(url.substringBefore('?')) ?: return null
        val hote = m.groupValues[1]
        val u = m.groupValues[2]
        val p = m.groupValues[3]
        val id = m.groupValues[4]
        val ext = m.groups[5]?.value?.lowercase(Locale.ROOT)
        val sortie = if (ext == ".m3u8" || ext == ".m3u") ext else ".ts"
        return "$hote/timeshift/$u/$p/{duration:60}/{Y}-{m}-{d}:{H}-{M}/$id$sortie"
    }

    /**
     * Fuseau horaire d'un serveur Xtream, d'après sa réponse de connexion (server_info) :
     * son nom (timezone) s'il est connu, sinon l'écart entre son heure locale (time_now) et son horodatage (timestamp_now).
     */
    fun fuseauDuServeur(nom: String?, heureServeur: String?, horodatage: Long?): TimeZone? {
        val n = nom?.trim().orEmpty()
        if (n.isNotEmpty() && TimeZone.getAvailableIDs().contains(n)) return TimeZone.getTimeZone(n)
        if (heureServeur.isNullOrBlank() || horodatage == null || horodatage <= 0) return null
        return try {
            val lecture = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
            val local = (lecture.parse(heureServeur.trim()) ?: return null).time / 1000
            val ecart = Math.round((local - horodatage) / 900.0) * 900
            if (Math.abs(ecart) > 14 * 3600) return null
            val signe = if (ecart < 0) "-" else "+"
            val a = Math.abs(ecart)
            TimeZone.getTimeZone(String.format(Locale.ROOT, "GMT%s%02d:%02d", signe, a / 3600, (a % 3600) / 60))
        } catch (e: Exception) {
            null
        }
    }

    /** Adresse de base d'un compte : protocole, hôte et port (sans les ports 80 et 443), comme avant. */
    fun adresseDeBase(adresse: String?): String? {
        if (adresse.isNullOrBlank()) return null
        return try {
            val u = java.net.URL(adresse)
            "${u.protocol}://${u.host}${if (u.port != -1 && u.port != 80 && u.port != 443) ":${u.port}" else ""}"
        } catch (e: Exception) {
            null
        }
    }

    /** Numéro du flux : paramètre stream_id ou id, sinon dernier segment numérique de l'adresse, sinon "0". */
    fun identifiantFlux(url: String): String =
        parametre(url, "stream_id") ?: parametre(url, "id")
            ?: url.substringAfterLast("/").substringBefore(".").takeIf { it.toIntOrNull() != null } ?: "0"

    /** Valeur décodée d'un paramètre de l'adresse (remplace android.net.Uri, absent des tests sur PC). */
    fun parametre(url: String?, cle: String): String? {
        if (url == null) return null
        val requete = url.substringAfter('?', "").substringBefore('#')
        if (requete.isEmpty()) return null
        for (paire in requete.split('&')) {
            if (decoder(paire.substringBefore('=')) == cle) return decoder(paire.substringAfter('=', ""))
        }
        return null
    }

    /**
     * Une émission telle que le serveur Xtream ou le portail Stalker la connaît (lot 4b3, 17/11/2026) :
     * pour le replay, ce sont ses heures et son numéro qui font foi, pas ceux du guide affiché.
     * debutLocal : début à l'heure du serveur ("2026-11-17 20:00:00"), quand le serveur le donne.
     */
    data class EmissionServeur(
        val id: String,
        val debutSec: Long,
        val finSec: Long,
        val debutLocal: String? = null,
        val archive: Boolean? = null
    )

    /**
     * L'émission du serveur qui correspond à celle choisie dans le guide : la part commune la plus grande
     * (rapportée à la durée totale des deux), puis le début le plus proche. Retenue si cette part atteint
     * le seuil, ou si elle commence à 10 minutes près ; sinon null.
     */
    fun emissionCorrespondante(emissions: List<EmissionServeur>, debutMs: Long, finMs: Long, seuil: Double = 0.5): EmissionServeur? {
        val debut = debutMs / 1000
        val fin = finMs / 1000
        var meilleure: EmissionServeur? = null
        var meilleurePart = -1.0
        var meilleurEcart = Long.MAX_VALUE
        for (e in emissions) {
            if (e.finSec <= e.debutSec) continue
            val commun = minOf(e.finSec, fin) - maxOf(e.debutSec, debut)
            val total = maxOf(e.finSec, fin) - minOf(e.debutSec, debut)
            val part = if (commun > 0 && total > 0) commun.toDouble() / total else 0.0
            val ecart = Math.abs(e.debutSec - debut)
            if (!((commun > 0 && part >= seuil) || ecart <= 600)) continue
            if (part > meilleurePart || (part == meilleurePart && ecart < meilleurEcart)) {
                meilleure = e
                meilleurePart = part
                meilleurEcart = ecart
            }
        }
        return meilleure
    }

    private fun adresseStalker(url: String, d: Demande): String? {
        val parts = url.removePrefix("stalker://").split("|")
        if (parts.size < 4) return null
        val startSec = d.debutMs / 1000
        val durationSec = (d.finMs - d.debutMs) / 1000
        // Format : stalker://baseUrl|mac|cmd|rawId|archive|startSec|durationSec
        return "stalker://${parts[0]}|${parts[1]}|${parts[2]}|${parts[3]}|archive|$startSec|$durationSec"
    }

    private fun adresseXtream(d: Demande, url: String): String? {
        val base = adresseDeBase(d.urlCompte) ?: return null
        val minutes = (d.finMs - d.debutMs) / 60000
        val debut = dateXtream(d.debutMs, d.fuseauServeur ?: d.fuseauAppareil)
        return "${base.removeSuffix("/")}/timeshift/${d.utilisateur}/${d.motDePasse}/$minutes/$debut/${identifiantFlux(url)}.ts"
    }

    private fun adresseM3uIdentifiants(d: Demande, url: String): String {
        val u = parametre(url, "username") ?: parametre(d.urlCompte, "username") ?: ""
        val p = parametre(url, "password") ?: parametre(d.urlCompte, "password") ?: ""
        val base = adresseDeBase(url) ?: adresseDeBase(d.urlCompte) ?: ""
        val minutes = (d.finMs - d.debutMs) / 60000
        val debut = dateXtream(d.debutMs, d.fuseauAppareil)
        return "${base.removeSuffix("/")}/timeshift/$u/$p/$minutes/$debut/${identifiantFlux(url)}.ts"
    }

    private fun dateXtream(ms: Long, fuseau: TimeZone): String =
        SimpleDateFormat("yyyy-MM-dd:HH-mm", Locale.US).apply { timeZone = fuseau }.format(Date(ms))

    private fun calendrier(sec: Long, fuseau: TimeZone): Calendar =
        Calendar.getInstance(fuseau).apply { timeInMillis = sec * 1000 }

    private fun horodatage(sec: Long, motif: String?, fuseau: TimeZone): String {
        if (motif.isNullOrEmpty()) return sec.toString()
        val cal = calendrier(sec, fuseau)
        val sb = StringBuilder()
        for (c in motif) sb.append(lettre(c, cal) ?: c.toString())
        return sb.toString()
    }

    private fun lettre(c: Char, cal: Calendar): String? = when (c) {
        'Y' -> cal.get(Calendar.YEAR).toString()
        'm' -> deux(cal.get(Calendar.MONTH) + 1)
        'd' -> deux(cal.get(Calendar.DAY_OF_MONTH))
        'H' -> deux(cal.get(Calendar.HOUR_OF_DAY))
        'M' -> deux(cal.get(Calendar.MINUTE))
        'S' -> deux(cal.get(Calendar.SECOND))
        else -> null
    }

    private fun deux(n: Int): String = String.format(Locale.ROOT, "%02d", n)

    private fun diviser(valeur: Long, arg: String?): String {
        val x = arg?.trim()?.toLongOrNull()?.takeIf { it >= 1 } ?: return valeur.toString()
        return (valeur / x).toString()
    }

    private fun decoder(s: String): String = try {
        URLDecoder.decode(s, "UTF-8")
    } catch (e: Exception) {
        s
    }
}
