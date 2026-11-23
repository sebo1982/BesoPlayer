package be.sebo.besoplayer.util

/**
 * Adresses des connexions Enigma, sans Android (testable sur le PC).
 *
 * Deux sortes de connexions :
 *  - **Décodeur Enigma2** (interface web OpenWebif) : adresse IP ou nom, port web (80 par défaut),
 *    port de stream (8001 par défaut), transcodage (port 8002). Enregistré sous la forme
 *    `enigma2://hôte:portWeb?streamPort=N&transcode=true|false`. Ce format est lu par le lecteur
 *    (PlayerViewModel) et par EnigmaRepository : ne pas le changer.
 *  - **Serveur Enigma d'un fournisseur** (script enigma2.php) : adresse complète `http(s)://…/enigma2.php`,
 *    avec identifiant et mot de passe.
 *
 * Avant le 22/11/2026, le menu n'ouvrait plus que la fenêtre du serveur : impossible de choisir les ports d'un
 * décodeur, et une adresse IP sans « http:// » y donnait « IP:API ». La fenêtre de modification traitait aussi
 * un serveur comme un décodeur (adresse réécrite en enigma2://, compte cassé).
 */
object AdresseEnigma {
    const val PORT_WEB = "80"
    const val PORT_STREAM = "8001"

    sealed class Resultat {
        /** [urlCompte] : ce qui est enregistré ; [urlTest] : l'adresse appelée pour vérifier la connexion. */
        data class Ok(val urlCompte: String, val urlTest: String, val serveur: Boolean) : Resultat()
        data class Erreur(val message: String) : Resultat()
    }

    /** Champs d'un décodeur, relus depuis son adresse enregistrée (fenêtre de modification). */
    data class Decodeur(val hote: String, val portWeb: String, val portStream: String, val transcodage: Boolean)

    /** Un serveur de fournisseur (enigma2.php) plutôt qu'un décodeur. */
    fun estServeur(url: String): Boolean = url.contains("enigma2.php")

    /** Port saisi : vide = [defaut] ; un nombre de 1 à 65535 ; sinon null (invalide). */
    fun port(saisie: String, defaut: String): String? {
        val t = saisie.trim()
        if (t.isEmpty()) return defaut
        val n = t.toIntOrNull() ?: return null
        return if (n in 1..65535) n.toString() else null
    }

    /**
     * Hôte seul, tiré d'une saisie : sans « http(s):// », sans chemin, sans paramètres, sans espaces.
     * Un port écrit dans l'adresse (192.168.1.50:8080) est rendu à part.
     */
    fun hote(saisie: String): Pair<String, String?> {
        var h = saisie.trim().removePrefix("http://").removePrefix("https://")
        h = h.substringBefore('/').substringBefore('?').trim()
        var portEcrit: String? = null
        if (h.count { it == ':' } == 1) {
            portEcrit = h.substringAfter(':').trim().takeIf { it.isNotEmpty() }
            h = h.substringBefore(':')
        }
        return h to portEcrit
    }

    /**
     * Décodeur Enigma2. Un port écrit dans l'adresse compte quand le champ « Port Web » est resté vide
     * ou à 80 ; sinon le champ gagne.
     */
    fun decodeur(adresse: String, portWeb: String, portStream: String, transcodage: Boolean): Resultat {
        val (h, portEcrit) = hote(adresse)
        if (h.isBlank()) return Resultat.Erreur("Adresse IP obligatoire")
        val saisieWeb = if (portEcrit != null && (portWeb.isBlank() || portWeb.trim() == PORT_WEB)) portEcrit else portWeb
        val web = port(saisieWeb, PORT_WEB) ?: return Resultat.Erreur("Port Web invalide (un nombre de 1 à 65535)")
        val stream = port(portStream, PORT_STREAM) ?: return Resultat.Erreur("Port Stream invalide (un nombre de 1 à 65535)")
        return Resultat.Ok(
            urlCompte = "enigma2://$h:$web?streamPort=$stream&transcode=$transcodage",
            urlTest = "http://$h:$web/web/deviceinfo",
            serveur = false
        )
    }

    /** Serveur Enigma d'un fournisseur : « http:// » et « /enigma2.php » ajoutés s'ils manquent. */
    fun serveur(adresse: String, utilisateur: String, motDePasse: String): Resultat {
        var u = adresse.trim().substringBefore('?').removeSuffix("/")
        if (u.isBlank()) return Resultat.Erreur("URL du serveur obligatoire")
        if (!u.startsWith("http://") && !u.startsWith("https://")) u = "http://$u"
        if (!u.contains("enigma2.php")) u = "$u/enigma2.php"
        return Resultat.Ok(
            urlCompte = u,
            urlTest = "$u?username=$utilisateur&password=$motDePasse&type=get_live_categories",
            serveur = true
        )
    }

    /** Relit un décodeur enregistré ; null si l'adresse n'est pas celle d'un décodeur. */
    fun lireDecodeur(url: String): Decodeur? {
        if (!url.startsWith("enigma2://")) return null
        val reste = url.removePrefix("enigma2://")
        val (h, p) = hote(reste.substringBefore('?'))
        val parametres = reste.substringAfter('?', "").split('&')
            .filter { it.contains('=') }
            .associate { it.substringBefore('=') to it.substringAfter('=') }
        return Decodeur(
            hote = h,
            portWeb = p ?: PORT_WEB,
            portStream = parametres["streamPort"]?.takeIf { it.isNotBlank() } ?: PORT_STREAM,
            transcodage = parametres["transcode"] == "true"
        )
    }
}
